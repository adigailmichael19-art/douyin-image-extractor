package com.douyin.extractor;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.04 轮盘式平台选择器：每个扇区使用对应平台主题色与真实应用图标，选中扇区常驻放大，
 * 切换时叠加一次弹性放大回弹；轮盘随手指旋转并吸附到顶部指针，中央枢纽显示当前应用。
 */
public class PlatformWheelView extends View {
    public interface OnPlatformSelectedListener {
        void onPlatformSelected(PlatformApp app, boolean byUser);
    }

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private final RectF selectedArcRect = new RectF();
    private final Path wedgePath = new Path();
    private final Path pointerPath = new Path();

    private final List<PlatformApp> apps = new ArrayList<>();
    private final List<Drawable> icons = new ArrayList<>();
    private int selectedIndex = 0;
    private float rotationDeg = 0f;
    private float selectionPop = 0f;
    private ValueAnimator animator;
    private ValueAnimator popAnimator;
    private OnPlatformSelectedListener listener;
    private float lastTouchAngle;
    private boolean dragging;
    private boolean moved;
    private boolean downInRing;

    public PlatformWheelView(Context context) {
        this(context, null);
    }

    public PlatformWheelView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(true);
        setFocusable(true);
        strokePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setTextAlign(Paint.Align.CENTER);
        glyphPaint.setTypeface(Typeface.DEFAULT_BOLD);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTypeface(Typeface.DEFAULT_BOLD);
        hubPaint.setColor(0xF5FFFFFF);
        pointerPaint.setColor(0xFF0F172A);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void setPlatforms(List<PlatformApp> platformApps) {
        apps.clear();
        if (platformApps != null) apps.addAll(platformApps);
        icons.clear();
        for (PlatformApp app : apps) {
            icons.add(loadIcon(app.id));
        }
        if (selectedIndex >= apps.size()) selectedIndex = 0;
        rotationDeg = WheelMath.rotationForIndex(selectedIndex, apps.size());
        selectionPop = 0f;
        updateContentDescription();
        invalidate();
    }

    private Drawable loadIcon(String platformId) {
        int res = PlatformIcons.iconRes(platformId);
        if (res == 0) return null;
        try {
            Drawable drawable = getResources().getDrawable(res, getContext().getTheme());
            return drawable == null ? null : drawable.mutate();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public void setOnPlatformSelectedListener(OnPlatformSelectedListener listener) {
        this.listener = listener;
    }

    public PlatformApp getSelectedApp() {
        if (apps.isEmpty()) return PlatformApp.GENERIC;
        return apps.get(Math.max(0, Math.min(selectedIndex, apps.size() - 1)));
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    /** 选中指定平台；animate=true 时沿最短角度旋转过去，并触发选中放大回弹。 */
    public void selectPlatform(String platformId, boolean animate) {
        if (apps.isEmpty()) return;
        int target = -1;
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).id.equals(platformId)) {
                target = i;
                break;
            }
        }
        if (target < 0) {
            target = apps.size() - 1;
            for (int i = 0; i < apps.size(); i++) {
                if (ContentItem.PLATFORM_GENERIC.equals(apps.get(i).id)) {
                    target = i;
                    break;
                }
            }
        }
        boolean changed = target != selectedIndex;
        selectedIndex = target;
        float targetRotation = WheelMath.rotationForIndex(target, apps.size());
        cancelAnimator();
        if (animate && isAttachedToWindow()) {
            animateRotationBy(WheelMath.shortestDelta(rotationDeg, targetRotation), 260L);
        } else {
            rotationDeg = targetRotation;
            invalidate();
        }
        if (changed) startSelectionPop();
        updateContentDescription();
        if (changed && listener != null) listener.onPlatformSelected(getSelectedApp(), false);
    }

    private void updateContentDescription() {
        PlatformApp app = getSelectedApp();
        setContentDescription("平台轮盘，当前选择 " + app.label + "：" + app.hint);
    }

    private void cancelAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private void cancelPopAnimator() {
        if (popAnimator != null) {
            popAnimator.cancel();
            popAnimator = null;
        }
    }

    /** 选中扇区的一次性突出放大回弹（峰值 1，结束回到 0），不改变轮盘旋转状态。 */
    private void startSelectionPop() {
        cancelPopAnimator();
        if (!isAttachedToWindow()) {
            selectionPop = 0f;
            invalidate();
            return;
        }
        popAnimator = ValueAnimator.ofFloat(0f, 1f);
        popAnimator.setDuration(340L);
        popAnimator.setInterpolator(new DecelerateInterpolator());
        popAnimator.addUpdateListener(animation -> {
            float t = (float) animation.getAnimatedValue();
            selectionPop = (float) Math.sin(Math.PI * Math.min(1f, t * 1.2f));
            invalidate();
        });
        popAnimator.start();
    }

    private void animateRotationBy(float delta, long duration) {
        if (apps.isEmpty()) return;
        cancelAnimator();
        final float start = rotationDeg;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(new DecelerateInterpolator(1.8f));
        animator.addUpdateListener(animation -> {
            float t = (float) animation.getAnimatedValue();
            rotationDeg = WheelMath.normalize(start + delta * t);
            invalidate();
        });
        animator.start();
    }

    private void snapToIndex(int index, boolean notify) {
        if (apps.isEmpty()) return;
        int next = ((index % apps.size()) + apps.size()) % apps.size();
        boolean changed = next != selectedIndex;
        selectedIndex = next;
        float target = WheelMath.rotationForIndex(selectedIndex, apps.size());
        float delta = WheelMath.shortestDelta(rotationDeg, target);
        cancelAnimator();
        if (Math.abs(delta) > 0.01f) {
            final float start = rotationDeg;
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(changed ? 220L : 160L);
            animator.setInterpolator(new DecelerateInterpolator(1.8f));
            animator.addUpdateListener(animation -> {
                float t = (float) animation.getAnimatedValue();
                rotationDeg = WheelMath.normalize(start + delta * t);
                invalidate();
            });
            animator.start();
        } else {
            rotationDeg = target;
            invalidate();
        }
        if (notify && changed) startSelectionPop();
        updateContentDescription();
        if (notify && changed && listener != null) listener.onPlatformSelected(getSelectedApp(), true);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = resolveSize(dp(188), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private float centerX() {
        return getWidth() / 2f;
    }

    private float centerY() {
        return getHeight() / 2f + dp(4);
    }

    /** 半径预留顶部指针、选中扇区外扩与底部安全边距，避免 286dp 卡片里被裁切。 */
    private float wheelRadius() {
        float cy = centerY();
        float maxByHeight = Math.min(cy - dp(22), getHeight() - cy - dp(14));
        return Math.max(dp(32), Math.min(centerX() * 0.84f, maxByHeight));
    }

    private float innerRadius() {
        return wheelRadius() * 0.52f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int count = apps.size();
        if (count == 0) return;
        float cx = centerX();
        float cy = centerY();
        float radius = wheelRadius();
        float inner = innerRadius();
        float sector = 360f / count;

        // 底板与玻璃环：半径已预留选中扇区外扩空间。
        fillPaint.setColor(Color.WHITE);
        fillPaint.setAlpha(150);
        canvas.drawCircle(cx, cy, radius + dp(11), fillPaint);
        strokePaint.setStrokeWidth(dp(1));
        strokePaint.setColor(0x337C8BA5);
        canvas.drawCircle(cx, cy, radius + dp(11), strokePaint);

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius);
        // 先画未选中扇区，再把选中扇区放大后压在最上层。
        for (int i = 0; i < count; i++) {
            if (i == selectedIndex) continue;
            PlatformApp app = apps.get(i);
            float start = rotationDeg + i * sector;
            float sweep = sector - 2.4f;
            fillPaint.setColor(blend(app.color, Color.WHITE, 0.80f));
            fillPaint.setAlpha(215);
            buildWedge(wedgePath, cx, cy, inner, arcRect, start, sweep);
            canvas.drawPath(wedgePath, fillPaint);

            float mid = start + sweep / 2f;
            float midR = inner + (radius - inner) * 0.58f;
            float tx = cx + (float) Math.cos(Math.toRadians(mid)) * midR;
            float ty = cy + (float) Math.sin(Math.toRadians(mid)) * midR;
            drawIconBadge(canvas, i, app, tx, ty, dp(9f), dp(5.8f),
                    Color.WHITE, 210, app.color, 232);
        }

        PlatformApp selected = getSelectedApp();
        float extra = dp(6f) + dp(7f) * selectionPop;
        float outerR = radius + extra;
        float sweep = sector - 1.2f;
        float start = rotationDeg + selectedIndex * sector;
        selectedArcRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);

        // 选中扇区光晕 + 主题色实心块 + 白色描边，突出放大层级。
        fillPaint.setColor(selected.color);
        fillPaint.setAlpha(52);
        buildWedge(wedgePath, cx, cy, inner, selectedArcRect, start, sweep);
        canvas.drawPath(wedgePath, fillPaint);

        fillPaint.setColor(selected.color);
        fillPaint.setAlpha(245);
        buildWedge(wedgePath, cx, cy, inner, selectedArcRect, start, sweep);
        canvas.drawPath(wedgePath, fillPaint);
        edgePaint.setStrokeWidth(dp(1.2f));
        edgePaint.setColor(0xCCFFFFFF);
        canvas.drawPath(wedgePath, edgePaint);

        float badgeR = dp(13.5f) + dp(4f) * selectionPop;
        float iconHalf = dp(8.4f) + dp(3f) * selectionPop;
        float mid = start + sweep / 2f;
        float midR = inner + (outerR - inner) * 0.55f;
        float tx = cx + (float) Math.cos(Math.toRadians(mid)) * midR;
        float ty = cy + (float) Math.sin(Math.toRadians(mid)) * midR;
        drawIconBadge(canvas, selectedIndex, selected, tx, ty, badgeR, iconHalf,
                Color.WHITE, 250, selected.color, 255);

        // 选中标签：按扇区可用弧宽自适应字号，避免长平台名溢出扇区。
        float labelRadial = Math.max(inner + dp(9f), midR - badgeR - dp(4f));
        float labelX = cx + (float) Math.cos(Math.toRadians(mid)) * labelRadial;
        float labelY = cy + (float) Math.sin(Math.toRadians(mid)) * labelRadial + dp(3.2f);
        float labelSize = selected.label.length() <= 3 ? 9.6f
                : selected.label.length() <= 5 ? 8.9f
                : selected.label.length() <= 7 ? 8.1f : 7.3f;
        labelPaint.setTextSize(dp(labelSize));
        float available = 2f * labelRadial * (float) Math.sin(Math.toRadians(sweep / 2f)) - dp(4f);
        float measured = labelPaint.measureText(selected.label);
        if (available > 0 && measured > available) {
            labelPaint.setTextSize(labelPaint.getTextSize() * available / measured);
        }
        labelPaint.setColor(Color.WHITE);
        labelPaint.setFakeBoldText(true);
        canvas.drawText(selected.label, labelX, labelY, labelPaint);

        // 中央枢纽：主题色描边环 + 大号图标 + 名称。
        float hubR = inner - dp(2f);
        hubPaint.setColor(0xF7FFFFFF);
        canvas.drawCircle(cx, cy, hubR, hubPaint);
        strokePaint.setStrokeWidth(dp(2.2f));
        strokePaint.setColor((selected.color & 0x00FFFFFF) | 0x66000000);
        canvas.drawCircle(cx, cy, hubR - dp(1.2f), strokePaint);
        strokePaint.setStrokeWidth(dp(1f));
        strokePaint.setColor(0x1F7C8BA5);
        canvas.drawCircle(cx, cy, hubR, strokePaint);
        drawIconBadge(canvas, selectedIndex, selected, cx, cy - dp(9f),
                dp(17.5f), dp(11.5f), 0x00FFFFFF, 0, selected.color, 255);
        labelPaint.setTextSize(dp(10.6f));
        labelPaint.setFakeBoldText(true);
        labelPaint.setColor(0xFF334155);
        float hubAvail = inner * 1.65f;
        float hubMeasured = labelPaint.measureText(selected.label);
        if (hubMeasured > hubAvail) {
            labelPaint.setTextSize(labelPaint.getTextSize() * hubAvail / hubMeasured);
        }
        canvas.drawText(selected.label, cx, cy + dp(26f), labelPaint);

        // 顶部指针（最后绘制，压在放大后的选中扇区上方保持醒目）。
        pointerPath.reset();
        pointerPath.moveTo(cx, cy - radius - dp(2));
        pointerPath.lineTo(cx - dp(7.5f), cy - radius - dp(15));
        pointerPath.lineTo(cx + dp(7.5f), cy - radius - dp(15));
        pointerPath.close();
        canvas.drawPath(pointerPath, pointerPaint);
    }

    private static void buildWedge(Path path, float cx, float cy, float inner,
                                   RectF rect, float start, float sweep) {
        path.reset();
        path.moveTo(cx + (float) Math.cos(Math.toRadians(start)) * inner,
                cy + (float) Math.sin(Math.toRadians(start)) * inner);
        path.arcTo(rect, start, sweep);
        path.lineTo(cx + (float) Math.cos(Math.toRadians(start + sweep)) * inner,
                cy + (float) Math.sin(Math.toRadians(start + sweep)) * inner);
        path.close();
    }

    /**
     * 画圆形图标徽章：有矢量图标时用主题色 tint 绘制，缺失时回退为平台字形。
     * bgAlpha=0 时不画底色圆（仅用于中央枢纽内部）。
     */
    private void drawIconBadge(Canvas canvas, int iconIndex, PlatformApp app,
                               float cx, float cy, float badgeRadius, float iconHalf,
                               int bgColor, int bgAlpha, int iconColor, int iconAlpha) {
        if (bgAlpha > 0) {
            fillPaint.setColor(bgColor);
            fillPaint.setAlpha(bgAlpha);
            canvas.drawCircle(cx, cy, badgeRadius, fillPaint);
        }
        Drawable icon = iconIndex >= 0 && iconIndex < icons.size() ? icons.get(iconIndex) : null;
        if (icon != null) {
            icon.setTint(iconColor);
            icon.setAlpha(iconAlpha);
            icon.setBounds(Math.round(cx - iconHalf), Math.round(cy - iconHalf),
                    Math.round(cx + iconHalf), Math.round(cy + iconHalf));
            icon.draw(canvas);
        } else {
            glyphPaint.setColor(iconColor);
            glyphPaint.setAlpha(iconAlpha);
            glyphPaint.setTextSize(iconHalf * 2f);
            canvas.drawText(app.glyph, cx, cy + iconHalf * 0.72f, glyphPaint);
        }
    }

    private static int blend(int from, int to, float ratio) {
        float inv = 1f - ratio;
        int r = (int) (Color.red(from) * inv + Color.red(to) * ratio);
        int g = (int) (Color.green(from) * inv + Color.green(to) * ratio);
        int b = (int) (Color.blue(from) * inv + Color.blue(to) * ratio);
        return Color.rgb(r, g, b);
    }

    private float touchAngle(float x, float y) {
        return WheelMath.normalize((float) Math.toDegrees(
                Math.atan2(y - centerY(), x - centerX())));
    }

    private void setParentIntercept(boolean disallow) {
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(disallow);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (apps.isEmpty()) return false;
        float x = event.getX();
        float y = event.getY();
        float distance = (float) Math.hypot(x - centerX(), y - centerY());
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (distance > wheelRadius() + dp(14)) {
                    dragging = false;
                    return false;
                }
                setParentIntercept(true);
                cancelAnimator();
                lastTouchAngle = touchAngle(x, y);
                downInRing = distance >= innerRadius() * 0.92f;
                dragging = true;
                moved = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                float angle = touchAngle(x, y);
                float delta = WheelMath.shortestDelta(lastTouchAngle, angle);
                if (Math.abs(delta) > 1.2f) moved = true;
                if (Math.abs(delta) < 180f) rotationDeg = WheelMath.normalize(rotationDeg + delta);
                lastTouchAngle = angle;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) return false;
                dragging = false;
                setParentIntercept(false);
                if (moved) {
                    snapToIndex(WheelMath.nearestIndex(rotationDeg, apps.size()), true);
                } else if (downInRing) {
                    int tapped = WheelMath.indexForTouch(touchAngle(x, y), rotationDeg, apps.size());
                    snapToIndex(tapped, true);
                } else {
                    invalidate();
                }
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                setParentIntercept(false);
                snapToIndex(selectedIndex, false);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        setParentIntercept(false);
        dragging = false;
        cancelAnimator();
        cancelPopAnimator();
        super.onDetachedFromWindow();
    }
}
