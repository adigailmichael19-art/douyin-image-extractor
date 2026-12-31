package com.douyin.extractor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Lightweight Bilibili-style seek bar: thin rounded track, lighter buffered
 * portion, pink progress and a thumb that grows while dragging. Implemented
 * directly on Canvas so the visuals match the player on every Android 7+ API.
 */
public final class PlayerSeekBar extends View {

    public interface OnSeekListener {
        void onSeekStart(PlayerSeekBar bar);

        void onSeekChanged(PlayerSeekBar bar, int progress, boolean fromUser);

        void onSeekEnd(PlayerSeekBar bar, int progress);
    }

    public static final int MAX = PlayerGestureMath.PROGRESS_MAX;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bufferedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;
    private final float trackHeight;
    private final float thumbRadius;

    private int progress;
    private int secondaryProgress;
    private boolean tracking;
    private OnSeekListener listener;

    public PlayerSeekBar(Context context) {
        this(context, null);
    }

    public PlayerSeekBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        trackHeight = 3.5f * density;
        thumbRadius = 6f * density;
        trackPaint.setColor(0x59FFFFFF);
        bufferedPaint.setColor(0x80FFFFFF);
        progressPaint.setColor(getResources().getColor(R.color.player_pink, context.getTheme()));
        thumbPaint.setColor(0xFFFFFFFF);
        setFocusable(true);
        setClickable(true);
        setWillNotDraw(false);
    }

    public void setOnSeekListener(OnSeekListener listener) {
        this.listener = listener;
    }

    /** Progress in 0..1000 (same scale as {@link #MAX}). */
    public int getProgress() {
        return progress;
    }

    public int getSecondaryProgress() {
        return secondaryProgress;
    }

    public boolean isTracking() {
        return tracking;
    }

    public void setProgress(int value) {
        int clamped = Math.max(0, Math.min(MAX, value));
        if (progress != clamped) {
            progress = clamped;
            invalidate();
        }
    }

    public void setSecondaryProgress(int value) {
        int clamped = Math.max(0, Math.min(MAX, value));
        if (secondaryProgress != clamped) {
            secondaryProgress = clamped;
            invalidate();
        }
    }

    /** X coordinate (view-local) of the thumb center for the current progress. */
    public float getThumbCenterX() {
        float left = trackLeft();
        float right = trackRight();
        return left + (right - left) * progress / (float) MAX;
    }

    private float trackLeft() {
        return thumbRadius + 4f * density;
    }

    private float trackRight() {
        return Math.max(trackLeft(), getWidth() - thumbRadius - 4f * density);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredWidth = (int) (220 * density);
        int desiredHeight = (int) (32 * density);
        setMeasuredDimension(resolveSize(desiredWidth, widthMeasureSpec),
                resolveSize(desiredHeight, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float centerY = getHeight() / 2f;
        float left = trackLeft();
        float right = trackRight();
        float radius = trackHeight / 2f;
        rect.set(left, centerY - radius, right, centerY + radius);
        canvas.drawRoundRect(rect, radius, radius, trackPaint);

        if (secondaryProgress > 0) {
            float bufRight = left + (right - left) * secondaryProgress / (float) MAX;
            rect.set(left, centerY - radius, bufRight, centerY + radius);
            canvas.drawRoundRect(rect, radius, radius, bufferedPaint);
        }
        if (progress > 0) {
            float progRight = left + (right - left) * progress / (float) MAX;
            rect.set(left, centerY - radius, progRight, centerY + radius);
            canvas.drawRoundRect(rect, radius, radius, progressPaint);
        }
        float radiusThumb = tracking ? thumbRadius + 2f * density : thumbRadius;
        canvas.drawCircle(getThumbCenterX(), centerY, radiusThumb, thumbPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                tracking = true;
                updateFromTouch(event.getX());
                if (listener != null) {
                    listener.onSeekStart(this);
                    listener.onSeekChanged(this, progress, true);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (tracking) {
                    updateFromTouch(event.getX());
                    if (listener != null) {
                        listener.onSeekChanged(this, progress, true);
                    }
                    invalidate();
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
                if (tracking) {
                    updateFromTouch(event.getX());
                    tracking = false;
                    if (listener != null) {
                        listener.onSeekChanged(this, progress, true);
                        listener.onSeekEnd(this, progress);
                    }
                    invalidate();
                    performClick();
                    return true;
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                if (tracking) {
                    tracking = false;
                    if (listener != null) {
                        listener.onSeekEnd(this, progress);
                    }
                    invalidate();
                    return true;
                }
                break;
            default:
                break;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void updateFromTouch(float x) {
        float left = trackLeft();
        float right = trackRight();
        float ratio = right <= left ? 0f : (x - left) / (right - left);
        int value = Math.round(Math.max(0f, Math.min(1f, ratio)) * MAX);
        if (progress != value) {
            progress = value;
        }
    }
}
