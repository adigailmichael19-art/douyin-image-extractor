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

import java.util.ArrayList;
import java.util.List;

/** Full-screen image viewer with swipe navigation and pinch zoom. */
public class ImageViewerActivity extends Activity {

    static final String EXTRA_PATHS = "viewer_paths";
    static final String EXTRA_INDEX = "viewer_index";

    private static final int MAX_DIMENSION = 2048;
    private static final float MAX_SCALE = 6f;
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

    static Intent intentFor(Context context, List<String> paths, int index) {
        Intent intent = new Intent(context, ImageViewerActivity.class);
        intent.putStringArrayListExtra(EXTRA_PATHS, new ArrayList<>(paths));
        intent.putExtra(EXTRA_INDEX, index);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image_viewer);
        image = findViewById(R.id.viewer_image);
        counter = findViewById(R.id.viewer_counter);
        findViewById(R.id.viewer_close).setOnClickListener(v -> finish());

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
                        image.setImageMatrix(matrix);
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector detector) {
                        if (currentScale() < baseScale * 1.02f) {
                            fitToView();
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

    private void showImage() {
        if (paths.isEmpty()) {
            counter.setText("");
            image.setImageDrawable(null);
            return;
        }
        counter.setText(getString(R.string.viewer_counter, index + 1, paths.size()));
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

    private float currentScale() {
        matrix.getValues(values);
        return values[Matrix.MSCALE_X];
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
