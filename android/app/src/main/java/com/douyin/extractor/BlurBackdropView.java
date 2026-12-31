package com.douyin.extractor;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewTreeObserver;

/**
 * Frosted-glass backdrop that samples a sibling content view and draws it
 * blurred behind translucent bars/sheets.
 *
 * <p>The approach mirrors the public design of Dimezis/BlurView (sample the
 * target into a downscaled bitmap, then blur): API 31+ uses the real Gaussian
 * {@link RenderEffect#createBlurEffect} path on the snapshot view, while older
 * releases fall back to the Stack Blur Java implementation (see
 * {@link StackBlur}, adapted from wasabeef/Blurry, Apache-2.0). The snapshot is
 * only the small region behind this view, so re-capturing while a panel scrolls
 * or a bottom sheet animates stays cheap.</p>
 */
public final class BlurBackdropView extends View {

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final android.graphics.RectF drawRect = new android.graphics.RectF();
    private final int[] targetLocation = new int[2];
    private final int[] selfLocation = new int[2];
    private View target;
    private ViewTreeObserver observer;
    private boolean observing;
    private volatile Bitmap snapshot;
    private float radiusDp = 18f;
    private float downscale = 4f;
    private int fallbackColor;
    private int[] pixelBuffer;
    private int lastHash;
    private boolean hasHash;
    private volatile boolean stackBlurred;

    private final ViewTreeObserver.OnPreDrawListener preDrawListener =
            new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (target == null || !isShown() || getWidth() <= 0 || getHeight() <= 0) {
                        return true;
                    }
                    // Capturing only on real draw passes keeps idle cost at zero:
                    // invalidate() once when the tiny snapshot actually changed,
                    // then the follow-up pass sees the same hash and stops.
                    if (capture()) {
                        invalidate();
                    }
                    return true;
                }
            };

    public BlurBackdropView(Context context) {
        this(context, null);
    }

    public BlurBackdropView(Context context, AttributeSet attrs) {
        super(context, attrs);
        fallbackColor = context.getColor(R.color.canvas);
        setWillNotDraw(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Api31Impl.apply(this, radiusDp * getResources().getDisplayMetrics().density);
        }
    }

    public void setBlurRadiusDp(float radiusDp) {
        this.radiusDp = Math.max(0f, radiusDp);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Api31Impl.apply(this, this.radiusDp * getResources().getDisplayMetrics().density);
        }
    }

    public void setDownscale(float downscale) {
        this.downscale = Math.max(1.5f, downscale);
    }

    public void setFallbackColor(int color) {
        this.fallbackColor = color;
    }

    /** Starts sampling {@code content} (a sibling behind this view). */
    public void attachTo(View content) {
        if (observer != null && observing) {
            try {
                if (observer.isAlive()) {
                    observer.removeOnPreDrawListener(preDrawListener);
                }
            } catch (IllegalStateException ignored) {
                // The old target's observer is already gone.
            }
        }
        observing = false;
        target = content;
        if (target != null) {
            observer = target.getViewTreeObserver();
            observer.addOnPreDrawListener(preDrawListener);
            observing = true;
        }
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (target != null && !observing) {
            observer = target.getViewTreeObserver();
            observer.addOnPreDrawListener(preDrawListener);
            observing = true;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (observer != null && observing) {
            try {
                if (observer.isAlive()) {
                    observer.removeOnPreDrawListener(preDrawListener);
                }
            } catch (IllegalStateException ignored) {
                // Nothing left to unregister.
            }
        }
        observing = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Do not expand a wrap_content parent to the full AT_MOST height; FrameLayout
        // remeasures match_parent children once the real parent size is known.
        setMeasuredDimension(resolveSize(0, widthMeasureSpec),
                resolveSize(0, heightMeasureSpec));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw || h != oldh) {
            snapshot = null;
            hasHash = false;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (snapshot == null || snapshot.isRecycled()) {
            return;
        }
        drawRect.set(0, 0, getWidth(), getHeight());
        canvas.drawBitmap(snapshot, null, drawRect, paint);
    }

    /** Captures the region behind this view and returns true when it changed. */
    private boolean capture() {
        if (target == null || getWidth() <= 0 || getHeight() <= 0
                || target.getWidth() <= 0 || target.getHeight() <= 0) {
            return false;
        }
        int sw = Math.max(1, Math.round(getWidth() / downscale));
        int sh = Math.max(1, Math.round(getHeight() / downscale));
        if (snapshot == null || snapshot.isRecycled()
                || snapshot.getWidth() != sw || snapshot.getHeight() != sh) {
            snapshot = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            hasHash = false;
        }
        snapshot.eraseColor(fallbackColor);
        Canvas canvas = new Canvas(snapshot);
        target.getLocationOnScreen(targetLocation);
        getLocationOnScreen(selfLocation);
        canvas.scale(sw / (float) getWidth(), sh / (float) getHeight());
        canvas.translate(targetLocation[0] - selfLocation[0],
                targetLocation[1] - selfLocation[1]);
        try {
            target.draw(canvas);
        } catch (RuntimeException ignored) {
            // A view transitioning out can disappear mid-draw; keep the last frame.
        }

        int count = sw * sh;
        if (pixelBuffer == null || pixelBuffer.length != count) {
            pixelBuffer = new int[count];
        }
        snapshot.getPixels(pixelBuffer, 0, sw, 0, 0, sw, sh);
        int hash = 17;
        for (int i = 0; i < count; i++) {
            hash = hash * 31 + pixelBuffer[i];
        }
        boolean changed = !hasHash || hash != lastHash;
        lastHash = hash;
        hasHash = true;

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            int radius = Math.max(1, Math.round(radiusDp
                    * getResources().getDisplayMetrics().density / downscale));
            StackBlur.blur(pixelBuffer, sw, sh, radius);
            snapshot.setPixels(pixelBuffer, 0, sw, 0, 0, sw, sh);
            stackBlurred = true;
        } else {
            stackBlurred = false;
        }
        return changed;
    }

    boolean hasSnapshot() {
        return snapshot != null && !snapshot.isRecycled();
    }

    boolean usedStackBlur() {
        return stackBlurred;
    }

    int snapshotWidth() {
        return snapshot == null ? 0 : snapshot.getWidth();
    }

    @TargetApi(31)
    private static final class Api31Impl {
        static void apply(View view, float radiusPx) {
            view.setRenderEffect(RenderEffect.createBlurEffect(
                    radiusPx, radiusPx, Shader.TileMode.CLAMP));
        }
    }
}
