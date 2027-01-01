# -*- coding: utf-8 -*-
"""微信登录最小接入：未配置凭据时明确返回 503，不伪造授权。"""

from __future__ import annotations

import hashlib
import os
from typing import Dict

import requests


class WeChatError(Exception):
    def __init__(self, message: str, status: int = 400, code: str = "wechat_error"):
        super().__init__(message)
        self.message = message
        self.status = status
        self.code = code


class WeChatNotConfigured(WeChatError):
    def __init__(self):
        super().__init__(
            "微信登录尚未配置：需要设置 WECHAT_APPID 与 WECHAT_SECRET，"
            "并完成 HTTPS 域名备案、类目审核与隐私政策；当前不会伪造微信授权。",
            status=503, code="wechat_not_configured")


def config() -> Dict[str, str]:
    return {
        "appid": (os.environ.get("WECHAT_APPID") or "").strip(),
        "secret": (os.environ.get("WECHAT_SECRET") or "").strip(),
    }


def is_configured() -> bool:
    cfg = config()
    return bool(cfg["appid"] and cfg["secret"])


def status() -> Dict:
    return {
        "configured": is_configured(),
        "appid_configured": bool(config()["appid"]),
        "modes": {
            "miniprogram": "jscode2session",
            "mp": "sns/oauth2/access_token",
        },
        "h5_entry": "/?from=wechat",
        "requirements": [
            "HTTPS 且已完成 ICP 备案的域名",
            "公众号菜单/文章链接跳转 H5，或小程序后台配置 request 合法域名",
            "小程序需匹配服务类目并通过审核，配置隐私保护指引",
            "用户登录授权需用户主动同意，手机号等敏感信息需单独授权",
        ],
        "boundaries": [
            "Android APK 不能直接运行在微信公众号或微信小程序中",
            "未配置 AppID/AppSecret 时不提供伪造登录，微信登录接口返回 503",
            "解析与下载仅处理公开且用户有权保存的内容，不绕过登录/付费/DRM/风控",
        ],
    }


def exchange_code(code: str, mode: str = "miniprogram") -> Dict[str, str]:
    """Exchange a WeChat OAuth code for an openid.

    Requires WECHAT_APPID / WECHAT_SECRET. Never fabricates an identity when
    credentials are absent.
    """
    cfg = config()
    if not (cfg["appid"] and cfg["secret"]):
        raise WeChatNotConfigured()
    code = (code or "").strip()
    if not code:
        raise WeChatError("缺少微信授权 code", 400, "missing_code")
    if mode not in ("miniprogram", "mp"):
        raise WeChatError("不支持的微信授权模式", 400, "invalid_mode")
    try:
        if mode == "miniprogram":
            url = "https://api.weixin.qq.com/sns/jscode2session"
            params = {
                "appid": cfg["appid"], "secret": cfg["secret"],
                "js_code": code, "grant_type": "authorization_code",
            }
            response = requests.get(url, params=params, timeout=8)
        else:
            url = "https://api.weixin.qq.com/sns/oauth2/access_token"
            params = {
                "appid": cfg["appid"], "secret": cfg["secret"],
                "code": code, "grant_type": "authorization_code",
            }
            response = requests.get(url, params=params, timeout=8)
        data = response.json()
    except Exception as exc:  # noqa: BLE001
        raise WeChatError(f"微信接口请求失败: {exc}", 502, "wechat_upstream_error")
    if data.get("errcode"):
        raise WeChatError(f"微信授权失败 ({data.get('errcode')}): {data.get('errmsg', '')}",
                          401, "wechat_auth_failed")
    openid = data.get("openid")
    if not openid:
        raise WeChatError("微信接口未返回 openid", 502, "wechat_bad_response")
    return {
        "openid": openid,
        "unionid": data.get("unionid") or "",
        "session_key": data.get("session_key") or "",
        "external_id": hashlib.sha256(openid.encode("utf-8")).hexdigest()[:24],
    }
