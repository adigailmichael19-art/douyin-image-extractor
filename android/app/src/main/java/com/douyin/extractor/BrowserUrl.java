package com.douyin.extractor;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;

/** 1.12 内置浏览器地址解析与起始页（纯 Java，可做 JVM 单测）。 */
final class BrowserUrl {

    static final String SEARCH_BASE = "https://www.baidu.com/s?wd=";
    private static final String HOME_MARK = "omni://home";

    private BrowserUrl() {
    }

    /**
     * 返回要加载的 URL；空字符串表示打开本地起始页；null 表示不支持的协议。
     */
    static String normalizeInput(String raw) {
        if (raw == null) return "";
        String input = raw.trim();
        if (input.isEmpty() || input.equalsIgnoreCase(HOME_MARK)) return "";
        String lower = input.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) return input;
        if (lower.equals("about:blank")) return "about:blank";
        if (input.contains("://")) return null;
        if (input.startsWith("javascript:") || input.startsWith("data:") || input.startsWith("file:")) {
            return null;
        }
        boolean hasSpace = false;
        for (int i = 0; i < input.length(); i++) {
            if (Character.isWhitespace(input.charAt(i))) { hasSpace = true; break; }
        }
        if (!hasSpace && (input.equalsIgnoreCase("localhost") || input.contains("."))) {
            return "https://" + input;
        }
        return SEARCH_BASE + encode(input);
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }

    static boolean isWebUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://")
                || lower.equals("about:blank");
    }

    static boolean isHttpUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    static String displayAddress(String url) {
        if (url == null || url.equals("about:blank") || url.equalsIgnoreCase(HOME_MARK)) return "";
        return url;
    }

    static String homePageHtml() {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, maximum-scale=1\">"
                + "<title>Omni 浏览器</title><style>"
                + "*{box-sizing:border-box}"
                + "body{margin:0;padding:22px 16px 32px;background:#f4f7fb;color:#0f172a;"
                + "font-family:-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;}"
                + ".hero{background:linear-gradient(135deg,#0f2322,#1f3d39);color:#fff;border-radius:18px;"
                + "padding:20px 18px;margin-bottom:18px}"
                + ".hero h1{margin:0 0 6px;font-size:22px}"
                + ".hero p{margin:0;font-size:13px;color:#b9cbc7;line-height:1.6}"
                + ".badge{display:inline-block;margin-top:12px;padding:4px 9px;border-radius:99px;"
                + "background:rgba(254,44,85,.92);font-size:11px;font-weight:700}"
                + ".grid{display:grid;grid-template-columns:1fr 1fr;gap:10px}"
                + "a.card{display:block;text-decoration:none;color:#0f172a;background:#fff;border-radius:14px;"
                + "padding:14px 12px;border:1px solid #e2e8f0;box-shadow:0 1px 2px rgba(15,23,42,.04)}"
                + "a.card b{display:block;font-size:15px;margin-bottom:4px}"
                + "a.card span{font-size:11.5px;color:#64748b}"
                + ".tip{margin-top:18px;font-size:11.5px;color:#64748b;line-height:1.7;text-align:center}"
                + "</style></head><body>"
                + "<div class=\"hero\"><h1>Omni 浏览器</h1>"
                + "<p>内置 Chromium WebView 内核，网页在当前应用内打开，不跳出软件。</p>"
                + "<span class=\"badge\">离线起始页</span></div>"
                + "<div class=\"grid\">"
                + "<a class=\"card\" href=\"https://github.com\"><b>GitHub</b><span>代码与开源项目</span></a>"
                + "<a class=\"card\" href=\"https://www.bilibili.com\"><b>哔哩哔哩</b><span>视频与学习内容</span></a>"
                + "<a class=\"card\" href=\"https://www.baidu.com\"><b>百度</b><span>搜索资料</span></a>"
                + "<a class=\"card\" href=\"https://www.zhihu.com\"><b>知乎</b><span>问答与专栏</span></a>"
                + "<a class=\"card\" href=\"https://www.douyin.com\"><b>抖音网页版</b><span>公开作品与账号</span></a>"
                + "<a class=\"card\" href=\"https://developer.android.com/docs\"><b>Android 文档</b><span>开发参考</span></a>"
                + "</div>"
                + "<div class=\"tip\">点击上方地址栏输入网址或搜索词<br>支持站内前进、后退、刷新与下载</div>"
                + "</body></html>";
    }
}
