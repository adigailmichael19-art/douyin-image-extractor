package com.douyin.extractor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.02 平台应用目录：轮盘 UI、链接路由、能力提示与平台徽标共用同一份描述，
 * 新平台只需要在 ALL 中登记，不再把 host 判断散落在页面代码里。
 */
final class PlatformApp {
    final String id;
    final String label;
    final String glyph;
    final int color;
    final String hint;
    final String example;
    final List<String> domains;
    final Pattern linkPattern;
    final boolean inWheel;

    private PlatformApp(String id, String label, String glyph, int color, String hint,
                        String example, boolean inWheel, String... domains) {
        this.id = id;
        this.label = label;
        this.glyph = glyph;
        this.color = color;
        this.hint = hint;
        this.example = example;
        this.inWheel = inWheel;
        this.domains = Collections.unmodifiableList(Arrays.asList(domains));
        StringBuilder regex = new StringBuilder("https?://(?:[a-z0-9-]+\\.)*(");
        for (int i = 0; i < domains.length; i++) {
            if (i > 0) regex.append('|');
            regex.append(Pattern.quote(domains[i]));
        }
        regex.append(")(?:[/?#]|$)");
        this.linkPattern = Pattern.compile(regex.toString());
    }

    static final PlatformApp DOUYIN = new PlatformApp("douyin", "抖音", "抖", 0xFFFE2C55,
            "抖音：图文 · 视频 · 音乐原声 · 账号批量；带 sec_uid 的单作品链接会按作品处理",
            "https://v.douyin.com/… / https://www.douyin.com/user/…", true,
            "douyin.com", "iesdouyin.com");
    static final PlatformApp BILIBILI = new PlatformApp("bilibili", "B站", "哔", 0xFF00AEEC,
            "B站：视频 · 账号投稿批量 · 公开评论区抓取分析 · 分 P/清晰度选择",
            "https://www.bilibili.com/video/BV… / https://space.bilibili.com/…", true,
            "bilibili.com", "b23.tv", "bili2233.cn");
    static final PlatformApp XGIF = new PlatformApp("xgif", "XGIF", "X", 0xFF111827,
            "X / Twitter（XGIF）：公开帖子图片、视频与动图，动图自动转换 GIF",
            "https://x.com/user/status/123… / https://twitter.com/user/status/123…", true,
            "x.com", "twitter.com", "mobile.twitter.com", "fxtwitter.com", "vxtwitter.com");
    static final PlatformApp XIAOHONGSHU = new PlatformApp("xiaohongshu", "小红书", "红", 0xFFFF2442,
            "小红书：公开笔记图文/视频尝试通用解析；需登录或验证的内容不绕过",
            "https://www.xiaohongshu.com/explore/… / xhslink.com", true,
            "xiaohongshu.com", "xhslink.com");
    static final PlatformApp WEIBO = new PlatformApp("weibo", "微博", "微", 0xFFE6162D,
            "微博：公开图文/视频页面解析；登录后可见内容不绕过",
            "https://m.weibo.cn/status/… / https://weibo.com/…", true,
            "weibo.com", "weibo.cn", "m.weibo.cn");
    static final PlatformApp KUAISHOU = new PlatformApp("kuaishou", "快手", "快", 0xFFFF4906,
            "快手：公开作品页面解析；风控或登录页会明确提示",
            "https://v.kuaishou.com/… / https://www.kuaishou.com/short-video/…", true,
            "kuaishou.com", "gifshow.com");
    static final PlatformApp WECHAT = new PlatformApp("wechat", "公众号", "公", 0xFF07C160,
            "微信公众平台：公开文章正文与配图抽取，自动排版 TXT",
            "https://mp.weixin.qq.com/s/…", true,
            "mp.weixin.qq.com");
    static final PlatformApp ZHIHU = new PlatformApp("zhihu", "知乎", "知", 0xFF0066FF,
            "知乎：公开回答/文章正文抽取；专栏与登录墙内容以公开页为准",
            "https://www.zhihu.com/question/… / zhuanlan.zhihu.com/p/…", true,
            "zhihu.com");
    static final PlatformApp TOUTIAO = new PlatformApp("toutiao", "头条", "头", 0xFFF04142,
            "今日头条：公开文章正文抽取",
            "https://www.toutiao.com/article/…", true,
            "toutiao.com");
    static final PlatformApp YOUTUBE = new PlatformApp("youtube", "YouTube", "YT", 0xFFFF0000,
            "YouTube：公开视频元数据与带音轨 MP4 提取（360p/720p 渐进流）；登录/会员/DRM/签名流不绕过",
            "https://www.youtube.com/watch?v=… / youtu.be/…", true,
            "youtube.com", "youtu.be");
    static final PlatformApp TIKTOK = new PlatformApp("tiktok", "TikTok", "TT", 0xFF111827,
            "TikTok：公开页面媒体解析尝试；验证或登录墙不绕过",
            "https://www.tiktok.com/@user/video/…", true,
            "tiktok.com", "vm.tiktok.com");
    static final PlatformApp INSTAGRAM = new PlatformApp("instagram", "Instagram", "IG", 0xFFE1306C,
            "Instagram：公开帖子页面媒体解析尝试；登录墙不绕过",
            "https://www.instagram.com/p/… / reel/…", true,
            "instagram.com", "instagr.am");
    static final PlatformApp FACEBOOK = new PlatformApp("facebook", "Facebook", "FB", 0xFF1877F2,
            "Facebook：公开页面媒体解析尝试；登录墙不绕过",
            "https://www.facebook.com/watch/?v=… / share/v/…", false,
            "facebook.com", "fb.watch", "fb.com");
    static final PlatformApp REDDIT = new PlatformApp("reddit", "Reddit", "RD", 0xFFFF4500,
            "Reddit：公开帖子图文/视频链接抽取（不访问私有子版块）",
            "https://www.reddit.com/r/…/comments/…", true,
            "reddit.com", "redd.it");
    static final PlatformApp PINTEREST = new PlatformApp("pinterest", "Pinterest", "PT", 0xFFE60023,
            "Pinterest：公开 Pin 图片/视频解析尝试",
            "https://www.pinterest.com/pin/…", false,
            "pinterest.com", "pin.it");
    static final PlatformApp VIMEO = new PlatformApp("vimeo", "Vimeo", "VM", 0xFF1AB7EA,
            "Vimeo：公开页面基础信息与媒体链接",
            "https://vimeo.com/…", false,
            "vimeo.com");
    static final PlatformApp GENERIC = new PlatformApp(ContentItem.PLATFORM_GENERIC, "通用", "网",
            0xFF64748B, "通用：任意公开 http(s) 分享链接，自动识别 OpenGraph / JSON-LD / 正文并排版 TXT",
            "https://example.com/article/…", true);

    static final List<PlatformApp> ALL = Collections.unmodifiableList(Arrays.asList(
            BILIBILI, DOUYIN, XGIF, XIAOHONGSHU, WEIBO, KUAISHOU, WECHAT, ZHIHU, TOUTIAO,
            YOUTUBE, TIKTOK, INSTAGRAM, FACEBOOK, REDDIT, PINTEREST, VIMEO, GENERIC));

    private static final Pattern URL_PATTERN = Pattern.compile(
            "https?://[^\\s\"'<>]+", Pattern.CASE_INSENSITIVE);
    private static final int CACHE_LIMIT = 64;
    private static final Map<String, String> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });

    static List<PlatformApp> wheelApps() {
        List<PlatformApp> out = new ArrayList<>();
        for (PlatformApp app : ALL) {
            if (app.inWheel) out.add(app);
        }
        return out;
    }

    static PlatformApp forId(String id) {
        if (id != null) {
            for (PlatformApp app : ALL) {
                if (app.id.equals(id)) return app;
            }
        }
        return GENERIC;
    }

    /** 平台识别（纯 Java，带 LRU 缓存；只依赖预编译 Pattern，不在热路径编译正则）。 */
    static String detect(String text) {
        if (text == null) return "";
        String raw = text.trim();
        if (raw.isEmpty()) return "";
        String cached = CACHE.get(raw);
        if (cached != null) return cached;
        String low = raw.toLowerCase(Locale.ROOT);
        String result;
        Matcher urlMatcher = URL_PATTERN.matcher(low);
        if (urlMatcher.find()) {
            // 分享口令常带前缀文字和多行链接：只按第一条完整 URL 识别平台。
            String url = urlMatcher.group();
            result = ContentItem.PLATFORM_GENERIC;
            for (PlatformApp app : ALL) {
                if (app == GENERIC) continue;
                if (app.linkPattern.matcher(url).find()) {
                    result = app.id;
                    break;
                }
            }
        } else if (BilibiliAdapter.matches(low)) {
            result = ContentItem.PLATFORM_BILIBILI;
        } else if (low.contains("douyin.com") || low.contains("iesdouyin.com")) {
            result = ContentItem.PLATFORM_DOUYIN;
        } else {
            result = "";
        }
        CACHE.put(raw, result);
        return result;
    }

    static void clearCache() {
        CACHE.clear();
    }
}
