package com.douyin.extractor;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewTreeObserver;

/**
 * Frosted-glass backdrop that samples a sibling content view and draws it
 * blurred behind translucent bars/sheets.
 *
 * <p>The approach mirrors the public design of Dimezis/BlurView and
 * wasabeef/Blurry: sample the target into a downscaled bitmap, blur it and
 * draw the region behind this view. Since 5.3 the sample includes an expanded
 * border as wide as the blur radius, then the blurred center is cropped back
 * to the view bounds. Blurring pixels outside the bar prevents the clamped
 * edge streaks produced when a Gaussian effect only sees the bar's own pixels,
 * and keeps the result identical on every Android version (Stack Blur, see
 * {@link StackBlur}, adapted from wasabeef/Blurry, Apache-2.0). The snapshot
 * only covers the small region behind this view plus its border, so
 * re-capturing while a panel scrolls stays cheap.</p>
 */
public final class BlurBackdropView extends View {

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final RectF drawRect = new RectF();
    private final Rect sourceRect = new Rect();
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
    }

    public void setBlurRadiusDp(float radiusDp) {
        this.radiusDp = Math.max(0f, radiusDp);
        resetSnapshot();
    }

    public void setDownscale(float downscale) {
        this.downscale = Math.max(1.5f, downscale);
        resetSnapshot();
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

    private void resetSnapshot() {
        snapshot = null;
        hasHash = false;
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
            resetSnapshot();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (snapshot == null || snapshot.isRecycled()) {
            return;
        }
        drawRect.set(0, 0, getWidth(), getHeight());
        canvas.drawBitmap(snapshot, sourceRect, drawRect, paint);
    }

    /** Captures the region behind this view (plus blur border) and blurs it. */
    private boolean capture() {
        if (target == null || getWidth() <= 0 || getHeight() <= 0
                || target.getWidth() <= 0 || target.getHeight() <= 0) {
            return false;
        }
        int viewWidth = getWidth();
        int viewHeight = getHeight();
        float density = getResources().getDisplayMetrics().density;
        int radiusPx = Math.max(0, Math.round(radiusDp * density));
        // Sample a border around the view so the blur kernel sees real pixels
        // beyond the bar edges instead of clamping the edge row/column.
        int bleed = radiusPx;
        int regionWidth = viewWidth + bleed * 2;
        int regionHeight = viewHeight + bleed * 2;
        int sw = Math.max(1, Math.round(regionWidth / downscale));
        int sh = Math.max(1, Math.round(regionHeight / downscale));
        if (snapshot == null || snapshot.isRecycled()
                || snapshot.getWidth() != sw || snapshot.getHeight() != sh) {
            snapshot = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            hasHash = false;
        }
        snapshot.eraseColor(fallbackColor);
        Canvas canvas = new Canvas(snapshot);
        target.getLocationOnScreen(targetLocation);
        getLocationOnScreen(selfLocation);
        float sx = sw / (float) regionWidth;
        float sy = sh / (float) regionHeight;
        canvas.scale(sx, sy);
        canvas.translate(
                targetLocation[0] - (selfLocation[0] - bleed),
                targetLocation[1] - (selfLocation[1] - bleed));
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

        // Crop rectangle in the expanded snapshot that maps onto this view.
        sourceRect.set(
                Math.round(bleed * sx),
                Math.round(bleed * sy),
                Math.min(sw, Math.max(Math.round(bleed * sx) + 1,
                        Math.round((bleed + viewWidth) * sx))),
                Math.min(sh, Math.max(Math.round(bleed * sy) + 1,
                        Math.round((bleed + viewHeight) * sy))));

        int hash = 17;
        for (int i = 0; i < count; i++) {
            hash = hash * 31 + pixelBuffer[i];
        }
        boolean changed = !hasHash || hash != lastHash;
        lastHash = hash;
        hasHash = true;

        int blurRadius = Math.round(radiusPx * sx);
        if (blurRadius >= 1) {
            StackBlur.blur(pixelBuffer, sw, sh, blurRadius);
        }
        snapshot.setPixels(pixelBuffer, 0, sw, 0, 0, sw, sh);
        stackBlurred = true;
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

    int snapshotHeight() {
        return snapshot == null ? 0 : snapshot.getHeight();
    }
}
