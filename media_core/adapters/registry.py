# -*- coding: utf-8 -*-
"""平台注册表：页面与任务层只通过它访问平台适配器。"""

from __future__ import annotations

from typing import Dict, List, Optional

from ..models import ContentPage, MediaItem
from ..network import HttpClient
from .base import MediaError, PlatformAdapter
from .bilibili import BilibiliAdapter
from .douyin import DouyinAdapter, extract_first_url
from .generic import GenericAdapter


class PlatformRegistry:
    def __init__(self, adapters: Optional[List[PlatformAdapter]] = None,
                 client: Optional[HttpClient] = None,
                 config: Optional[Dict[str, Dict[str, str]]] = None):
        cfg = config or {}
        self.adapters: List[PlatformAdapter] = adapters or [
            DouyinAdapter(cfg.get("douyin")),
            BilibiliAdapter(cfg.get("bilibili")),
            GenericAdapter(cfg.get("generic")),
        ]
        self.client = client or HttpClient()

    def adapter_for(self, url: str) -> PlatformAdapter:
        for adapter in self.adapters:
            if adapter.matches(url):
                return adapter
        raise MediaError("仅支持 http(s) 分享链接")

    def detect_platform(self, url: str) -> str:
        return self.adapter_for(url).name

    def is_account_url(self, url: str) -> bool:
        try:
            return self.adapter_for(url).is_account_url(url)
        except MediaError:
            return False

    def extract(self, raw_text: str, log=None) -> MediaItem:
        url = extract_first_url(raw_text)
        adapter = self.adapter_for(url)
        return adapter.extract(raw_text, self.client, log)

    def list_account(self, url: str, cursor: Optional[str] = None,
                     limit: int = 20, log=None) -> ContentPage:
        url = extract_first_url(url)
        adapter = self.adapter_for(url)
        return adapter.list_account(url, self.client, cursor=cursor, limit=limit, log=log)
