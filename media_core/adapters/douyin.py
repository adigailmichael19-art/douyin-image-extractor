# -*- coding: utf-8 -*-
"""抖音平台适配器：图文 / 视频 / 音乐原声 / 账号作品分页。"""

from __future__ import annotations

import json
import re
import time
from typing import Dict, List, Optional
from urllib.parse import unquote

from ..models import (ContentPage, MediaItem, KIND_NOTE, KIND_VIDEO, PLATFORM_DOUYIN)
from ..network import FetchError, HttpClient, UA_MOBILE, UA_DESKTOP
from .base import MediaError, PlatformAdapter

URL_RE = re.compile(r"https?://[^\s，。；、“”‘’）)】]+")
ID_RE = re.compile(r"(?:/note/|/video/|/slides/|modal_id=|aweme_id=)(\d{10,})")
ROUTER_RE = re.compile(r"window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*;?\s*</script>", re.S)
RENDER_RE = re.compile(r'id="RENDER_DATA"[^>]*>(.*?)</script>', re.S)
ANTIBOT_MARKERS = ("acrawler", "captcha", "验证码", "安全验证", "访问过于频繁", "滑块")

DEFAULT_TTWID_BODY = (
    '{"region":"cn","aid":1768,"needFid":false,"service":"www.ixigua.com",'
    '"migrate_info":{"ticket":"","source":"node"},"cbUrlProtocol":"https",'
    '"union":true}'
)


def extract_first_url(text: str) -> str:
    match = URL_RE.search((text or "").strip())
    if not match:
        raise MediaError("内容中没有找到 http(s) 链接")
    return match.group(0)


def parse_embedded_json(html: str):
    match = ROUTER_RE.search(html or "")
    if match:
        try:
            return json.loads(match.group(1))
        except json.JSONDecodeError:
            pass
    match = RENDER_RE.search(html or "")
    if match:
        try:
            return json.loads(unquote(match.group(1)))
        except (json.JSONDecodeError, ValueError):
            pass
    return None


def find_aweme_obj(node):
    if isinstance(node, dict):
        if node.get("images") is not None or ("video" in node and "desc" in node):
            return node
        loader = node.get("loaderData")
        if isinstance(loader, dict):
            for page in loader.values():
                if isinstance(page, dict):
                    info = page.get("videoInfoRes")
                    if isinstance(info, dict):
                        items = info.get("item_list")
                        if isinstance(items, list):
                            for item in items:
                                if isinstance(item, dict) and ("images" in item or "video" in item):
                                    return item
        for value in node.values():
            found = find_aweme_obj(value)
            if found is not None:
                return found
    elif isinstance(node, list):
        for value in node:
            found = find_aweme_obj(value)
            if found is not None:
                return found
    return None


def ordered_urls(obj) -> List[str]:
    urls: List[str] = []
    if isinstance(obj, dict):
        url_list = obj.get("url_list")
        if isinstance(url_list, list):
            urls = [u for u in url_list if isinstance(u, str) and u]
        elif isinstance(obj.get("uri"), str) and obj["uri"].startswith("http"):
            urls = [obj["uri"]]
        elif isinstance(obj.get("url"), str) and obj["url"].startswith("http"):
            urls = [obj["url"]]
    elif isinstance(obj, list):
        urls = [u for u in obj if isinstance(u, str) and u]
    elif isinstance(obj, str) and obj.startswith("http"):
        urls = [obj]
    unique: List[str] = []
    seen = set()
    for url in urls:
        if url not in seen:
            seen.add(url)
            unique.append(url)
    return unique


class DouyinAdapter(PlatformAdapter):
    name = PLATFORM_DOUYIN

    def __init__(self, config: Optional[Dict[str, str]] = None):
        cfg = config or {}
        self.share_base = cfg.get("share_base", "https://www.iesdouyin.com/share").rstrip("/")
        self.desktop_base = cfg.get("desktop_base", "https://www.douyin.com").rstrip("/")
        self.ttwid_register = cfg.get(
            "ttwid_register", "https://ttwid.bytedance.com/ttwid/union/register/")
        self.douyin_home = cfg.get("douyin_home", self.desktop_base + "/")
        self.iesdouyin_home = cfg.get("iesdouyin_home", "https://www.iesdouyin.com/")
        self.account_api = cfg.get(
            "account_api", "https://www.iesdouyin.com/web/api/v2/aweme/post/")
        self.ttwid_body = cfg.get("ttwid_body", DEFAULT_TTWID_BODY)

    # ------------------------------------------------------------------
    # URL / link parsing
    # ------------------------------------------------------------------
    def matches(self, url: str) -> bool:
        low = (url or "").lower()
        return any(host in low for host in (
            "douyin.com", "iesdouyin.com", "v.douyin.com", "douyin.com/share"))

    def is_account_url(self, url: str) -> bool:
        raw = url or ""
        if (self.match_aweme_id(raw) or "/video/" in raw or "/note/" in raw
                or "/slides/" in raw or "modal_id=" in raw or "aweme_id=" in raw):
            return False
        if re.search(r"(?:douyin\.com/user/|iesdouyin\.com/share/user/)", raw):
            return True
        return bool(re.search(r"[?&]sec_uid=([^&#\s]+)", raw))

    @staticmethod
    def match_aweme_id(text: str) -> Optional[str]:
        match = ID_RE.search(text or "")
        return match.group(1) if match else None

    def _resolve(self, url: str, client: HttpClient, log=None) -> tuple[str, str]:
        aweme_id = self.match_aweme_id(url)
        kind = "note" if any(x in url for x in ("/note/", "/slides/")) else "video"
        if aweme_id:
            return aweme_id, kind
        try:
            resp = client.request("GET", url, headers={"User-Agent": UA_MOBILE},
                                  retries=2, allow_status=True)
        except FetchError as exc:
            raise MediaError(f"短链接解析失败: {exc}") from exc
        final_url = resp.url or url
        body = resp.text or ""
        aweme_id = self.match_aweme_id(final_url) or self.match_aweme_id(body)
        if not aweme_id:
            raise MediaError(f"无法解析作品 ID, 最终地址: {final_url}")
        kind = "note" if any(x in final_url for x in ("/note/", "/slides/")) else "video"
        return aweme_id, kind

    # ------------------------------------------------------------------
    # Visitor cookie bootstrap (public, anonymous)
    # ------------------------------------------------------------------
    def ensure_visitor(self, client: HttpClient, log=None) -> None:
        if "ttwid" in client.session.cookies.keys():
            return
        if log:
            log("获取抖音匿名访客 Cookie")
        try:
            client.session.post(
                self.ttwid_register,
                data=self.ttwid_body.encode("utf-8"),
                headers={"User-Agent": UA_MOBILE,
                         "Content-Type": "application/json; charset=UTF-8"},
                timeout=client.timeout)
        except Exception as exc:  # noqa: BLE001
            if log:
                log(f"ttwid 注册失败: {exc}")
        if "ttwid" not in client.session.cookies.keys():
            try:
                client.session.get(self.douyin_home, headers={"User-Agent": UA_MOBILE},
                                   timeout=client.timeout)
            except Exception:
                pass
            try:
                client.session.get(self.iesdouyin_home, headers={"User-Agent": UA_MOBILE},
                                   timeout=client.timeout)
            except Exception:
                pass

    # ------------------------------------------------------------------
    # Single item extraction
    # ------------------------------------------------------------------
    def extract(self, raw_text: str, client: HttpClient, log=None) -> MediaItem:
        url = extract_first_url(raw_text)
        if self.is_account_url(url):
            raise MediaError("这是账号主页链接，请使用账号批量提取")
        aweme_id, kind = self._resolve(url, client, log)
        self.ensure_visitor(client, log)
        if log:
            log(f"抖音作品 {aweme_id}（{kind}）")
        pages = [
            (f"{self.share_base}/video/{aweme_id}/", UA_MOBILE),
            (f"{self.share_base}/video/{aweme_id}/", UA_DESKTOP),
            (f"{self.share_base}/note/{aweme_id}/", UA_MOBILE),
            (f"{self.desktop_base}/note/{aweme_id}", UA_DESKTOP),
        ]
        if kind != "note":
            pages = [
                (f"{self.share_base}/video/{aweme_id}/", UA_MOBILE),
                (f"{self.share_base}/video/{aweme_id}/", UA_DESKTOP),
                (f"{self.desktop_base}/video/{aweme_id}", UA_DESKTOP),
            ]
        last_error = "未找到作品数据"
        for attempt in range(3):
            for page_url, ua in pages:
                try:
                    resp = client.request("GET", page_url,
                                          headers={"User-Agent": ua}, retries=1)
                except FetchError as exc:
                    last_error = str(exc)
                    continue
                html = resp.text or ""
                data = parse_embedded_json(html)
                if data is not None:
                    aweme = find_aweme_obj(data)
                    if aweme is not None:
                        if log:
                            log("页面数据解析成功")
                        return self.build_item(aweme, url, aweme_id)
                if any(marker.lower() in html.lower() for marker in ANTIBOT_MARKERS):
                    last_error = "返回安全验证/反爬页面，未绕过限制"
                else:
                    last_error = f"页面未包含作品数据 (HTTP {resp.status_code}, {len(html)} 字节)"
            if attempt < 2:
                time.sleep(0.25 * (attempt + 1))
        raise MediaError(f"无法获取抖音作品: {last_error}; 可在高级选项填写 Cookie 后重试")

    def build_item(self, aweme: dict, source_url: str, fallback_id: str = "") -> MediaItem:
        aweme_id = str(aweme.get("aweme_id") or fallback_id)
        author_obj = aweme.get("author") if isinstance(aweme.get("author"), dict) else {}
        author = str(author_obj.get("nickname") or aweme.get("author_name") or "")
        author_id = str(author_obj.get("sec_uid") or author_obj.get("uid")
                        or author_obj.get("unique_id") or "")
        desc = str(aweme.get("desc") or "")
        images = aweme.get("images")
        image_candidates: List[List[str]] = []
        if isinstance(images, list):
            for image in images:
                if not isinstance(image, dict):
                    continue
                urls = ordered_urls(image)
                if urls:
                    image_candidates.append(urls)
        kind = KIND_NOTE if image_candidates else KIND_VIDEO
        video_candidates: List[str] = []
        cover_url = ""
        duration_ms = int(aweme.get("duration") or 0)
        video = aweme.get("video") if isinstance(aweme.get("video"), dict) else {}
        if isinstance(video, dict):
            duration_ms = int(video.get("duration") or duration_ms or 0)
            for key in ("play_addr", "play_addr_h264", "download_addr"):
                addr = video.get(key)
                if isinstance(addr, dict):
                    for u in ordered_urls(addr):
                        u2 = u.replace("playwm", "play")
                        if u2 not in video_candidates:
                            video_candidates.append(u2)
            cover_url = ""
            for key in ("cover", "origin_cover", "dynamic_cover"):
                cov = video.get(key)
                if isinstance(cov, dict):
                    urls = ordered_urls(cov)
                    if urls:
                        cover_url = urls[0]
                        break
        music = aweme.get("music") if isinstance(aweme.get("music"), dict) else {}
        music_title = str(music.get("title") or aweme.get("music_title") or "")
        music_author = str(music.get("author") or aweme.get("music_author") or "")
        audio_urls: List[str] = []
        play_url = music.get("play_url") if isinstance(music, dict) else None
        if play_url:
            audio_urls.extend(ordered_urls(play_url))
        if isinstance(music, dict):
            for key in ("play_url_h264", "play_url_md5"):
                if key in music and music.get(key):
                    audio_urls.extend(ordered_urls(music.get(key)))
            uri = music.get("uri")
            if isinstance(uri, str) and uri.startswith("http"):
                audio_urls.append(uri)
        # 去重音频候选
        audio_urls = list(dict.fromkeys(audio_urls))
        stats_obj = aweme.get("statistics") if isinstance(aweme.get("statistics"), dict) else {}
        stats = {k: stats_obj.get(k) for k in
                 ("digg_count", "comment_count", "collect_count", "share_count")
                 if isinstance(stats_obj.get(k), (int, float))}
        if not source_url:
            source_url = f"https://www.douyin.com/{'note' if kind == KIND_NOTE else 'video'}/{aweme_id}"
        if not cover_url and image_candidates:
            cover_url = image_candidates[0][0]
        return MediaItem(
            id=aweme_id,
            platform=PLATFORM_DOUYIN,
            kind=kind,
            title=desc or f"douyin_{aweme_id}",
            author=author,
            author_id=author_id,
            source_url=source_url,
            cover_url=cover_url,
            image_urls=[c[0] for c in image_candidates],
            image_candidates=image_candidates,
            video_urls=video_candidates,
            audio_urls=audio_urls,
            music_title=music_title,
            music_author=music_author,
            duration_ms=duration_ms,
            stats=stats,
            extra={"download_headers": {"Referer": "https://www.douyin.com/"}},
        )

    # ------------------------------------------------------------------
    # Account works pagination
    # ------------------------------------------------------------------
    @staticmethod
    def parse_sec_uid(url: str) -> str:
        raw = url or ""
        match = re.search(r"(?:douyin\.com/user/|iesdouyin\.com/share/user/)([^/?#\s]+)", raw)
        if match:
            return match.group(1)
        if any(token in raw for token in ("/video/", "/note/", "/slides/",
                                           "modal_id=", "aweme_id=")):
            return ""
        query = re.search(r"[?&]sec_uid=([^&#\s]+)", raw)
        return query.group(1) if query else ""

    @staticmethod
    def _has_more(value) -> bool:
        if isinstance(value, bool):
            return value
        if isinstance(value, (int, float)):
            return int(value) != 0
        if isinstance(value, str):
            text = value.strip().lower()
            if text in ("", "0", "false", "no", "null"):
                return False
            if text in ("1", "true", "yes"):
                return True
            try:
                return int(text) != 0
            except ValueError:
                return False
        return bool(value)

    def list_account(self, url: str, client: HttpClient, cursor: Optional[str] = None,
                     limit: int = 20, log=None) -> ContentPage:
        sec_uid = self.parse_sec_uid(url)
        if not sec_uid:
            raise MediaError("无法从链接中解析抖音用户 sec_uid")
        self.ensure_visitor(client, log)
        params = {
            "sec_uid": sec_uid,
            "count": max(1, min(int(limit), 35)),
            "max_cursor": str(cursor) if cursor not in (None, "") else "0",
            "aid": "1128",
        }
        if log:
            log(f"读取抖音账号作品: {sec_uid} cursor={params['max_cursor']}")
        try:
            data = client.get_json(
                self.account_api, params=params,
                headers={
                    "User-Agent": UA_MOBILE,
                    "Accept": "application/json, text/plain, */*",
                    "Referer": f"https://www.douyin.com/user/{sec_uid}",
                    "Origin": "https://www.douyin.com",
                },
                retries=2)
        except FetchError as exc:
            raise MediaError(f"账号作品接口请求失败: {exc}") from exc
        if not isinstance(data, dict):
            raise MediaError("账号作品接口返回格式异常")
        status_code = data.get("status_code")
        if status_code not in (None, 0):
            message = data.get("status_msg") or data.get("message") or ""
            raise MediaError(f"账号作品接口不可用 (status_code={status_code}) {message}".strip())
        items: List[MediaItem] = []
        seen = set()
        for aweme in data.get("aweme_list") or []:
            if not isinstance(aweme, dict):
                continue
            aweme_id = str(aweme.get("aweme_id") or "")
            if not aweme_id or aweme_id in seen:
                continue
            seen.add(aweme_id)
            # 作品链接在该作品是图文时用 note 路径，否则用 video 路径
            kind_path = "note" if aweme.get("images") else "video"
            link = f"https://www.douyin.com/{kind_path}/{aweme_id}"
            items.append(self.build_item(aweme, link, aweme_id))
        has_more = self._has_more(data.get("has_more"))
        max_cursor = data.get("max_cursor")
        next_cursor = (str(max_cursor) if has_more and max_cursor not in (None, "")
                       and str(max_cursor) != "0" else None)
        if has_more and next_cursor == params["max_cursor"]:
            has_more = False
            next_cursor = None
        return ContentPage(items=items, next_cursor=next_cursor, has_more=has_more,
                           total_hint=None)
