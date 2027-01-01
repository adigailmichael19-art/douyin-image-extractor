# -*- coding: utf-8 -*-
"""本地账号 / 访客鉴权与用户设置（标准库实现，不依赖数据库）。"""

from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import secrets
import threading
import time
from pathlib import Path
from typing import Dict, Optional, Tuple


DEFAULT_SETTINGS = {
    "concurrency": 2,
    "account_max_pages": 3,
    "download_images": True,
    "download_video": True,
    "download_audio": True,
}

USERNAME_RE = re.compile(r"^[A-Za-z0-9_]{3,24}$")
PBKDF2_ROUNDS = 120000


class AuthError(Exception):
    def __init__(self, message: str, status: int = 400, code: str = "auth_error"):
        super().__init__(message)
        self.message = message
        self.status = status
        self.code = code


def _hash_password(password: str, salt: bytes) -> str:
    return hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt,
                               PBKDF2_ROUNDS).hex()


def sanitize_settings(raw: Dict) -> Dict:
    merged = dict(DEFAULT_SETTINGS)
    if isinstance(raw, dict):
        for key in DEFAULT_SETTINGS:
            if key in raw and raw[key] is not None:
                merged[key] = raw[key]
    try:
        merged["concurrency"] = max(1, min(6, int(merged["concurrency"])))
    except (TypeError, ValueError):
        merged["concurrency"] = DEFAULT_SETTINGS["concurrency"]
    try:
        merged["account_max_pages"] = max(1, min(10, int(merged["account_max_pages"])))
    except (TypeError, ValueError):
        merged["account_max_pages"] = DEFAULT_SETTINGS["account_max_pages"]
    for key in ("download_images", "download_video", "download_audio"):
        merged[key] = bool(merged[key])
    return merged


class UserStore:
    """文件持久化的本地账号库；会话令牌只保存在进程内存中。"""

    def __init__(self, path: Optional[str | os.PathLike] = None):
        self.path = Path(path) if path else None
        self._lock = threading.RLock()
        self._users: Dict[str, Dict] = {}
        self._sessions: Dict[str, str] = {}
        self._load()

    def _load(self) -> None:
        if not self.path or not self.path.exists():
            return
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            return
        users = data.get("users", {})
        if isinstance(users, dict):
            self._users = users

    def _save_locked(self) -> None:
        if not self.path:
            return
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix(".json.tmp")
        tmp.write_text(json.dumps({"version": 1, "users": self._users},
                                  ensure_ascii=False, indent=1), encoding="utf-8")
        os.replace(tmp, self.path)

    # ------------------------------------------------------------------
    # Accounts
    # ------------------------------------------------------------------
    def register(self, username: str, password: str) -> Tuple[Dict, str]:
        username = (username or "").strip()
        if not USERNAME_RE.match(username):
            raise AuthError("用户名需为 3-24 位字母、数字或下划线", 400, "invalid_username")
        if not isinstance(password, str) or len(password) < 6 or len(password) > 128:
            raise AuthError("密码长度需为 6-128 位", 400, "invalid_password")
        with self._lock:
            if username.lower() in self._users:
                raise AuthError("用户名已存在", 409, "username_taken")
            salt = secrets.token_bytes(16)
            user_id = "u_" + secrets.token_hex(8)
            user = {
                "id": user_id,
                "username": username,
                "display_name": username,
                "kind": "local",
                "salt": salt.hex(),
                "password_hash": _hash_password(password, salt),
                "settings": dict(DEFAULT_SETTINGS),
                "created_at": time.time(),
            }
            self._users[username.lower()] = user
            self._save_locked()
            return self._public_user(user), self._issue_locked(user_id)

    def login(self, username: str, password: str) -> Tuple[Dict, str]:
        username = (username or "").strip().lower()
        with self._lock:
            user = self._users.get(username)
            if not user or user.get("kind") != "local":
                raise AuthError("用户名或密码错误", 401, "invalid_credentials")
            salt = bytes.fromhex(user.get("salt", ""))
            expected = user.get("password_hash", "")
            actual = _hash_password(password or "", salt)
            if not hmac.compare_digest(expected, actual):
                raise AuthError("用户名或密码错误", 401, "invalid_credentials")
            return self._public_user(user), self._issue_locked(user["id"])

    def guest(self) -> Tuple[Dict, str]:
        with self._lock:
            user_id = "g_" + secrets.token_hex(8)
            user = {
                "id": user_id,
                "username": "访客_" + user_id[-4:],
                "display_name": "访客",
                "kind": "guest",
                "settings": dict(DEFAULT_SETTINGS),
                "created_at": time.time(),
            }
            self._users[user_id] = user
            self._save_locked()
            return self._public_user(user), self._issue_locked(user_id)

    def ensure_external_user(self, provider: str, external_id: str,
                             display_name: str = "") -> Tuple[Dict, str]:
        """Create or reuse an account bound to an external provider identity."""
        key = f"{provider}:{external_id}"
        with self._lock:
            for user in self._users.values():
                if user.get("external_key") == key:
                    return self._public_user(user), self._issue_locked(user["id"])
            user_id = "x_" + secrets.token_hex(8)
            user = {
                "id": user_id,
                "username": display_name or f"{provider}_{external_id[-6:]}",
                "display_name": display_name or f"{provider} 用户",
                "kind": provider,
                "external_key": key,
                "settings": dict(DEFAULT_SETTINGS),
                "created_at": time.time(),
            }
            self._users[user_id] = user
            self._save_locked()
            return self._public_user(user), self._issue_locked(user_id)

    def logout(self, token: str) -> None:
        with self._lock:
            self._sessions.pop(token, None)

    def _issue_locked(self, user_id: str) -> str:
        token = secrets.token_urlsafe(32)
        self._sessions[token] = user_id
        return token

    def _find_user(self, user_id: str) -> Optional[Dict]:
        if user_id in self._users:
            return self._users[user_id]
        for user in self._users.values():
            if user.get("id") == user_id:
                return user
        return None

    def authenticate(self, token: Optional[str]) -> Optional[Dict]:
        if not token:
            return None
        with self._lock:
            user_id = self._sessions.get(token)
            if not user_id:
                return None
            user = self._find_user(user_id)
            return self._public_user(user) if user else None

    def _public_user(self, user: Dict) -> Dict:
        return {
            "id": user["id"],
            "username": user["username"],
            "display_name": user.get("display_name", user["username"]),
            "kind": user.get("kind", "local"),
            "guest": user.get("kind") == "guest",
        }

    # ------------------------------------------------------------------
    # Settings
    # ------------------------------------------------------------------
    def get_settings(self, user_id: str) -> Dict:
        with self._lock:
            user = self._find_user(user_id)
            if not user:
                raise AuthError("未登录", 401, "unauthorized")
            settings = sanitize_settings(user.get("settings", {}))
            user["settings"] = settings
            return dict(settings)

    def update_settings(self, user_id: str, patch: Dict) -> Dict:
        with self._lock:
            user = self._find_user(user_id)
            if not user:
                raise AuthError("未登录", 401, "unauthorized")
            merged = dict(sanitize_settings(user.get("settings", {})))
            merged.update(sanitize_settings({**merged, **(patch or {})}))
            user["settings"] = merged
            self._save_locked()
            return dict(merged)
