# -*- coding: utf-8 -*-
"""本地 Mock 平台服务：抖音 / B 站接口 + 支持 Range 的文件服务，用于离线和性能测试。"""

from __future__ import annotations

import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from media_core.adapters.douyin import find_aweme_obj, parse_embedded_json  # noqa: F401


class MockPlatformServer:
    def __init__(self, port: int = 0, support_range: bool = True,
                 chunk_delay: float = 0.0, chunk_size: int = 64 * 1024):
        self.support_range = support_range
        self.chunk_delay = chunk_delay
        self.chunk_size = chunk_size
        self.lock = threading.Lock()
        self.requests = []          # list of (method, path, headers dict)
        self.failures = {}          # path_prefix -> remaining failures
        self.fail_status = 503
        self.files = {}             # path -> bytes
        self.pages = {}             # path -> (bytes, content_type)
        self.active_requests = 0
        self.max_active_requests = 0
        self.bytes_served = {}      # path -> int
        self.range_requests = []    # (path, range header)
        self.douyin_items = {}      # aweme_id -> aweme dict
        self.douyin_account_pages = {}  # sec_uid -> list of page dicts
        self.bili_items = {}        # bvid -> view data dict
        self.bili_streams = {}      # bvid -> {"video": bytes, "audio": bytes}
        self.bili_account_pages = {}  # mid -> list of page dicts
        server = self

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, fmt, *args):
                return

            def do_POST(self):
                server._handle(self, "POST")

            def do_GET(self):
                server._handle(self, "GET")

            def do_HEAD(self):
                server._handle(self, "HEAD")

        self.httpd = ThreadingHTTPServer(("127.0.0.1", port), Handler)
        self.httpd.daemon_threads = True
        self.port = self.httpd.server_address[1]
        self.thread = threading.Thread(target=self.httpd.serve_forever,
                                       name="mock-platform", daemon=True)
        self.thread.start()

    @property
    def base_url(self) -> str:
        return f"http://127.0.0.1:{self.port}"

    def close(self):
        try:
            self.httpd.shutdown()
            self.httpd.server_close()
        except Exception:
            pass

    def douyin_config(self):
        return {
            "share_base": self.base_url + "/share",
            "desktop_base": self.base_url,
            "douyin_home": self.base_url + "/",
            "iesdouyin_home": self.base_url + "/",
            "ttwid_register": self.base_url + "/ttwid/union/register/",
            "account_api": self.base_url + "/web/api/v2/aweme/post/",
        }

    def bilibili_config(self):
        return {
            "api_base": self.base_url,
            "web_base": self.base_url,
            "space_base": self.base_url,
        }

    def add_file(self, path: str, data: bytes):
        if not path.startswith("/"):
            path = "/" + path
        self.files[path] = data

    def add_page(self, path: str, html: str, content_type: str = "text/html; charset=utf-8"):
        if not path.startswith("/"):
            path = "/" + path
        self.pages[path] = (html.encode("utf-8"), content_type)

    def _record(self, handler, method: str):
        parsed = urlparse(handler.path)
        headers = {k.lower(): v for k, v in handler.headers.items()}
        with self.lock:
            self.requests.append((method, parsed.path, headers))
        return parsed, headers

    def _take_failure(self, path: str) -> bool:
        with self.lock:
            for prefix, remaining in list(self.failures.items()):
                if path.startswith(prefix) and remaining > 0:
                    self.failures[prefix] = remaining - 1
                    return True
        return False

    def _handle(self, handler: BaseHTTPRequestHandler, method: str):
        parsed, headers = self._record(handler, method)
        path = parsed.path
        query = parse_qs(parsed.query)

        with self.lock:
            self.active_requests += 1
            self.max_active_requests = max(self.max_active_requests, self.active_requests)
        try:
            if self._take_failure(path):
                self._send_json(handler, self.fail_status,
                                {"code": -1, "message": "mock transient failure"})
                return
            if path == "/ttwid/union/register/":
                body = b"{}"
                handler.send_response(200)
                handler.send_header("Content-Type", "application/json")
                handler.send_header("Set-Cookie",
                                    "ttwid=mock-ttwid; Path=/; Max-Age=3600; HttpOnly")
                handler.send_header("Content-Length", str(len(body)))
                handler.end_headers()
                if method != "HEAD":
                    handler.wfile.write(body)
                return
            if path in ("/", "/favicon.ico"):
                self._send_bytes(handler, b"<html>mock home</html>",
                                 "text/html; charset=utf-8")
                return
            if path.startswith("/share/note/") or path.startswith("/share/video/") \
                    or path in ("/note/mock",):
                cookie = headers.get("cookie", "")
                if "ttwid=" not in cookie:
                    html = ("<html><body><script>window._ROUTER_DATA = "
                            "{\"loaderData\":{\"note_page\":{\"page\":{\"ua\":\"iPhone\"}}}}"
                            "</script></body></html>")
                    self._send_bytes(handler, html.encode("utf-8"),
                                     "text/html; charset=utf-8")
                    return
                aweme_id = None
                parts = path.strip("/").split("/")
                if len(parts) >= 3 and parts[0] == "share":
                    aweme_id = parts[2]
                if aweme_id and aweme_id in self.douyin_items:
                    loader = {"note_(" + aweme_id + ")/page": {
                        "videoInfoRes": {"item_list": [self.douyin_items[aweme_id]]}}}
                    html = ("<!doctype html><html><head><script>window._ROUTER_DATA = "
                            + json.dumps({"loaderData": loader})
                            + "</script></head><body></body></html>")
                    self._send_bytes(handler, html.encode("utf-8"),
                                     "text/html; charset=utf-8")
                    return
                self._send_json(handler, 404, {"message": "not found"})
                return
            if path.startswith("/note/") or path.startswith("/video/"):
                aweme_id = path.rsplit("/", 1)[-1]
                if aweme_id in self.douyin_items:
                    loader = {"note_(" + aweme_id + ")/page": {
                        "videoInfoRes": {"item_list": [self.douyin_items[aweme_id]]}}}
                    html = ("<!doctype html><html><head><script>window._ROUTER_DATA = "
                            + json.dumps({"loaderData": loader})
                            + "</script></head><body></body></html>")
                    self._send_bytes(handler, html.encode("utf-8"),
                                     "text/html; charset=utf-8")
                    return
            if path == "/web/api/v2/aweme/post/":
                sec_uid = (query.get("sec_uid") or [""])[0]
                cursor = (query.get("max_cursor") or ["0"])[0]
                pages = self.douyin_account_pages.get(sec_uid, [])
                if cursor.isdigit() and int(cursor) < len(pages):
                    self._send_json(handler, 200, pages[int(cursor)])
                else:
                    self._send_json(handler, 200, {"status_code": 0, "aweme_list": [],
                                                   "has_more": 0, "max_cursor": 0})
                return
            if path == "/x/web-interface/view":
                bvid = (query.get("bvid") or [""])[0]
                aid = (query.get("aid") or [""])[0]
                info = self.bili_items.get(bvid)
                if info is None and aid:
                    for candidate in self.bili_items.values():
                        if str(candidate.get("aid")) == str(aid):
                            info = candidate
                            break
                if info is None:
                    self._send_json(handler, 200, {"code": -404, "message": "视频不存在"})
                else:
                    self._send_json(handler, 200, {"code": 0, "message": "0", "data": info})
                return
            if path == "/x/player/playurl":
                bvid = (query.get("bvid") or [""])[0]
                if bvid not in self.bili_streams:
                    self._send_json(handler, 200, {"code": -404, "message": "无码流"})
                    return
                vurl = self.base_url + f"/bili/{bvid}/video.m4s"
                aurl = self.base_url + f"/bili/{bvid}/audio.m4s"
                payload = {
                    "code": 0, "message": "0",
                    "data": {
                        "dash": {
                            "video": [{
                                "id": 64, "codecid": 7, "bandwidth": 800000,
                                "baseUrl": vurl, "base_url": vurl,
                                "backupUrl": [], "backup_url": [],
                            }],
                            "audio": [{
                                "id": 30280, "bandwidth": 128000,
                                "baseUrl": aurl, "base_url": aurl,
                                "backupUrl": [], "backup_url": [],
                            }],
                        }
                    },
                }
                self._send_json(handler, 200, payload)
                return
            if path == "/x/space/arc/search":
                mid = (query.get("mid") or [""])[0]
                pn = int((query.get("pn") or ["1"])[0])
                pages = self.bili_account_pages.get(mid, [])
                if 1 <= pn <= len(pages):
                    self._send_json(handler, 200, pages[pn - 1])
                else:
                    self._send_json(handler, 200, {
                        "code": 0, "data": {"list": {"vlist": []},
                                            "page": {"count": 0}}})
                return
            page = self.pages.get(path)
            if page is not None:
                self._send_bytes(handler, page[0], page[1])
                return
            data = self.files.get(path)
            if data is None:
                self._send_json(handler, 404, {"message": "file not found"})
                return
            self._serve_file(handler, method, path, data, headers)
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            with self.lock:
                self.active_requests -= 1

    def _serve_file(self, handler: BaseHTTPRequestHandler, method: str, path: str,
                    data: bytes, headers: dict):
        total = len(data)
        range_header = headers.get("range", "")
        start, end = 0, total - 1
        partial = False
        if range_header.startswith("bytes="):
            spec = range_header[6:].split(",")[0].strip()
            first, _, last = spec.partition("-")
            try:
                if first:
                    start = int(first)
                    end = int(last) if last else total - 1
                elif last:
                    start = max(0, total - int(last))
                    end = total - 1
                end = min(end, total - 1)
                if start <= end < total and total > 0:
                    partial = self.support_range
            except ValueError:
                partial = False
        if partial:
            with self.lock:
                self.range_requests.append((path, range_header))
        payload = data[start:end + 1] if partial else data
        status = 206 if partial else 200
        handler.send_response(status)
        handler.send_header("Content-Type", "application/octet-stream")
        handler.send_header("Content-Length", str(len(payload)))
        if self.support_range:
            handler.send_header("Accept-Ranges", "bytes")
        if partial:
            handler.send_header("Content-Range", f"bytes {start}-{end}/{total}")
        handler.end_headers()
        if method == "HEAD":
            return
        sent = 0
        try:
            while sent < len(payload):
                end_idx = min(len(payload), sent + self.chunk_size)
                chunk = payload[sent:end_idx]
                handler.wfile.write(chunk)
                handler.wfile.flush()
                sent += len(chunk)
                with self.lock:
                    self.bytes_served[path] = self.bytes_served.get(path, 0) + len(chunk)
                if self.chunk_delay > 0:
                    time.sleep(self.chunk_delay)
        except (BrokenPipeError, ConnectionResetError):
            return

    @staticmethod
    def _send_json(handler, status: int, payload):
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        handler.send_response(status)
        handler.send_header("Content-Type", "application/json; charset=utf-8")
        handler.send_header("Content-Length", str(len(data)))
        handler.end_headers()
        if handler.command != "HEAD":
            handler.wfile.write(data)

    @staticmethod
    def _send_bytes(handler, data: bytes, content_type: str):
        handler.send_response(200)
        handler.send_header("Content-Type", content_type)
        handler.send_header("Content-Length", str(len(data)))
        handler.end_headers()
        if handler.command != "HEAD":
            handler.wfile.write(data)


# ---- 构造平台 JSON 的辅助函数 ----

def make_douyin_note_item(base_url: str, aweme_id: str, image_count: int = 3,
                          with_music: bool = True, author: str = "测试作者",
                          sec_uid: str = "SEC_TEST", desc: str = "测试图文") -> dict:
    images = []
    for i in range(image_count):
        url = f"{base_url}/media/{aweme_id}/{i + 1}.jpg"
        images.append({"uri": f"img-{i + 1}", "url_list": [url]})
    item = {
        "aweme_id": aweme_id,
        "aweme_type": 2,
        "desc": desc,
        "author": {"nickname": author, "sec_uid": sec_uid},
        "statistics": {"digg_count": 12, "comment_count": 3},
        "images": images,
        "video": {"duration": 0},
    }
    if with_music:
        item["music"] = {
            "title": "示例原声",
            "author": "原声作者",
            "play_url": {"url_list": [f"{base_url}/media/{aweme_id}/music.mp3"]},
        }
    return item


def make_douyin_video_item(base_url: str, aweme_id: str, author: str = "视频作者",
                           sec_uid: str = "SEC_TEST", desc: str = "测试视频") -> dict:
    return {
        "aweme_id": aweme_id,
        "aweme_type": 0,
        "desc": desc,
        "author": {"nickname": author, "sec_uid": sec_uid},
        "video": {
            "duration": 5000,
            "play_addr": {
                "url_list": [f"{base_url}/media/{aweme_id}/video.mp4"],
            },
            "cover": {"url_list": [f"{base_url}/media/{aweme_id}/cover.jpg"]},
        },
        "music": {
            "title": "视频原声",
            "author": author,
            "play_url": {"url_list": [f"{base_url}/media/{aweme_id}/music.mp3"]},
        },
    }


def make_bilibili_item(base_url: str, bvid: str, title: str = "测试视频",
                       author: str = "UP主", mid: int = 10001) -> dict:
    return {
        "bvid": bvid,
        "aid": 100000 + abs(hash(bvid)) % 100000,
        "title": title,
        "desc": "视频简介",
        "pic": f"{base_url}/bili/{bvid}/cover.jpg",
        "duration": 12,
        "owner": {"name": author, "mid": mid},
        "pages": [{"cid": 20001, "page": 1, "part": "P1", "duration": 12}],
        "stat": {"view": 1234, "like": 56, "reply": 7, "favorite": 8, "coin": 9, "share": 2},
    }
