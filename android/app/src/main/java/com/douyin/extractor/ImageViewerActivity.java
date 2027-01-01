package com.douyin.extractor;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Full-screen image viewer with swipe navigation, pinch zoom, double-tap zoom
 * and drag-to-pan (3.0). The image never leaves the viewport edge; switching
 * images resets the transform.
 */
public class ImageViewerActivity extends Activity {

    static final String EXTRA_PATHS = "viewer_paths";
    static final String EXTRA_INDEX = "viewer_index";

    private static final int MAX_DIMENSION = 2048;
    private static final float MAX_SCALE = 6f;
    private static final float DOUBLE_TAP_SCALE = 2.5f;
    private static final int SWIPE_DISTANCE = 120;
    private static final int SWIPE_VELOCITY = 200;

    private final List<String> paths = new ArrayList<>();
    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];

    private ImageView image;
    private TextView counter;
    private int index;
    private float baseScale = 1f;
    private GestureDetector gestures;
    private ScaleGestureDetector scales;
    private ShareSheet shareSheet;

    static Intent intentFor(Context context, List<String> paths, int index) {
        Intent intent = new Intent(context, ImageViewerActivity.class);
        intent.putStringArrayListExtra(EXTRA_PATHS, new ArrayList<>(paths));
        intent.putExtra(EXTRA_INDEX, index);
        return intent;
    }

    ShareSheet shareSheet() {
        if (shareSheet == null) {
            shareSheet = new ShareSheet(this);
        }
        return shareSheet;
    }

    /** Shares the image currently shown by the viewer. */
    void shareCurrent() {
        if (paths.isEmpty() || index < 0 || index >= paths.size()) {
            return;
        }
        File file = new File(paths.get(index));
        if (!file.isFile()) {
            Toast.makeText(this, R.string.share_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        shareSheet().showFiles(Collections.singletonList(file));
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (shareSheet != null) {
            shareSheet.dismiss();
        }
    }

    @Override
    protected void onDestroy() {
        if (shareSheet != null) {
            shareSheet.dismiss();
            shareSheet = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image_viewer);
        image = findViewById(R.id.viewer_image);
        counter = findViewById(R.id.viewer_counter);
        findViewById(R.id.viewer_close).setOnClickListener(v -> finish());
        findViewById(R.id.viewer_share).setOnClickListener(v -> shareCurrent());

        ArrayList<String> extra = getIntent().getStringArrayListExtra(EXTRA_PATHS);
        if (extra != null) {
            paths.addAll(extra);
        }
        index = getIntent().getIntExtra(EXTRA_INDEX, 0);
        if (index < 0 || index >= paths.size()) {
            index = 0;
        }

        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                handleDoubleTap(e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2,
                                    float distanceX, float distanceY) {
                if (e1 == null || e2 == null || scales.isInProgress()) {
                    return false;
                }
                if (currentScale() > baseScale * 1.01f) {
                    panBy(-distanceX, -distanceY);
                    return true;
                }
                return false;
            }

            @Override
            public boolean onFling(MotionEvent down, MotionEvent up, float velocityX, float velocityY) {
                if (down == null || up == null || currentScale() > baseScale * 1.01f) {
                    return false;
                }
                float dx = up.getX() - down.getX();
                float dy = up.getY() - down.getY();
                if (Math.abs(dx) > SWIPE_DISTANCE && Math.abs(dx) > Math.abs(dy)
                        && Math.abs(velocityX) > SWIPE_VELOCITY) {
                    if (dx < 0) {
                        showNext();
                    } else {
                        showPrevious();
                    }
                    return true;
                }
                return false;
            }
        });
        scales = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        float current = currentScale();
                        if (current <= 0f) {
                            return false;
                        }
                        float target = Math.max(baseScale,
                                Math.min(MAX_SCALE, current * detector.getScaleFactor()));
                        float applied = target / current;
                        matrix.postScale(applied, applied,
                                detector.getFocusX(), detector.getFocusY());
                        constrainAndApply();
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector detector) {
                        if (currentScale() < baseScale * 1.02f) {
                            fitToView();
                        } else {
                            constrainAndApply();
                        }
                    }
                });

        showImage();
        // The view has no size yet during onCreate; fit again once it is laid out.
        image.post(this::fitToView);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        boolean handled = scales.onTouchEvent(event);
        handled = gestures.onTouchEvent(event) || handled;
        return handled || super.onTouchEvent(event);
    }

    void showNext() {
        if (index < paths.size() - 1) {
            index++;
            showImage();
        }
    }

    void showPrevious() {
        if (index > 0) {
            index--;
            showImage();
        }
    }

    int currentIndex() {
        return index;
    }

    /** Double tap: zoom to 2.5x around the tap point, or fit the image again. */
    void handleDoubleTap(float x, float y) {
        if (paths.isEmpty() || image == null || image.getDrawable() == null) {
            return;
        }
        if (isZoomed()) {
            fitToView();
            return;
        }
        float current = currentScale();
        if (current <= 0f || baseScale <= 0f) {
            return;
        }
        float target = Math.min(MAX_SCALE, baseScale * DOUBLE_TAP_SCALE);
        float factor = target / current;
        matrix.postScale(factor, factor, x, y);
        constrainAndApply();
    }

    /** Drags the zoomed image and clamps it inside the viewport. */
    void panBy(float dx, float dy) {
        if (image == null || image.getDrawable() == null) {
            return;
        }
        matrix.postTranslate(dx, dy);
        constrainAndApply();
    }

    boolean isZoomed() {
        return currentScale() > baseScale * 1.01f;
    }

    float baseScale() {
        return baseScale;
    }

    /**
     * Keeps the scaled image covering the viewport when it is larger than the
     * view, or centred when it is smaller; then applies the matrix.
     */
    private void constrainAndApply() {
        Drawable drawable = image.getDrawable();
        if (drawable == null) {
            return;
        }
        matrix.getValues(values);
        float scaleX = values[Matrix.MSCALE_X];
        float scaleY = values[Matrix.MSCALE_Y];
        float width = drawable.getIntrinsicWidth() * scaleX;
        float height = drawable.getIntrinsicHeight() * scaleY;
        if (width <= 0f || height <= 0f) {
            return;
        }
        int viewWidth = image.getWidth() > 0
                ? image.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int viewHeight = image.getHeight() > 0
                ? image.getHeight() : getResources().getDisplayMetrics().heightPixels;
        float tx = values[Matrix.MTRANS_X];
        float ty = values[Matrix.MTRANS_Y];
        if (width <= viewWidth) {
            tx = (viewWidth - width) / 2f;
        } else {
            tx = Math.max(viewWidth - width, Math.min(0f, tx));
        }
        if (height <= viewHeight) {
            ty = (viewHeight - height) / 2f;
        } else {
            ty = Math.max(viewHeight - height, Math.min(0f, ty));
        }
        values[Matrix.MTRANS_X] = tx;
        values[Matrix.MTRANS_Y] = ty;
        matrix.setValues(values);
        image.setImageMatrix(matrix);
    }

    private void showImage() {
        if (paths.isEmpty()) {
            counter.setText("");
            image.setImageDrawable(null);
            return;
        }
        counter.setText(getString(R.string.viewer_counter, index + 1, paths.size()));
        matrix.reset();
        image.setImageBitmap(decode(paths.get(index)));
        fitToView();
    }

    private void fitToView() {
        Drawable drawable = image.getDrawable();
        if (drawable == null || drawable.getIntrinsicWidth() <= 0
                || drawable.getIntrinsicHeight() <= 0) {
            return;
        }
        int viewWidth = image.getWidth() > 0
                ? image.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int viewHeight = image.getHeight() > 0
                ? image.getHeight() : getResources().getDisplayMetrics().heightPixels;
        RectF source = new RectF(0, 0,
                drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight());
        RectF destination = new RectF(0, 0, viewWidth, viewHeight);
        matrix.setRectToRect(source, destination, Matrix.ScaleToFit.CENTER);
        image.setImageMatrix(matrix);
        baseScale = currentScale();
    }

    float currentScale() {
        matrix.getValues(values);
        return values[Matrix.MSCALE_X];
    }

    float translationX() {
        matrix.getValues(values);
        return values[Matrix.MTRANS_X];
    }

    float translationY() {
        matrix.getValues(values);
        return values[Matrix.MTRANS_Y];
    }

    float[] matrixValues() {
        float[] copy = new float[9];
        matrix.getValues(copy);
        return copy;
    }

    private Bitmap decode(String path) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        int largest = Math.max(bounds.outWidth, bounds.outHeight);
        int sample = 1;
        while (largest / sample > MAX_DIMENSION) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(path, options);
    }
}
