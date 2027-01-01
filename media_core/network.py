# -*- coding: utf-8 -*-
"""HTTP 客户端与支持 Range 续传 / 暂停 / 重试的下载器。"""

from __future__ import annotations

import os
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Dict, Iterable, List, Optional, Tuple

import requests

UA_MOBILE = (
    "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) "
    "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1"
)
UA_DESKTOP = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
)

ProgressCallback = Callable[[int, int], None]


class FetchError(Exception):
    def __init__(self, message: str, status: int = 0, retryable: bool = True):
        super().__init__(message)
        self.status = status
        self.retryable = retryable


class DownloadError(Exception):
    pass


class DownloadPaused(Exception):
    """暂停时抛出，.part 文件保留用于恢复。"""


class DownloadCancelled(Exception):
    """任务取消时抛出。"""


@dataclass
class RangeInfo:
    supported: bool
    total: int = 0


@dataclass
class DownloadResult:
    path: str
    bytes: int
    attempts: int = 1
    range_supported: bool = False
    resumed_from: int = 0
    chunk_requests: int = 0


def _check_flags(pause_event, cancel_event) -> None:
    if cancel_event is not None and cancel_event.is_set():
        raise DownloadCancelled("下载已取消")
    if pause_event is not None and pause_event.is_set():
        raise DownloadPaused("下载已暂停")


def _sleep_interruptible(seconds: float, pause_event, cancel_event) -> None:
    deadline = time.monotonic() + max(0.0, seconds)
    while time.monotonic() < deadline:
        _check_flags(pause_event, cancel_event)
        time.sleep(min(0.05, max(0.0, deadline - time.monotonic())))


class HttpClient:
    """带重试、统一 UA 与 Cookie 会话的轻量 HTTP 客户端。"""

    def __init__(self, session: Optional[requests.Session] = None,
                 default_headers: Optional[Dict[str, str]] = None,
                 timeout: float = 20.0):
        self.session = session or requests.Session()
        self.timeout = timeout
        self.default_headers = {
            "User-Agent": UA_DESKTOP,
            "Accept-Language": "zh-CN,zh;q=0.9",
        }
        if default_headers:
            self.default_headers.update(default_headers)
        self.session.headers.update(self.default_headers)

    def request(self, method: str, url: str,
                headers: Optional[Dict[str, str]] = None,
                params: Optional[Dict[str, object]] = None,
                data=None, json=None, timeout: Optional[float] = None,
                retries: int = 3, backoff: float = 0.35,
                allow_status: bool = False) -> requests.Response:
        last_error: Optional[Exception] = None
        attempts = max(1, retries + 1)
        for attempt in range(attempts):
            try:
                resp = self.session.request(
                    method, url, headers=headers, params=params, data=data, json=json,
                    timeout=timeout or self.timeout, allow_redirects=True)
                if not allow_status and resp.status_code >= 400:
                    retryable = resp.status_code in (408, 425, 429) or resp.status_code >= 500
                    err = FetchError(f"HTTP {resp.status_code}: {url}",
                                     status=resp.status_code, retryable=retryable)
                    if not retryable:
                        raise err
                    last_error = err
                else:
                    return resp
            except FetchError:
                raise
            except requests.RequestException as exc:
                last_error = FetchError(f"网络请求失败: {exc}")
            if attempt + 1 < attempts:
                time.sleep(backoff * (2 ** attempt))
        if isinstance(last_error, FetchError):
            raise last_error
        raise FetchError(f"网络请求失败: {last_error}")

    def get_text(self, url: str, headers=None, params=None, retries: int = 3,
                 timeout: Optional[float] = None) -> str:
        resp = self.request("GET", url, headers=headers, params=params,
                            retries=retries, timeout=timeout)
        return resp.text

    def get_json(self, url: str, headers=None, params=None, retries: int = 3,
                 timeout: Optional[float] = None):
        resp = self.request("GET", url, headers=headers, params=params,
                            retries=retries, timeout=timeout)
        return resp.json()

    def post_json(self, url: str, json=None, headers=None, retries: int = 2):
        resp = self.request("POST", url, json=json, headers=headers, retries=retries)
        return resp.json()

    def close(self) -> None:
        try:
            self.session.close()
        except Exception:
            pass


def probe_range(client: HttpClient, url: str, headers: Optional[Dict[str, str]] = None,
                timeout: float = 15.0) -> RangeInfo:
    """用 Range: bytes=0-0 探测服务器是否支持分段以及资源总大小。"""
    req_headers = dict(headers or {})
    req_headers["Range"] = "bytes=0-0"
    resp = None
    try:
        resp = client.session.get(url, headers=req_headers, stream=True,
                                  timeout=timeout, allow_redirects=True)
        if resp.status_code == 206:
            total = 0
            content_range = resp.headers.get("Content-Range", "")
            if "/" in content_range:
                tail = content_range.rsplit("/", 1)[-1].strip()
                if tail.isdigit():
                    total = int(tail)
            if total <= 0:
                try:
                    total = int(resp.headers.get("Content-Length", "0"))
                except ValueError:
                    total = 0
            return RangeInfo(True, total)
        if resp.status_code == 200:
            try:
                total = int(resp.headers.get("Content-Length", "0"))
            except ValueError:
                total = 0
            return RangeInfo(False, total)
        if resp.status_code == 416:
            return RangeInfo(False, 0)
        retryable = resp.status_code in (408, 425, 429) or resp.status_code >= 500
        raise FetchError(f"HTTP {resp.status_code}: {url}", status=resp.status_code,
                         retryable=retryable)
    except requests.RequestException as exc:
        raise FetchError(f"Range 探测失败: {exc}") from exc
    finally:
        if resp is not None:
            resp.close()


def _part_path(dest: Path) -> Path:
    return Path(str(dest) + ".part")


def _content_range_start(value: str) -> int:
    # bytes 1024-2047/4096
    try:
        unit, rest = value.split(" ", 1)
        if unit.strip().lower() != "bytes":
            return -1
        start = rest.split("-", 1)[0].strip()
        return int(start) if start.isdigit() else -1
    except Exception:
        return -1


def download_file(client: HttpClient, urls: Iterable[str], dest,
                  headers: Optional[Dict[str, str]] = None,
                  progress: Optional[ProgressCallback] = None,
                  pause_event=None, cancel_event=None,
                  retries: int = 3, retry_backoff: float = 0.35,
                  min_size: int = 0, chunk_size: int = 256 * 1024,
                  force_stream: bool = False,
                  probe_timeout: float = 15.0) -> DownloadResult:
    """按候选 URL 下载文件。

    支持：
    - 先探测 Range 支持：支持则按 chunk 分段请求写入 `.part`，暂停/中断后用已写入长度续传；
    - 不支持 Range 则单连接流式下载（无法续传时重试从头开始）；
    - pause_event 置位时保留 `.part` 并抛 DownloadPaused，恢复后再次调用自动续传；
    - 网络/5xx/408/429 指数退避重试；4xx 非重试错误切换下一个候选。
    """
    urls = [u for u in urls if u]
    if not urls:
        raise DownloadError("没有可用的下载地址")
    dest_path = Path(dest)
    dest_path.parent.mkdir(parents=True, exist_ok=True)
    part = _part_path(dest_path)
    last_error: Optional[Exception] = None

    outer_attempts = max(1, retries + 1)
    for url in urls:
        for outer_attempt in range(1, outer_attempts + 1):
            try:
                _check_flags(pause_event, cancel_event)
                range_info = RangeInfo(False, 0) if force_stream else probe_range(
                    client, url, headers, timeout=probe_timeout)
                use_range = bool(range_info.supported and range_info.total > 0)
                if use_range:
                    return _download_ranged(
                        client, url, part, dest_path, headers, progress,
                        pause_event, cancel_event, retries, retry_backoff,
                        min_size, chunk_size, range_info.total)
                return _download_streaming(
                    client, url, part, dest_path, headers, progress,
                    pause_event, cancel_event, retries, retry_backoff,
                    min_size, range_info.total)
            except (DownloadPaused, DownloadCancelled):
                raise
            except DownloadError:
                raise
            except FetchError as exc:
                last_error = exc
                if not exc.retryable:
                    break
                if outer_attempt < outer_attempts:
                    _sleep_interruptible(
                        retry_backoff * (2 ** (outer_attempt - 1)),
                        pause_event, cancel_event)
                    continue
                break
    if isinstance(last_error, DownloadError):
        raise last_error
    raise DownloadError(str(last_error) if last_error else "下载失败")


def _finish_part(part: Path, dest: Path, total_bytes: int, min_size: int) -> None:
    if min_size and part.stat().st_size < min_size:
        try:
            part.unlink()
        except OSError:
            pass
        raise DownloadError(f"文件过小 ({part.stat().st_size if part.exists() else 0} 字节)")
    os.replace(part, dest)


def _download_streaming(client: HttpClient, url: str, part: Path, dest: Path,
                        headers, progress, pause_event, cancel_event,
                        retries: int, retry_backoff: float,
                        min_size: int, total_hint: int) -> DownloadResult:
    req_headers = dict(headers or {})
    attempts = max(1, retries + 1)
    last_error: Optional[Exception] = None
    for attempt in range(1, attempts + 1):
        _check_flags(pause_event, cancel_event)
        resp = None
        try:
            resp = client.session.get(url, headers=req_headers, stream=True,
                                      timeout=30, allow_redirects=True)
            if resp.status_code >= 400:
                retryable = resp.status_code in (408, 425, 429) or resp.status_code >= 500
                raise FetchError(f"HTTP {resp.status_code}: {url}",
                                 status=resp.status_code, retryable=retryable)
            total = 0
            try:
                total = int(resp.headers.get("Content-Length", "0"))
            except ValueError:
                total = 0
            if total <= 0:
                total = total_hint
            written = 0
            with open(part, "wb") as out:
                for chunk in resp.iter_content(chunk_size=64 * 1024):
                    if not chunk:
                        continue
                    _check_flags(pause_event, cancel_event)
                    out.write(chunk)
                    written += len(chunk)
                    if progress:
                        progress(written, max(total, written))
            if total > 0 and written != total:
                raise FetchError(f"连接提前结束 ({written}/{total})")
            if progress:
                progress(written, max(total, written))
            _finish_part(part, dest, written, min_size)
            return DownloadResult(str(dest), written, attempts=attempt,
                                  range_supported=False, resumed_from=0, chunk_requests=0)
        except (DownloadPaused, DownloadCancelled):
            raise
        except FetchError as exc:
            last_error = exc
            if part.exists():
                try:
                    part.unlink()
                except OSError:
                    pass
            if not exc.retryable:
                raise
        except (requests.RequestException, OSError) as exc:
            last_error = FetchError(f"流式下载失败: {exc}")
            if part.exists():
                try:
                    part.unlink()
                except OSError:
                    pass
        finally:
            if resp is not None:
                resp.close()
        if attempt < attempts:
            try:
                _sleep_interruptible(retry_backoff * (2 ** (attempt - 1)),
                                     pause_event, cancel_event)
            except DownloadPaused:
                raise
    raise last_error or DownloadError("流式下载失败")


def _download_ranged(client: HttpClient, url: str, part: Path, dest: Path,
                     headers, progress, pause_event, cancel_event,
                     retries: int, retry_backoff: float,
                     min_size: int, chunk_size: int, total: int) -> DownloadResult:
    req_headers = dict(headers or {})
    existing = part.stat().st_size if part.exists() else 0
    if existing > total:
        try:
            part.unlink()
        except OSError:
            pass
        existing = 0
    resumed_from = existing
    if existing == total and total > 0:
        _finish_part(part, dest, total, min_size)
        if progress:
            progress(total, total)
        return DownloadResult(str(dest), total, attempts=1, range_supported=True,
                              resumed_from=resumed_from, chunk_requests=0)

    attempts = max(1, retries + 1)
    last_error: Optional[Exception] = None
    chunk_requests = 0
    for attempt in range(1, attempts + 1):
        try:
            offset = part.stat().st_size if part.exists() else 0
            if offset > total:
                part.unlink()
                offset = 0
            while offset < total:
                _check_flags(pause_event, cancel_event)
                end = min(total - 1, offset + max(4096, chunk_size) - 1)
                chunk_headers = dict(req_headers)
                chunk_headers["Range"] = f"bytes={offset}-{end}"
                resp = None
                try:
                    resp = client.session.get(url, headers=chunk_headers, stream=True,
                                              timeout=30, allow_redirects=True)
                    chunk_requests += 1
                    status = resp.status_code
                    if status == 416:
                        # 已写完或 ranges 不一致，按当前 part 长度继续或从头开始。
                        if offset == total:
                            break
                        try:
                            part.unlink()
                        except OSError:
                            pass
                        offset = 0
                        continue
                    if status == 200:
                        # 服务器忽略 Range：转为流式全量写入。
                        written = 0
                        with open(part, "wb") as out:
                            for chunk in resp.iter_content(chunk_size=64 * 1024):
                                if not chunk:
                                    continue
                                _check_flags(pause_event, cancel_event)
                                out.write(chunk)
                                written += len(chunk)
                                if progress:
                                    progress(written, max(written, total))
                        if total > 0 and written != total:
                            raise FetchError(f"连接提前结束 ({written}/{total})")
                        _finish_part(part, dest, written, min_size)
                        return DownloadResult(str(dest), written, attempts=attempt,
                                              range_supported=False,
                                              resumed_from=resumed_from,
                                              chunk_requests=chunk_requests)
                    if status >= 400:
                        retryable = status in (408, 425, 429) or status >= 500
                        raise FetchError(f"HTTP {status}: {url}", status=status,
                                         retryable=retryable)
                    if status != 206:
                        raise FetchError(f"意外的 Range 响应状态 {status}")
                    start = _content_range_start(resp.headers.get("Content-Range", ""))
                    if start >= 0 and start != offset:
                        raise FetchError(
                            f"Content-Range 起点不一致 {start} != {offset}")
                    expected = end - offset + 1
                    got = 0
                    with open(part, "ab") as out:
                        for chunk in resp.iter_content(chunk_size=64 * 1024):
                            if not chunk:
                                continue
                            _check_flags(pause_event, cancel_event)
                            out.write(chunk)
                            got += len(chunk)
                            offset += len(chunk)
                            if progress:
                                progress(offset, total)
                            if got >= expected:
                                break
                    if got < expected:
                        raise FetchError(
                            f"分段提前结束 ({got}/{expected})", retryable=True)
                finally:
                    if resp is not None:
                        resp.close()
            final_size = part.stat().st_size if part.exists() else 0
            if final_size != total:
                raise FetchError(f"文件长度不完整 ({final_size}/{total})", retryable=True)
            _finish_part(part, dest, final_size, min_size)
            if progress:
                progress(total, total)
            return DownloadResult(str(dest), total, attempts=attempt,
                                  range_supported=True, resumed_from=resumed_from,
                                  chunk_requests=chunk_requests)
        except (DownloadPaused, DownloadCancelled):
            raise
        except FetchError as exc:
            last_error = exc
            if not exc.retryable:
                if part.exists():
                    try:
                        part.unlink()
                    except OSError:
                        pass
                raise
        except (requests.RequestException, OSError) as exc:
            last_error = FetchError(f"分段下载失败: {exc}")
        if attempt < attempts:
            _sleep_interruptible(retry_backoff * (2 ** (attempt - 1)),
                                 pause_event, cancel_event)
    raise last_error or DownloadError("分段下载失败")
