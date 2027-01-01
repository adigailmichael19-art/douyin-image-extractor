# -*- coding: utf-8 -*-
"""media_core 单元与集成测试：适配器、分页去重、队列、Range 续传、暂停重试。"""

from __future__ import annotations

import json
import os
import tempfile
import threading
import time
import unittest
from pathlib import Path

from media_core.adapters.bilibili import BilibiliAdapter
from media_core.adapters.douyin import DouyinAdapter
from media_core.adapters.registry import PlatformRegistry
from media_core.manager import MediaManager, TaskError, normalize_options
from media_core.models import (MediaItem, Task, TASK_PAUSED, TASK_RUNNING,
                               TASK_COMPLETED, TASK_CANCELLED, TASK_FAILED)
from media_core.network import (DownloadError, DownloadPaused, HttpClient,
                                download_file)
from media_core.doc_processing import (format_content_as_txt, html_to_text,
                                       markdown_to_text, wrap_paragraphs)
from mock_media_server import (MockPlatformServer, make_bilibili_item,
                               make_douyin_note_item, make_douyin_video_item)


def blob(size: int, seed: int = 1) -> bytes:
    pattern = bytes((i * 31 + seed) % 251 for i in range(257))
    reps = size // len(pattern) + 1
    return (pattern * reps)[:size]


class MediaCoreTestBase(unittest.TestCase):
    support_range = True
    chunk_delay = 0.0

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="omni-test-")
        self.root = Path(self.tmp.name)
        self.server = MockPlatformServer(support_range=self.support_range,
                                         chunk_delay=self.chunk_delay)
        self.managers = []

    def tearDown(self):
        for manager in self.managers:
            manager.shutdown(wait=True)
        self.server.close()
        self.tmp.cleanup()

    def registry(self):
        return PlatformRegistry(config={
            "douyin": self.server.douyin_config(),
            "bilibili": self.server.bilibili_config(),
            "generic": {"allow_private": True},
        })

    def manager(self, **kwargs):
        manager = MediaManager(self.root / "data", registry=self.registry(), **kwargs)
        self.managers.append(manager)
        return manager


    def add_douyin_note(self, aweme_id="7700000000000000001", images=3):
        item = make_douyin_note_item(self.server.base_url, aweme_id, image_count=images)
        self.server.douyin_items[aweme_id] = item
        for i in range(images):
            self.server.add_file(f"/media/{aweme_id}/{i + 1}.jpg",
                                 blob(4096 + i * 100, i + 1))
        self.server.add_file(f"/media/{aweme_id}/music.mp3", blob(3000, 9))
        return item

    def add_douyin_video(self, aweme_id="7700000000000000002"):
        item = make_douyin_video_item(self.server.base_url, aweme_id)
        self.server.douyin_items[aweme_id] = item
        self.server.add_file(f"/media/{aweme_id}/video.mp4", blob(8000, 2))
        self.server.add_file(f"/media/{aweme_id}/music.mp3", blob(2500, 3))
        self.server.add_file(f"/media/{aweme_id}/cover.jpg", blob(1200, 4))
        return item

    def add_bilibili(self, bvid="BV1xx411c7mD", mid=10001, title="测试视频"):
        info = make_bilibili_item(self.server.base_url, bvid, title=title, mid=mid)
        self.server.bili_items[bvid] = info
        self.server.bili_streams[bvid] = {
            "video": blob(20000, 5), "audio": blob(6000, 6)}
        self.server.add_file(f"/bili/{bvid}/video.m4s", blob(20000, 5))
        self.server.add_file(f"/bili/{bvid}/audio.m4s", blob(6000, 6))
        return info


class AdapterAndTaskTests(MediaCoreTestBase):
    def test_douyin_note_includes_images_author_music_and_downloads_music(self):
        self.add_douyin_note()
        registry = self.registry()
        item = registry.extract("看看这个 https://www.douyin.com/note/7700000000000000001")
        self.assertEqual(item.platform, "douyin")
        self.assertEqual(item.kind, "note")
        self.assertEqual(item.id, "7700000000000000001")
        self.assertEqual(item.author, "测试作者")
        self.assertEqual(item.author_id, "SEC_TEST")
        self.assertEqual(len(item.image_candidates), 3)
        self.assertEqual(item.music_title, "示例原声")
        self.assertEqual(item.music_author, "原声作者")
        self.assertEqual(len(item.audio_urls), 1)
        self.assertEqual(item.stats.get("digg_count"), 12)

        manager = self.manager()
        task, duplicate = manager.create_task("alice", [item.source_url], {
            "download_images": True, "download_audio": True})
        self.assertFalse(duplicate)
        done = manager.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        self.assertAlmostEqual(done.progress, 1.0)
        self.assertEqual(len(done.items), 1)
        row = done.items[0]
        self.assertEqual(row.status, "completed")
        names = sorted(f.name for f in row.files)
        self.assertEqual(names, ["001.jpg", "002.jpg", "003.jpg", "content.txt", "music.mp3"])
        item_dir = manager.item_dir(task.id, 0)
        for f in row.files:
            self.assertTrue((item_dir / f.name).exists(), f.name)
            self.assertTrue(f.done)
        self.assertEqual((item_dir / "001.jpg").read_bytes(), blob(4096, 1))
        self.assertEqual((item_dir / "music.mp3").read_bytes(), blob(3000, 9))
        meta = json.loads((item_dir / "info.json").read_text(encoding="utf-8"))
        self.assertEqual(meta["platform"], "douyin")
        self.assertEqual(meta["music_title"], "示例原声")
        self.assertTrue(any("抖音作品" in log for log in done.logs))

    def test_douyin_video_downloads_video_and_original_sound(self):
        self.add_douyin_video()
        registry = self.registry()
        item = registry.extract("https://www.douyin.com/video/7700000000000000002")
        self.assertEqual(item.kind, "video")
        self.assertTrue(item.video_urls)
        self.assertEqual(item.duration_ms, 5000)
        manager = self.manager()
        task, _ = manager.create_task("alice", [item.source_url],
                                      {"download_video": True, "download_audio": True})
        done = manager.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        names = sorted(f.name for f in done.items[0].files)
        self.assertEqual(names, ["content.txt", "music.mp3", "video.mp4"])
        item_dir = manager.item_dir(task.id, 0)
        self.assertEqual((item_dir / "video.mp4").read_bytes(), blob(8000, 2))
        self.assertEqual((item_dir / "music.mp3").read_bytes(), blob(2500, 3))

    def test_douyin_account_pagination_dedupe_and_page_retry(self):
        note1 = self.add_douyin_note("7700000000000000011", images=1)
        note2 = self.add_douyin_note("7700000000000000012", images=1)
        note3 = self.add_douyin_note("7700000000000000013", images=1)
        page0 = {"status_code": 0, "aweme_list": [note1, note2],
                 "has_more": 1, "max_cursor": 1}
        page1 = {"status_code": 0, "aweme_list": [note2, note3],
                 "has_more": 0, "max_cursor": 0}
        self.server.douyin_account_pages["SEC_TEST"] = [page0, page1]
        # 第一页请求连续失败 3 次（超过 adapter 内部 get_json 的 3 次尝试），由任务层分页重试
        self.server.failures["/web/api/v2/aweme/post/"] = 3
        manager = self.manager()
        task, _ = manager.create_task(
            "alice", ["https://www.douyin.com/user/SEC_TEST",
                      "https://www.douyin.com/note/7700000000000000011"],
            {"download_images": True, "download_audio": False,
             "account_max_pages": 3, "retries": 2})
        done = manager.wait_task(task.id, timeout=40)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        ids = [i.item_id for i in done.items]
        self.assertEqual(ids, ["7700000000000000011", "7700000000000000012",
                               "7700000000000000013"])
        self.assertEqual(len(ids), len(set(ids)))
        joined = "\n".join(done.logs)
        self.assertIn("账号第 1 页", joined)
        self.assertIn("账号第 2 页", joined)
        self.assertIn("跳过重复内容", joined)
        self.assertTrue("重试" in joined)
        for item in done.items:
            self.assertEqual(item.status, "completed")
            self.assertTrue((manager.item_dir(task.id, item.index) / "001.jpg").exists())

    def test_bilibili_metadata_streams_and_download(self):
        self.add_bilibili("BV1xx411c7mD", title="B站测试视频")
        registry = self.registry()
        item = registry.extract("https://www.bilibili.com/video/BV1xx411c7mD")
        self.assertEqual(item.platform, "bilibili")
        self.assertEqual(item.kind, "video")
        self.assertEqual(item.id, "BV1xx411c7mD")
        self.assertEqual(item.title, "B站测试视频")
        self.assertEqual(item.author, "UP主")
        self.assertEqual(item.author_id, "10001")
        self.assertEqual(item.duration_ms, 12000)
        self.assertEqual(item.stats.get("view"), 1234)
        self.assertTrue(item.video_urls and item.audio_urls)
        self.assertIn("bilibili.com", item.extra["download_headers"]["Referer"])
        self.assertTrue(item.source_url.startswith("https://www.bilibili.com/video/"))
        manager = self.manager()
        task, _ = manager.create_task("alice", [item.source_url],
                                      {"download_video": True, "download_audio": True})
        done = manager.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        names = sorted(f.name for f in done.items[0].files)
        self.assertEqual(names, ["content.txt", "music.m4a", "video.mp4"])
        item_dir = manager.item_dir(task.id, 0)
        self.assertEqual((item_dir / "video.mp4").read_bytes(), blob(20000, 5))
        self.assertEqual((item_dir / "music.m4a").read_bytes(), blob(6000, 6))

    def test_bilibili_account_pagination_expands_each_video(self):
        info1 = self.add_bilibili("BV1aa411c7m1", title="视频一")
        info2 = self.add_bilibili("BV1bb411c7m2", title="视频二")
        self.server.bili_account_pages["10001"] = [
            {"code": 0, "data": {"list": {"vlist": [
                {"bvid": "BV1aa411c7m1", "aid": info1["aid"], "title": "视频一",
                 "author": "UP主", "mid": 10001, "pic": info1["pic"],
                 "length": "00:12", "play": 10},
                {"bvid": "BV1bb411c7m2", "aid": info2["aid"], "title": "视频二",
                 "author": "UP主", "mid": 10001, "pic": info2["pic"],
                 "length": "00:12", "play": 20},
            ]}, "page": {"count": 2}}},
        ]
        manager = self.manager()
        task, _ = manager.create_task("alice", ["https://space.bilibili.com/10001"],
                                      {"download_video": True, "download_audio": False,
                                       "account_max_pages": 2})
        done = manager.wait_task(task.id, timeout=40)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        self.assertEqual([i.item_id for i in done.items],
                         ["BV1aa411c7m1", "BV1bb411c7m2"])
        for item in done.items:
            self.assertEqual(item.status, "completed", item.error)
            self.assertTrue((manager.item_dir(task.id, item.index) / "video.mp4").exists())

    def test_duplicate_active_task_reuses_existing(self):
        self.add_douyin_note()
        manager = self.manager()
        task1, dup1 = manager.create_task("alice", [
            "https://www.douyin.com/note/7700000000000000001"], {})
        task2, dup2 = manager.create_task("alice", [
            "https://www.douyin.com/note/7700000000000000001"], {})
        self.assertFalse(dup1)
        self.assertTrue(dup2)
        self.assertEqual(task1.id, task2.id)
        done = manager.wait_task(task1.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED)
        # 任务完成后再次创建相同任务应作为新任务
        task3, dup3 = manager.create_task("alice", [
            "https://www.douyin.com/note/7700000000000000001"], {})
        self.assertFalse(dup3)
        self.assertNotEqual(task1.id, task3.id)
        manager.wait_task(task3.id, timeout=30)

    def test_task_persistence_and_restart_marks_running_paused(self):
        self.add_douyin_note()
        manager = self.manager(auto_start=False)
        task, _ = manager.create_task("alice", [
            "https://www.douyin.com/note/7700000000000000001"], {})
        with manager._lock:
            task.status = TASK_RUNNING
            manager._save_locked(force=True)
        manager.shutdown(wait=False)
        manager2 = self.manager(auto_start=False)
        loaded = manager2.get_task(task.id)
        self.assertEqual(loaded.status, TASK_PAUSED)
        self.assertIn("暂停", loaded.message)
        # 继续后重新进入队列
        manager2.start()
        resumed = manager2.resume_task(task.id)
        self.assertEqual(resumed.status, "queued")
        done = manager2.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED)


class DownloadNetworkTests(MediaCoreTestBase):
    def test_range_segments_resume_and_pause(self):
        data = blob(512 * 1024, 7)
        path = "/files/big.bin"
        self.server.add_file(path, data)
        client = HttpClient()
        dest = self.root / "big.bin"
        pause_event = threading.Event()
        seen = {"paused": False, "progress": 0}
        errors = []

        def worker():
            try:
                download_file(client, [self.server.base_url + path], dest,
                              pause_event=pause_event, retries=1,
                              progress=lambda d, t: seen.__setitem__("progress", d))
            except DownloadPaused:
                seen["paused"] = True
            except Exception as exc:  # noqa: BLE001
                errors.append(exc)

        old_delay = self.server.chunk_delay
        self.server.chunk_delay = 0.01
        thread = threading.Thread(target=worker)
        thread.start()
        deadline = time.time() + 10
        part = Path(str(dest) + ".part")
        while time.time() < deadline and not (part.exists() and part.stat().st_size >= 4096):
            time.sleep(0.005)
        pause_event.set()
        thread.join(timeout=10)
        self.assertFalse(thread.is_alive())
        self.assertEqual(errors, [])
        self.assertTrue(seen["paused"], "应因暂停抛出 DownloadPaused")
        self.assertTrue(part.exists())
        paused_size = part.stat().st_size
        self.assertGreater(paused_size, 0)
        self.assertLess(paused_size, len(data))

        self.server.chunk_delay = old_delay
        pause_event.clear()
        result = download_file(client, [self.server.base_url + path], dest,
                               pause_event=pause_event, retries=2,
                               chunk_size=64 * 1024)
        self.assertTrue(result.range_supported)
        self.assertEqual(result.resumed_from, paused_size)
        self.assertEqual(dest.read_bytes(), data)
        self.assertGreater(result.chunk_requests, 1)
        ranges = [h for p, h in self.server.range_requests if p == path]
        self.assertTrue(any(h.startswith(f"bytes={paused_size}-") for h in ranges),
                        f"续传应从 {paused_size} 开始，实际 {ranges}")

    def test_streaming_fallback_when_server_has_no_range(self):
        data = blob(120 * 1024, 8)
        path = "/files/stream.bin"
        self.server.support_range = False
        self.server.add_file(path, data)
        dest = self.root / "stream.bin"
        result = download_file(HttpClient(), [self.server.base_url + path], dest)
        self.assertFalse(result.range_supported)
        self.assertEqual(dest.read_bytes(), data)
        requests = [(m, p, h) for m, p, h in self.server.requests if p == path]
        # 探测请求带 Range，实际下载的流式请求不应带 Range
        self.assertTrue(any("range" in h for _, _, h in requests))
        self.assertTrue(any("range" not in h for _, _, h in requests))
        self.assertEqual(self.server.range_requests, [])

    def test_retry_after_transient_errors_and_failover_candidate(self):
        data = blob(70000, 9)
        path = "/files/retry.bin"
        self.server.add_file(path, data)
        self.server.failures[path] = 2
        dest = self.root / "retry.bin"
        result = download_file(HttpClient(), [self.server.base_url + path], dest,
                               retries=3, retry_backoff=0.01)
        self.assertEqual(dest.read_bytes(), data)
        attempts_to_file = sum(1 for _, p, _ in self.server.requests if p == path)
        self.assertGreaterEqual(attempts_to_file, 3)
        # 第一个候选 404，应自动切换第二个候选
        data2 = blob(5000, 4)
        path2 = "/files/second.bin"
        self.server.add_file(path2, data2)
        dest2 = self.root / "second.bin"
        result2 = download_file(
            HttpClient(), [self.server.base_url + "/files/missing.bin",
                           self.server.base_url + path2], dest2)
        self.assertEqual(dest2.read_bytes(), data2)
        self.assertTrue(result2.range_supported)

    def test_streaming_download_retry_restarts_after_500(self):
        data = blob(50000, 10)
        path = "/files/stream-retry.bin"
        self.server.support_range = False
        self.server.add_file(path, data)
        self.server.failures[path] = 1
        dest = self.root / "stream-retry.bin"
        result = download_file(HttpClient(), [self.server.base_url + path], dest,
                               retries=2, retry_backoff=0.01)
        self.assertFalse(result.range_supported)
        self.assertEqual(dest.read_bytes(), data)

    def test_options_and_task_errors(self):
        opts = normalize_options({"concurrency": 99, "retries": -5,
                                  "selected_images": [3, 1, 1, -2]})
        self.assertEqual(opts["concurrency"], 6)
        self.assertEqual(opts["retries"], 0)
        self.assertEqual(opts["selected_images"], [1, 3])
        manager = self.manager()
        with self.assertRaises(TaskError):
            manager.get_task("missing", "alice")

    def test_cancel_running_task_preserves_no_completed_state(self):
        self.add_douyin_note("7700000000000000021", images=1)
        self.server.chunk_delay = 0.01
        manager = self.manager()
        task, _ = manager.create_task("alice", [
            "https://www.douyin.com/note/7700000000000000021"], {"concurrency": 1})
        manager.wait_task(task.id, {TASK_RUNNING}, timeout=10)
        time.sleep(0.05)
        manager.cancel_task(task.id, "alice")
        cancelled = manager.wait_task(task.id, timeout=20)
        self.assertEqual(cancelled.status, TASK_CANCELLED)


class GenericPlatformAndDocumentTests(MediaCoreTestBase):
    def add_generic_article(self):
        html = """<!doctype html><html lang="zh"><head>
<meta charset="utf-8"><title>页面标题备用</title>
<meta property="og:title" content="开源文档处理实测">
<meta property="og:description" content="这是一段用于测试的摘要描述">
<meta property="og:site_name" content="示例站点">
<meta property="og:image" content="/media/generic/cover.jpg">
<meta name="author" content="测试作者">
<link rel="canonical" href="/generic/article.html">
<script type="application/ld+json">{"@context":"https://schema.org","@type":"Article","headline":"开源文档处理实测","description":"JSON-LD 描述","author":{"name":"测试作者"},"articleBody":"JSON-LD 正文第一句。第二句用于验证正文抽取是否优先使用较长内容。"}</script>
</head><body>
<nav>导航噪声不应该出现在正文</nav>
<article><h1>开源文档处理实测</h1>
<p>第一段：统一内容模型可以把任意公开分享链接解析成图片、视频、音频与正文。</p>
<p>第二段：提取完成后自动生成排版好的 TXT 文档，保留标题、作者、来源链接与正文。</p>
<img src="/media/generic/1.jpg" width="800" height="600" alt="插图">
<img src="/media/generic/icon.png" class="logo" width="32" height="32" alt="图标">
</article><footer>页脚噪声</footer></body></html>"""
        self.server.add_page("/generic/article.html", html)
        self.server.add_file("/media/generic/cover.jpg", blob(5200, 11))
        self.server.add_file("/media/generic/1.jpg", blob(6100, 12))

    def test_generic_article_og_jsonld_images_text_and_txt_export(self):
        self.add_generic_article()
        registry = self.registry()
        url = self.server.base_url + "/generic/article.html"
        item = registry.extract("分享一个链接 " + url)
        self.assertEqual(item.platform, "generic")
        self.assertEqual(item.kind, "note")
        self.assertEqual(item.title, "开源文档处理实测")
        self.assertEqual(item.author, "测试作者")
        self.assertEqual(item.extra.get("site_name"), "示例站点")
        self.assertIn("第一段", item.extra.get("content_text", ""))
        self.assertNotIn("导航噪声", item.extra.get("content_text", ""))
        self.assertEqual(len(item.image_candidates), 2, item.image_urls)
        self.assertTrue(any("cover.jpg" in u for u in item.image_urls))
        self.assertTrue(any("1.jpg" in u for u in item.image_urls))
        self.assertEqual(item.source_url, self.server.base_url + "/generic/article.html")

        manager = self.manager()
        task, _ = manager.create_task("alice", [url], {
            "download_images": True, "download_video": True,
            "download_audio": True})
        done = manager.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        row = done.items[0]
        names = sorted(f.name for f in row.files)
        self.assertEqual(names, ["001.jpg", "002.jpg", "content.txt"], names)
        item_dir = manager.item_dir(task.id, 0)
        self.assertTrue((item_dir / "001.jpg").exists())
        self.assertTrue((item_dir / "002.jpg").exists())
        txt = (item_dir / "content.txt").read_text(encoding="utf-8")
        self.assertIn("标题：开源文档处理实测", txt)
        self.assertIn("平台：通用平台（示例站点）", txt)
        self.assertIn("链接：" + url, txt)
        self.assertIn("【正文】", txt)
        self.assertIn("第二段", txt)
        self.assertNotIn("导航噪声", txt)
        text_file = [f for f in row.files if f.name == "content.txt"][0]
        self.assertEqual(text_file.kind, "text")
        self.assertTrue(text_file.done)

    def test_generic_direct_media_url_downloads_with_txt(self):
        data = blob(9000, 21)
        path = "/media/generic/direct.mp4"
        self.server.add_file(path, data)
        url = self.server.base_url + path
        item = self.registry().extract(url)
        self.assertEqual(item.platform, "generic")
        self.assertEqual(item.kind, "video")
        self.assertIn(url, item.video_urls)
        self.assertEqual(item.title, "direct.mp4")
        manager = self.manager()
        task, _ = manager.create_task("alice", [url],
                                      {"download_video": True, "download_audio": False})
        done = manager.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        names = sorted(f.name for f in done.items[0].files)
        self.assertEqual(names, ["content.txt", "video.mp4"])
        item_dir = manager.item_dir(task.id, 0)
        self.assertEqual((item_dir / "video.mp4").read_bytes(), data)
        self.assertIn("direct.mp4", (item_dir / "content.txt").read_text(encoding="utf-8"))

    def test_doc_processing_html_markdown_and_wrap(self):
        text = html_to_text("<html><head><title>标题</title></head><body>"
                            "<script>bad()</script><p>第一段 内容</p><p>第二段</p></body></html>")
        self.assertIn("标题", text)
        self.assertIn("第一段 内容", text)
        self.assertNotIn("bad()", text)
        md = markdown_to_text("# 标题\n\n- 条目一\n- **条目二**\n\n[链接](https://example.com)")
        self.assertIn("标题", md)
        self.assertIn("• 条目一", md)
        self.assertIn("条目二", md)
        self.assertIn("链接 (https://example.com)", md)
        wrapped = wrap_paragraphs("这是一个很长的中文段落" * 6, 20)
        from media_core.doc_processing import display_width
        for line in wrapped.split("\n"):
            if line:
                self.assertLessEqual(display_width(line), 20)
        formatted = format_content_as_txt({
            "platform": "generic", "title": "独立排版", "author": "作者",
            "source_url": "https://example.com/a",
            "extra": {"site_name": "站点", "content_text": "正文内容"},
        })
        self.assertIn("标题：独立排版", formatted)
        self.assertIn("平台：通用平台（站点）", formatted)
        self.assertIn("正文内容", formatted)


class AccountCrawlRegressionTests(MediaCoreTestBase):
    """1.00 account crawling regressions (multi-page / retry / cursor cycle)."""

    def test_douyin_account_string_has_more_zero_stops(self):
        item = make_douyin_note_item(self.server.base_url, "7700000000000000201",
                                     image_count=1)
        self.server.douyin_account_pages["SEC_STR"] = [{
            "status_code": 0, "aweme_list": [item],
            "has_more": "0", "max_cursor": 123,
        }]
        manager = self.manager()
        task, _ = manager.create_task(
            "alice", ["https://www.douyin.com/user/SEC_STR"],
            {"download_images": False, "download_audio": False,
             "account_max_pages": 5})
        done = manager.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        self.assertEqual([i.item_id for i in done.items], ["7700000000000000201"])
        requests = [r for r in self.server.requests
                    if r[1].startswith("/web/api/v2/aweme/post/")]
        self.assertEqual(1, len(requests), "字符串 has_more=0 不应继续请求下一页")
        self.assertFalse(any("账号第 2 页" in line for line in done.logs))

    def test_douyin_account_cursor_cycle_stops_without_reloading_page(self):
        items = []
        for idx, cursor in enumerate((1, 2, 1)):
            aweme = make_douyin_note_item(
                self.server.base_url,
                "77000000000000002%02d" % (10 + idx), image_count=1)
            items.append({
                "status_code": 0, "aweme_list": [aweme],
                "has_more": 1, "max_cursor": cursor,
            })
        self.server.douyin_account_pages["SEC_CYCLE"] = items
        manager = self.manager()
        task, _ = manager.create_task(
            "alice", ["https://www.douyin.com/user/SEC_CYCLE"],
            {"download_images": False, "download_audio": False,
             "account_max_pages": 6})
        done = manager.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        self.assertEqual(len(done.items), 3)
        requests = [r for r in self.server.requests
                    if r[1].startswith("/web/api/v2/aweme/post/")]
        self.assertEqual(3, len(requests), "1 -> 2 -> 1 循环应在 3 页后停止")
        self.assertTrue(any("游标重复" in line for line in done.logs))

    def test_douyin_video_with_sec_uid_query_is_not_account_link(self):
        adapter = DouyinAdapter(self.server.douyin_config())
        self.assertTrue(adapter.is_account_url(
            "https://www.douyin.com/user/SEC_TEST?from=share"))
        self.assertEqual("SEC_TEST", adapter.parse_sec_uid(
            "https://www.douyin.com/user/SEC_TEST?from=share"))
        video = "https://www.douyin.com/video/7700000000000000002?sec_uid=SEC_TEST"
        self.assertFalse(adapter.is_account_url(video),
                         "视频链接带 sec_uid 参数不是账号主页")
        self.assertEqual("", adapter.parse_sec_uid(video))
        note = "https://www.douyin.com/note/7700000000000000001?sec_uid=SEC_TEST"
        self.assertFalse(adapter.is_account_url(note))
        self.assertEqual("", adapter.parse_sec_uid(note))
        bare = "https://www.iesdouyin.com/share/user/SEC_BARE"
        self.assertTrue(adapter.is_account_url(bare))
        self.assertEqual("SEC_BARE", adapter.parse_sec_uid(bare))
        query_only = "https://www.douyin.com/?sec_uid=SEC_QUERY"
        self.assertTrue(adapter.is_account_url(query_only))
        self.assertEqual("SEC_QUERY", adapter.parse_sec_uid(query_only))

        # End-to-end: a note link with a tracking sec_uid must extract the
        # single item instead of crawling its author's account.
        self.add_douyin_note("7700000000000000301", images=1)
        manager = self.manager()
        task, _ = manager.create_task(
            "alice", [note.replace("7700000000000000001", "7700000000000000301")],
            {"download_images": False, "download_audio": False})
        done = manager.wait_task(task.id, timeout=30)
        self.assertEqual(done.status, TASK_COMPLETED, done.logs)
        self.assertEqual([i.item_id for i in done.items], ["7700000000000000301"])


if __name__ == "__main__":
    unittest.main()
