package com.douyin.extractor;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.02 轮盘式平台选择器：扇区随手指旋转并吸附到顶部指针，中央玻璃枢纽
 * 显示当前应用，选中后回调给提取页更新能力提示与路由。
 */
public class PlatformWheelView extends View {
    public interface OnPlatformSelectedListener {
        void onPlatformSelected(PlatformApp app, boolean byUser);
    }

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private final Path wedgePath = new Path();
    private final Path pointerPath = new Path();

    private final List<PlatformApp> apps = new ArrayList<>();
    private int selectedIndex = 0;
    private float rotationDeg = 0f;
    private ValueAnimator animator;
    private OnPlatformSelectedListener listener;
    private float lastTouchAngle;
    private boolean dragging;
    private boolean moved;

    public PlatformWheelView(Context context) {
        this(context, null);
    }

    public PlatformWheelView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(true);
        setFocusable(true);
        strokePaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setTextAlign(Paint.Align.CENTER);
        glyphPaint.setTypeface(Typeface.DEFAULT_BOLD);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        hubPaint.setColor(0xF2FFFFFF);
        pointerPaint.setColor(0xFF0F172A);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void setPlatforms(List<PlatformApp> platformApps) {
        apps.clear();
        if (platformApps != null) apps.addAll(platformApps);
        if (selectedIndex >= apps.size()) selectedIndex = 0;
        rotationDeg = WheelMath.rotationForIndex(selectedIndex, apps.size());
        invalidate();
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

    /** 选中指定平台；animate=true 时沿最短角度旋转过去。 */
    public void selectPlatform(String platformId, boolean animate) {
        if (apps.isEmpty()) return;
        int target = -1;
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).id.equals(platformId)) {
                target = i;
                break;
            }
        }
        if (target < 0) target = apps.size() - 1;
        boolean changed = target != selectedIndex;
        selectedIndex = target;
        float targetRotation = WheelMath.rotationForIndex(target, apps.size());
        if (animate && isAttachedToWindow()) {
            animateRotationBy(WheelMath.shortestDelta(rotationDeg, targetRotation), 260L, true);
        } else {
            cancelAnimator();
            rotationDeg = targetRotation;
            invalidate();
        }
        if (changed && listener != null) listener.onPlatformSelected(getSelectedApp(), false);
        updateContentDescription();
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

    private void animateRotationBy(float delta, long duration, final boolean notify) {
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

    private void snapToIndex(int index) {
        selectedIndex = ((index % apps.size()) + apps.size()) % apps.size();
        float target = WheelMath.rotationForIndex(selectedIndex, apps.size());
        float delta = WheelMath.shortestDelta(rotationDeg, target);
        cancelAnimator();
        final float start = rotationDeg;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(220L);
        animator.setInterpolator(new DecelerateInterpolator(1.8f));
        animator.addUpdateListener(animation -> {
            float t = (float) animation.getAnimatedValue();
            rotationDeg = WheelMath.normalize(start + delta * t);
            invalidate();
        });
        animator.start();
        updateContentDescription();
        if (listener != null) listener.onPlatformSelected(getSelectedApp(), true);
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

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int count = apps.size();
        if (count == 0) return;
        float width = getWidth();
        float height = getHeight();
        float cx = width / 2f;
        float cy = height / 2f + dp(4);
        float radius = Math.max(dp(40), Math.min(width * 0.42f, height * 0.47f));
        float inner = radius * 0.52f;
        float sector = 360f / count;

        // 底板与玻璃环
        fillPaint.setColor(Color.WHITE);
        fillPaint.setAlpha(150);
        canvas.drawCircle(cx, cy, radius + dp(8), fillPaint);
        strokePaint.setStrokeWidth(dp(1));
        strokePaint.setColor(0x337C8BA5);
        canvas.drawCircle(cx, cy, radius + dp(8), strokePaint);

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius);
        for (int i = 0; i < count; i++) {
            PlatformApp app = apps.get(i);
            float start = rotationDeg + i * sector;
            float sweep = sector - 2.2f;
            boolean selected = i == selectedIndex;
            int base = app.color;
            if (selected) {
                fillPaint.setColor(base);
                fillPaint.setAlpha(235);
            } else {
                fillPaint.setColor(blend(base, Color.WHITE, 0.82f));
                fillPaint.setAlpha(205);
            }
            wedgePath.reset();
            wedgePath.moveTo(cx + (float) Math.cos(Math.toRadians(start)) * inner,
                    cy + (float) Math.sin(Math.toRadians(start)) * inner);
            wedgePath.arcTo(arcRect, start, sweep);
            wedgePath.lineTo(cx + (float) Math.cos(Math.toRadians(start + sweep)) * inner,
                    cy + (float) Math.sin(Math.toRadians(start + sweep)) * inner);
            wedgePath.close();
            canvas.drawPath(wedgePath, fillPaint);

            // 扇区图标（平台字形）
            float mid = start + sweep / 2f;
            float tx = cx + (float) Math.cos(Math.toRadians(mid)) * (inner + radius) / 2f;
            float ty = cy + (float) Math.sin(Math.toRadians(mid)) * (inner + radius) / 2f;
            glyphPaint.setColor(selected ? Color.WHITE : base);
            glyphPaint.setTextSize(dp(selected ? 17 : 15));
            canvas.drawText(app.glyph, tx, ty + dp(5.5f), glyphPaint);

            if (selected) {
                labelPaint.setColor(Color.WHITE);
                labelPaint.setTextSize(dp(9.5f));
                canvas.drawText(app.label, tx, ty + dp(19f), labelPaint);
            }
        }

        // 中央枢纽
        hubPaint.setColor(0xF5FFFFFF);
        canvas.drawCircle(cx, cy, inner - dp(2), hubPaint);
        strokePaint.setStrokeWidth(dp(1.2f));
        strokePaint.setColor(0x267C8BA5);
        canvas.drawCircle(cx, cy, inner - dp(2), strokePaint);
        PlatformApp selected = getSelectedApp();
        glyphPaint.setColor(selected.color);
        glyphPaint.setTextSize(dp(23));
        canvas.drawText(selected.glyph, cx, cy + dp(1), glyphPaint);
        labelPaint.setColor(0xFF475569);
        labelPaint.setTextSize(dp(10.5f));
        canvas.drawText(selected.label.length() > 6
                ? selected.label.substring(0, 6) : selected.label, cx, cy + dp(19), labelPaint);

        // 顶部指针
        pointerPath.reset();
        pointerPath.moveTo(cx, cy - radius - dp(1));
        pointerPath.lineTo(cx - dp(7), cy - radius - dp(14));
        pointerPath.lineTo(cx + dp(7), cy - radius - dp(14));
        pointerPath.close();
        canvas.drawPath(pointerPath, pointerPaint);
    }

    private static int blend(int from, int to, float ratio) {
        float inv = 1f - ratio;
        int r = (int) (Color.red(from) * inv + Color.red(to) * ratio);
        int g = (int) (Color.green(from) * inv + Color.green(to) * ratio);
        int b = (int) (Color.blue(from) * inv + Color.blue(to) * ratio);
        return Color.rgb(r, g, b);
    }

    private float touchAngle(float x, float y) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f + dp(4);
        return WheelMath.normalize((float) Math.toDegrees(Math.atan2(y - cy, x - cx)));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (apps.isEmpty()) return false;
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelAnimator();
                lastTouchAngle = touchAngle(x, y);
                dragging = true;
                moved = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return true;
                float angle = touchAngle(x, y);
                float delta = WheelMath.shortestDelta(lastTouchAngle, angle);
                if (Math.abs(delta) > 1.2f) moved = true;
                if (Math.abs(delta) < 180f) rotationDeg = WheelMath.normalize(rotationDeg + delta);
                lastTouchAngle = angle;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                if (moved) {
                    snapToIndex(WheelMath.nearestIndex(rotationDeg, apps.size()));
                } else {
                    float tapAngle = touchAngle(x, y);
                    int tapped = WheelMath.indexForTouch(tapAngle, rotationDeg, apps.size());
                    snapToIndex(tapped);
                }
                performClick();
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
        cancelAnimator();
        super.onDetachedFromWindow();
    }
}
