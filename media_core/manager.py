# -*- coding: utf-8 -*-
"""持久化任务队列与下载管理器。

支持批量链接 / 账号分页去重、任务队列、并发上限、暂停/继续、取消、失败重试、
重复任务检测、Range 断点续传与进度回调。
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import threading
import time
import uuid
from collections import deque
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path
from typing import Callable, Deque, Dict, List, Optional, Tuple

from .adapters.base import MediaError
from .adapters.douyin import extract_first_url
from .adapters.registry import PlatformRegistry
from .models import (ContentPage, MediaItem, Task, TaskFile, TaskItem, TASK_COMPLETED,
                     TASK_FAILED, TASK_PAUSED, TASK_QUEUED, TASK_RUNNING, TASK_CANCELLED,
                     TASK_TERMINAL, ITEM_COMPLETED, ITEM_DOWNLOADING, ITEM_FAILED,
                     ITEM_QUEUED, ITEM_RUNNING, ITEM_SKIPPED, KIND_NOTE, KIND_VIDEO)
from .network import (DownloadCancelled, DownloadError, DownloadPaused, HttpClient,
                      download_file)
from .doc_processing import format_content_as_txt

URL_RE = re.compile(r"https?://[^\s，。；、“”‘’）)】]+")

DEFAULT_OPTIONS = {
    "download_images": True,
    "download_video": True,
    "download_audio": True,
    "selected_images": None,
    "account_max_pages": 3,
    "account_page_size": 20,
    "concurrency": 2,
    "retries": 2,
    "min_size": 0,
}


class TaskError(Exception):
    pass


def normalize_urls(urls) -> List[str]:
    if isinstance(urls, str):
        urls = [urls]
    result: List[str] = []
    seen = set()
    for text in urls or []:
        for match in URL_RE.findall(str(text or "")):
            if match not in seen:
                seen.add(match)
                result.append(match)
    if not result:
        raise MediaError("没有找到有效的 http(s) 链接")
    return result


def normalize_options(options: Optional[Dict]) -> Dict:
    merged = dict(DEFAULT_OPTIONS)
    for key, value in (options or {}).items():
        if key in merged and value is not None:
            merged[key] = value
    merged["concurrency"] = max(1, min(6, int(merged.get("concurrency") or 2)))
    merged["retries"] = max(0, min(6, int(merged.get("retries") or 0)))
    merged["account_max_pages"] = max(1, min(20, int(merged.get("account_max_pages") or 3)))
    merged["account_page_size"] = max(1, min(50, int(merged.get("account_page_size") or 20)))
    for key in ("download_images", "download_video", "download_audio"):
        merged[key] = bool(merged.get(key))
    selected = merged.get("selected_images")
    if selected is not None:
        try:
            merged["selected_images"] = sorted(set(
                int(v) for v in selected if int(v) >= 0))
        except (TypeError, ValueError):
            merged["selected_images"] = None
    return merged


def make_fingerprint(urls: List[str], options: Dict) -> str:
    key_options = {k: options.get(k) for k in (
        "download_images", "download_video", "download_audio", "selected_images",
        "account_max_pages", "account_page_size")}
    payload = json.dumps({"urls": sorted(urls), "options": key_options},
                         ensure_ascii=False, sort_keys=True)
    return hashlib.sha1(payload.encode("utf-8")).hexdigest()


class _Runtime:
    def __init__(self):
        self.pause_event = threading.Event()
        self.cancel_event = threading.Event()
        self.worker: Optional[threading.Thread] = None


class MediaManager:
    def __init__(self, data_dir, registry: Optional[PlatformRegistry] = None,
                 max_tasks: int = 1, auto_start: bool = True,
                 on_change: Optional[Callable[[Task], None]] = None):
        self.data_dir = Path(data_dir)
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.tasks_file = self.data_dir / "tasks.json"
        self.registry = registry or PlatformRegistry()
        self.max_tasks = max(1, int(max_tasks))
        self.on_change = on_change
        self._lock = threading.RLock()
        self._cond = threading.Condition(self._lock)
        self._tasks: Dict[str, Task] = {}
        self._queue: Deque[str] = deque()
        self._active: Dict[str, _Runtime] = {}
        self._shutdown = False
        self._scheduler: Optional[threading.Thread] = None
        self._last_save = 0.0
        self._load()
        if auto_start:
            self.start()

    # ------------------------------------------------------------------
    # Persistence
    # ------------------------------------------------------------------
    def _load(self) -> None:
        if not self.tasks_file.exists():
            return
        try:
            raw = json.loads(self.tasks_file.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            return
        changed = False
        for entry in raw.get("tasks", []):
            try:
                task = Task.from_dict(entry)
            except Exception:
                continue
            if task.status == TASK_RUNNING:
                task.status = TASK_PAUSED
                task.message = "服务上次退出时任务仍在进行，已暂停；可点击继续续传"
                changed = True
            elif task.status == TASK_QUEUED:
                self._queue.append(task.id)
            self._tasks[task.id] = task
        if changed:
            self._save_locked(force=True)

    def _save_locked(self, force: bool = False) -> None:
        now = time.time()
        if not force and now - self._last_save < 0.15:
            return
        payload = {"version": 1,
                   "tasks": [t.to_dict(include_media=True) for t in self._tasks.values()]}
        tmp = self.tasks_file.with_suffix(".json.tmp")
        try:
            tmp.write_text(json.dumps(payload, ensure_ascii=False, indent=1),
                           encoding="utf-8")
            os.replace(tmp, self.tasks_file)
            self._last_save = now
        except OSError:
            pass

    def _notify(self, task: Task) -> None:
        if self.on_change:
            try:
                self.on_change(task)
            except Exception:
                pass

    # ------------------------------------------------------------------
    # Lifecycle
    # ------------------------------------------------------------------
    def start(self) -> None:
        with self._lock:
            if self._shutdown:
                self._shutdown = False
            if self._scheduler and self._scheduler.is_alive():
                return
            self._scheduler = threading.Thread(target=self._schedule_loop,
                                               name="media-scheduler", daemon=True)
            self._scheduler.start()
            self._cond.notify_all()

    def shutdown(self, wait: bool = True, cancel: bool = True) -> None:
        with self._lock:
            self._shutdown = True
            if cancel:
                for runtime in self._active.values():
                    runtime.cancel_event.set()
                    runtime.pause_event.clear()
            self._cond.notify_all()
            workers = [r.worker for r in self._active.values() if r.worker]
        if wait:
            for worker in workers:
                if worker and worker.is_alive():
                    worker.join(timeout=5.0)
        if self._scheduler and self._scheduler.is_alive() and wait:
            self._scheduler.join(timeout=2.0)

    def _schedule_loop(self) -> None:
        while True:
            task_id = None
            with self._lock:
                if self._shutdown:
                    return
                if len(self._active) < self.max_tasks and self._queue:
                    task_id = self._queue.popleft()
                    task = self._tasks.get(task_id)
                    if task is None or task.status != TASK_QUEUED:
                        task_id = None
                    else:
                        runtime = _Runtime()
                        worker = threading.Thread(
                            target=self._run_task, args=(task_id, runtime),
                            name=f"media-task-{task_id}", daemon=True)
                        runtime.worker = worker
                        self._active[task_id] = runtime
                        worker.start()
                if task_id is None:
                    self._cond.wait(0.25)

    # ------------------------------------------------------------------
    # Public task operations
    # ------------------------------------------------------------------
    def create_task(self, owner: str, urls, options: Optional[Dict] = None
                    ) -> Tuple[Task, bool]:
        normalized_urls = normalize_urls(urls)
        opts = normalize_options(options)
        fingerprint = make_fingerprint(normalized_urls, opts)
        with self._lock:
            for existing in self._tasks.values():
                if (existing.owner == owner and existing.fingerprint == fingerprint
                        and existing.status in (TASK_QUEUED, TASK_RUNNING, TASK_PAUSED)):
                    existing.add_log("检测到重复任务，已复用队列中的任务")
                    self._save_locked(force=True)
                    return existing, True
            task = Task.new(owner, normalized_urls, opts, fingerprint)
            task.add_log(f"创建任务：{len(normalized_urls)} 个链接，并发上限 {opts['concurrency']}")
            self._tasks[task.id] = task
            self._queue.append(task.id)
            self._save_locked(force=True)
            snapshot = task
            self._cond.notify_all()
        self._notify(snapshot)
        return task, False

    def list_tasks(self, owner: str) -> List[Task]:
        with self._lock:
            return sorted([t for t in self._tasks.values() if t.owner == owner],
                          key=lambda t: t.created_at, reverse=True)

    def get_task(self, task_id: str, owner: Optional[str] = None) -> Task:
        with self._lock:
            task = self._tasks.get(task_id)
            if task is None or (owner is not None and task.owner != owner):
                raise TaskError("任务不存在")
            return task

    def snapshot_task(self, task_id: str, owner: Optional[str] = None,
                      include_media: bool = True) -> Dict:
        """Thread-safe JSON snapshot for API/UI layers."""
        with self._lock:
            task = self._tasks.get(task_id)
            if task is None or (owner is not None and task.owner != owner):
                raise TaskError("任务不存在")
            return task.to_dict(include_media=include_media)

    def snapshot_tasks(self, owner: str, include_media: bool = True) -> List[Dict]:
        with self._lock:
            tasks = sorted([t for t in self._tasks.values() if t.owner == owner],
                           key=lambda t: t.created_at, reverse=True)
            return [t.to_dict(include_media=include_media) for t in tasks]

    def _runtime(self, task_id: str) -> Optional[_Runtime]:
        return self._active.get(task_id)

    def pause_task(self, task_id: str, owner: Optional[str] = None) -> Task:
        with self._lock:
            task = self.get_task(task_id, owner)
            if task.status in TASK_TERMINAL:
                raise TaskError("已完成 / 已失败 / 已取消的任务不能暂停")
            runtime = self._runtime(task_id)
            if task.status == TASK_QUEUED:
                try:
                    self._queue.remove(task_id)
                except ValueError:
                    pass
                task.status = TASK_PAUSED
                task.message = "已暂停（尚未开始）"
            else:
                task.status = TASK_PAUSED
                task.message = "已暂停，保留 .part 文件等待续传"
                if runtime:
                    runtime.pause_event.set()
            task.add_log("用户暂停任务")
            self._save_locked(force=True)
            self._cond.notify_all()
            return task

    def resume_task(self, task_id: str, owner: Optional[str] = None) -> Task:
        with self._lock:
            task = self.get_task(task_id, owner)
            if task.status != TASK_PAUSED:
                raise TaskError("只有已暂停的任务可以继续")
            runtime = self._runtime(task_id)
            if runtime:
                task.status = TASK_RUNNING
                task.message = "继续任务（从断点续传）"
                runtime.pause_event.clear()
                task.add_log("用户继续任务")
                self._cond.notify_all()
            else:
                task.status = TASK_QUEUED
                task.message = "重新排队"
                self._queue.appendleft(task_id)
                task.add_log("用户继续任务")
                self._cond.notify_all()
            self._save_locked(force=True)
            return task

    def cancel_task(self, task_id: str, owner: Optional[str] = None) -> Task:
        with self._lock:
            task = self.get_task(task_id, owner)
            if task.status in (TASK_COMPLETED, TASK_CANCELLED):
                return task
            runtime = self._runtime(task_id)
            if runtime:
                runtime.cancel_event.set()
                runtime.pause_event.clear()
            else:
                try:
                    self._queue.remove(task_id)
                except ValueError:
                    pass
                task.status = TASK_CANCELLED
                task.message = "任务已取消"
                task.add_log("用户取消任务")
            self._save_locked(force=True)
            self._cond.notify_all()
            return task

    def retry_task(self, task_id: str, owner: Optional[str] = None) -> Task:
        with self._lock:
            task = self.get_task(task_id, owner)
            if task.status in (TASK_RUNNING, TASK_QUEUED, TASK_PAUSED):
                raise TaskError("任务仍在队列中，不能重试")
            task.status = TASK_QUEUED
            task.error = ""
            task.message = "重新排队重试"
            for item in task.items:
                if item.status in (ITEM_FAILED, ITEM_SKIPPED):
                    item.status = ITEM_QUEUED
                    item.error = ""
                    item.message = "等待重试"
                elif item.status == ITEM_QUEUED:
                    item.error = ""
                for f in item.files:
                    if not f.done:
                        f.error = ""
                if item.status == ITEM_COMPLETED and any(f.error for f in item.files):
                    item.status = ITEM_QUEUED
            task.add_log("用户重试任务")
            self._queue.append(task.id)
            self._save_locked(force=True)
            self._cond.notify_all()
            return task

    def wait_task(self, task_id: str, statuses=TASK_TERMINAL, timeout: float = 30.0) -> Task:
        if isinstance(statuses, str):
            statuses = {statuses}
        deadline = time.time() + timeout
        while True:
            with self._lock:
                task = self._tasks.get(task_id)
                if task is not None and task.status in statuses:
                    return task
            if time.time() >= deadline:
                raise TimeoutError(f"等待任务 {task_id} 超时，当前状态 "
                                   f"{self._tasks.get(task_id).status if self._tasks.get(task_id) else '?'}")
            time.sleep(0.05)

    # ------------------------------------------------------------------
    # Paths
    # ------------------------------------------------------------------
    def task_dir(self, task_id: str) -> Path:
        return self.data_dir / "tasks" / task_id

    def item_dir(self, task_id: str, item_index: int) -> Path:
        return self.task_dir(task_id) / f"{item_index:03d}"

    def file_path(self, task_id: str, item_index: int, filename: str) -> Path:
        base = self.item_dir(task_id, item_index).resolve()
        target = (base / filename).resolve()
        if base not in target.parents and target != base:
            raise TaskError("非法文件路径")
        return target

    # ------------------------------------------------------------------
    # Worker
    # ------------------------------------------------------------------
    def _log(self, task: Task, message: str) -> None:
        with self._lock:
            task.add_log(message)

    def _check_pause_cancel(self, task: Task, runtime: _Runtime) -> bool:
        """返回 False 表示已取消；暂停则阻塞等待恢复。"""
        while True:
            with self._lock:
                if runtime.cancel_event.is_set() or task.status == TASK_CANCELLED:
                    return False
            if runtime.pause_event.is_set():
                with self._lock:
                    while runtime.pause_event.is_set() and not runtime.cancel_event.is_set():
                        self._cond.wait(0.2)
                    if runtime.cancel_event.is_set():
                        return False
                continue
            return True

    def _wait_if_paused(self, task: Task, runtime: _Runtime) -> bool:
        with self._lock:
            if task.status == TASK_PAUSED and not runtime.cancel_event.is_set():
                # 运行线程刚被 pause_task 标记暂停；等待 resume 清事件。
                while (runtime.pause_event.is_set()
                       and not runtime.cancel_event.is_set()):
                    self._cond.wait(0.2)
            return not runtime.cancel_event.is_set()

    def _extract_with_retry(self, task: Task, runtime: _Runtime, url: str) -> MediaItem:
        opts = task.options
        attempts = int(opts.get("retries", 2)) + 1
        last_error: Optional[Exception] = None
        for attempt in range(1, attempts + 1):
            if not self._check_pause_cancel(task, runtime):
                raise DownloadCancelled("任务已取消")
            try:
                adapter = self.registry.adapter_for(url)
                return adapter.extract(url, self.registry.client,
                                       lambda m: self._log(task, m))
            except (MediaError, DownloadCancelled) as exc:
                if isinstance(exc, DownloadCancelled):
                    raise
                last_error = exc
            except Exception as exc:  # noqa: BLE001
                last_error = exc
            if attempt < attempts:
                self._log(task, f"解析失败，第 {attempt + 1} 次重试: {last_error}")
                time.sleep(min(1.0, 0.2 * attempt))
        raise MediaError(str(last_error) if last_error else "解析失败")

    def _list_account_page(self, task: Task, runtime: _Runtime, url: str,
                           cursor: Optional[str]) -> ContentPage:
        attempts = int(task.options.get("retries", 2)) + 1
        last_error: Optional[Exception] = None
        for attempt in range(1, attempts + 1):
            if not self._check_pause_cancel(task, runtime):
                raise DownloadCancelled("任务已取消")
            try:
                adapter = self.registry.adapter_for(url)
                return adapter.list_account(
                    url, self.registry.client, cursor=cursor,
                    limit=int(task.options.get("account_page_size", 20)),
                    log=lambda m: self._log(task, m))
            except DownloadCancelled:
                raise
            except Exception as exc:  # noqa: BLE001
                last_error = exc
            if attempt < attempts:
                self._log(task, f"账号分页加载失败，第 {attempt + 1} 次重试: {last_error}")
                time.sleep(min(1.0, 0.2 * attempt))
        raise MediaError(str(last_error) if last_error else "账号分页加载失败")

    def _append_item(self, task: Task, source_url: str, media: MediaItem,
                     seen: set) -> Optional[TaskItem]:
        key = media.dedupe_key
        if key in seen:
            self._log(task, f"跳过重复内容: {key}")
            return None
        seen.add(key)
        idx = len(task.items)
        item = TaskItem(
            index=idx, source_url=media.source_url or source_url,
            platform=media.platform, item_id=media.id, kind=media.kind,
            title=media.title, author=media.author, status=ITEM_QUEUED,
            media=media.to_dict())
        task.items.append(item)
        return item

    def _collect_items(self, task: Task, runtime: _Runtime) -> List[str]:
        seen = set()
        errors: List[str] = []
        opts = task.options
        for raw_url in task.urls:
            if not self._check_pause_cancel(task, runtime):
                break
            url = raw_url
            try:
                if self.registry.is_account_url(url):
                    cursor = None
                    max_pages = int(opts.get("account_max_pages", 3))
                    pages_loaded = 0
                    duplicates = 0
                    visited_cursors = set()
                    while pages_loaded < max_pages:
                        if not self._check_pause_cancel(task, runtime):
                            break
                        task.message = f"正在读取账号第 {pages_loaded + 1} 页…"
                        self._notify(task)
                        page = self._list_account_page(task, runtime, url, cursor)
                        pages_loaded += 1
                        added = 0
                        for media in page.items:
                            if self._append_item(task, media.source_url, media, seen):
                                added += 1
                            else:
                                duplicates += 1
                        self._log(task, f"账号第 {pages_loaded} 页：新增 {added} 条，去重 {duplicates} 条")
                        task.progress = 0.05
                        self._save_locked(force=True)
                        self._notify(task)
                        if not page.has_more or not page.next_cursor:
                            break
                        if page.next_cursor == cursor or page.next_cursor in visited_cursors:
                            self._log(task, "账号分页游标重复，已停止翻页")
                            break
                        if cursor is not None:
                            visited_cursors.add(cursor)
                        cursor = page.next_cursor
                    task.message = f"账号内容读取完成，共 {len(task.items)} 条"
                else:
                    media = self._extract_with_retry(task, runtime, url)
                    self._append_item(task, url, media, seen)
            except DownloadCancelled:
                break
            except Exception as exc:  # noqa: BLE001
                message = str(exc)
                errors.append(f"{url}: {message}")
                self._log(task, f"链接处理失败: {message}")
                idx = len(task.items)
                task.items.append(TaskItem(
                    index=idx, source_url=url, status=ITEM_FAILED, error=message,
                    message="解析失败"))
        if errors and not task.items:
            task.error = "; ".join(errors)[:500]
        return errors

    @staticmethod
    def _image_ext(url: str) -> str:
        low = (url or "").lower().split("?")[0]
        for ext in (".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic"):
            if low.endswith(ext):
                return ".jpg" if ext == ".jpeg" else ext
        return ".jpg"

    @staticmethod
    def _audio_ext(urls: List[str], platform: str) -> str:
        joined = " ".join(urls).lower()
        if ".m4a" in joined or "m4s" in joined or platform == "bilibili":
            return ".m4a"
        if ".mp3" in joined:
            return ".mp3"
        return ".mp3"

    def _build_jobs(self, task: Task, runtime: _Runtime) -> List[Tuple[TaskItem, TaskFile, List[str], Dict[str, str]]]:
        opts = task.options
        jobs = []
        for item in task.items:
            if item.status in (ITEM_COMPLETED, ITEM_FAILED):
                continue
            media = MediaItem.from_dict(item.media or {})
            needs_extract = bool(media.extra.get("needs_extract")) or (
                not item.item_id and not item.files
                and not media.image_candidates and not media.video_urls
                and not media.audio_urls)
            if needs_extract:
                try:
                    media = self._extract_with_retry(task, runtime, item.source_url)
                    item.media = media.to_dict()
                    item.platform = media.platform
                    item.item_id = media.id
                    item.kind = media.kind
                    item.title = media.title
                    item.author = media.author
                    item.status = ITEM_QUEUED
                    item.error = ""
                except DownloadCancelled:
                    raise
                except Exception as exc:  # noqa: BLE001
                    item.status = ITEM_FAILED
                    item.error = str(exc)
                    item.message = "解析失败"
                    self._log(task, f"补全内容失败: {exc}")
                    continue
            item_dir = self.item_dir(task.id, item.index)
            item_dir.mkdir(parents=True, exist_ok=True)
            meta = media.to_dict()
            meta.update({
                "task_id": task.id,
                "source_url": item.source_url,
                "saved_at": time.time(),
            })
            try:
                (item_dir / "info.json").write_text(
                    json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
            except OSError:
                pass
            # 7.0: 自动将内容文字排版为 UTF-8 TXT，随任务一起产出。
            try:
                formatted = format_content_as_txt(media)
                if formatted.strip():
                    txt_path = item_dir / "content.txt"
                    txt_path.write_text(formatted, encoding="utf-8")
                    existing = next((f for f in item.files if f.name == "content.txt"), None)
                    size = txt_path.stat().st_size
                    if existing is None:
                        item.files.append(TaskFile(
                            kind="text", name="content.txt", url="",
                            size=size, downloaded=size, done=True))
                    else:
                        existing.size = size
                        existing.downloaded = size
                        existing.done = True
                        existing.error = ""
            except OSError:
                pass
            item.status = ITEM_DOWNLOADING
            item.message = "准备下载"
            headers = media.extra.get("download_headers") if isinstance(
                media.extra.get("download_headers"), dict) else {}
            if not any(f.kind in ("image", "video", "audio") for f in item.files):
                if media.kind == KIND_NOTE and opts.get("download_images", True):
                    selected = opts.get("selected_images")
                    indexes = selected if selected is not None else list(
                        range(len(media.image_candidates)))
                    for pos in indexes:
                        if pos < 0 or pos >= len(media.image_candidates):
                            continue
                        candidates = media.image_candidates[pos]
                        if not candidates:
                            continue
                        name = f"{pos + 1:03d}{self._image_ext(candidates[0])}"
                        item.files.append(TaskFile(kind="image", name=name,
                                                   url=candidates[0]))
                if media.kind == KIND_VIDEO and opts.get("download_video", True):
                    if media.video_urls:
                        item.files.append(TaskFile(kind="video", name="video.mp4",
                                                   url=media.video_urls[0]))
                    elif media.extra.get("stream_error"):
                        item.error = f"未获取到公开视频流: {media.extra['stream_error']}"
                if media.kind in (KIND_NOTE, KIND_VIDEO, "audio") \
                        and opts.get("download_audio", True) and media.audio_urls:
                    ext = self._audio_ext(media.audio_urls, media.platform)
                    item.files.append(TaskFile(kind="audio", name=f"music{ext}",
                                               url=media.audio_urls[0]))
            for f in item.files:
                if f.done:
                    continue
                # 根据文件名重新定位候选列表（保持重试后候选一致）
                candidates = [f.url]
                if f.kind == "image":
                    try:
                        pos = int(Path(f.name).stem)
                        if 0 < pos <= len(media.image_candidates):
                            candidates = media.image_candidates[pos - 1]
                    except ValueError:
                        pass
                elif f.kind == "video":
                    candidates = media.video_urls or [f.url]
                elif f.kind == "audio":
                    candidates = media.audio_urls or [f.url]
                jobs.append((item, f, list(dict.fromkeys(candidates)), headers))
        return jobs

    def _run_task(self, task_id: str, runtime: _Runtime) -> None:
        try:
            with self._lock:
                task = self._tasks.get(task_id)
                if task is None:
                    return
                if task.status == TASK_CANCELLED or runtime.cancel_event.is_set():
                    return
                task.status = TASK_RUNNING
                task.message = "正在解析内容"
                task.add_log("任务开始")
                self._save_locked(force=True)
            self._notify(task)

            self._collect_items(task, runtime)
            if runtime.cancel_event.is_set():
                raise DownloadCancelled("任务已取消")
            if task.status == TASK_CANCELLED:
                raise DownloadCancelled("任务已取消")

            if not task.items:
                with self._lock:
                    task.status = TASK_FAILED
                    task.error = task.error or "没有获取到任何内容"
                    task.message = task.error
                    task.progress = 1.0
                    task.add_log("任务失败: " + task.error)
                    self._save_locked(force=True)
                self._notify(task)
                return

            # 初始化条目状态
            with self._lock:
                for item in task.items:
                    if item.status == ITEM_QUEUED:
                        item.message = "等待下载"
                self._save_locked(force=True)

            jobs = self._build_jobs(task, runtime)
            if runtime.cancel_event.is_set():
                raise DownloadCancelled("任务已取消")

            concurrency = int(task.options.get("concurrency", 2))
            retries = int(task.options.get("retries", 2))
            item_by_index = {item.index: item for item in task.items}

            while True:
                pending = [j for j in jobs if not j[1].done and not j[1].error]
                if not pending:
                    break
                if not self._wait_if_paused(task, runtime):
                    raise DownloadCancelled("任务已取消")
                task.status = TASK_RUNNING
                task.message = "正在下载"
                self._notify(task)
                paused_hit = False
                cancelled_hit = False

                def run_job(job):
                    item, f, candidates, headers = job
                    dest = self.item_dir(task.id, item.index) / f.name

                    def on_progress(downloaded, total):
                        f.downloaded = downloaded
                        f.size = max(total, downloaded)
                        with self._lock:
                            self._update_progress(task)
                            self._save_locked()
                            self._notify(task)

                    try:
                        result = download_file(
                            self.registry.client, candidates, dest,
                            headers=headers, progress=on_progress,
                            pause_event=runtime.pause_event,
                            cancel_event=runtime.cancel_event,
                            retries=retries,
                            min_size=int(task.options.get("min_size", 0)))
                        f.size = result.bytes
                        f.downloaded = result.bytes
                        f.done = True
                        f.error = ""
                        if result.resumed_from > 0:
                            self._log(task, f"断点续传 {f.name}：从 {result.resumed_from} 字节继续")
                        return "done"
                    except DownloadPaused:
                        return "paused"
                    except DownloadCancelled:
                        return "cancelled"
                    except DownloadError as exc:
                        f.error = str(exc)
                        self._log(task, f"下载失败 {item.title} / {f.name}: {exc}")
                        return "failed"
                    except Exception as exc:  # noqa: BLE001
                        f.error = str(exc)
                        self._log(task, f"下载异常 {item.title} / {f.name}: {exc}")
                        return "failed"

                with ThreadPoolExecutor(max_workers=concurrency) as pool:
                    futures = [pool.submit(run_job, job) for job in pending]
                    for future in as_completed(futures):
                        status = future.result()
                        if status == "paused":
                            paused_hit = True
                            with self._lock:
                                runtime.pause_event.set()
                        elif status == "cancelled":
                            cancelled_hit = True
                            with self._lock:
                                runtime.cancel_event.set()
                if cancelled_hit or runtime.cancel_event.is_set():
                    raise DownloadCancelled("任务已取消")
                if paused_hit or runtime.pause_event.is_set():
                    with self._lock:
                        if task.status != TASK_CANCELLED:
                            task.status = TASK_PAUSED
                            task.message = "已暂停，点击继续从断点恢复"
                            self._save_locked(force=True)
                    self._notify(task)
                    if not self._wait_if_paused(task, runtime):
                        raise DownloadCancelled("任务已取消")
                    # 继续下一次循环：仅重新提交未完成 / 被暂停的文件
                    continue

            # 汇总每个条目的最终状态
            with self._lock:
                all_failed = True
                any_completed = False
                for item in task.items:
                    if item.status == ITEM_FAILED:
                        continue
                    pending_files = [f for f in item.files if not f.done]
                    failed_files = [f for f in item.files if f.error and not f.done]
                    if item.error and not item.files:
                        item.status = ITEM_FAILED
                        item.message = item.error
                    elif failed_files or (pending_files and item.error):
                        item.status = ITEM_FAILED
                        item.error = item.error or failed_files[0].error
                        item.message = "部分文件下载失败"
                    elif item.files and all(f.done for f in item.files):
                        item.status = ITEM_COMPLETED
                        item.message = "已完成"
                        item.progress = 1.0
                    elif not item.files and not item.error:
                        item.status = ITEM_COMPLETED
                        item.message = "仅保存元数据"
                        item.progress = 1.0
                    else:
                        item.status = ITEM_FAILED
                        item.message = item.error or "下载未完成"
                    if item.status == ITEM_COMPLETED:
                        all_failed = False
                        any_completed = True
                failed_count = sum(1 for i in task.items if i.status == ITEM_FAILED)
                if all_failed:
                    task.status = TASK_FAILED
                    first_error = next((i.error for i in task.items if i.error), "")
                    task.error = first_error or "全部内容处理失败"
                    task.message = task.error
                else:
                    task.status = TASK_COMPLETED
                    task.error = ""
                    task.message = ("完成，%d 条失败" % failed_count) if failed_count else "全部完成"
                task.progress = 1.0
                task.add_log(f"任务结束：{task.status}，共 {len(task.items)} 条，失败 {failed_count} 条")
                self._save_locked(force=True)
            self._notify(task)
        except DownloadCancelled:
            with self._lock:
                task = self._tasks.get(task_id)
                if task is not None:
                    task.status = TASK_CANCELLED
                    task.message = "任务已取消"
                    task.add_log("任务已取消")
                    for item in task.items:
                        if item.status not in (ITEM_COMPLETED, ITEM_FAILED):
                            item.status = ITEM_SKIPPED
                            item.message = "已取消"
                    self._save_locked(force=True)
                    self._notify(task)
        except Exception as exc:  # noqa: BLE001
            with self._lock:
                task = self._tasks.get(task_id)
                if task is not None:
                    task.status = TASK_FAILED
                    task.error = str(exc)
                    task.message = f"任务异常: {exc}"
                    task.add_log(f"任务异常: {exc}")
                    self._save_locked(force=True)
                    self._notify(task)
        finally:
            with self._lock:
                self._active.pop(task_id, None)
                self._save_locked(force=True)
                self._cond.notify_all()

    def _update_progress(self, task: Task) -> None:
        total_bytes = 0
        done_bytes = 0
        any_size = False
        for item in task.items:
            for f in item.files:
                if f.size > 0:
                    any_size = True
                    total_bytes += f.size
                    done_bytes += min(f.downloaded, f.size)
            if item.files:
                done_files = sum(1 for f in item.files if f.done)
                item.progress = done_files / max(1, len(item.files))
        if any_size and total_bytes > 0:
            task.progress = max(0.0, min(1.0, done_bytes / total_bytes))
        elif task.items:
            done_items = sum(1 for i in task.items if i.status == ITEM_COMPLETED)
            task.progress = done_items / max(1, len(task.items))
