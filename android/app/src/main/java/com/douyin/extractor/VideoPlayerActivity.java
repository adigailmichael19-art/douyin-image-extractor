package com.douyin.extractor;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Collections;

/**
 * 5.1 Bilibili-inspired local video player. The interaction model follows the
 * public Bilibili-style players surveyed on GitHub: a dark immersive surface,
 * top gradient title bar, bottom frosted control strip with pink progress and
 * speed chip, center play / replay button, plus double-tap seek / play,
 * horizontal swipe seek, left brightness and right volume drags, fullscreen
 * with screen lock and smooth auto-hiding controls. Playback uses the platform
 * MediaPlayer on a TextureView (no third-party binary dependency).
 */
public class VideoPlayerActivity extends Activity {

    static final String EXTRA_PATH = "video_path";
    static final String EXTRA_TITLE = "video_title";
    private static final String PREFS = "player_prefs";
    private static final String KEY_SPEED = "playback_speed";
    private static final long AUTO_HIDE_MS = 3500L;
    private static final long TICK_MS = 200L;

    private static final int TOUCH_NONE = 0;
    private static final int TOUCH_SEEK = 1;
    private static final int TOUCH_BRIGHTNESS = 2;
    private static final int TOUCH_VOLUME = 3;

    // Player state
    private MediaPlayer player;
    private Surface surface;
    private TextureView surfaceView;
    private String videoPath;
    private boolean prepared;
    private boolean playing;
    private boolean completed;
    private boolean buffering;
    private boolean hasError;
    private boolean destroyed;
    private boolean autoPlayOnPrepare = true;
    private boolean pausedByLifecycle;
    private boolean pausedForFocus;
    private int durationMs;
    private int currentPositionMs;
    private int resumePositionMs;
    private int videoWidth;
    private int videoHeight;
    private float playbackSpeed = 1.0f;

    // Chrome / views
    private View root;
    private View gestureLayer;
    private View titleBar;
    private View bottomBar;
    private View centerPlayButton;
    private View loadingView;
    private View hudView;
    private View lockButton;
    private View fullscreenButton;
    private View exitFullscreenButton;
    private TextView titleView;
    private TextView timeCurrent;
    private TextView timeTotal;
    private TextView speedButton;
    private TextView hudText;
    private TextView stateText;
    private TextView seekBubble;
    private ImageView hudIcon;
    private ImageButton playPauseButton;
    private ImageButton backButton;
    private PlayerSeekBar seekBar;
    private AlertDialog speedDialog;
    private ShareSheet shareSheet;

    // Interaction state
    private boolean landscape;
    private boolean controlsLocked;
    private boolean controlsVisible = true;
    private boolean centerPlayShown;
    private boolean loadingShown;
    private boolean hudVisible;
    private boolean userTracking;
    private boolean bubbleVisible;
    private int touchMode = TOUCH_NONE;
    private float downX;
    private float downY;
    private float startBrightness;
    private int startVolume;
    private int maxVolume = 1;
    private int startPositionMs;
    private int seekPreviewMs;

    private GestureDetector gestureDetector;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Audio focus
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private boolean hasAudioFocus;

    static Intent intentFor(Context context, String path, String title) {
        Intent intent = new Intent(context, VideoPlayerActivity.class);
        intent.putExtra(EXTRA_PATH, path);
        intent.putExtra(EXTRA_TITLE, title == null ? "" : title);
        return intent;
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_video_player);

        root = findViewById(R.id.video_player_root);
        surfaceView = findViewById(R.id.video_player_surface);
        gestureLayer = findViewById(R.id.video_player_gesture_layer);
        titleBar = findViewById(R.id.video_player_title_bar);
        bottomBar = findViewById(R.id.video_player_bottom_bar);
        centerPlayButton = findViewById(R.id.video_player_center_play);
        loadingView = findViewById(R.id.video_player_loading);
        hudView = findViewById(R.id.video_player_hud);
        lockButton = findViewById(R.id.video_player_lock);
        fullscreenButton = findViewById(R.id.video_player_fullscreen);
        exitFullscreenButton = findViewById(R.id.video_player_exit_fullscreen);
        titleView = findViewById(R.id.video_player_title);
        timeCurrent = findViewById(R.id.video_player_time_current);
        timeTotal = findViewById(R.id.video_player_time_total);
        speedButton = findViewById(R.id.video_player_speed);
        hudText = findViewById(R.id.video_player_hud_text);
        stateText = findViewById(R.id.video_player_state_text);
        seekBubble = findViewById(R.id.video_player_seek_bubble);
        hudIcon = findViewById(R.id.video_player_hud_icon);
        playPauseButton = findViewById(R.id.video_player_play_pause);
        backButton = findViewById(R.id.video_player_back);
        seekBar = findViewById(R.id.video_player_seekbar);

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        playbackSpeed = PlayerTime.clampSpeed(prefs.getFloat(KEY_SPEED, 1.0f));
        speedButton.setText(PlayerTime.formatSpeed(playbackSpeed));

        String title = getIntent().getStringExtra(EXTRA_TITLE);
        titleView.setText(title == null || title.isEmpty()
                ? getString(R.string.tab_videos) : title);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null || !new File(path).isFile()) {
            Toast.makeText(this, R.string.video_player_missing, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        videoPath = path;
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audioManager != null) {
            maxVolume = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        }

        bindControls();
        bindSeekBar();
        setupGestureDetector();
        setupSurface();
        updateUiState();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void bindControls() {
        backButton.setOnClickListener(v -> finish());
        playPauseButton.setOnClickListener(v -> togglePlayPause());
        centerPlayButton.setOnClickListener(v -> togglePlayPause());
        fullscreenButton.setOnClickListener(v -> toggleFullscreen());
        exitFullscreenButton.setOnClickListener(v -> toggleFullscreen());
        speedButton.setOnClickListener(v -> showSpeedDialog());
        lockButton.setOnClickListener(v -> setControlsLocked(!controlsLocked));
        findViewById(R.id.video_player_share).setOnClickListener(v -> shareCurrentVideo());
        gestureLayer.setOnTouchListener((v, event) -> onGestureTouch(event));
    }

    private void setupSurface() {
        surfaceView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                if (destroyed) {
                    return;
                }
                surface = new Surface(texture);
                ensurePlayer();
                updateTransform();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
                updateTransform();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                // Only auto-resume after a surface recreation when playback was running.
                autoPlayOnPrepare = playing;
                releasePlayer(true);
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture texture) {
                // no-op
            }
        });
        surfaceView.addOnLayoutChangeListener((v, left, top, right, bottom,
                                               oldLeft, oldTop, oldRight, oldBottom) ->
                updateTransform());
    }

    private void releasePlayer(boolean keepPosition) {
        if (player != null) {
            try {
                if (prepared && keepPosition) {
                    resumePositionMs = player.getCurrentPosition();
                }
            } catch (RuntimeException ignored) {
                // player already in error state
            }
            try {
                player.reset();
            } catch (RuntimeException ignored) {
                // ignore
            }
            try {
                player.release();
            } catch (RuntimeException ignored) {
                // ignore
            }
            player = null;
        }
        prepared = false;
        playing = false;
        buffering = false;
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (landscape) {
            applySystemBars();
        }
        if (player != null && prepared) {
            startTicker();
            if (pausedByLifecycle && !completed) {
                pausedByLifecycle = false;
                startPlaybackInternal();
            } else {
                updateUiState();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (shareSheet != null) {
            shareSheet.dismiss();
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        handler.removeCallbacks(hideControlsRunnable);
        handler.removeCallbacks(progressTicker);
        hideHud();
        hideSeekBubble();
        if (speedDialog != null && speedDialog.isShowing()) {
            speedDialog.dismiss();
        }
        if (player != null && prepared) {
            try {
                currentPositionMs = player.getCurrentPosition();
            } catch (RuntimeException ignored) {
                // ignore
            }
            if (playing) {
                pausedByLifecycle = true;
                autoPlayOnPrepare = false;
                try {
                    if (player.isPlaying()) {
                        player.pause();
                    }
                } catch (RuntimeException ignored) {
                    // ignore
                }
                playing = false;
                updateUiState();
            }
        }
    }

    ShareSheet shareSheet() {
        if (shareSheet == null) {
            shareSheet = new ShareSheet(this);
        }
        return shareSheet;
    }

    /** Shares the currently playing local MP4 through the in-app share sheet. */
    void shareCurrentVideo() {
        if (videoPath == null) {
            return;
        }
        File file = new File(videoPath);
        if (!file.isFile()) {
            Toast.makeText(this, R.string.video_player_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        shareSheet().showFiles(Collections.singletonList(file));
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (shareSheet != null) {
            shareSheet.dismiss();
            shareSheet = null;
        }
        handler.removeCallbacksAndMessages(null);
        if (speedDialog != null && speedDialog.isShowing()) {
            speedDialog.dismiss();
        }
        speedDialog = null;
        releasePlayer(false);
        abandonAudioFocus();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (landscape) {
            toggleFullscreen();
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        surfaceView.post(this::updateTransform);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && landscape) {
            applySystemBars();
        }
    }

    // ------------------------------------------------------------------
    // MediaPlayer
    // ------------------------------------------------------------------

    private void ensurePlayer() {
        if (player != null || surface == null || videoPath == null || destroyed) {
            return;
        }
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            mp.setSurface(surface);
            mp.setDataSource(videoPath);
            mp.setOnPreparedListener(this::onPrepared);
            mp.setOnCompletionListener(this::onCompletion);
            mp.setOnErrorListener((mediaPlayer, what, extra) -> {
                onPlayerError();
                return true;
            });
            mp.setOnInfoListener(this::onInfo);
            mp.setOnBufferingUpdateListener((mediaPlayer, percent) -> {
                // Local files are fully available once prepared; keep the buffered track full.
                if (!prepared && percent >= 0 && !completed) {
                    seekBar.setSecondaryProgress(Math.min(100, percent) * 10);
                }
            });
            mp.setOnVideoSizeChangedListener((mediaPlayer, width, height) -> {
                videoWidth = width;
                videoHeight = height;
                updateTransform();
            });
            player = mp;
            prepared = false;
            hasError = false;
            completed = false;
            buffering = false;
            playing = false;
            updateUiState();
            mp.prepareAsync();
        } catch (Exception e) {
            onPlayerError();
        }
    }

    private void onPrepared(MediaPlayer mp) {
        if (destroyed || mp != player) {
            return;
        }
        try {
            prepared = true;
            hasError = false;
            completed = false;
            buffering = false;
            durationMs = Math.max(0, mp.getDuration());
            timeTotal.setText(PlayerTime.format(durationMs));
            seekBar.setSecondaryProgress(PlayerSeekBar.MAX);
            int width = mp.getVideoWidth();
            int height = mp.getVideoHeight();
            if (width > 0 && height > 0) {
                videoWidth = width;
                videoHeight = height;
            }
            updateTransform();
            applySpeedParams(playbackSpeed);
            if (resumePositionMs > 0 && resumePositionMs < durationMs) {
                currentPositionMs = resumePositionMs;
                try {
                    mp.seekTo(currentPositionMs);
                } catch (RuntimeException ignored) {
                    // ignore
                }
            } else {
                currentPositionMs = 0;
            }
            if (autoPlayOnPrepare) {
                startPlaybackInternal();
            } else {
                playing = false;
                showControls(false);
                updateUiState();
            }
            startTicker();
            // Local files sometimes skip MEDIA_INFO_VIDEO_RENDERING_START.
            handler.postDelayed(this::clearInitialBuffering, 500L);
        } catch (RuntimeException e) {
            onPlayerError();
        }
    }

    private void clearInitialBuffering() {
        if (prepared && !hasError && buffering) {
            buffering = false;
            updateUiState();
        }
    }

    private void onCompletion(MediaPlayer mp) {
        if (destroyed || mp != player) {
            return;
        }
        playing = false;
        completed = true;
        buffering = false;
        currentPositionMs = durationMs;
        seekBar.setProgress(PlayerSeekBar.MAX);
        timeCurrent.setText(PlayerTime.format(durationMs));
        handler.removeCallbacks(hideControlsRunnable);
        handler.removeCallbacks(progressTicker);
        showControls(false);
        updateUiState();
    }

    private void onPlayerError() {
        hasError = true;
        prepared = false;
        playing = false;
        buffering = false;
        completed = false;
        handler.removeCallbacks(hideControlsRunnable);
        handler.removeCallbacks(progressTicker);
        showControls(false);
        updateUiState();
        Toast.makeText(this, R.string.video_player_error, Toast.LENGTH_SHORT).show();
    }

    private boolean onInfo(MediaPlayer mp, int what, int extra) {
        if (mp != player) {
            return false;
        }
        switch (what) {
            case MediaPlayer.MEDIA_INFO_BUFFERING_START:
                if (playing) {
                    buffering = true;
                    updateUiState();
                }
                break;
            case MediaPlayer.MEDIA_INFO_BUFFERING_END:
                buffering = false;
                updateUiState();
                break;
            case MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START:
                buffering = false;
                updateUiState();
                break;
            default:
                break;
        }
        return false;
    }

    private void applySpeedParams(float speed) {
        if (player == null) {
            return;
        }
        try {
            PlaybackParams params = player.getPlaybackParams();
            params.setSpeed(speed);
            player.setPlaybackParams(params);
        } catch (RuntimeException first) {
            try {
                player.setPlaybackParams(new PlaybackParams().setSpeed(speed));
            } catch (RuntimeException ignored) {
                // Some devices reject non-default speed on certain codecs; keep playing.
            }
        }
    }

    /** Changes playback speed while preserving the paused/playing state. */
    void setPlaybackSpeed(float speed) {
        playbackSpeed = PlayerTime.clampSpeed(speed);
        speedButton.setText(PlayerTime.formatSpeed(playbackSpeed));
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putFloat(KEY_SPEED, playbackSpeed).apply();
        if (player != null && prepared) {
            boolean shouldKeepPlaying = playing;
            applySpeedParams(playbackSpeed);
            if (!shouldKeepPlaying) {
                try {
                    if (player.isPlaying()) {
                        player.pause();
                    }
                } catch (RuntimeException ignored) {
                    // ignore
                }
            }
        }
    }

    float playbackSpeed() {
        return playbackSpeed;
    }

    void showSpeedDialog() {
        handler.removeCallbacks(hideControlsRunnable);
        final float[] speeds = PlayerTime.SPEEDS;
        String[] labels = {
                getString(R.string.player_speed_05),
                getString(R.string.player_speed_075),
                getString(R.string.player_speed_10),
                getString(R.string.player_speed_125),
                getString(R.string.player_speed_15),
                getString(R.string.player_speed_20),
        };
        int checked = PlayerTime.nearestSpeedIndex(playbackSpeed);
        speedDialog = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.player_speed_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    setPlaybackSpeed(speeds[which]);
                    dialog.dismiss();
                })
                .setOnDismissListener(dialog -> {
                    speedDialog = null;
                    if (playing && !completed) {
                        scheduleHideControls();
                    }
                })
                .show();
    }

    boolean isSpeedDialogShowing() {
        return speedDialog != null && speedDialog.isShowing();
    }

    AlertDialog speedDialogForTest() {
        return speedDialog;
    }

    // ------------------------------------------------------------------
    // Playback control
    // ------------------------------------------------------------------

    void togglePlayPause() {
        if (!prepared || hasError) {
            return;
        }
        if (completed) {
            completed = false;
            currentPositionMs = 0;
            seekBar.setProgress(0);
            timeCurrent.setText(PlayerTime.format(0));
            // MediaPlayer stays at the end after completion: rewind before starting again.
            try {
                player.seekTo(0);
            } catch (RuntimeException ignored) {
                // ignore
            }
            startPlaybackInternal();
            return;
        }
        if (playing) {
            pausePlaybackInternal(true);
        } else {
            startPlaybackInternal();
        }
    }

    private void startPlaybackInternal() {
        if (player == null || !prepared || hasError) {
            return;
        }
        autoPlayOnPrepare = true;
        requestAudioFocus();
        try {
            player.start();
        } catch (RuntimeException e) {
            onPlayerError();
            return;
        }
        playing = true;
        completed = false;
        buffering = false;
        pausedByLifecycle = false;
        pausedForFocus = false;
        hideHud();
        updateUiState();
        startTicker();
        showControls(true);
    }

    private void pausePlaybackInternal(boolean byUser) {
        if (player != null && prepared) {
            try {
                if (player.isPlaying()) {
                    player.pause();
                }
                currentPositionMs = PlayerTime.clampPosition(player.getCurrentPosition(), durationMs);
            } catch (RuntimeException ignored) {
                // ignore
            }
        }
        playing = false;
        autoPlayOnPrepare = false;
        if (byUser) {
            pausedForFocus = false;
        }
        handler.removeCallbacks(progressTicker);
        updateUiState();
        if (!controlsLocked) {
            showControls(false);
        }
    }

    private void startTicker() {
        handler.removeCallbacks(progressTicker);
        handler.post(progressTicker);
    }

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            if (destroyed) {
                return;
            }
            if (player != null && prepared) {
                try {
                    int position = player.getCurrentPosition();
                    int duration = player.getDuration();
                    if (duration > 0 && duration != durationMs) {
                        durationMs = duration;
                        timeTotal.setText(PlayerTime.format(duration));
                    }
                    if (!userTracking && !seekBar.isTracking()) {
                        currentPositionMs = PlayerTime.clampPosition(position, durationMs);
                        if (durationMs > 0) {
                            seekBar.setProgress(PlayerGestureMath.progressPermille(
                                    currentPositionMs, durationMs));
                        }
                        timeCurrent.setText(PlayerTime.format(currentPositionMs));
                    }
                } catch (RuntimeException ignored) {
                    // player released or in transient state
                }
            }
            handler.postDelayed(this, TICK_MS);
        }
    };

    /** Seeks immediately and updates the time label / progress bar. */
    void seekToMs(int positionMs) {
        if (!prepared || durationMs <= 0) {
            return;
        }
        int target = PlayerTime.clampPosition(positionMs, durationMs);
        try {
            player.seekTo(target);
        } catch (RuntimeException ignored) {
            // ignore
        }
        currentPositionMs = target;
        if (completed) {
            completed = false;
            playing = false;
        }
        seekBar.setProgress(PlayerGestureMath.progressPermille(target, durationMs));
        timeCurrent.setText(PlayerTime.format(target));
        updateUiState();
    }

    // ------------------------------------------------------------------
    // UI state & chrome animations
    // ------------------------------------------------------------------

    private void updateUiState() {
        if (destroyed || loadingView == null) {
            return;
        }
        boolean showLoading = !hasError && (!prepared || buffering);
        boolean showState = hasError || buffering || !prepared;
        String text = hasError
                ? getString(R.string.video_player_error)
                : (buffering ? getString(R.string.player_buffering)
                : (!prepared ? getString(R.string.player_loading) : ""));
        setLoadingVisible(showLoading);
        stateText.setText(text);
        stateText.setVisibility(showState ? View.VISIBLE : View.GONE);

        boolean showCenter = prepared && !hasError && !buffering && !controlsLocked
                && (!playing || completed);
        ((ImageButton) centerPlayButton).setImageResource(completed
                ? R.drawable.ic_player_replay : R.drawable.ic_player_play);
        centerPlayButton.setContentDescription(getString(
                completed ? R.string.player_replay : R.string.player_play));
        setCenterPlayVisible(showCenter);

        boolean playingIcon = playing && !completed;
        playPauseButton.setImageResource(playingIcon
                ? R.drawable.ic_player_pause : R.drawable.ic_player_play);
        playPauseButton.setContentDescription(getString(
                playingIcon ? R.string.player_pause : R.string.player_play));
        updateLockButton();
    }

    private void setLoadingVisible(boolean show) {
        if (loadingShown == show) {
            return;
        }
        loadingShown = show;
        loadingView.animate().cancel();
        if (show) {
            loadingView.setVisibility(View.VISIBLE);
            loadingView.setAlpha(0f);
            loadingView.animate().alpha(1f).setDuration(140L).start();
        } else {
            loadingView.animate().alpha(0f).setDuration(140L).withEndAction(() -> {
                if (!loadingShown) {
                    loadingView.setVisibility(View.GONE);
                }
            }).start();
        }
    }

    private void setCenterPlayVisible(boolean show) {
        if (centerPlayShown == show) {
            return;
        }
        centerPlayShown = show;
        centerPlayButton.animate().cancel();
        if (show) {
            centerPlayButton.setVisibility(View.VISIBLE);
            centerPlayButton.setAlpha(0f);
            centerPlayButton.setScaleX(0.80f);
            centerPlayButton.setScaleY(0.80f);
            centerPlayButton.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180L)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        } else {
            centerPlayButton.animate()
                    .alpha(0f)
                    .scaleX(0.85f)
                    .scaleY(0.85f)
                    .setDuration(120L)
                    .withEndAction(() -> {
                        if (!centerPlayShown) {
                            centerPlayButton.setVisibility(View.GONE);
                        }
                    })
                    .start();
        }
    }

    private final Runnable hideControlsRunnable = () -> {
        if (playing && !completed && !controlsLocked) {
            hideControls();
        }
    };

    private void showControls(boolean autoHide) {
        if (controlsLocked) {
            return;
        }
        handler.removeCallbacks(hideControlsRunnable);
        controlsVisible = true;
        animateBottomBar(true);
        updateLockButton();
        if (autoHide && playing && !completed) {
            handler.postDelayed(hideControlsRunnable, AUTO_HIDE_MS);
        }
    }

    private void hideControls() {
        if (controlsLocked) {
            return;
        }
        handler.removeCallbacks(hideControlsRunnable);
        controlsVisible = false;
        animateBottomBar(false);
        updateLockButton();
        hideSeekBubble();
    }

    private void scheduleHideControls() {
        handler.removeCallbacks(hideControlsRunnable);
        if (playing && !completed && !controlsLocked) {
            handler.postDelayed(hideControlsRunnable, AUTO_HIDE_MS);
        }
    }

    void toggleControls() {
        if (controlsLocked) {
            return;
        }
        if (controlsVisible) {
            hideControls();
        } else {
            showControls(true);
        }
    }

    private void animateBottomBar(boolean show) {
        bottomBar.animate().cancel();
        if (show) {
            bottomBar.setVisibility(View.VISIBLE);
            bottomBar.setAlpha(0f);
            bottomBar.setTranslationY(dp(14));
            bottomBar.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220L)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        } else {
            bottomBar.animate()
                    .alpha(0f)
                    .translationY(dp(14))
                    .setDuration(180L)
                    .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                    .withEndAction(() -> {
                        if (!controlsVisible) {
                            bottomBar.setVisibility(View.INVISIBLE);
                        }
                    })
                    .start();
        }
    }

    private void updateLockButton() {
        if (!landscape) {
            lockButton.setVisibility(View.GONE);
            return;
        }
        boolean show = controlsLocked || controlsVisible;
        if (show) {
            lockButton.animate().cancel();
            lockButton.setVisibility(View.VISIBLE);
            lockButton.setAlpha(controlsLocked ? 0.9f : 1f);
        } else {
            lockButton.setVisibility(View.GONE);
        }
        ((ImageButton) lockButton).setImageResource(controlsLocked
                ? R.drawable.ic_player_lock : R.drawable.ic_player_unlock);
        lockButton.setContentDescription(getString(
                controlsLocked ? R.string.player_unlock : R.string.player_lock));
    }

    void setControlsLocked(boolean locked) {
        boolean target = locked && landscape;
        if (controlsLocked == target) {
            return;
        }
        controlsLocked = target;
        if (controlsLocked) {
            handler.removeCallbacks(hideControlsRunnable);
            controlsVisible = false;
            bottomBar.animate().cancel();
            bottomBar.setVisibility(View.INVISIBLE);
            bottomBar.setAlpha(0f);
            hideHud();
            hideSeekBubble();
        } else {
            showControls(true);
        }
        updateLockButton();
        updateUiState();
    }

    boolean isControlsLocked() {
        return controlsLocked;
    }

    boolean controlsVisible() {
        return controlsVisible;
    }

    // ------------------------------------------------------------------
    // Fullscreen / system bars
    // ------------------------------------------------------------------

    /** Toggles between portrait (with title bar) and landscape full screen. */
    void toggleFullscreen() {
        setLandscape(!landscape);
    }

    @SuppressLint("SourceLockedOrientationActivity")
    private void setLandscape(boolean value) {
        landscape = value;
        controlsLocked = false;
        if (value) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            titleBar.setVisibility(View.GONE);
            fullscreenButton.setVisibility(View.GONE);
            exitFullscreenButton.setVisibility(View.VISIBLE);
            applySystemBars();
            showControls(true);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            titleBar.setVisibility(View.VISIBLE);
            fullscreenButton.setVisibility(View.VISIBLE);
            exitFullscreenButton.setVisibility(View.GONE);
            applySystemBars();
            showControls(false);
        }
        updateLockButton();
        updateUiState();
        surfaceView.post(this::updateTransform);
    }

    private void applySystemBars() {
        int flags;
        if (landscape) {
            flags = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN;
        } else {
            flags = View.SYSTEM_UI_FLAG_VISIBLE;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    boolean isLandscape() {
        return landscape;
    }

    boolean keepScreenOn() {
        return (getWindow().getAttributes().flags
                & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
    }

    // ------------------------------------------------------------------
    // Seek bar & bubbles
    // ------------------------------------------------------------------

    private void bindSeekBar() {
        seekBar.setSecondaryProgress(0);
        seekBar.setOnSeekListener(new PlayerSeekBar.OnSeekListener() {
            @Override
            public void onSeekStart(PlayerSeekBar bar) {
                userTracking = true;
                handler.removeCallbacks(hideControlsRunnable);
                showSeekBubble(PlayerGestureMath.positionFromPermille(bar.getProgress(), durationMs));
            }

            @Override
            public void onSeekChanged(PlayerSeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                seekPreviewMs = PlayerGestureMath.positionFromPermille(progress, durationMs);
                timeCurrent.setText(PlayerTime.format(seekPreviewMs));
                showSeekBubble(seekPreviewMs);
            }

            @Override
            public void onSeekEnd(PlayerSeekBar bar, int progress) {
                userTracking = false;
                hideSeekBubble();
                seekPreviewMs = PlayerGestureMath.positionFromPermille(progress, durationMs);
                seekToMs(seekPreviewMs);
                if (playing && !completed) {
                    scheduleHideControls();
                }
            }
        });
    }

    private void showSeekBubble(int positionMs) {
        bubbleVisible = true;
        seekBubble.setText(PlayerTime.format(positionMs));
        if (seekBubble.getVisibility() != View.VISIBLE) {
            seekBubble.setVisibility(View.VISIBLE);
        }
        seekBubble.post(this::positionSeekBubble);
    }

    private void positionSeekBubble() {
        if (!bubbleVisible || seekBar.getWidth() <= 0 || root.getWidth() <= 0) {
            return;
        }
        int[] seekLoc = new int[2];
        int[] rootLoc = new int[2];
        seekBar.getLocationInWindow(seekLoc);
        root.getLocationInWindow(rootLoc);
        float thumbX = seekLoc[0] - rootLoc[0] + seekBar.getThumbCenterX();
        int bubbleWidth = Math.max(seekBubble.getMeasuredWidth(), seekBubble.getWidth());
        int bubbleHeight = Math.max(seekBubble.getMeasuredHeight(), seekBubble.getHeight());
        float x = thumbX - bubbleWidth / 2f;
        x = Math.max(dp(6), Math.min(root.getWidth() - bubbleWidth - dp(6), x));
        float y = seekLoc[1] - rootLoc[1] - bubbleHeight - dp(4);
        seekBubble.setTranslationX(x);
        seekBubble.setTranslationY(Math.max(dp(6), y));
    }

    private void hideSeekBubble() {
        bubbleVisible = false;
        seekBubble.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------
    // Gestures
    // ------------------------------------------------------------------

    private void setupGestureDetector() {
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!controlsLocked) {
                    toggleControls();
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (!controlsLocked) {
                    handleDoubleTap(e.getX());
                }
                return true;
            }
        });
    }

    private boolean onGestureTouch(MotionEvent event) {
        gestureDetector.onTouchEvent(event);
        if (controlsLocked) {
            return true;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                touchMode = TOUCH_NONE;
                startPositionMs = currentPositionMs;
                startBrightness = currentBrightness();
                if (audioManager != null) {
                    startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
                    maxVolume = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (event.getPointerCount() > 1) {
                    return true;
                }
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (touchMode == TOUCH_NONE) {
                    int slop = ViewConfiguration.get(this).getScaledTouchSlop();
                    if (Math.hypot(dx, dy) < slop * 1.3f) {
                        return true;
                    }
                    if (Math.abs(dx) > Math.abs(dy) * 1.15f && prepared && durationMs > 0) {
                        touchMode = TOUCH_SEEK;
                        handler.removeCallbacks(hideControlsRunnable);
                    } else if (Math.abs(dy) >= Math.abs(dx)) {
                        float width = Math.max(1, gestureLayer.getWidth());
                        touchMode = downX < width / 2f ? TOUCH_BRIGHTNESS : TOUCH_VOLUME;
                    }
                }
                if (touchMode == TOUCH_SEEK) {
                    seekPreviewMs = PlayerGestureMath.seekTarget(startPositionMs, durationMs,
                            dx, gestureLayer.getWidth());
                    showHud(dx >= 0 ? R.drawable.ic_player_forward
                                    : R.drawable.ic_player_rewind,
                            getString(R.string.player_hud_seek,
                                    PlayerTime.format(seekPreviewMs), PlayerTime.format(durationMs)));
                    seekBar.setProgress(PlayerGestureMath.progressPermille(
                            seekPreviewMs, durationMs));
                    timeCurrent.setText(PlayerTime.format(seekPreviewMs));
                } else if (touchMode == TOUCH_BRIGHTNESS) {
                    float value = PlayerGestureMath.brightnessForDrag(startBrightness, dy,
                            Math.max(1, gestureLayer.getHeight()));
                    applyBrightness(value);
                    showHud(R.drawable.ic_player_brightness,
                            getString(R.string.player_hud_brightness, Math.round(value * 100f)));
                } else if (touchMode == TOUCH_VOLUME) {
                    int volume = PlayerGestureMath.volumeForDrag(startVolume, maxVolume, dy,
                            Math.max(1, gestureLayer.getHeight()));
                    if (audioManager != null) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0);
                    }
                    showHud(R.drawable.ic_player_volume,
                            getString(R.string.player_hud_volume,
                                    PlayerGestureMath.percent(volume, maxVolume)));
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (touchMode == TOUCH_SEEK) {
                    seekToMs(seekPreviewMs);
                    hideHudDelayed(450L);
                    if (playing && !completed) {
                        scheduleHideControls();
                    }
                } else if (touchMode == TOUCH_BRIGHTNESS || touchMode == TOUCH_VOLUME) {
                    hideHudDelayed(650L);
                }
                touchMode = TOUCH_NONE;
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (touchMode == TOUCH_SEEK || touchMode == TOUCH_BRIGHTNESS
                        || touchMode == TOUCH_VOLUME) {
                    hideHudDelayed(250L);
                }
                touchMode = TOUCH_NONE;
                return true;
            default:
                return true;
        }
    }

    private void handleDoubleTap(float x) {
        PlayerGestureMath.DoubleTapZone zone = PlayerGestureMath.doubleTapZone(
                x, Math.max(1, gestureLayer.getWidth()));
        if (zone == PlayerGestureMath.DoubleTapZone.CENTER) {
            togglePlayPause();
            return;
        }
        if (!prepared || durationMs <= 0) {
            return;
        }
        int delta = PlayerGestureMath.doubleTapDelta(zone);
        int target = PlayerTime.clampPosition(currentPositionMs + delta, durationMs);
        seekToMs(target);
        boolean forward = delta > 0;
        showHud(forward ? R.drawable.ic_player_forward : R.drawable.ic_player_rewind,
                getString(forward ? R.string.player_hud_forward : R.string.player_hud_rewind,
                        Math.abs(delta) / 1000));
        hideHudDelayed(650L);
        if (playing && !completed) {
            scheduleHideControls();
        }
    }

    private float currentBrightness() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (lp.screenBrightness >= 0f) {
            return Math.max(0.01f, Math.min(1f, lp.screenBrightness));
        }
        try {
            int value = Settings.System.getInt(getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, 128);
            return Math.max(0.01f, Math.min(1f, value / 255f));
        } catch (RuntimeException ignored) {
            return 0.5f;
        }
    }

    private void applyBrightness(float value) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = Math.max(0.01f, Math.min(1f, value));
        getWindow().setAttributes(lp);
    }

    // ------------------------------------------------------------------
    // Center HUD
    // ------------------------------------------------------------------

    private final Runnable hideHudRunnable = () -> {
        hudVisible = false;
        hudView.animate().cancel();
        hudView.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction(() -> {
                    if (!hudVisible) {
                        hudView.setVisibility(View.GONE);
                    }
                })
                .start();
    };

    private void showHud(int iconRes, String text) {
        handler.removeCallbacks(hideHudRunnable);
        hudVisible = true;
        hudIcon.setImageResource(iconRes);
        hudText.setText(text);
        if (hudView.getVisibility() != View.VISIBLE) {
            hudView.setVisibility(View.VISIBLE);
            hudView.setAlpha(0f);
            hudView.setScaleX(0.9f);
            hudView.setScaleY(0.9f);
            hudView.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(140L)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        } else {
            hudView.animate().cancel();
            hudView.setAlpha(1f);
        }
    }

    private void hideHudDelayed(long delayMs) {
        handler.removeCallbacks(hideHudRunnable);
        handler.postDelayed(hideHudRunnable, delayMs);
    }

    private void hideHud() {
        handler.removeCallbacks(hideHudRunnable);
        hudVisible = false;
        hudView.animate().cancel();
        hudView.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------
    // Audio focus
    // ------------------------------------------------------------------

    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_LOSS:
                if (playing) {
                    pausedForFocus = false;
                    pausePlaybackInternal(false);
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (playing) {
                    pausedForFocus = true;
                    pausePlaybackInternal(false);
                }
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                if (pausedForFocus && prepared && !completed) {
                    pausedForFocus = false;
                    startPlaybackInternal();
                }
                break;
            default:
                break;
        }
    };

    private void requestAudioFocus() {
        if (audioManager == null || hasAudioFocus) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (focusRequest == null) {
                    focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                    .build())
                            .setOnAudioFocusChangeListener(focusListener)
                            .build();
                }
                hasAudioFocus = audioManager.requestAudioFocus(focusRequest)
                        == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            } else {
                hasAudioFocus = audioManager.requestAudioFocus(focusListener,
                        AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                        == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
        } catch (RuntimeException ignored) {
            hasAudioFocus = false;
        }
    }

    private void abandonAudioFocus() {
        if (audioManager == null || !hasAudioFocus) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            } else {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (RuntimeException ignored) {
            // ignore
        }
        hasAudioFocus = false;
    }

    // ------------------------------------------------------------------
    // Transform & helpers
    // ------------------------------------------------------------------

    private void updateTransform() {
        if (surfaceView == null || videoWidth <= 0 || videoHeight <= 0) {
            return;
        }
        int viewWidth = surfaceView.getWidth();
        int viewHeight = surfaceView.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) {
            return;
        }
        float videoRatio = videoWidth / (float) videoHeight;
        float viewRatio = viewWidth / (float) viewHeight;
        float scaleX = 1f;
        float scaleY = 1f;
        if (videoRatio > viewRatio) {
            scaleY = viewRatio / videoRatio;
        } else {
            scaleX = videoRatio / viewRatio;
        }
        Matrix matrix = new Matrix();
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f);
        surfaceView.setTransform(matrix);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------------
    // Test / state accessors
    // ------------------------------------------------------------------

    boolean isPreparedForTest() {
        return prepared;
    }

    boolean isPlayingForTest() {
        return playing;
    }

    boolean isCompletedForTest() {
        return completed;
    }

    boolean hasPlaybackErrorForTest() {
        return hasError;
    }

    int durationMsForTest() {
        return durationMs;
    }

    int currentPositionMsForTest() {
        if (player != null && prepared) {
            try {
                currentPositionMs = player.getCurrentPosition();
            } catch (RuntimeException ignored) {
                // ignore
            }
        }
        return currentPositionMs;
    }

    int seekProgressForTest() {
        return seekBar.getProgress();
    }
}
