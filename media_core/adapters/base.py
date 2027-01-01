# -*- coding: utf-8 -*-
"""平台适配器基类与公共错误类型。"""

from __future__ import annotations

from abc import ABC, abstractmethod
from typing import Optional

from ..models import ContentPage, MediaItem
from ..network import HttpClient


class MediaError(Exception):
    """可直接展示给用户的业务错误。"""


class PlatformAdapter(ABC):
    name = ""

    @abstractmethod
    def matches(self, url: str) -> bool:
        ...

    def is_account_url(self, url: str) -> bool:
        return False

    @abstractmethod
    def extract(self, raw_text: str, client: HttpClient, log=None) -> MediaItem:
        ...

    def list_account(self, url: str, client: HttpClient, cursor: Optional[str] = None,
                     limit: int = 20, log=None) -> ContentPage:
        raise MediaError("该平台暂不支持账号批量提取")
