package com.douyin.extractor;

/**
 * 平台图标资源映射：Simple Icons 16.42.0（CC0-1.0）矢量图标与 Material Icons（Apache-2.0）
 * 通用/资讯/音乐符号，经 tint 后绘制在轮盘与枢纽上。未知平台返回 0，由控件回退到字形。
 */
final class PlatformIcons {
    private PlatformIcons() {
    }

    static int iconRes(String platformId) {
        if (platformId == null) return 0;
        switch (platformId) {
            case "douyin":
                return R.drawable.ic_platform_douyin;
            case "bilibili":
                return R.drawable.ic_platform_bilibili;
            case "xgif":
                return R.drawable.ic_platform_xgif;
            case "xiaohongshu":
                return R.drawable.ic_platform_xiaohongshu;
            case "weibo":
                return R.drawable.ic_platform_weibo;
            case "kuaishou":
                return R.drawable.ic_platform_kuaishou;
            case "wechat":
                return R.drawable.ic_platform_wechat;
            case "zhihu":
                return R.drawable.ic_platform_zhihu;
            case "toutiao":
                return R.drawable.ic_platform_toutiao;
            case "youtube":
                return R.drawable.ic_platform_youtube;
            case "tiktok":
                return R.drawable.ic_platform_tiktok;
            case "instagram":
                return R.drawable.ic_platform_instagram;
            case "facebook":
                return R.drawable.ic_platform_facebook;
            case "reddit":
                return R.drawable.ic_platform_reddit;
            case "pinterest":
                return R.drawable.ic_platform_pinterest;
            case "vimeo":
                return R.drawable.ic_platform_vimeo;
            case "generic":
                return R.drawable.ic_platform_generic;
            default:
                return 0;
        }
    }
}
