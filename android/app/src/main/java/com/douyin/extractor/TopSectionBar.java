package com.douyin.extractor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 1.11 顶部三段切换栏（参考抖音顶部页签）：提取器 / 文档工具 / 大模型评论区。
 * 1.12 流畅性优化 + 1.13 单 Activity 直切：
 * - 选中态用 setFakeBoldText + 轻量缩放动画，避免每次切换重建 Typeface 触发整栏重新测量；
 * - 1.13 三个页面内嵌在同一 Activity，顶栏只构建一次，指示条动画不再被 Activity 启动/转场打断；
 * - 指示条 160ms、缩放 110ms、1.04 倍，仅栏宽真正变化时回位，普通 onLayout 不打断动画；
 * - 点击后宿主同步切换内容视图，指示条与内容过渡在同一个窗口/同一帧循环中完成。
 */
public class TopSectionBar extends FrameLayout {

    public static final int SECTION_EXTRACT = 0;
    public static final int SECTION_DOCUMENTS = 1;
    public static final int SECTION_COMMENTS = 2;
    public static final int SECTION_COUNT = 3;
    public static final int BAR_HEIGHT_DP = 52;
    static final long INDICATOR_DURATION_MS = 160L;
    static final long TAB_SCALE_DURATION_MS = 110L;
    static final float ACTIVE_SCALE = 1.04f;

    private static final int COLOR_ACTIVE = 0xFFFFFFFF;
    private static final int COLOR_INACTIVE = 0xFF94A7A3;
    private static final int COLOR_INDICATOR = 0xFFFE2C55;

    private static final int[] LABEL_RES = {
            R.string.top_tab_extract,
            R.string.top_tab_documents,
            R.string.top_tab_comments
    };

    public interface OnSectionClickListener {
        void onSectionClick(int section);
    }

    private final LinearLayout tabs;
    private final TextView[] labels = new TextView[SECTION_COUNT];
    private final View indicator;
    private int activeSection = SECTION_EXTRACT;
    private OnSectionClickListener listener;
    private int lastTabsWidth;
    private int pendingSection = -1;

    public TopSectionBar(Context context) {
        this(context, null);
    }

    public TopSectionBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(false);
        setBackground(buildBarBackground());
        setElevation(dp(2));

        tabs = new LinearLayout(context);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBaselineAligned(false);
        addView(tabs, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT, Gravity.TOP | Gravity.START));

        for (int i = 0; i < SECTION_COUNT; i++) {
            final int section = i;
            TextView tab = new TextView(context);
            tab.setGravity(Gravity.CENTER);
            tab.setText(LABEL_RES[i]);
            tab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            tab.setSingleLine(true);
            tab.setIncludeFontPadding(false);
            tab.setPadding(dp(3), 0, dp(3), 0);
            tab.setClickable(true);
            tab.setFocusable(true);
            tab.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x33FFFFFF), null, null));
            tab.setOnClickListener(v -> {
                // 1.13：选中态与指示条动画统一由宿主切换流程调用 setActiveSection(section, true)，
                // 这里只上报点击，避免同一次点击把指示条先动画再硬对齐。
                if (listener != null) {
                    listener.onSectionClick(section);
                } else if (activeSection != section) {
                    setActiveSection(section, true);
                }
            });
            labels[i] = tab;
            tabs.addView(tab, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        }

        indicator = new View(context);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.RECTANGLE);
        dot.setCornerRadius(dp(2));
        dot.setColor(COLOR_INDICATOR);
        indicator.setBackground(dot);
        LayoutParams dotLp = new LayoutParams(dp(20), dp(3), Gravity.BOTTOM | Gravity.START);
        dotLp.bottomMargin = dp(6);
        addView(indicator, dotLp);

        styleTabs(false);
    }

    private GradientDrawable buildBarBackground() {
        int edge = getResources().getColor(R.color.world, getContext().getTheme());
        int glow = getResources().getColor(R.color.world_2, getContext().getTheme());
        int middle = blendColors(edge, glow, 0.32f);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{edge, middle, edge});
        bg.setShape(GradientDrawable.RECTANGLE);
        return bg;
    }

    static int blendColors(int from, int to, float ratio) {
        float r = Math.max(0f, Math.min(1f, ratio));
        int a = Math.round(((from >>> 24) & 0xFF) * (1f - r) + ((to >>> 24) & 0xFF) * r);
        int red = Math.round(((from >>> 16) & 0xFF) * (1f - r) + ((to >>> 16) & 0xFF) * r);
        int green = Math.round(((from >>> 8) & 0xFF) * (1f - r) + ((to >>> 8) & 0xFF) * r);
        int blue = Math.round((from & 0xFF) * (1f - r) + (to & 0xFF) * r);
        return (a << 24) | (red << 16) | (green << 8) | blue;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    public static int labelResFor(int section) {
        if (section < 0 || section >= SECTION_COUNT) return LABEL_RES[0];
        return LABEL_RES[section];
    }

    public int getActiveSection() {
        return activeSection;
    }

    public void setOnSectionClickListener(OnSectionClickListener listener) {
        this.listener = listener;
    }

    public void setActiveSection(int section) {
        setActiveSection(section, false);
    }

    public void setActiveSection(int section, boolean animate) {
        if (section < 0 || section >= SECTION_COUNT) section = SECTION_EXTRACT;
        final int targetSection = section;
        boolean changed = activeSection != targetSection;
        if (!changed) return;
        activeSection = targetSection;
        boolean animated = animate;
        styleTabs(animated);
        if (animated && tabs.getWidth() > 0) {
            moveIndicator(targetSection, true);
        } else {
            pendingSection = targetSection;
            if (tabs.getWidth() > 0) {
                moveIndicator(targetSection, false);
            } else {
                post(this::flushPendingIndicator);
            }
        }
    }

    private void flushPendingIndicator() {
        if (tabs.getWidth() <= 0) return;
        int section = pendingSection >= 0 ? pendingSection : activeSection;
        pendingSection = -1;
        moveIndicator(section, false);
    }

    private void styleTabs(boolean animate) {
        for (int i = 0; i < SECTION_COUNT; i++) {
            TextView tab = labels[i];
            if (tab == null) continue;
            boolean selected = i == activeSection;
            tab.setSelected(selected);
            tab.setTextColor(selected ? COLOR_ACTIVE : COLOR_INACTIVE);
            // fake bold 只触发重绘，不触发 TextView 重新测量/整栏 layout，切换更稳。
            tab.getPaint().setFakeBoldText(selected);
            tab.setContentDescription(getContext().getString(labelResFor(i))
                    + (selected ? "，已选中" : ""));
            float targetScale = selected ? ACTIVE_SCALE : 1f;
            if (animate) {
                tab.animate().cancel();
                tab.animate().scaleX(targetScale).scaleY(targetScale)
                        .setDuration(TAB_SCALE_DURATION_MS)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else {
                tab.animate().cancel();
                tab.setScaleX(targetScale);
                tab.setScaleY(targetScale);
            }
        }
    }

    private float targetXFor(int section) {
        if (tabs.getWidth() <= 0 || indicator.getWidth() <= 0) return Float.NaN;
        View target = tabs.getChildAt(section);
        if (target == null) return Float.NaN;
        return target.getLeft() + (target.getWidth() - indicator.getWidth()) / 2f;
    }

    private void moveIndicator(int section, boolean animate) {
        float targetX = targetXFor(section);
        if (Float.isNaN(targetX)) {
            pendingSection = section;
            return;
        }
        indicator.animate().cancel();
        if (!animate) {
            indicator.setTranslationX(targetX);
            indicator.setAlpha(1f);
            return;
        }
        indicator.animate()
                .translationX(targetX)
                .setDuration(INDICATOR_DURATION_MS)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int width = tabs.getWidth();
        if (width <= 0) return;
        if (width != lastTabsWidth) {
            // 只有栏宽真正改变（首帧 / 旋转 / 字号变化）才硬对齐，普通重绘不打断滑动动画。
            lastTabsWidth = width;
            indicator.animate().cancel();
            float targetX = targetXFor(activeSection);
            if (!Float.isNaN(targetX)) {
                indicator.setTranslationX(targetX);
            }
            pendingSection = -1;
        } else if (pendingSection >= 0) {
            int section = pendingSection;
            pendingSection = -1;
            float targetX = targetXFor(section);
            if (!Float.isNaN(targetX)) {
                indicator.setTranslationX(targetX);
            }
        }
    }
}
