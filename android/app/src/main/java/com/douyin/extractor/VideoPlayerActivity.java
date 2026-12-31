package com.douyin.extractor;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;

/** In-app player for downloaded MP4 videos, opened from the 视频库 tab. */
public class VideoPlayerActivity extends Activity {

    static final String EXTRA_PATH = "video_path";
    static final String EXTRA_TITLE = "video_title";

    private VideoView video;
    private View titleBar;
    private Button fullscreenButton;
    private Button exitFullscreenButton;
    private boolean landscape;

    static Intent intentFor(Context context, String path, String title) {
        Intent intent = new Intent(context, VideoPlayerActivity.class);
        intent.putExtra(EXTRA_PATH, path);
        intent.putExtra(EXTRA_TITLE, title == null ? "" : title);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_video_player);
        video = findViewById(R.id.video_player_view);
        titleBar = findViewById(R.id.video_player_title_bar);
        fullscreenButton = findViewById(R.id.video_player_fullscreen);
        exitFullscreenButton = findViewById(R.id.video_player_exit_fullscreen);
        TextView titleView = findViewById(R.id.video_player_title);
        findViewById(R.id.video_player_close).setOnClickListener(v -> finish());
        fullscreenButton.setOnClickListener(v -> toggleFullscreen());
        exitFullscreenButton.setOnClickListener(v -> toggleFullscreen());

        String title = getIntent().getStringExtra(EXTRA_TITLE);
        titleView.setText(title == null || title.isEmpty()
                ? getString(R.string.tab_videos) : title);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null || !new File(path).isFile()) {
            Toast.makeText(this, R.string.video_player_missing, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        MediaController controls = new MediaController(this);
        controls.setAnchorView(video);
        video.setMediaController(controls);
        // Returning true keeps the framework from showing its own error dialog.
        video.setOnErrorListener((mp, what, extra) -> {
            Toast.makeText(this, R.string.video_player_error, Toast.LENGTH_SHORT).show();
            return true;
        });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        video.setVideoPath(path);
        video.start();
    }

    /** Toggles between portrait (with title bar) and landscape full screen. */
    void toggleFullscreen() {
        setLandscape(!landscape);
    }

    @SuppressLint("SourceLockedOrientationActivity")
    private void setLandscape(boolean value) {
        landscape = value;
        if (value) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            titleBar.setVisibility(View.GONE);
            exitFullscreenButton.setVisibility(View.VISIBLE);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            titleBar.setVisibility(View.VISIBLE);
            exitFullscreenButton.setVisibility(View.GONE);
        }
    }

    boolean isLandscape() {
        return landscape;
    }

    boolean keepScreenOn() {
        return (getWindow().getAttributes().flags
                & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (video != null) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (video != null && video.isPlaying()) {
            video.pause();
        }
    }

    @Override
    protected void onDestroy() {
        if (video != null) {
            video.stopPlayback();
        }
        super.onDestroy();
    }
}
