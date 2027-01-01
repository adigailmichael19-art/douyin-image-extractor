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
 * 1.11 顶部三段切换栏（参考抖音顶部页签）：
 * 提取器 / 文档工具 / 大模型评论区。
 *
 * 深色通栏 + 选中白色加粗 + 底部粉色短指示条（滑动过渡）+ 点按水波纹；
 * 三个主功能页共用同一条顶栏，点击即可横向切换。
 */
public class TopSectionBar extends FrameLayout {

    public static final int SECTION_EXTRACT = 0;
    public static final int SECTION_DOCUMENTS = 1;
    public static final int SECTION_COMMENTS = 2;
    public static final int SECTION_COUNT = 3;
    public static final int BAR_HEIGHT_DP = 52;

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
                if (activeSection != section) {
                    setActiveSection(section, true);
                }
                if (listener != null) listener.onSectionClick(section);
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

        styleTabs();
    }

    private GradientDrawable buildBarBackground() {
        // 1.11：顶栏两端取 @color/world，与状态栏颜色完全衔接（浅色 #0F2322 / 夜间 #081211），
        // 中部向 @color/world_2 轻微提亮，保持深色通栏层次。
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
        activeSection = targetSection;
        styleTabs();
        if (changed && animate) {
            post(() -> moveIndicator(targetSection, true));
        } else {
            post(() -> moveIndicator(targetSection, false));
        }
    }

    private void styleTabs() {
        for (int i = 0; i < SECTION_COUNT; i++) {
            TextView tab = labels[i];
            if (tab == null) continue;
            boolean selected = i == activeSection;
            tab.setSelected(selected);
            tab.setTextColor(selected ? COLOR_ACTIVE : COLOR_INACTIVE);
            tab.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
            tab.setContentDescription(getContext().getString(labelResFor(i))
                    + (selected ? "，已选中" : ""));
            tab.animate().cancel();
            tab.setScaleX(selected ? 1.06f : 1f);
            tab.setScaleY(selected ? 1.06f : 1f);
        }
    }

    private void moveIndicator(int section, boolean animate) {
        if (tabs.getWidth() <= 0) return;
        View target = tabs.getChildAt(section);
        if (target == null) return;
        float targetX = target.getLeft() + (target.getWidth() - indicator.getWidth()) / 2f;
        indicator.animate().cancel();
        if (!animate) {
            indicator.setTranslationX(targetX);
            indicator.setAlpha(1f);
            return;
        }
        indicator.animate()
                .translationX(targetX)
                .setDuration(240L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        indicator.animate().cancel();
        if (tabs.getWidth() > 0) {
            View target = tabs.getChildAt(activeSection);
            if (target != null) {
                indicator.setTranslationX(target.getLeft()
                        + (target.getWidth() - indicator.getWidth()) / 2f);
            }
        }
    }
}
