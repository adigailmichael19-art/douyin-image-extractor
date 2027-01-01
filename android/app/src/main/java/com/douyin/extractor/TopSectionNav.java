package com.douyin.extractor;

import android.app.Activity;
import android.content.Intent;

/**
 * 1.11 顶部三段切换的目标页与转场：
 * - 提取器：主界面，使用 CLEAR_TOP + SINGLE_TOP 回到已存在的实例并清掉上方二级页；
 * - 文档工具 / 大模型评论区：使用 REORDER_TO_FRONT 复用已有实例，保持页面内输入/结果状态；
 * - 页面切换不播放左右滑入动画，贴近抖音顶部页签的横切手感。
 */
final class TopSectionNav {

    private TopSectionNav() {
    }

    static Class<?> targetFor(int section) {
        switch (section) {
            case TopSectionBar.SECTION_DOCUMENTS:
                return DocumentToolsActivity.class;
            case TopSectionBar.SECTION_COMMENTS:
                return CommentAnalysisActivity.class;
            case TopSectionBar.SECTION_EXTRACT:
            default:
                return MainActivity.class;
        }
    }

    static int flagsFor(int section) {
        if (section == TopSectionBar.SECTION_EXTRACT) {
            return Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP;
        }
        return Intent.FLAG_ACTIVITY_REORDER_TO_FRONT;
    }

    static void open(Activity from, int section) {
        if (from == null) return;
        Class<?> target = targetFor(section);
        if (from.getClass() == target) return;
        Intent intent = new Intent(from, target);
        intent.addFlags(flagsFor(section));
        from.startActivity(intent);
        from.overridePendingTransition(0, 0);
    }

    static TopSectionBar.OnSectionClickListener listener(final Activity activity) {
        return section -> open(activity, section);
    }

    static void attach(Activity activity, TopSectionBar bar, int activeSection) {
        if (activity == null || bar == null) return;
        bar.setActiveSection(activeSection);
        bar.setOnSectionClickListener(listener(activity));
    }
}
