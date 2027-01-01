# -*- coding: utf-8 -*-
"""通用网页 / 分享链接适配器（7.0）。

面向任意公开 http(s) 分享链接：优先识别直链媒体；对网页使用 OpenGraph、
Twitter Card、JSON-LD、<video>/<audio>/<img> 与 Readability 风格正文抽取，
输出统一 MediaItem 并附带 content_text 供 TXT 排版导出。

只读取公开可访问页面；遇到 401/403/429、登录页、验证码或 DRM/付费墙时
直接报错，不绕过任何访问控制或平台风控。
"""

from __future__ import annotations

import hashlib
import html as html_lib
import ipaddress
import json
import re
import socket
from html.parser import HTMLParser
from typing import Dict, List, Optional, Tuple
from urllib.parse import unquote, urljoin, urlparse

from ..doc_processing import html_to_text, normalize_text
from ..models import (KIND_AUDIO, KIND_NOTE, KIND_TEXT, KIND_VIDEO, MediaItem)
from ..network import FetchError, HttpClient, UA_DESKTOP
from .base import MediaError, PlatformAdapter
from .douyin import extract_first_url

IMAGE_EXTS = {"jpg", "jpeg", "png", "webp", "gif", "bmp", "avif"}
VIDEO_EXTS = {"mp4", "webm", "mov", "m4v", "mkv"}
AUDIO_EXTS = {"mp3", "m4a", "aac", "ogg", "wav", "flac", "opus"}
HLS_EXTS = {"m3u8", "mpd"}

SKIP_TAGS = {
    "script", "style", "noscript", "svg", "canvas", "iframe", "nav", "footer",
    "header", "aside", "form", "button", "select", "template",
}
BLOCK_TAGS = {
    "p", "li", "blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6",
    "figcaption",
}
ANTIBOT_MARKERS = (
    "verify you are human", "just a moment", "captcha", "access denied",
    "安全验证", "人机验证", "滑块验证", "请登录后查看", "登录后继续",
)
URL_IN_TEXT_RE = re.compile(r"https?://[^\s，。；、“”‘’）)】]+")
META_KEYS = {
    "og:title", "og:description", "og:site_name", "og:url", "og:type",
    "og:image", "og:image:url", "og:image:secure_url", "og:video",
    "og:video:url", "og:video:secure_url", "og:audio", "og:audio:url",
    "og:audio:secure_url", "twitter:title", "twitter:description",
    "twitter:image", "twitter:image:src", "twitter:player:stream",
    "description", "author", "article:author", "article:published_time",
    "video:duration", "itemprop:image", "itemprop:video", "itemprop:contenturl",
}


def _extension(url: str) -> str:
    path = urlparse(url or "").path.lower()
    if "." not in path.rsplit("/", 1)[-1]:
        return ""
    return path.rsplit(".", 1)[-1]


def _clean_url(base: str, raw: str) -> str:
    raw = (raw or "").strip().strip("\"'")
    if not raw:
        return ""
    low = raw.lower()
    if low.startswith(("data:", "javascript:", "blob:", "about:", "mailto:", "tel:")):
        return ""
    absolute = urljoin(base, raw)
    parsed = urlparse(absolute)
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        return ""
    return absolute


def _dedupe(values: List[str], limit: int = 60) -> List[str]:
    out: List[str] = []
    seen = set()
    for value in values:
        if value and value not in seen:
            seen.add(value)
            out.append(value)
            if len(out) >= limit:
                break
    return out


def _extract_urls_from_value(value) -> List[str]:
    out: List[str] = []
    if isinstance(value, str):
        if value.strip():
            out.append(value.strip())
    elif isinstance(value, list):
        for item in value:
            out.extend(_extract_urls_from_value(item))
    elif isinstance(value, dict):
        for key in ("contentUrl", "url", "embedUrl", "@id"):
            if value.get(key):
                out.extend(_extract_urls_from_value(value.get(key)))
    return out


def _parse_iso_duration(value: str) -> int:
    match = re.match(
        r"^P?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:([\d.]+)S)?)?$",
        (value or "").strip(), re.I)
    if not match:
        return 0
    days = int(match.group(1) or 0)
    hours = int(match.group(2) or 0)
    minutes = int(match.group(3) or 0)
    seconds = float(match.group(4) or 0)
    return int((((days * 24 + hours) * 60 + minutes) * 60 + seconds) * 1000)


class _PageParser(HTMLParser):
    """一次遍历收集 meta / JSON-LD / 媒体标签 / 正文块。"""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.meta: Dict[str, List[str]] = {}
        self.links: Dict[str, str] = {}
        self.title_parts: List[str] = []
        self.in_title = False
        self.jsonld_chunks: List[str] = []
        self.in_jsonld = False
        self.media_tags: List[Tuple[str, Dict[str, str]]] = []
        self.block_texts: List[str] = []
        self.body_text_parts: List[str] = []
        self._skip_depth = 0
        self._block_tag: Optional[str] = None
        self._block_parts: List[str] = []
        self._jsonld_parts: List[str] = []

    def handle_starttag(self, tag, attrs):
        tag = tag.lower()
        attrs_dict = {str(k).lower(): (v if v is not None else "")
                      for k, v in attrs}
        if tag in SKIP_TAGS:
            if tag == "script" and "ld+json" in attrs_dict.get("type", "").lower():
                self.in_jsonld = True
                self._jsonld_parts = []
            self._skip_depth += 1
            return
        if self._skip_depth:
            return
        if tag == "title":
            self.in_title = True
        elif tag == "meta":
            key = (attrs_dict.get("property") or attrs_dict.get("name")
                   or attrs_dict.get("itemprop") or "").strip().lower()
            content = (attrs_dict.get("content") or "").strip()
            if key and content:
                if key.startswith("itemprop:"):
                    self.meta.setdefault(key, [])
                    key = key.split(":", 1)[1]
                self.meta.setdefault(key, []).append(content)
        elif tag == "link":
            rel = attrs_dict.get("rel", "").lower()
            href = attrs_dict.get("href", "").strip()
            if rel == "canonical" and href:
                self.links["canonical"] = href
            elif "image_src" in rel and href:
                self.links.setdefault("image_src", href)
        elif tag in ("video", "audio", "source", "img"):
            self.media_tags.append((tag, attrs_dict))
        if tag in BLOCK_TAGS and not self._block_tag:
            self._block_tag = tag
            self._block_parts = []
        elif tag == "br":
            if self._block_tag:
                self._block_parts.append("\n")
            else:
                self.body_text_parts.append("\n")

    def handle_endtag(self, tag):
        tag = tag.lower()
        if tag == "script" and self.in_jsonld:
            self.in_jsonld = False
            chunk = "".join(self._jsonld_parts).strip()
            if chunk:
                self.jsonld_chunks.append(chunk)
            self._jsonld_parts = []
        if tag in SKIP_TAGS:
            if self._skip_depth:
                self._skip_depth -= 1
            return
        if self._skip_depth:
            return
        if tag == "title":
            self.in_title = False
        if self._block_tag == tag:
            text = normalize_text("".join(self._block_parts))
            if text:
                self.block_texts.append(text)
            self._block_tag = None
            self._block_parts = []
        elif tag in BLOCK_TAGS and self._block_tag:
            # Nested block end: close current only when matching; otherwise keep text.
            pass

    def handle_data(self, data):
        if not data:
            return
        if self.in_jsonld:
            self._jsonld_parts.append(data)
            return
        if self.in_title:
            self.title_parts.append(data)
        if self._skip_depth:
            return
        self.body_text_parts.append(data)
        if self._block_tag:
            self._block_parts.append(data)


class _ParsedMetadata:
    def __init__(self):
        self.titles: List[str] = []
        self.descriptions: List[str] = []
        self.authors: List[str] = []
        self.site_names: List[str] = []
        self.images: List[str] = []
        self.videos: List[str] = []
        self.audios: List[str] = []
        self.body_candidates: List[str] = []
        self.published_at = ""
        self.duration_ms = 0
        self.og_type = ""
        self.jsonld_types: List[str] = []

    def feed_jsonld(self, data):
        if isinstance(data, list):
            for item in data:
                self.feed_jsonld(item)
            return
        if not isinstance(data, dict):
            return
        types = data.get("@type")
        if isinstance(types, str):
            types = [types]
        if not isinstance(types, list):
            types = []
        type_names = [str(t) for t in types]
        self.jsonld_types.extend(type_names)
        is_article = any(
            name in ("Article", "NewsArticle", "BlogPosting", "Report",
                     "SocialMediaPosting", "WebPage")
            for name in type_names)
        is_video = any(name in ("VideoObject", "VideoClip") for name in type_names)
        is_image = any(name in ("ImageObject",) for name in type_names)
        is_audio = any(name in ("AudioObject",) for name in type_names)
        if any((is_article, is_video, is_image, is_audio)):
            for key in ("headline", "name"):
                if isinstance(data.get(key), str):
                    self.titles.append(data[key])
                    break
            for key in ("description", "abstract"):
                if isinstance(data.get(key), str):
                    self.descriptions.append(data[key])
                    break
            for key in ("articleBody", "text"):
                if isinstance(data.get(key), str) and len(data[key].strip()) > 20:
                    self.body_candidates.append(data[key])
                    break
            author = data.get("author")
            if isinstance(author, str):
                self.authors.append(author)
            elif isinstance(author, dict):
                for key in ("name", "alternateName"):
                    if isinstance(author.get(key), str):
                        self.authors.append(author[key])
                        break
            elif isinstance(author, list):
                for entry in author:
                    if isinstance(entry, dict) and isinstance(entry.get("name"), str):
                        self.authors.append(entry["name"])
                        break
            publisher = data.get("publisher")
            if isinstance(publisher, dict):
                for key in ("name",):
                    if isinstance(publisher.get(key), str):
                        self.site_names.append(publisher[key])
            if isinstance(data.get("datePublished"), str):
                self.published_at = data["datePublished"]
            if isinstance(data.get("duration"), str):
                self.duration_ms = max(self.duration_ms,
                                       _parse_iso_duration(data["duration"]))
            if is_video:
                self.videos.extend(_extract_urls_from_value(
                    data.get("contentUrl") or data.get("url")))
                self.videos.extend(_extract_urls_from_value(data.get("embedUrl")))
            elif is_audio:
                self.audios.extend(_extract_urls_from_value(
                    data.get("contentUrl") or data.get("url")))
            elif is_image:
                self.images.extend(_extract_urls_from_value(
                    data.get("contentUrl") or data.get("url")))
            self.images.extend(_extract_urls_from_value(data.get("thumbnailUrl")))
            self.images.extend(_extract_urls_from_value(data.get("image")))
            if data.get("video") is not None:
                self.feed_jsonld(data.get("video"))
            if data.get("audio") is not None:
                self.feed_jsonld(data.get("audio"))
        for key in ("@graph", "mainEntity", "itemListElement"):
            if isinstance(data.get(key), (dict, list)):
                self.feed_jsonld(data[key])
        if isinstance(data.get("mainEntityOfPage"), dict):
            self.feed_jsonld(data["mainEntityOfPage"])


def _looks_like_image_url(url: str) -> bool:
    low = (url or "").lower()
    if _extension(low) in IMAGE_EXTS:
        return True
    return any(token in low for token in (
        "image", "photo", "picture", "thumbnail", "cover", "phead", "poster",
        "format=jpg", "format=png", "format=webp"))


def _is_noise_image(url: str, attrs: Dict[str, str]) -> bool:
    low = (url or "").lower()
    if low.endswith(".svg") or "base64," in low:
        return True
    for token in ("logo", "avatar", "icon", "emoji", "sprite", "spacer",
                  "qrcode", "qr_code", "loading", "pixel", "favicon"):
        if token in low:
            return True
    hint = " ".join(str(attrs.get(k, "")) for k in (
        "class", "id", "alt", "role")).lower()
    if any(token in hint for token in ("avatar", "logo", "icon", "emoji", "qrcode")):
        return True
    for dim in ("width", "height"):
        value = str(attrs.get(dim, "")).strip().lower().replace("px", "")
        if value.isdigit() and int(value) < 60:
            return True
    return False


class _SSRFGuard:
    def __init__(self, allow_private: bool):
        self.allow_private = bool(allow_private)

    def validate(self, url: str) -> None:
        parsed = urlparse(url or "")
        if parsed.scheme not in ("http", "https") or not parsed.hostname:
            raise MediaError("仅支持 http(s) 公开链接")
        if self.allow_private:
            return
        host = parsed.hostname.lower()
        if host in ("localhost",) or host.endswith((".local", ".internal", ".localhost")):
            raise MediaError("出于安全考虑，不支持访问本机或内网地址")
        port = parsed.port or (443 if parsed.scheme == "https" else 80)
        try:
            infos = socket.getaddrinfo(host, port, type=socket.SOCK_STREAM)
        except socket.gaierror as exc:
            raise MediaError(f"域名无法解析: {host}") from exc
        for info in infos:
            ip_text = info[4][0]
            try:
                addr = ipaddress.ip_address(ip_text)
            except ValueError:
                continue
            if (addr.is_private or addr.is_loopback or addr.is_link_local
                    or addr.is_reserved or addr.is_multicast or addr.is_unspecified):
                raise MediaError("出于安全考虑，不支持访问内网或保留地址")


class GenericAdapter(PlatformAdapter):
    name = "generic"

    def __init__(self, config: Optional[Dict[str, object]] = None):
        cfg = config or {}
        self.guard = _SSRFGuard(bool(cfg.get("allow_private", False)))
        self.max_body_text = int(cfg.get("max_body_text", 20000))

    def matches(self, url: str) -> bool:
        parsed = urlparse((url or "").strip())
        return parsed.scheme in ("http", "https") and bool(parsed.netloc)

    def is_account_url(self, url: str) -> bool:
        return False

    # ------------------------------------------------------------------
    # Direct media URL
    # ------------------------------------------------------------------
    @staticmethod
    def _direct_kind(url: str, content_type: str = "") -> str:
        ext = _extension(url)
        ct = (content_type or "").lower()
        if ext in IMAGE_EXTS or ct.startswith("image/"):
            return KIND_NOTE
        if ext in VIDEO_EXTS or ct.startswith("video/"):
            return KIND_VIDEO
        if ext in AUDIO_EXTS or ct.startswith("audio/"):
            return KIND_AUDIO
        return ""

    def _build_direct(self, url: str, content_type: str, log=None) -> MediaItem:
        kind = self._direct_kind(url, content_type)
        if not kind:
            raise MediaError("链接不是可识别的媒体文件")
        parsed = urlparse(url)
        filename = unquote(parsed.path.rsplit("/", 1)[-1]) or parsed.hostname or "media"
        ident = hashlib.sha1(url.encode("utf-8")).hexdigest()[:16]
        host = parsed.hostname or ""
        site = host
        extra = {
            "site_name": site,
            "host": host,
            "description": filename,
            "content_text": filename,
            "page_title": filename,
            "content_type": content_type or "",
            "download_referer": f"{parsed.scheme}://{parsed.netloc}/",
            "download_headers": {"Referer": f"{parsed.scheme}://{parsed.netloc}/"},
            "direct_media": True,
        }
        item = MediaItem(
            id=ident, platform=self.name, kind=kind, title=filename,
            author=host, source_url=url, extra=extra)
        if kind == KIND_NOTE:
            item.image_urls = [url]
            item.image_candidates = [[url]]
            item.cover_url = url
        elif kind == KIND_VIDEO:
            item.video_urls = [url]
            item.cover_url = url
        elif kind == KIND_AUDIO:
            item.audio_urls = [url]
        if log:
            log(f"通用直链媒体（{kind}）: {filename}")
        return item

    # ------------------------------------------------------------------
    # Public extraction
    # ------------------------------------------------------------------
    def extract(self, raw_text: str, client: HttpClient, log=None) -> MediaItem:
        match = URL_IN_TEXT_RE.search((raw_text or "").strip())
        if not match:
            raise MediaError("内容中没有找到 http(s) 链接")
        url = match.group(0)
        self.guard.validate(url)
        ext = _extension(url)
        if ext in HLS_EXTS:
            raise MediaError("这是 HLS/DASH 流媒体清单；当前版本不下载分片流")
        if ext in IMAGE_EXTS | VIDEO_EXTS | AUDIO_EXTS:
            return self._build_direct(url, "", log)
        if log:
            log(f"通用链接解析: {urlparse(url).hostname or url}")
        try:
            resp = client.request(
                "GET", url,
                headers={
                    "User-Agent": UA_DESKTOP,
                    "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.6",
                },
                retries=2, allow_status=True, timeout=15)
        except FetchError as exc:
            raise MediaError(f"页面请求失败: {exc}") from exc
        final_url = getattr(resp, "url", url) or url
        self.guard.validate(final_url)
        status = int(getattr(resp, "status_code", 0) or 0)
        if status in (401, 402, 403, 407, 451):
            raise MediaError(
                f"页面受访问限制（HTTP {status}），可能需要登录、付费或授权；本工具不绕过限制")
        if status == 429:
            raise MediaError("目标站点触发频率限制（HTTP 429），请稍后重试")
        if status >= 400:
            raise MediaError(f"页面无法访问（HTTP {status}）")
        content_type = (resp.headers.get("Content-Type", "") or "").lower()
        direct_kind = self._direct_kind(final_url, content_type)
        if direct_kind and "html" not in content_type:
            return self._build_direct(final_url, content_type, log)
        body_text = resp.text or ""
        if not body_text and content_type.startswith(("image/", "video/", "audio/")):
            return self._build_direct(final_url, content_type, log)
        if "html" not in content_type and "xml" not in content_type \
                and "text/" not in content_type and "<html" not in body_text[:2000].lower():
            raise MediaError(
                f"不支持的响应类型（{content_type or '未知'}），且链接不是媒体直链")
        return self._parse_html(body_text, final_url, log)

    def _parse_html(self, html: str, final_url: str, log=None) -> MediaItem:
        parser = _PageParser()
        try:
            parser.feed(html or "")
            parser.close()
        except Exception:
            pass
        meta = _ParsedMetadata()
        for chunk in parser.jsonld_chunks:
            try:
                meta.feed_jsonld(json.loads(chunk))
            except (ValueError, TypeError):
                continue

        page_title = normalize_text("".join(parser.title_parts))
        preview = (page_title + " " + " ".join(parser.block_texts[:3])).lower()
        if not parser.block_texts and len(parser.body_text_parts) < 10:
            for marker in ANTIBOT_MARKERS:
                if marker in preview:
                    raise MediaError("页面需要登录或安全验证，本工具不绕过访问限制")
        if any(marker in page_title.lower() for marker in ANTIBOT_MARKERS):
            raise MediaError("页面需要登录或安全验证，本工具不绕过访问限制")

        def first_meta(*keys: str) -> str:
            for key in keys:
                for value in parser.meta.get(key, []):
                    value = normalize_text(value)
                    if value:
                        return value
            return ""

        canonical = _clean_url(final_url, parser.links.get("canonical", ""))
        og_url = _clean_url(final_url, first_meta("og:url"))
        source_url = canonical or og_url or final_url
        parsed_final = urlparse(source_url)
        host = parsed_final.hostname or ""
        site_name = first_meta("og:site_name") or (
            meta.site_names[0] if meta.site_names else "") or host

        title = first_meta("og:title", "twitter:title")
        if not title and meta.titles:
            title = normalize_text(meta.titles[0])
        if not title:
            title = page_title
        if not title and parser.block_texts:
            title = parser.block_texts[0][:120]
        if not title:
            title = host or "未命名网页"

        description = first_meta("og:description", "twitter:description", "description")
        if not description and meta.descriptions:
            description = normalize_text(meta.descriptions[0])
        author = first_meta("author", "article:author")
        if author.lower().startswith("http") or author.startswith("@"):
            author = author.lstrip("@")
            if author.lower().startswith("http"):
                author = ""
        if not author and meta.authors:
            author = meta.authors[0]
        published = first_meta("article:published_time") or meta.published_at

        images: List[str] = []
        videos: List[str] = []
        audios: List[str] = []
        hls: List[str] = []

        def add_image(raw: str) -> None:
            url = _clean_url(final_url, raw)
            if url and _looks_like_image_url(url):
                images.append(url)

        for key in ("og:image", "og:image:url", "og:image:secure_url",
                    "twitter:image", "twitter:image:src", "itemprop:image"):
            for value in parser.meta.get(key, []):
                add_image(value)
        if parser.links.get("image_src"):
            add_image(parser.links["image_src"])
        for url in meta.images:
            add_image(url)

        def add_video(raw: str) -> None:
            url = _clean_url(final_url, raw)
            if not url:
                return
            if _extension(url) in HLS_EXTS:
                hls.append(url)
            elif _looks_like_image_url(url) and _extension(url) not in VIDEO_EXTS:
                images.append(url)
            else:
                videos.append(url)

        def add_audio(raw: str) -> None:
            url = _clean_url(final_url, raw)
            if url:
                audios.append(url)

        for key in ("og:video", "og:video:url", "og:video:secure_url",
                    "twitter:player:stream", "itemprop:video", "itemprop:contenturl"):
            for value in parser.meta.get(key, []):
                add_video(value)
        for key in ("og:audio", "og:audio:url", "og:audio:secure_url"):
            for value in parser.meta.get(key, []):
                add_audio(value)
        for url in meta.videos:
            add_video(url)
        for url in meta.audios:
            add_audio(url)

        for tag, attrs in parser.media_tags:
            if tag == "video":
                add_video(attrs.get("src", ""))
                poster = _clean_url(final_url, attrs.get("poster", ""))
                if poster:
                    images.append(poster)
            elif tag == "source":
                parent_type = attrs.get("type", "").lower()
                src = attrs.get("src", "")
                if parent_type.startswith("audio/"):
                    add_audio(src)
                elif parent_type.startswith("video/"):
                    add_video(src)
                else:
                    url = _clean_url(final_url, src)
                    if url:
                        if _extension(url) in AUDIO_EXTS:
                            audios.append(url)
                        elif _extension(url) in IMAGE_EXTS:
                            images.append(url)
                        else:
                            add_video(url)
            elif tag == "audio":
                add_audio(attrs.get("src", ""))
            elif tag == "img":
                src = (attrs.get("src") or attrs.get("data-src")
                       or attrs.get("data-original") or attrs.get("data-lazy-src") or "")
                if not src and attrs.get("srcset"):
                    src = attrs["srcset"].split(",")[0].strip().split(" ")[0]
                if _is_noise_image(src, attrs):
                    continue
                url = _clean_url(final_url, src)
                if url:
                    images.append(url)

        images = _dedupe([u for u in images if _clean_url(final_url, u)], 40)
        # Video source without extension is still accepted if it came from video tags/meta.
        videos = _dedupe(videos, 20)
        audios = _dedupe(audios, 20)
        hls = _dedupe(hls, 10)

        blocks = [normalize_text(t) for t in parser.block_texts if normalize_text(t)]
        extracted_body = "\n\n".join(blocks)
        if not extracted_body:
            extracted_body = normalize_text("".join(parser.body_text_parts))
        body = extracted_body
        for candidate in meta.body_candidates:
            cleaned = normalize_text(candidate)
            if len(cleaned) > len(body):
                body = cleaned
                break
        if len(body) > self.max_body_text:
            body = body[:self.max_body_text].rstrip() + "…"
        if len(extracted_body) > self.max_body_text:
            extracted_body = extracted_body[:self.max_body_text]

        duration_ms = meta.duration_ms
        if not duration_ms:
            raw_duration = first_meta("video:duration")
            if raw_duration:
                try:
                    duration_ms = int(float(raw_duration) * 1000)
                except ValueError:
                    duration_ms = 0

        if videos:
            kind = KIND_VIDEO
        elif images:
            kind = KIND_NOTE
        elif audios:
            kind = KIND_AUDIO
        elif body or description or len(title) > 0:
            kind = KIND_TEXT
        else:
            raise MediaError("页面未解析到公开媒体或正文内容")

        ident = hashlib.sha1(source_url.encode("utf-8")).hexdigest()[:16]
        extra = {
            "site_name": site_name,
            "host": host,
            "description": description,
            "content_text": body,
            "page_title": page_title,
            "content_type": "text/html",
            "published_at": published,
            "og_type": first_meta("og:type"),
            "download_referer": f"{parsed_final.scheme}://{parsed_final.netloc}/",
            "download_headers": {
                "Referer": f"{parsed_final.scheme}://{parsed_final.netloc}/",
            },
            "generic": True,
        }
        if hls:
            extra["hls_urls"] = hls
        if meta.jsonld_types:
            extra["jsonld_types"] = _dedupe(meta.jsonld_types, 8)
        item = MediaItem(
            id=ident, platform=self.name, kind=kind, title=title[:200],
            author=author, author_id="", source_url=source_url,
            cover_url=images[0] if images else "",
            image_urls=images if kind == KIND_NOTE else [],
            image_candidates=[[u] for u in images] if kind == KIND_NOTE else [],
            video_urls=videos, audio_urls=audios, duration_ms=duration_ms,
            extra=extra)
        if log:
            log(f"通用页面解析成功：{site_name}，图片 {len(images)}，视频 {len(videos)}，"
                f"音频 {len(audios)}，正文 {len(body)} 字")
            if hls:
                log("检测到 HLS/DASH 流地址，当前版本不下载分片流，已保留在 info.json")
        return item


# Backwards-compatible helper for callers that want a plain text preview.
def html_preview(html: str) -> str:
    return html_to_text(html)
