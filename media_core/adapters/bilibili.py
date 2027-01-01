# -*- coding: utf-8 -*-
"""Bilibili 公开视频适配器：基础信息、公开码流与 UP 主投稿分页。"""

from __future__ import annotations

import re
from typing import Dict, List, Optional

from ..models import ContentPage, MediaItem, KIND_VIDEO, PLATFORM_BILIBILI
from ..network import FetchError, HttpClient, UA_DESKTOP
from .base import MediaError, PlatformAdapter
from .douyin import extract_first_url

BV_RE = re.compile(r"(BV[0-9A-Za-z]{10})")
AV_RE = re.compile(r"(?:/video/av|^av)(\d+)|(?:\bav)(\d+)", re.I)


def _https(url: str) -> str:
    if isinstance(url, str) and url.startswith("//"):
        return "https:" + url
    return url or ""


def _parse_length_ms(value) -> int:
    if isinstance(value, (int, float)):
        return int(value * 1000) if value < 10 ** 6 else int(value)
    if isinstance(value, str) and ":" in value:
        total = 0
        for part in value.split(":"):
            try:
                total = total * 60 + int(part)
            except ValueError:
                return 0
        return total * 1000
    return 0


class BilibiliAdapter(PlatformAdapter):
    name = PLATFORM_BILIBILI

    def __init__(self, config: Optional[Dict[str, str]] = None):
        cfg = config or {}
        self.api_base = cfg.get("api_base", "https://api.bilibili.com").rstrip("/")
        self.web_base = cfg.get("web_base", "https://www.bilibili.com").rstrip("/")
        # 规范化分享链接始终使用 B 站正式域名，确保外部模型与平台识别一致；
        # web_base 仅用于构建 API Referer，可在测试中指向本地 Mock。
        self.canonical_web = "https://www.bilibili.com"
        self.space_base = cfg.get("space_base", "https://space.bilibili.com").rstrip("/")
        self.play_qn = int(cfg.get("play_qn", "64"))

    def matches(self, url: str) -> bool:
        low = (url or "").lower()
        return any(host in low for host in (
            "bilibili.com", "b23.tv", "bili2233.cn"))

    def is_account_url(self, url: str) -> bool:
        return bool(re.search(r"space\.bilibili\.com/\d+", url or ""))

    def _headers(self, referer: Optional[str] = None) -> Dict[str, str]:
        return {
            "User-Agent": UA_DESKTOP,
            "Referer": referer or (self.web_base + "/"),
            "Origin": self.web_base,
        }

    def _resolve_id(self, raw_text: str, client: HttpClient) -> Dict[str, str]:
        url = extract_first_url(raw_text)
        text = url
        if not BV_RE.search(text) and not AV_RE.search(text):
            try:
                resp = client.request("GET", url, headers={"User-Agent": UA_DESKTOP},
                                      retries=2, allow_status=True)
                text = f"{resp.url} {resp.text[:4096]}"
            except FetchError as exc:
                raise MediaError(f"B 站短链接解析失败: {exc}") from exc
        bv = BV_RE.search(text)
        if bv:
            return {"bvid": bv.group(1), "url": url}
        av = AV_RE.search(text)
        if av:
            aid = av.group(1) or av.group(2)
            return {"aid": aid, "url": url}
        raise MediaError("无法从链接中解析 B 站 BV/av 号")

    def extract(self, raw_text: str, client: HttpClient, log=None) -> MediaItem:
        if self.is_account_url(extract_first_url(raw_text)):
            raise MediaError("这是 B 站账号主页链接，请使用账号批量提取")
        ident = self._resolve_id(raw_text, client)
        params = {"bvid": ident["bvid"]} if "bvid" in ident else {"aid": ident["aid"]}
        if log:
            log(f"读取 B 站视频信息: {params}")
        try:
            data = client.get_json(self.api_base + "/x/web-interface/view",
                                   params=params, headers=self._headers(), retries=2)
        except FetchError as exc:
            raise MediaError(f"B 站视频信息请求失败: {exc}") from exc
        if not isinstance(data, dict):
            raise MediaError("B 站视频信息返回格式异常")
        code = data.get("code")
        if code != 0:
            raise MediaError(f"B 站视频不可访问 (code={code}): {data.get('message', '')}")
        info = data.get("data") or {}
        if not isinstance(info, dict):
            raise MediaError("B 站视频信息为空")
        bvid = str(info.get("bvid") or params.get("bvid") or "")
        if not bvid:
            raise MediaError("B 站返回缺少 bvid")
        owner = info.get("owner") if isinstance(info.get("owner"), dict) else {}
        author = str(owner.get("name") or "")
        author_id = str(owner.get("mid") or "")
        title = str(info.get("title") or f"bilibili_{bvid}")
        desc = str(info.get("desc") or "")
        cover = _https(str(info.get("pic") or ""))
        duration_ms = int(info.get("duration") or 0) * 1000
        pages = info.get("pages") if isinstance(info.get("pages"), list) else []
        first_page = pages[0] if pages and isinstance(pages[0], dict) else {}
        cid = first_page.get("cid") or info.get("cid")
        page_duration = first_page.get("duration")
        if isinstance(page_duration, (int, float)) and page_duration > 0:
            duration_ms = int(page_duration) * 1000
        stat_obj = info.get("stat") if isinstance(info.get("stat"), dict) else {}
        stats = {k: stat_obj.get(k) for k in
                 ("view", "danmaku", "reply", "favorite", "coin", "share", "like")
                 if isinstance(stat_obj.get(k), (int, float))}
        video_urls: List[str] = []
        audio_urls: List[str] = []
        stream_error = ""
        if cid:
            try:
                play_params = {
                    "bvid": bvid,
                    "cid": cid,
                    "qn": self.play_qn,
                    "fnval": 16,
                    "fourk": 1,
                    "platform": "html5",
                    "high_quality": 1,
                }
                play = client.get_json(self.api_base + "/x/player/playurl",
                                       params=play_params, headers=self._headers(),
                                       retries=2)
                if isinstance(play, dict) and play.get("code") == 0:
                    pdata = play.get("data") or {}
                    dash = pdata.get("dash") if isinstance(pdata, dict) else None
                    if isinstance(dash, dict):
                        videos = dash.get("video") if isinstance(dash.get("video"), list) else []
                        audios = dash.get("audio") if isinstance(dash.get("audio"), list) else []
                        chosen = self._choose_video(videos)
                        if chosen:
                            for key in ("baseUrl", "base_url"):
                                if chosen.get(key):
                                    video_urls.append(chosen[key])
                            for key in ("backupUrl", "backup_url"):
                                if isinstance(chosen.get(key), list):
                                    video_urls.extend(chosen[key])
                        audio = self._choose_audio(audios)
                        if audio:
                            for key in ("baseUrl", "base_url"):
                                if audio.get(key):
                                    audio_urls.append(audio[key])
                            for key in ("backupUrl", "backup_url"):
                                if isinstance(audio.get(key), list):
                                    audio_urls.extend(audio[key])
                    durl = pdata.get("durl") if isinstance(pdata, dict) else None
                    if not video_urls and isinstance(durl, list):
                        for seg in durl:
                            if isinstance(seg, dict) and seg.get("url"):
                                video_urls.append(seg["url"])
                else:
                    stream_error = f"playurl code={play.get('code') if isinstance(play, dict) else '?'}"
            except FetchError as exc:
                stream_error = str(exc)
        else:
            stream_error = "缺少 cid"
        # 去重并去掉空值
        video_urls = list(dict.fromkeys(u for u in video_urls if u))
        audio_urls = list(dict.fromkeys(u for u in audio_urls if u))
        page_list = []
        for idx, page in enumerate(pages):
            if isinstance(page, dict):
                page_list.append({
                    "cid": page.get("cid"),
                    "page": page.get("page", idx + 1),
                    "part": page.get("part", ""),
                    "duration": page.get("duration", 0),
                })
        source_url = f"{self.canonical_web}/video/{bvid}"
        extra = {
            "bvid": bvid,
            "aid": info.get("aid"),
            "cid": cid,
            "desc": desc,
            "pages": page_list,
            # 下载媒体时使用正式站 Referer；API 请求仍走 web_base（测试可指向 Mock）
            "download_headers": self._headers(f"{self.canonical_web}/"),
        }
        if stream_error:
            extra["stream_error"] = stream_error
        if log:
            suffix = f"（公开码流不可用: {stream_error}）" if stream_error else ""
            log(f"B 站视频 {bvid} {title}{suffix}")
        return MediaItem(
            id=bvid,
            platform=PLATFORM_BILIBILI,
            kind=KIND_VIDEO,
            title=title,
            author=author,
            author_id=author_id,
            source_url=source_url,
            cover_url=cover,
            video_urls=video_urls,
            audio_urls=audio_urls,
            duration_ms=duration_ms,
            stats=stats,
            extra=extra,
        )

    @staticmethod
    def _choose_video(videos: List[dict]):
        if not videos:
            return None
        # 优先 H.264 (codecid=7)，兼容性最好；否则选带宽最高。
        h264 = [v for v in videos if isinstance(v, dict) and v.get("codecid") == 7]
        pool = h264 or [v for v in videos if isinstance(v, dict)]
        if not pool:
            return None
        return max(pool, key=lambda v: v.get("bandwidth") or 0)

    @staticmethod
    def _choose_audio(audios: List[dict]):
        pool = [a for a in audios if isinstance(a, dict)]
        if not pool:
            return None
        return max(pool, key=lambda a: a.get("bandwidth") or 0)

    @staticmethod
    def parse_mid(url: str) -> str:
        match = re.search(r"space\.bilibili\.com/(\d+)", url or "")
        return match.group(1) if match else ""

    def list_account(self, url: str, client: HttpClient, cursor: Optional[str] = None,
                     limit: int = 20, log=None) -> ContentPage:
        mid = self.parse_mid(url)
        if not mid:
            raise MediaError("无法从链接中解析 B 站 UP 主 mid")
        try:
            page = max(1, int(cursor or "1"))
        except ValueError:
            page = 1
        ps = max(1, min(int(limit), 50))
        params = {"mid": mid, "ps": ps, "pn": page, "order": "pubdate"}
        if log:
            log(f"读取 B 站 UP 主投稿: mid={mid} page={page}")
        try:
            data = client.get_json(self.api_base + "/x/space/arc/search",
                                   params=params,
                                   headers=self._headers(f"{self.space_base}/{mid}"),
                                   retries=2)
        except FetchError as exc:
            raise MediaError(f"B 站 UP 主投稿请求失败: {exc}") from exc
        if not isinstance(data, dict):
            raise MediaError("B 站 UP 主投稿返回格式异常")
        code = data.get("code")
        if code != 0:
            raise MediaError(f"B 站 UP 主投稿公开接口不可用 (code={code}): {data.get('message', '')}")
        payload = data.get("data") or {}
        listing = payload.get("list") if isinstance(payload, dict) else {}
        vlist = listing.get("vlist") if isinstance(listing, dict) else []
        page_info = payload.get("page") if isinstance(payload.get("page"), dict) else {}
        items: List[MediaItem] = []
        seen = set()
        for row in vlist or []:
            if not isinstance(row, dict):
                continue
            bvid = str(row.get("bvid") or "")
            if not bvid or bvid in seen:
                continue
            seen.add(bvid)
            title = str(row.get("title") or f"bilibili_{bvid}")
            author = str(row.get("author") or row.get("name") or "")
            author_id = str(row.get("mid") or mid)
            cover = _https(str(row.get("pic") or ""))
            duration_ms = _parse_length_ms(row.get("duration") or row.get("length") or 0)
            stats = {}
            for k in ("play", "video_review", "comment", "favorites"):
                if isinstance(row.get(k), (int, float)):
                    stats[k] = row.get(k)
            items.append(MediaItem(
                id=bvid,
                platform=PLATFORM_BILIBILI,
                kind=KIND_VIDEO,
                title=title,
                author=author,
                author_id=author_id,
                source_url=f"{self.canonical_web}/video/{bvid}",
                cover_url=cover,
                duration_ms=duration_ms,
                stats=stats,
                extra={"needs_extract": True, "aid": row.get("aid"),
                       "download_headers": self._headers(f"{self.canonical_web}/")},
            ))
        count = page_info.get("count")
        total_hint = int(count) if isinstance(count, (int, float)) else None
        has_more = bool(vlist) and (len(vlist) >= ps)
        if total_hint is not None:
            has_more = page * ps < total_hint
        next_cursor = str(page + 1) if has_more else None
        return ContentPage(items=items, next_cursor=next_cursor, has_more=has_more,
                           total_hint=total_hint)
