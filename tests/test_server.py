# -*- coding: utf-8 -*-
"""6.0 后端 API / 网页静态服务 / 微信最小接口测试。"""

from __future__ import annotations

import json
import tempfile
import time
import unittest
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

from media_core.adapters.registry import PlatformRegistry
from server.app import create_server
from mock_media_server import (MockPlatformServer, make_bilibili_item,
                               make_douyin_note_item, make_douyin_video_item)


def blob(size: int, seed: int = 1) -> bytes:
    pattern = bytes((i * 31 + seed) % 251 for i in range(257))
    return (pattern * (size // len(pattern) + 1))[:size]


class ServerTestBase(unittest.TestCase):
    chunk_delay = 0.0

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="omni-server-test-")
        self.root = Path(self.tmp.name)
        self.platform = MockPlatformServer(chunk_delay=self.chunk_delay)
        self.app = None

    def tearDown(self):
        if self.app is not None:
            self.app.close()
        self.platform.close()
        self.tmp.cleanup()

    def start_app(self, rate_limit=1000, data_dir=None):
        registry = PlatformRegistry(config={
            "douyin": self.platform.douyin_config(),
            "bilibili": self.platform.bilibili_config(),
            "generic": {"allow_private": True},
        })
        self.app = create_server(
            "127.0.0.1", 0, data_dir or (self.root / "server-data"),
            registry=registry, rate_limit_per_minute=rate_limit,
            auto_start=True, quiet=True)
        self.app.start()
        return self.app

    def http(self, method, path, body=None, token=None, headers=None):
        url = self.app.base_url + path
        data = None
        request_headers = {}
        if body is not None:
            data = json.dumps(body).encode("utf-8")
            request_headers["Content-Type"] = "application/json"
        if token:
            request_headers["Authorization"] = "Bearer " + token
        request_headers.update(headers or {})
        req = urllib.request.Request(url, data=data, method=method,
                                     headers=request_headers)
        try:
            with urllib.request.urlopen(req, timeout=10) as resp:
                return resp.status, dict(resp.headers), resp.read()
        except urllib.error.HTTPError as exc:
            return exc.code, dict(exc.headers), exc.read()

    def json_req(self, method, path, body=None, token=None, headers=None):
        status, _headers, raw = self.http(method, path, body, token, headers)
        try:
            payload = json.loads(raw.decode("utf-8"))
        except Exception:
            payload = {"_raw": raw}
        return status, payload

    def guest(self):
        status, data = self.json_req("POST", "/api/auth/guest", {})
        self.assertEqual(status, 200, data)
        return data["token"], data["user"]

    def add_note(self, aweme_id="7700000000000000001", images=3):
        item = make_douyin_note_item(self.platform.base_url, aweme_id,
                                     image_count=images)
        self.platform.douyin_items[aweme_id] = item
        for i in range(images):
            self.platform.add_file(f"/media/{aweme_id}/{i + 1}.jpg",
                                   blob(4096 + i * 100, i + 1))
        self.platform.add_file(f"/media/{aweme_id}/music.mp3", blob(3000, 9))
        return item

    def add_video(self, aweme_id="7700000000000000002", size=90000):
        item = make_douyin_video_item(self.platform.base_url, aweme_id)
        self.platform.douyin_items[aweme_id] = item
        self.platform.add_file(f"/media/{aweme_id}/video.mp4", blob(size, 2))
        self.platform.add_file(f"/media/{aweme_id}/music.mp3", blob(2500, 3))
        self.platform.add_file(f"/media/{aweme_id}/cover.jpg", blob(1200, 4))
        return item

    def add_bilibili(self, bvid="BV1xx411c7mD", mid=10001, title="测试视频"):
        info = make_bilibili_item(self.platform.base_url, bvid, title=title, mid=mid)
        self.platform.bili_items[bvid] = info
        self.platform.bili_streams[bvid] = {
            "video": blob(20000, 5), "audio": blob(6000, 6)}
        self.platform.add_file(f"/bili/{bvid}/video.m4s", blob(20000, 5))
        self.platform.add_file(f"/bili/{bvid}/audio.m4s", blob(6000, 6))
        return info

    def wait_task(self, task_id, token, statuses=("completed", "failed", "cancelled"),
                  timeout=12.0):
        deadline = time.time() + timeout
        last = None
        while time.time() < deadline:
            status, data = self.json_req("GET", f"/api/tasks/{task_id}", token=token)
            self.assertEqual(status, 200, data)
            last = data["task"]
            if last["status"] in statuses:
                return last
            time.sleep(0.05)
        self.fail(f"等待任务超时: {last}")


class ApiServerTests(ServerTestBase):
    def test_health_static_and_spa_fallback(self):
        app = self.start_app()
        status, health = self.json_req("GET", "/api/health")
        self.assertEqual(status, 200)
        self.assertTrue(health["ok"])
        self.assertEqual(health["version"], "6.0")
        self.assertEqual(health["platforms"], ["douyin", "bilibili", "generic"])
        self.assertFalse(health["wechat_configured"])

        status, headers, raw = self.http("GET", "/")
        self.assertEqual(status, 200)
        html = raw.decode("utf-8")
        self.assertIn("OmniMedia", html)
        self.assertIn("text/html", headers.get("Content-Type", ""))
        status, _, js = self.http("GET", "/app.js")
        self.assertEqual(status, 200)
        self.assertIn(b"api(", js)
        status, _, css = self.http("GET", "/styles.css")
        self.assertEqual(status, 200)
        self.assertIn(b"--accent", css)

        # SPA fallback for non-file routes, WeChat query works on root
        status, _, raw = self.http("GET", "/wechat?from=wechat")
        self.assertEqual(status, 200)
        self.assertIn("OmniMedia", raw.decode("utf-8"))
        status, _, _ = self.http("GET", "/..%2fREADME.md")
        self.assertEqual(status, 404)

    def test_guest_register_login_settings_persist(self):
        self.start_app()
        token, user = self.guest()
        self.assertTrue(user["guest"])
        self.assertEqual(self.json_req("GET", "/api/auth/me", token=token)[0], 200)

        status, data = self.json_req("GET", "/api/settings", token=token)
        self.assertEqual(status, 200)
        self.assertEqual(data["settings"]["concurrency"], 2)
        self.assertTrue(data["settings"]["download_audio"])
        status, data = self.json_req("PUT", "/api/settings", {
            "concurrency": 4, "account_max_pages": 5, "download_audio": False,
        }, token=token)
        self.assertEqual(status, 200)
        self.assertEqual(data["settings"]["concurrency"], 4)
        self.assertEqual(data["settings"]["account_max_pages"], 5)
        self.assertFalse(data["settings"]["download_audio"])

        status, reg = self.json_req("POST", "/api/auth/register", {
            "username": "alice_01", "password": "secret123"})
        self.assertEqual(status, 201, reg)
        self.assertEqual(reg["user"]["username"], "alice_01")
        self.assertFalse(reg["user"]["guest"])
        self.assertEqual(self.json_req("POST", "/api/auth/register", {
            "username": "alice_01", "password": "secret123"})[0], 409)
        self.assertEqual(self.json_req("POST", "/api/auth/register", {
            "username": "bad name", "password": "secret123"})[0], 400)
        self.assertEqual(self.json_req("POST", "/api/auth/register", {
            "username": "bob_01", "password": "123"})[0], 400)
        self.assertEqual(self.json_req("POST", "/api/auth/login", {
            "username": "alice_01", "password": "wrong"})[0], 401)
        status, login = self.json_req("POST", "/api/auth/login", {
            "username": "alice_01", "password": "secret123"})
        self.assertEqual(status, 200)
        token2 = login["token"]
        self.assertEqual(self.json_req("PUT", "/api/settings",
                                       {"concurrency": 6}, token=token2)[0], 200)
        # Settings are persisted to disk and survive a fresh store/server load.
        self.app.close()
        self.start_app()
        status, login = self.json_req("POST", "/api/auth/login", {
            "username": "alice_01", "password": "secret123"})
        self.assertEqual(status, 200, "重启后应可重新登录本地账号")
        status, settings = self.json_req("GET", "/api/settings", token=login["token"])
        self.assertEqual(settings["settings"]["concurrency"], 6)
        # Logout invalidates token
        old_token = login["token"]
        self.assertEqual(self.json_req("POST", "/api/auth/logout", {},
                                       token=old_token)[0], 200)
        self.assertEqual(self.json_req("GET", "/api/auth/me", token=old_token)[0], 401)

    def test_unauthenticated_requests_are_rejected(self):
        self.start_app()
        self.assertEqual(self.json_req("GET", "/api/tasks")[0], 401)
        self.assertEqual(self.json_req("GET", "/api/settings")[0], 401)
        self.assertEqual(self.json_req("POST", "/api/parse", {"url": "x"})[0], 401)
        self.assertEqual(self.json_req("POST", "/api/tasks", {"urls": ["x"]})[0], 401)
        self.assertEqual(self.json_req("GET", "/api/auth/me")[0], 401)

    def test_parse_preview_bilibili_douyin_and_account_hint(self):
        self.start_app()
        self.add_bilibili("BV1xx411c7mD", title="解析测试")
        self.add_note("7700000000000000001", images=2)
        token, _ = self.guest()

        status, data = self.json_req("POST", "/api/parse", {
            "url": "https://www.bilibili.com/video/BV1xx411c7mD"}, token=token)
        self.assertEqual(status, 200, data)
        self.assertFalse(data["account"])
        item = data["item"]
        self.assertEqual(item["platform"], "bilibili")
        self.assertEqual(item["kind"], "video")
        self.assertEqual(item["title"], "解析测试")
        self.assertEqual(item["author"], "UP主")
        self.assertTrue(item["video_urls"])
        self.assertTrue(item["audio_urls"])

        status, data = self.json_req("POST", "/api/parse", {
            "text": "复制打开抖音 https://www.douyin.com/note/7700000000000000001"},
            token=token)
        self.assertEqual(status, 200, data)
        self.assertEqual(data["item"]["platform"], "douyin")
        self.assertEqual(data["item"]["kind"], "note")
        self.assertEqual(data["item"]["music_title"], "示例原声")
        self.assertEqual(len(data["item"]["image_candidates"]), 2)
        self.assertEqual(data["item"]["author"], "测试作者")

        status, data = self.json_req("POST", "/api/parse", {
            "url": "https://space.bilibili.com/10001/video"}, token=token)
        self.assertEqual(status, 200, data)
        self.assertTrue(data["account"])
        self.assertEqual(data["platform"], "bilibili")
        self.assertIsNone(data["item"])
        self.assertIn("批量", data["message"])

        status, err = self.json_req("POST", "/api/parse", {"url": "not a url"},
                                    token=token)
        self.assertEqual(status, 400)
        self.assertEqual(err["error"], "missing_url")

    def test_task_create_duplicate_detail_and_file_download_range(self):
        self.start_app()
        self.add_note("7700000000000000001", images=2)
        token, _ = self.guest()
        body = {"urls": ["https://www.douyin.com/note/7700000000000000001"],
                "options": {"download_images": True, "download_audio": False,
                            "concurrency": 2}}
        status, created = self.json_req("POST", "/api/tasks", body, token=token)
        self.assertEqual(status, 201, created)
        self.assertFalse(created["duplicate"])
        task_id = created["task"]["id"]
        self.assertEqual(created["task"]["status"], "queued")

        status, again = self.json_req("POST", "/api/tasks", body, token=token)
        self.assertEqual(status, 200, again)
        self.assertTrue(again["duplicate"])
        self.assertEqual(again["task"]["id"], task_id)

        done = self.wait_task(task_id, token)
        self.assertEqual(done["status"], "completed", done.get("logs"))
        self.assertEqual(len(done["items"]), 1)
        row = done["items"][0]
        self.assertEqual(sorted(f["name"] for f in row["files"]),
                         ["001.jpg", "002.jpg", "content.txt"])
        self.assertTrue(all(f["done"] for f in row["files"]))

        status, listing = self.json_req("GET", "/api/tasks", token=token)
        self.assertEqual(status, 200)
        self.assertEqual(listing["count"], 1)
        self.assertEqual(listing["tasks"][0]["id"], task_id)

        # Download with Authorization header
        path = f"/api/tasks/{task_id}/items/0/files/001.jpg"
        status, headers, raw = self.http("GET", path, token=token)
        self.assertEqual(status, 200)
        self.assertEqual(raw, blob(4096, 1))
        self.assertEqual(headers.get("Accept-Ranges"), "bytes")
        self.assertIn("attachment", headers.get("Content-Disposition", ""))
        status, headers, raw = self.http("GET", path + "?token=" +
                                         urllib.parse.quote(token))
        self.assertEqual(status, 200)
        self.assertEqual(raw, blob(4096, 1))
        # Range request returns 206 with exact byte slice
        status, headers, raw = self.http("GET", path, token=token,
                                         headers={"Range": "bytes=10-109"})
        self.assertEqual(status, 206)
        self.assertEqual(headers.get("Content-Range"), "bytes 10-109/4096")
        self.assertEqual(raw, blob(4096, 1)[10:110])
        # Unsatisfiable range
        status, _, _ = self.http("GET", path, token=token,
                                 headers={"Range": "bytes=999999-"})
        self.assertEqual(status, 416)
        # Other user cannot read the files or task
        other_token, _ = self.guest()
        self.assertEqual(self.http("GET", path, token=other_token)[0], 404)
        self.assertEqual(self.json_req("GET", f"/api/tasks/{task_id}",
                                       token=other_token)[0], 404)
        # Missing / traversal-like names do not escape the task directory
        self.assertEqual(self.http(
            "GET", f"/api/tasks/{task_id}/items/0/files/..%2f..%2fsecret",
            token=token)[0], 404)
        self.assertEqual(self.http(
            "GET", f"/api/tasks/{task_id}/items/0/files/003.jpg", token=token)[0], 404)

    def test_bilibili_task_and_account_pagination_via_api(self):
        self.start_app()
        self.add_bilibili("BV1xx411c7mD", title="接口视频")
        token, _ = self.guest()
        status, data = self.json_req("POST", "/api/tasks", {
            "urls": "https://www.bilibili.com/video/BV1xx411c7mD",
            "options": {"download_video": True, "download_audio": True},
        }, token=token)
        self.assertEqual(status, 201, data)
        done = self.wait_task(data["task"]["id"], token)
        self.assertEqual(done["status"], "completed", done.get("logs"))
        names = sorted(f["name"] for f in done["items"][0]["files"])
        self.assertEqual(names, ["content.txt", "music.m4a", "video.mp4"])

        # Bilibili account pagination through the task layer (page size 1 -> 2 pages)
        info_a = self.add_bilibili("BV1aa411c7mD", title="A")
        info_b = self.add_bilibili("BV1bb411c7mD", title="B")
        row_a = {"bvid": "BV1aa411c7mD", "aid": info_a["aid"], "title": "A",
                 "author": "UP主", "mid": 10001, "length": "00:12", "play": 10}
        row_b = {"bvid": "BV1bb411c7mD", "aid": info_b["aid"], "title": "B",
                 "author": "UP主", "mid": 10001, "length": "00:12", "play": 20}
        self.platform.bili_account_pages["10001"] = [
            {"code": 0, "data": {"list": {"vlist": [row_a]},
                                 "page": {"count": 2}}},
            {"code": 0, "data": {"list": {"vlist": [row_b]},
                                 "page": {"count": 2}}},
        ]
        status, data = self.json_req("POST", "/api/tasks", {
            "urls": "https://space.bilibili.com/10001/video",
            "options": {"download_video": True, "download_audio": False,
                        "account_max_pages": 3, "account_page_size": 1},
        }, token=token)
        self.assertEqual(status, 201, data)
        done = self.wait_task(data["task"]["id"], token, timeout=20)
        self.assertEqual(done["status"], "completed", done.get("logs"))
        self.assertEqual(len(done["items"]), 2)
        self.assertEqual({i["item_id"] for i in done["items"]},
                         {"BV1aa411c7mD", "BV1bb411c7mD"})

    def test_pause_resume_cancel_and_retry_actions(self):
        self.chunk_delay = 0.03
        # replace platform server with slower chunk server
        self.platform.close()
        self.platform = MockPlatformServer(chunk_delay=0.03, chunk_size=8 * 1024)
        self.start_app()
        self.add_video("7700000000000000002", size=60000)
        token, _ = self.guest()
        status, data = self.json_req("POST", "/api/tasks", {
            "urls": "https://www.douyin.com/video/7700000000000000002",
            "options": {"download_video": True, "download_audio": False,
                        "concurrency": 1},
        }, token=token)
        self.assertEqual(status, 201, data)
        task_id = data["task"]["id"]
        running = self.wait_task(task_id, token, statuses=("running",), timeout=5)
        self.assertEqual(running["status"], "running")
        status, paused = self.json_req("POST", f"/api/tasks/{task_id}/pause", {},
                                       token=token)
        self.assertEqual(status, 200, paused)
        self.assertEqual(paused["task"]["status"], "paused")
        time.sleep(0.15)
        status, still = self.json_req("GET", f"/api/tasks/{task_id}", token=token)
        self.assertEqual(still["task"]["status"], "paused")
        status, resumed = self.json_req("POST", f"/api/tasks/{task_id}/resume", {},
                                        token=token)
        self.assertEqual(status, 200, resumed)
        self.assertEqual(resumed["task"]["status"], "running")
        done = self.wait_task(task_id, token)
        self.assertEqual(done["status"], "completed", done.get("logs"))
        self.assertEqual(self.http(
            "GET", f"/api/tasks/{task_id}/items/0/files/video.mp4",
            token=token)[2], blob(60000, 2))
        # Completed tasks cannot be paused or resumed again
        self.assertEqual(self.json_req("POST", f"/api/tasks/{task_id}/pause", {},
                                       token=token)[0], 409)
        self.assertEqual(self.json_req("POST", f"/api/tasks/{task_id}/resume", {},
                                       token=token)[0], 409)

        # Cancel a second task while running, then retry it to completion
        self.add_video("7700000000000000003", size=60000)
        status, data = self.json_req("POST", "/api/tasks", {
            "urls": "https://www.douyin.com/video/7700000000000000003",
            "options": {"download_video": True, "download_audio": False},
        }, token=token)
        task2 = data["task"]["id"]
        self.wait_task(task2, token, statuses=("running",), timeout=5)
        status, cancelled = self.json_req("POST", f"/api/tasks/{task2}/cancel", {},
                                          token=token)
        self.assertEqual(status, 200, cancelled)
        cancelled_task = self.wait_task(task2, token, statuses=("cancelled",),
                                        timeout=5)
        self.assertEqual(cancelled_task["status"], "cancelled")
        status, retried = self.json_req("POST", f"/api/tasks/{task2}/retry", {},
                                        token=token)
        self.assertEqual(status, 200, retried)
        self.assertEqual(retried["task"]["status"], "queued")
        done2 = self.wait_task(task2, token, timeout=15)
        self.assertEqual(done2["status"], "completed", done2.get("logs"))

    def test_keep_alive_post_endpoints_do_not_desync_connection(self):
        import http.client
        self.start_app()
        conn = http.client.HTTPConnection("127.0.0.1", self.app.port, timeout=5)
        try:
            conn.request("POST", "/api/auth/guest", body="{}",
                         headers={"Content-Type": "application/json"})
            resp = conn.getresponse()
            self.assertEqual(resp.status, 200)
            token = json.loads(resp.read().decode())["token"]
            conn.request("POST", "/api/auth/logout", body="{}",
                         headers={"Content-Type": "application/json",
                                  "Authorization": "Bearer " + token})
            resp = conn.getresponse()
            self.assertEqual(resp.status, 200)
            resp.read()
            conn.request("GET", "/api/health")
            resp = conn.getresponse()
            self.assertEqual(resp.status, 200, "同一 keep-alive 连接上的 GET 不应被残留请求体污染")
            self.assertTrue(json.loads(resp.read().decode())["ok"])
        finally:
            conn.close()

    def test_rate_limit_validation_and_wechat_boundaries(self):
        self.start_app(rate_limit=2)
        self.add_bilibili("BV1xx411c7mD")
        token, _ = self.guest()
        self.assertEqual(self.json_req("POST", "/api/parse", {
            "url": "https://www.bilibili.com/video/BV1xx411c7mD"}, token=token)[0], 200)
        self.assertEqual(self.json_req("POST", "/api/parse", {
            "url": "https://www.bilibili.com/video/BV1xx411c7mD"}, token=token)[0], 200)
        status, payload = self.json_req("POST", "/api/parse", {
            "url": "https://www.bilibili.com/video/BV1xx411c7mD"}, token=token)
        self.assertEqual(status, 429)
        self.assertEqual(payload["error"], "rate_limited")
        token, _ = self.guest()  # fresh bucket for validation checks

        # WeChat minimal login is honestly unavailable without credentials
        status, wx = self.json_req("GET", "/api/wechat/status")
        self.assertEqual(status, 200)
        self.assertFalse(wx["configured"])
        self.assertEqual(wx["h5_entry"], "/?from=wechat")
        self.assertTrue(wx["requirements"])
        status, data = self.json_req("POST", "/api/auth/wechat",
                                     {"code": "fake-code"}, token=token)
        self.assertEqual(status, 503)
        self.assertEqual(data["error"], "wechat_not_configured")
        self.assertNotIn("token", data)

        # Validation & unknown route errors
        status, data = self.json_req("POST", "/api/tasks", {"urls": "no link here"},
                                     token=token)
        self.assertEqual(status, 400)
        status, data = self.json_req("POST", "/api/tasks",
                                     {"urls": [self.platform.base_url + "/missing-page"]},
                                     token=token)
        # A generic link that returns 404 should fail the task rather than crash the API.
        self.assertIn(status, (200, 201))
        done = self.wait_task(data["task"]["id"], token)
        self.assertEqual(done["status"], "failed")
        self.assertEqual(self.json_req("GET", "/api/nope", token=token)[0], 404)
        self.assertEqual(self.json_req("GET", "/api/tasks/nope", token=token)[0], 404)
        # Invalid JSON body
        url = self.app.base_url + "/api/auth/login"
        req = urllib.request.Request(
            url, data=b"{not-json", method="POST",
            headers={"Content-Type": "application/json"})
        try:
            urllib.request.urlopen(req, timeout=5)
            self.fail("应拒绝非法 JSON")
        except urllib.error.HTTPError as exc:
            self.assertEqual(exc.code, 400)
            self.assertEqual(json.loads(exc.read().decode())["error"], "invalid_json")


class GenericPageApiTests(ServerTestBase):
    def test_generic_share_link_parse_task_and_txt_download(self):
        html = """<!doctype html><html><head><meta charset="utf-8">
<meta property="og:title" content="后端通用链接测试">
<meta property="og:site_name" content="接口测试站">
<meta property="og:image" content="/media/generic-cover.jpg">
<script type="application/ld+json">{"@context":"https://schema.org","@type":"Article","headline":"后端通用链接测试","articleBody":"这是后端解析出的正文，用于生成排版 TXT。"}</script>
</head><body><nav>导航</nav><article><h1>后端通用链接测试</h1><p>第一段正文内容。</p></article></body></html>"""
        self.platform.add_page("/generic/api", html)
        self.platform.add_file("/media/generic-cover.jpg", blob(4096, 31))
        self.start_app()
        token, _ = self.guest()
        page_url = self.platform.base_url + "/generic/api"
        status, data = self.json_req("POST", "/api/parse", {"url": page_url}, token=token)
        self.assertEqual(status, 200, data)
        item = data["item"]
        self.assertEqual(item["platform"], "generic")
        self.assertEqual(item["kind"], "note")
        self.assertEqual(item["title"], "后端通用链接测试")
        self.assertIn("后端解析出的正文", item["extra"]["content_text"])
        status, created = self.json_req("POST", "/api/tasks", {
            "urls": [page_url],
            "options": {"download_images": True, "download_video": False,
                        "download_audio": False},
        }, token=token)
        self.assertEqual(status, 201, created)
        done = self.wait_task(created["task"]["id"], token)
        self.assertEqual(done["status"], "completed", done.get("logs"))
        row = done["items"][0]
        names = sorted(f["name"] for f in row["files"])
        self.assertEqual(["001.jpg", "content.txt"], names)
        status, _headers, raw = self.http(
            "GET", "/api/tasks/%s/items/0/files/content.txt" % done["id"], token=token)
        self.assertEqual(status, 200)
        text = raw.decode("utf-8")
        self.assertIn("标题：后端通用链接测试", text)
        self.assertIn("平台：通用平台（接口测试站）", text)
        self.assertIn("【正文】", text)


if __name__ == "__main__":
    unittest.main()
