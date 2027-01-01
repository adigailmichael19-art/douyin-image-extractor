# -*- coding: utf-8 -*-
"""统一媒体内容模型：Android / Python / 网页版共享同一组字段语义。"""

from __future__ import annotations

import time
import uuid
from dataclasses import dataclass, field, asdict
from typing import Any, Dict, List, Optional


PLATFORM_DOUYIN = "douyin"
PLATFORM_BILIBILI = "bilibili"

KIND_NOTE = "note"
KIND_VIDEO = "video"
KIND_AUDIO = "audio"
KIND_TEXT = "text"

TASK_QUEUED = "queued"
TASK_RUNNING = "running"
TASK_PAUSED = "paused"
TASK_COMPLETED = "completed"
TASK_FAILED = "failed"
TASK_CANCELLED = "cancelled"
TASK_TERMINAL = {TASK_COMPLETED, TASK_FAILED, TASK_CANCELLED}

ITEM_QUEUED = "queued"
ITEM_RUNNING = "running"
ITEM_DOWNLOADING = "downloading"
ITEM_COMPLETED = "completed"
ITEM_FAILED = "failed"
ITEM_SKIPPED = "skipped"


@dataclass
class MediaItem:
    """跨平台统一内容项。

    字段命名与 Android `ContentItem.toJson()` / `info.json` 保持一致（snake_case）。
    """

    id: str
    platform: str
    kind: str = KIND_VIDEO
    title: str = ""
    author: str = ""
    author_id: str = ""
    source_url: str = ""
    cover_url: str = ""
    image_urls: List[str] = field(default_factory=list)
    image_candidates: List[List[str]] = field(default_factory=list)
    video_urls: List[str] = field(default_factory=list)
    audio_urls: List[str] = field(default_factory=list)
    music_title: str = ""
    music_author: str = ""
    duration_ms: int = 0
    stats: Dict[str, Any] = field(default_factory=dict)
    extra: Dict[str, Any] = field(default_factory=dict)

    def __post_init__(self) -> None:
        if not self.image_candidates and self.image_urls:
            self.image_candidates = [[u] for u in self.image_urls]
        if not self.image_urls and self.image_candidates:
            self.image_urls = [c[0] for c in self.image_candidates if c]
        if not self.title:
            self.title = f"{self.platform}_{self.id}"
        if not self.cover_url:
            if self.image_urls:
                self.cover_url = self.image_urls[0]
            elif self.extra.get("cover_url"):
                self.cover_url = str(self.extra["cover_url"])

    def to_dict(self) -> Dict[str, Any]:
        return asdict(self)

    @classmethod
    def from_dict(cls, data: Dict[str, Any]) -> "MediaItem":
        known = {f for f in cls.__dataclass_fields__}  # type: ignore[attr-defined]
        payload = {k: v for k, v in (data or {}).items() if k in known}
        payload.setdefault("id", "")
        payload.setdefault("platform", PLATFORM_DOUYIN)
        return cls(**payload)

    @property
    def dedupe_key(self) -> str:
        return f"{self.platform}:{self.id}"


@dataclass
class ContentPage:
    items: List[MediaItem] = field(default_factory=list)
    next_cursor: Optional[str] = None
    has_more: bool = False
    total_hint: Optional[int] = None

    def to_dict(self) -> Dict[str, Any]:
        return {
            "items": [i.to_dict() for i in self.items],
            "next_cursor": self.next_cursor,
            "has_more": self.has_more,
            "total_hint": self.total_hint,
        }


@dataclass
class TaskFile:
    kind: str
    name: str
    url: str
    size: int = 0
    downloaded: int = 0
    done: bool = False
    error: str = ""

    def to_dict(self) -> Dict[str, Any]:
        return asdict(self)


@dataclass
class TaskItem:
    index: int
    source_url: str
    platform: str = ""
    item_id: str = ""
    kind: str = ""
    title: str = ""
    author: str = ""
    status: str = ITEM_QUEUED
    progress: float = 0.0
    error: str = ""
    message: str = ""
    files: List[TaskFile] = field(default_factory=list)
    media: Dict[str, Any] = field(default_factory=dict)

    def to_dict(self) -> Dict[str, Any]:
        data = asdict(self)
        data["files"] = [f.to_dict() if isinstance(f, TaskFile) else f for f in self.files]
        return data

    @classmethod
    def from_dict(cls, data: Dict[str, Any]) -> "TaskItem":
        files = [TaskFile(**f) for f in data.get("files", [])]
        payload = {k: v for k, v in data.items() if k != "files"}
        return cls(files=files, **payload)


@dataclass
class Task:
    id: str
    owner: str
    urls: List[str]
    options: Dict[str, Any] = field(default_factory=dict)
    status: str = TASK_QUEUED
    progress: float = 0.0
    message: str = ""
    error: str = ""
    logs: List[str] = field(default_factory=list)
    items: List[TaskItem] = field(default_factory=list)
    fingerprint: str = ""
    created_at: float = field(default_factory=time.time)
    updated_at: float = field(default_factory=time.time)

    @classmethod
    def new(cls, owner: str, urls: List[str], options: Dict[str, Any], fingerprint: str) -> "Task":
        return cls(
            id=uuid.uuid4().hex[:12],
            owner=owner,
            urls=list(urls),
            options=dict(options),
            fingerprint=fingerprint,
        )

    def add_log(self, message: str) -> None:
        stamp = time.strftime("%H:%M:%S")
        self.logs.append(f"[{stamp}] {message}")
        if len(self.logs) > 200:
            self.logs = self.logs[-200:]
        self.updated_at = time.time()

    def to_dict(self, include_media: bool = True) -> Dict[str, Any]:
        data = {
            "id": self.id,
            "owner": self.owner,
            "urls": self.urls,
            "options": self.options,
            "status": self.status,
            "progress": round(self.progress, 4),
            "message": self.message,
            "error": self.error,
            "logs": self.logs,
            "fingerprint": self.fingerprint,
            "created_at": self.created_at,
            "updated_at": self.updated_at,
            "items": [],
        }
        for item in self.items:
            row = item.to_dict()
            if not include_media:
                row["media"] = {}
            data["items"].append(row)
        return data

    @classmethod
    def from_dict(cls, data: Dict[str, Any]) -> "Task":
        payload = {k: v for k, v in data.items() if k != "items"}
        items = [TaskItem.from_dict(i) for i in data.get("items", [])]
        return cls(items=items, **payload)


def now_iso() -> str:
    return time.strftime("%Y-%m-%dT%H:%M:%S%z")
