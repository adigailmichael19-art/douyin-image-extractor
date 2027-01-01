# -*- coding: utf-8 -*-
"""OmniMedia 6.0 后端 API 与网页版静态服务（仅标准库 HTTP 服务器）。"""

from __future__ import annotations

import argparse
import collections
import json
import mimetypes
import os
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Deque, Dict, Optional, Tuple
from urllib.parse import parse_qs, quote, unquote, urlsplit

# Allow running as `python3 server/app.py` from the repository root.
if __package__ in (None, ""):
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from media_core.adapters.base import MediaError
from media_core.adapters.douyin import extract_first_url
from media_core.adapters.registry import PlatformRegistry
from media_core.manager import MediaManager, TaskError, normalize_urls
from server import wechat
from server.auth import AuthError, UserStore

VERSION = "6.0"
TASK_FILE_RE = re.compile(
    r"^/api/tasks/([A-Za-z0-9_-]+)/(?:items/)?(\d+)/files/([^/]+)$")


class ApiError(Exception):
    def __init__(self, status: int, code: str, message: str):
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message


class RateLimiter:
    def __init__(self, limit_per_minute: int = 60):
        self.limit = max(1, int(limit_per_minute))
        self._lock = threading.Lock()
        self._hits: Dict[str, Deque[float]] = {}

    def check(self, key: str) -> None:
        now = time.time()
        with self._lock:
            bucket = self._hits.setdefault(key, collections.deque())
            while bucket and now - bucket[0] > 60.0:
                bucket.popleft()
            if len(bucket) >= self.limit:
                raise ApiError(429, "rate_limited", "请求过于频繁，请稍后再试")
            bucket.append(now)


class MediaApiServer:
    """Owns the HTTP server, task manager and local account store."""

    def __init__(self, host: str = "127.0.0.1", port: int = 8765,
                 data_dir: str | os.PathLike = "data/server",
                 registry: Optional[PlatformRegistry] = None,
                 web_dir: Optional[str | os.PathLike] = None,
                 users: Optional[UserStore] = None,
                 rate_limit_per_minute: int = 60,
                 auto_start: bool = True,
                 quiet: bool = True):
        self.host = host
        self.data_dir = Path(data_dir)
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.manager = MediaManager(self.data_dir, registry=registry,
                                    auto_start=auto_start)
        self.users = users or UserStore(self.data_dir / "users.json")
        self.web_dir = Path(web_dir or (Path(__file__).resolve().parents[1] / "web"))
        self.rate_limiter = RateLimiter(rate_limit_per_minute)
        self.quiet = quiet
        self._server = None
        self._thread: Optional[threading.Thread] = None

    # ------------------------------------------------------------------
    # Lifecycle
    # ------------------------------------------------------------------
    def make_httpd(self, port: Optional[int] = None) -> ThreadingHTTPServer:
        app = self

        class Handler(ApiHandler):
            server_app = app

        class Server(ThreadingHTTPServer):
            allow_reuse_address = True
            daemon_threads = True

        self._server = Server((self.host, self.port if port is None else port),
                              Handler)
        self.port = self._server.server_address[1]
        return self._server

    @property
    def port(self) -> int:
        if not hasattr(self, "_port"):
            self._port = 0
        return self._port

    @port.setter
    def port(self, value: int) -> None:
        self._port = value

    @property
    def base_url(self) -> str:
        host = "127.0.0.1" if self.host in ("0.0.0.0", "::", "") else self.host
        return f"http://{host}:{self.port}"

    def start(self) -> "MediaApiServer":
        if self._server is None:
            self.make_httpd()
        self._thread = threading.Thread(target=self._server.serve_forever,
                                        name="omni-http", daemon=True)
        self._thread.start()
        return self

    def serve_forever(self) -> None:
        if self._server is None:
            self.make_httpd()
        self._server.serve_forever()

    def close(self) -> None:
        if self._server is not None:
            try:
                self._server.shutdown()
            except Exception:
                pass
            try:
                self._server.server_close()
            except Exception:
                pass
            self._server = None
        if self._thread is not None and self._thread.is_alive():
            self._thread.join(timeout=2.0)
        self._thread = None
        self.manager.shutdown(wait=True)


class ApiHandler(BaseHTTPRequestHandler):
    server_app: MediaApiServer
    protocol_version = "HTTP/1.1"

    # ------------------------------------------------------------------
    # Low level helpers
    # ------------------------------------------------------------------
    def log_message(self, fmt, *args):  # pragma: no cover - noise control
        if not self.server_app.quiet:
            super().log_message(fmt, *args)

    def _send_json(self, status: int, payload: Dict,
                   extra_headers: Optional[Dict[str, str]] = None) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self._security_headers()
        for key, value in (extra_headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def _security_headers(self) -> None:
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("X-Frame-Options", "SAMEORIGIN")
        self.send_header(
            "Content-Security-Policy",
            "default-src 'self'; img-src 'self' https: data:; "
            "style-src 'self'; script-src 'self'; connect-src 'self'; "
            "base-uri 'self'; form-action 'self'")

    def _read_json(self) -> Dict:
        raw = getattr(self, "_raw_body", b"") or b""
        if not raw:
            return {}
        try:
            data = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            raise ApiError(400, "invalid_json", "请求体必须是合法 JSON")
        if not isinstance(data, dict):
            raise ApiError(400, "invalid_json", "请求体必须是 JSON 对象")
        return data

    def _token(self) -> str:
        header = self.headers.get("Authorization") or ""
        if header.lower().startswith("bearer "):
            return header[7:].strip()
        query = parse_qs(urlsplit(self.path).query)
        values = query.get("token") or []
        return values[0].strip() if values else ""

    def _user(self) -> Optional[Dict]:
        return self.server_app.users.authenticate(self._token())

    def _require_user(self) -> Dict:
        user = self._user()
        if not user:
            raise ApiError(401, "unauthorized", "请先登录或使用访客身份")
        return user

    # ------------------------------------------------------------------
    # Dispatch
    # ------------------------------------------------------------------
    def do_GET(self):
        self._dispatch("GET")

    def do_HEAD(self):
        self._dispatch("GET")

    def do_POST(self):
        self._dispatch("POST")

    def do_PUT(self):
        self._dispatch("PUT")

    def do_DELETE(self):
        self._dispatch("DELETE")

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Allow", "GET, POST, PUT, DELETE, OPTIONS")
        self.send_header("Content-Length", "0")
        self.end_headers()

    def _dispatch(self, method: str) -> None:
        self._raw_body = b""
        try:
            # Read the request body up front for every body-bearing method so that
            # endpoints which do not use a body (guest/logout/pause/resume/retry)
            # never leave unread bytes on a keep-alive connection.
            if method in ("POST", "PUT", "PATCH"):
                try:
                    length = int(self.headers.get("Content-Length") or "0")
                except ValueError:
                    raise ApiError(400, "bad_request", "Content-Length 无效")
                if length > 1_000_000:
                    self.close_connection = True
                    raise ApiError(413, "payload_too_large", "请求体过大")
                if length > 0:
                    self._raw_body = self.rfile.read(length)
            self._route(method)
        except ApiError as exc:
            self._send_json(exc.status, {"error": exc.code, "message": exc.message})
        except AuthError as exc:
            self._send_json(exc.status, {"error": exc.code, "message": exc.message})
        except wechat.WeChatError as exc:
            self._send_json(exc.status, {"error": exc.code, "message": exc.message})
        except TaskError as exc:
            message = str(exc)
            status = 404 if "不存在" in message else (
                409 if ("不能" in message or "仍在" in message or "只有" in message)
                else 400)
            self._send_json(status, {"error": "task_error", "message": message})
        except MediaError as exc:
            self._send_json(400, {"error": "media_error", "message": str(exc)})
        except (BrokenPipeError, ConnectionResetError):
            pass
        except Exception as exc:  # noqa: BLE001
            if not self.server_app.quiet:
                import traceback
                traceback.print_exc()
            self._send_json(500, {"error": "internal_error",
                                  "message": f"服务器内部错误: {type(exc).__name__}"})

    def _route(self, method: str) -> None:
        parsed = urlsplit(self.path)
        path = unquote(parsed.path)
        if not path.startswith("/api/"):
            if method not in ("GET", "HEAD"):
                raise ApiError(405, "method_not_allowed", "静态资源只支持 GET")
            self._serve_static(path)
            return
        if path == "/api/health" and method == "GET":
            self._health()
            return
        if path.startswith("/api/auth/"):
            self._auth_route(method, path)
            return
        if path == "/api/wechat/status" and method == "GET":
            self._send_json(200, wechat.status())
            return
        if path == "/api/settings":
            self._settings_route(method)
            return
        if path == "/api/parse" and method == "POST":
            self._parse()
            return
        if path == "/api/tasks":
            if method == "GET":
                self._list_tasks()
                return
            if method == "POST":
                self._create_task()
                return
            raise ApiError(405, "method_not_allowed", "不支持的方法")
        match = TASK_FILE_RE.match(path)
        if match and method in ("GET", "HEAD"):
            self._serve_task_file(match.group(1), int(match.group(2)),
                                  match.group(3))
            return
        match = re.match(r"^/api/tasks/([A-Za-z0-9_-]+)(?:/(pause|resume|cancel|retry))?$",
                         path)
        if match:
            task_id, action = match.group(1), match.group(2)
            if action is None and method == "GET":
                user = self._require_user()
                data = self.server_app.manager.snapshot_task(
                    task_id, owner=user["id"], include_media=True)
                self._send_json(200, {"task": data})
                return
            if action and method == "POST":
                user = self._require_user()
                manager = self.server_app.manager
                handler = {
                    "pause": manager.pause_task,
                    "resume": manager.resume_task,
                    "cancel": manager.cancel_task,
                    "retry": manager.retry_task,
                }[action]
                handler(task_id, owner=user["id"])
                data = manager.snapshot_task(task_id, owner=user["id"],
                                             include_media=True)
                self._send_json(200, {"task": data})
                return
            raise ApiError(405, "method_not_allowed", "不支持的方法")
        raise ApiError(404, "not_found", "接口不存在")

    # ------------------------------------------------------------------
    # Routes
    # ------------------------------------------------------------------
    def _health(self) -> None:
        self._send_json(200, {
            "ok": True,
            "service": "omnimedia-extractor",
            "version": VERSION,
            "platforms": [adapter.name for adapter in self.server_app.manager.registry.adapters],
            "guest_enabled": True,
            "wechat_configured": wechat.is_configured(),
            "time": time.time(),
        })

    def _auth_route(self, method: str, path: str) -> None:
        app = self.server_app
        if path == "/api/auth/guest" and method == "POST":
            user, token = app.users.guest()
            self._send_json(200, {"token": token, "user": user})
            return
        if path == "/api/auth/register" and method == "POST":
            body = self._read_json()
            user, token = app.users.register(body.get("username", ""),
                                             body.get("password", ""))
            self._send_json(201, {"token": token, "user": user})
            return
        if path == "/api/auth/login" and method == "POST":
            body = self._read_json()
            user, token = app.users.login(body.get("username", ""),
                                          body.get("password", ""))
            self._send_json(200, {"token": token, "user": user})
            return
        if path == "/api/auth/logout" and method == "POST":
            token = self._token()
            if token:
                app.users.logout(token)
            self._send_json(200, {"ok": True})
            return
        if path == "/api/auth/me" and method == "GET":
            user = self._require_user()
            self._send_json(200, {"user": user})
            return
        if path == "/api/auth/wechat" and method == "POST":
            body = self._read_json()
            mode = body.get("mode") or "miniprogram"
            info = wechat.exchange_code(body.get("code", ""), mode)
            user, token = app.users.ensure_external_user(
                "wechat", info["external_id"],
                body.get("display_name") or "微信用户")
            self._send_json(200, {"token": token, "user": user,
                                  "provider": "wechat"})
            return
        raise ApiError(404, "not_found", "接口不存在")

    def _settings_route(self, method: str) -> None:
        user = self._require_user()
        if method == "GET":
            self._send_json(200, {"settings": self.server_app.users.get_settings(user["id"])})
            return
        if method in ("PUT", "POST"):
            patch = self._read_json()
            settings = self.server_app.users.update_settings(user["id"], patch)
            self._send_json(200, {"settings": settings})
            return
        raise ApiError(405, "method_not_allowed", "不支持的方法")

    def _parse(self) -> None:
        user = self._require_user()
        app = self.server_app
        app.rate_limiter.check(user["id"])
        body = self._read_json()
        raw = body.get("url") or body.get("text") or ""
        if not isinstance(raw, str) or not raw.strip():
            raise ApiError(400, "missing_url", "请粘贴抖音、B 站或任意公开分享链接")
        try:
            url = extract_first_url(raw)
        except MediaError:
            raise ApiError(400, "missing_url", "没有找到有效的 http(s) 链接")
        registry = app.manager.registry
        if registry.is_account_url(url):
            try:
                platform = registry.detect_platform(url)
            except MediaError:
                platform = ""
            self._send_json(200, {
                "account": True,
                "platform": platform,
                "item": None,
                "message": "这是账号主页链接：请直接创建批量任务，服务端会分页读取并去重。",
            })
            return
        item = registry.extract(raw, log=lambda _m: None)
        self._send_json(200, {"account": False, "item": item.to_dict()})

    def _list_tasks(self) -> None:
        user = self._require_user()
        tasks = self.server_app.manager.snapshot_tasks(
            user["id"], include_media=False)
        self._send_json(200, {"tasks": tasks, "count": len(tasks)})

    def _create_task(self) -> None:
        user = self._require_user()
        app = self.server_app
        app.rate_limiter.check(user["id"])
        body = self._read_json()
        urls = body.get("urls")
        if urls is None:
            urls = body.get("text") or body.get("url")
        if not urls:
            raise ApiError(400, "missing_url", "请提供至少一个链接")
        try:
            normalized = normalize_urls(urls)
        except MediaError as exc:
            raise ApiError(400, "missing_url", str(exc))
        settings = app.users.get_settings(user["id"])
        options = {
            "concurrency": settings["concurrency"],
            "account_max_pages": settings["account_max_pages"],
            "download_images": settings["download_images"],
            "download_video": settings["download_video"],
            "download_audio": settings["download_audio"],
        }
        body_options = body.get("options")
        if isinstance(body_options, dict):
            for key, value in body_options.items():
                if value is not None:
                    options[key] = value
        task, duplicate = app.manager.create_task(user["id"], normalized, options)
        snapshot = app.manager.snapshot_task(task.id, user["id"], include_media=True)
        self._send_json(200 if duplicate else 201, {
            "task": snapshot, "duplicate": duplicate,
        })

    # ------------------------------------------------------------------
    # Files (from finished task items) with Range support
    # ------------------------------------------------------------------
    def _serve_task_file(self, task_id: str, item_index: int, filename: str) -> None:
        user = self._require_user()
        manager = self.server_app.manager
        task = manager.get_task(task_id, owner=user["id"])
        if item_index < 0 or item_index >= len(task.items):
            raise ApiError(404, "not_found", "文件不存在")
        item = task.items[item_index]
        known = any(f.name == filename and f.done for f in item.files)
        if not known:
            raise ApiError(404, "not_found", "文件不存在或尚未下载完成")
        try:
            path = manager.file_path(task_id, item_index, filename)
        except TaskError as exc:
            raise ApiError(400, "invalid_path", str(exc))
        base = manager.task_dir(task_id).resolve()
        resolved = path.resolve()
        if base not in resolved.parents or not resolved.is_file():
            raise ApiError(404, "not_found", "文件不存在")
        self._send_file_with_range(resolved, filename)

    def _send_file_with_range(self, path: Path, download_name: str) -> None:
        size = path.stat().st_size
        mime = mimetypes.guess_type(str(path))[0] or "application/octet-stream"
        start, end = 0, size - 1
        partial = False
        range_header = self.headers.get("Range")
        if range_header and range_header.startswith("bytes=") and size > 0:
            spec = range_header[6:].split(",")[0].strip()
            match = re.match(r"^(\d*)-(\d*)$", spec)
            if match and (match.group(1) or match.group(2)):
                if match.group(1):
                    start = int(match.group(1))
                    end = int(match.group(2)) if match.group(2) else size - 1
                else:
                    length = int(match.group(2))
                    start = max(0, size - length)
                    end = size - 1
                if start >= size or start > end:
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{size}")
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                end = min(end, size - 1)
                partial = True
        length = 0 if size == 0 else end - start + 1
        self.send_response(206 if partial else 200)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(length))
        self.send_header("Accept-Ranges", "bytes")
        if partial:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.send_header(
            "Content-Disposition",
            f"attachment; filename*=UTF-8''{quote(download_name)}")
        self.send_header("Cache-Control", "private, max-age=60")
        self._security_headers()
        self.end_headers()
        if self.command == "HEAD" or length <= 0:
            return
        with path.open("rb") as handle:
            handle.seek(start)
            remaining = length
            try:
                while remaining > 0:
                    chunk = handle.read(min(65536, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
            except (BrokenPipeError, ConnectionResetError):
                pass

    # ------------------------------------------------------------------
    # Static web app
    # ------------------------------------------------------------------
    def _serve_static(self, path: str) -> None:
        web_dir = self.server_app.web_dir.resolve()
        if path in ("", "/"):
            target = web_dir / "index.html"
        else:
            relative = path.lstrip("/")
            target = (web_dir / relative).resolve()
            if web_dir not in target.parents and target != web_dir:
                raise ApiError(404, "not_found", "资源不存在")
            if target.is_dir():
                target = target / "index.html"
            if not target.is_file() and "." not in Path(relative).name:
                target = web_dir / "index.html"
        if not target.is_file():
            if path == "/favicon.ico":
                self.send_response(204)
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            raise ApiError(404, "not_found", "资源不存在")
        data = target.read_bytes()
        mime = mimetypes.guess_type(str(target))[0] or "application/octet-stream"
        if mime.startswith("text/") or mime in ("application/javascript", "application/json"):
            mime += "; charset=utf-8"
        self.send_response(200)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-cache")
        self._security_headers()
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)


def create_server(host: str = "127.0.0.1", port: int = 0,
                  data_dir: str | os.PathLike = "data/server",
                  registry: Optional[PlatformRegistry] = None,
                  web_dir: Optional[str | os.PathLike] = None,
                  rate_limit_per_minute: int = 60,
                  auto_start: bool = True, quiet: bool = True) -> MediaApiServer:
    """Create a MediaApiServer bound to a port (0 picks a free port)."""
    app = MediaApiServer(host=host, port=port, data_dir=data_dir,
                         registry=registry, web_dir=web_dir,
                         rate_limit_per_minute=rate_limit_per_minute,
                         auto_start=auto_start, quiet=quiet)
    app.make_httpd(port)
    return app


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="OmniMedia 6.0 后端 API 与网页版")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--data-dir", default="data/server")
    parser.add_argument("--web-dir", default=str(Path(__file__).resolve().parents[1] / "web"))
    parser.add_argument("--rate-limit", type=int, default=60)
    args = parser.parse_args(argv)
    app = create_server(args.host, args.port, args.data_dir, web_dir=args.web_dir,
                        rate_limit_per_minute=args.rate_limit, quiet=False)
    print(f"OmniMedia 6.0 服务已启动: {app.base_url}")
    print(f"网页版: {app.base_url}/  (微信内入口: {app.base_url}/?from=wechat)")
    print("按 Ctrl+C 停止")
    try:
        app.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        app.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
