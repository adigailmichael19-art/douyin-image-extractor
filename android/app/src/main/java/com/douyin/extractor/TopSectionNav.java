package com.douyin.extractor;

import android.app.Activity;
import android.content.Intent;

/**
 * 1.11 顶部三段切换的目标页与导航；1.12 增加轻量横向淡入转场。
 * - 提取器：主界面，使用 CLEAR_TOP + SINGLE_TOP 回到已存在的实例并清掉上方二级页；
 * - 文档工具 / 大模型评论区：使用 REORDER_TO_FRONT 复用已有实例，保持页面内输入/结果状态；
 * - 左右方向按页签顺序计算，170ms 快滑 + 淡入，替代原先的 0 动画硬切，减少“闪一下”的卡顿感。
 */
final class TopSectionNav {

    static final long TRANSITION_DURATION_MS = 170L;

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

    static int sectionOf(Activity activity) {
        if (activity instanceof DocumentToolsActivity) return TopSectionBar.SECTION_DOCUMENTS;
        if (activity instanceof CommentAnalysisActivity) return TopSectionBar.SECTION_COMMENTS;
        return TopSectionBar.SECTION_EXTRACT;
    }

    static boolean isForward(Activity from, int section) {
        return section > sectionOf(from);
    }

    @SuppressWarnings("deprecation")
    static void open(Activity from, int section) {
        if (from == null) return;
        Class<?> target = targetFor(section);
        if (from.getClass() == target) return;
        boolean forward = isForward(from, section);
        Intent intent = new Intent(from, target);
        intent.addFlags(flagsFor(section));
        from.startActivity(intent);
        if (forward) {
            from.overridePendingTransition(R.anim.section_enter_forward,
                    R.anim.section_exit_forward);
        } else {
            from.overridePendingTransition(R.anim.section_enter_backward,
                    R.anim.section_exit_backward);
        }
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
