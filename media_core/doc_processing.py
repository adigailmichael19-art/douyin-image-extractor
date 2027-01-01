# -*- coding: utf-8 -*-
"""7.0 内容文字处理：HTML / Markdown 清洗与 TXT 排版。

纯标准库实现，供 Python 后端、网页版任务输出与测试复用；与 Android 端
DocumentFormatter（jsoup / commonmark-java / Apache Commons Text）输出一致。
"""

from __future__ import annotations

import html as html_lib
import re
import time
import unicodedata
from html.parser import HTMLParser
from pathlib import Path
from typing import Iterable, List, Optional

from .models import MediaItem

PLATFORM_LABELS = {
    "douyin": "抖音",
    "bilibili": "哔哩哔哩",
    "generic": "通用平台",
}

SKIP_TAGS = {
    "script", "style", "noscript", "svg", "canvas", "iframe", "nav", "footer",
    "header", "aside", "form", "button", "select", "template",
}
BLOCK_TAGS = {
    "p", "div", "section", "article", "main", "li", "blockquote", "pre",
    "h1", "h2", "h3", "h4", "h5", "h6", "tr", "figcaption", "br",
}


class _PlainTextParser(HTMLParser):
    def __init__(self, keep_blocks: bool = True):
        super().__init__(convert_charrefs=True)
        self.keep_blocks = keep_blocks
        self.parts: List[str] = []
        self._skip_depth = 0
        self._in_title = False
        self.title_parts: List[str] = []

    def handle_starttag(self, tag, attrs):
        tag = tag.lower()
        if tag in SKIP_TAGS:
            self._skip_depth += 1
            return
        if self._skip_depth:
            return
        if tag == "title":
            self._in_title = True
        if tag == "br":
            self.parts.append("\n")
        elif self.keep_blocks and tag in BLOCK_TAGS:
            self.parts.append("\n\n")
        elif tag == "li":
            self.parts.append("• ")

    def handle_endtag(self, tag):
        tag = tag.lower()
        if tag in SKIP_TAGS:
            if self._skip_depth:
                self._skip_depth -= 1
            return
        if tag == "title":
            self._in_title = False
        if self._skip_depth:
            return
        if self.keep_blocks and tag in BLOCK_TAGS and tag != "br":
            self.parts.append("\n")

    def handle_data(self, data):
        if self._in_title:
            self.title_parts.append(data)
        if not self._skip_depth and data:
            self.parts.append(data)


def normalize_text(text: str) -> str:
    text = html_lib.unescape(text or "")
    text = text.replace("\r\n", "\n").replace("\r", "\n").replace("\u00a0", " ")
    lines = []
    for raw in text.split("\n"):
        line = re.sub(r"[ \t\f\v]+", " ", raw).strip()
        lines.append(line)
    text = "\n".join(lines)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def html_to_text(html: str) -> str:
    """将网页 HTML 转为保留段落边界的纯文本（借鉴 Readability 去噪思路）。"""
    parser = _PlainTextParser(keep_blocks=True)
    try:
        parser.feed(html or "")
        parser.close()
    except Exception:
        # HTMLParser is tolerant but malformed input should never crash export.
        pass
    body = normalize_text("".join(parser.parts))
    title = normalize_text("".join(parser.title_parts))
    if title and not body.startswith(title):
        return normalize_text(title + "\n\n" + body)
    return body


def markdown_to_text(markdown: str) -> str:
    """Markdown 转纯文本：保留标题/列表/段落，去除常见标记符号。"""
    text = (markdown or "").replace("\r\n", "\n").replace("\r", "\n")
    lines: List[str] = []
    in_code = False
    for line in text.split("\n"):
        stripped = line.strip()
        if stripped.startswith("```"):
            in_code = not in_code
            continue
        if in_code:
            lines.append("    " + line.rstrip())
            continue
        # images ![alt](url) -> alt; links [text](url) -> text (url)
        line = re.sub(r"!\[([^\]]*)\]\(([^)]+)\)", r"\1", line)
        line = re.sub(r"\[([^\]]+)\]\(([^)]+)\)", r"\1 (\2)", line)
        line = re.sub(r"^\s{0,3}#{1,6}\s*", "", line)
        line = re.sub(r"^\s{0,3}>\s?", "", line)
        line = re.sub(r"^\s*[-*+]\s+", "• ", line)
        line = re.sub(r"^\s*(\d+)[.)]\s+", r"\1. ", line)
        line = re.sub(r"(\*\*|__)(.+?)\1", r"\2", line)
        line = re.sub(r"(?<!\*)\*([^*\n]+)\*(?!\*)", r"\1", line)
        line = re.sub(r"`([^`]+)`", r"\1", line)
        line = re.sub(r"^\s*([-*_]\s*){3,}$", "────────────────", line)
        lines.append(line)
    return normalize_text("\n".join(lines))


def char_width(ch: str) -> int:
    if ch in "\n\r":
        return 0
    if unicodedata.combining(ch):
        return 0
    if unicodedata.east_asian_width(ch) in ("W", "F"):
        return 2
    return 1


def display_width(text: str) -> int:
    return sum(char_width(ch) for ch in text)


def wrap_line(line: str, width: int = 40) -> str:
    """按显示宽度折行，中日韩字符按 2 列计算，兼容中英混排。"""
    width = max(8, int(width or 40))
    if not line:
        return ""
    out: List[str] = []
    current: List[str] = []
    used = 0
    for ch in line:
        cw = char_width(ch)
        if used + cw > width and current:
            out.append("".join(current).rstrip())
            current = []
            used = 0
            if ch == " ":
                continue
        current.append(ch)
        used += cw
    if current:
        out.append("".join(current).rstrip())
    return "\n".join(out)


def wrap_paragraphs(text: str, width: int = 40) -> str:
    normalized = normalize_text(text)
    if not normalized:
        return ""
    paragraphs = re.split(r"\n\s*\n", normalized)
    wrapped: List[str] = []
    for para in paragraphs:
        lines = para.split("\n")
        if all(line.startswith("    ") for line in lines if line):
            wrapped.append("\n".join(lines))
            continue
        wrapped.extend(wrap_line(line, width) for line in lines)
        wrapped.append("")
    return "\n".join(wrapped).rstrip()


def platform_label(platform: str, extra: Optional[dict] = None) -> str:
    extra = extra or {}
    label = PLATFORM_LABELS.get(platform or "", platform or "未知平台")
    if platform == "generic":
        site = str(extra.get("site_name") or extra.get("host") or "").strip()
        if site:
            return f"{label}（{site}）"
    return label


def format_content_as_txt(item, wrap_width: int = 40,
                          generated_at: Optional[float] = None) -> str:
    """把统一内容模型排版成可直接保存/打印的 UTF-8 TXT 文档。"""
    if isinstance(item, MediaItem):
        data = item.to_dict()
    elif isinstance(item, dict):
        data = item
    else:
        data = {}
    extra = data.get("extra") if isinstance(data.get("extra"), dict) else {}
    title = normalize_text(str(data.get("title") or "")).replace("\n", " ")
    if not title:
        title = "未命名内容"
    author = normalize_text(str(data.get("author") or "")).replace("\n", " ")
    platform = str(data.get("platform") or "")
    site_name = normalize_text(str(extra.get("site_name") or ""))
    source_url = str(data.get("source_url") or "").strip()
    description = str(extra.get("description") or "")
    body_candidates = [
        str(extra.get("content_text") or ""),
        description,
    ]
    body = ""
    for candidate in body_candidates:
        cleaned = normalize_text(candidate)
        if cleaned:
            body = cleaned
            break
    if not body:
        body = title
    # Prefer the richer text if one candidate is clearly longer than the other.
    if extra.get("content_text") and description:
        a = normalize_text(str(extra.get("content_text") or ""))
        b = normalize_text(description)
        if len(a) < 80 and len(b) > len(a):
            body = b
    if len(body) > 30000:
        body = body[:30000].rstrip() + "\n…（内容过长，已截断）"
    wrapped_body = wrap_paragraphs(body, wrap_width)
    stamp = time.strftime("%Y-%m-%d %H:%M", time.localtime(
        generated_at if generated_at is not None else time.time()))
    word_count = len(re.sub(r"\s+", "", body))
    lines = [
        f"标题：{title[:200]}",
        f"作者：{author or '未提供'}",
        f"平台：{platform_label(platform, extra)}",
    ]
    if site_name:
        lines.append(f"站点：{site_name}")
    lines.extend([
        f"链接：{source_url or '未提供'}",
        f"字数：{word_count}",
        f"生成时间：{stamp}",
        "────────────────────────────────────────",
        "",
        "【正文】",
        "",
        wrapped_body,
        "",
    ])
    return "\n".join(lines)


def write_content_txt(item, path) -> Path:
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(format_content_as_txt(item), encoding="utf-8")
    return target


def format_document_text(text: str, width: int = 40) -> str:
    """通用文本排版：清理空白、统一标点间距并按显示宽度折行。"""
    cleaned = normalize_text(text)
    if not cleaned:
        return ""
    return wrap_paragraphs(cleaned, width)


def iter_text_lines(text: str, width: int = 40) -> Iterable[str]:
    for line in wrap_paragraphs(text, width).split("\n"):
        yield line
