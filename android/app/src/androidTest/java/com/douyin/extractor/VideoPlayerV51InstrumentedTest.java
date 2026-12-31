package com.douyin.extractor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * On-device tests for the 5.1 Bilibili-style player: real MP4 playback,
 * play/pause center button, seek bar with preview bubble, speed menu,
 * fullscreen + back-to-exit + lock, double-tap seek/play, horizontal swipe,
 * brightness/volume drags and auto-hiding controls.
 */
public class VideoPlayerV51InstrumentedTest extends MainActivityTestBase {

    private File sample;
    private VideoPlayerActivity player;
    private Instrumentation.ActivityMonitor monitor;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        sample = new File(activity.getFilesDir(), "player-v51-sample.mp4");
        try (InputStream in = getInstrumentation().getContext().getAssets()
                .open("player_sample.mp4");
             OutputStream out = new FileOutputStream(sample)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }
        onMain(() -> activity.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
                .edit().clear().commit());
        player = null;
        monitor = null;
    }

    @Override
    protected void tearDown() throws Exception {
        if (player != null) {
            final VideoPlayerActivity target = player;
            onMain(() -> {
                target.setPlaybackSpeed(1.0f);
                target.finish();
            });
            player = null;
        }
        if (monitor != null) {
            getInstrumentation().removeMonitor(monitor);
            monitor = null;
        }
        if (sample != null) {
            //noinspection ResultOfMethodCallIgnored
            sample.delete();
        }
        super.tearDown();
    }

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
    }

    private static String textOf(Activity target, int id) {
        return ((TextView) target.findViewById(id)).getText().toString();
    }

    private VideoPlayerActivity openPlayer(String title) throws Exception {
        monitor = getInstrumentation().addMonitor(
                VideoPlayerActivity.class.getName(), null, false);
        final String path = sample.getAbsolutePath();
        onMain(() -> activity.startActivity(VideoPlayerActivity.intentFor(activity, path, title)));
        Activity opened = getInstrumentation().waitForMonitorWithTimeout(monitor, 15000);
        assertNotNull("视频播放器未打开", opened);
        player = (VideoPlayerActivity) opened;
        getInstrumentation().waitForIdleSync();
        return player;
    }

    private void waitPrepared(final VideoPlayerActivity target) {
        assertTrue("视频应在超时前准备完成并开始播放", waitUntil(
                () -> target.isPreparedForTest() && target.durationMsForTest() > 0
                        && target.isPlayingForTest(), 20000));
    }

    private static void dispatchTap(View target, float x, float y, long downTime, long eventTime) {
        MotionEvent down = MotionEvent.obtain(downTime, eventTime, MotionEvent.ACTION_DOWN, x, y, 0);
        target.dispatchTouchEvent(down);
        down.recycle();
        MotionEvent up = MotionEvent.obtain(downTime, eventTime + 35, MotionEvent.ACTION_UP, x, y, 0);
        target.dispatchTouchEvent(up);
        up.recycle();
    }

    private static void dispatchDoubleTap(View target, float x, float y) {
        long now = SystemClock.uptimeMillis();
        dispatchTap(target, x, y, now, now);
        // GestureDetector requires at least 40ms between the first up and second down.
        dispatchTap(target, x, y, now + 90, now + 90);
    }

    private static void dispatchDrag(View target, float x0, float y0, float x1, float y1,
                                     long durationMs) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x0, y0, 0);
        target.dispatchTouchEvent(down);
        down.recycle();
        int steps = 4;
        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            float x = x0 + (x1 - x0) * t;
            float y = y0 + (y1 - y0) * t;
            MotionEvent move = MotionEvent.obtain(now, now + (long) (durationMs * t),
                    MotionEvent.ACTION_MOVE, x, y, 0);
            target.dispatchTouchEvent(move);
            move.recycle();
        }
        MotionEvent up = MotionEvent.obtain(now, now + durationMs + 20,
                MotionEvent.ACTION_UP, x1, y1, 0);
        target.dispatchTouchEvent(up);
        up.recycle();
    }

    // ------------------------------------------------------------------
    // 1. 真实 MP4 播放、界面状态与自动隐藏
    // ------------------------------------------------------------------

    public void testRealMp4PreparesPlaysAndAutoHidesControls() throws Exception {
        VideoPlayerActivity p = openPlayer("B站风格测试");
        assertEquals("B站风格测试", textOf(p, R.id.video_player_title));
        assertEquals("本地", textOf(p, R.id.video_player_badge));
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_title_bar).getVisibility());
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_fullscreen).getVisibility());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_exit_fullscreen).getVisibility());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_lock).getVisibility());
        assertTrue("播放时应保持亮屏", p.keepScreenOn());

        waitPrepared(p);
        assertTrue("准备完成后应自动播放", waitUntil(p::isPlayingForTest, 3000));
        assertTrue("应识别到 12 秒左右的时长: " + p.durationMsForTest(),
                p.durationMsForTest() >= 11000 && p.durationMsForTest() <= 13500);
        assertTrue("播放进度应向前推进", waitUntil(
                () -> p.currentPositionMsForTest() >= 250, 6000));
        assertTrue("加载指示应收起", waitUntil(
                () -> p.findViewById(R.id.video_player_loading).getVisibility() == View.GONE, 5000));
        assertEquals(View.GONE, p.findViewById(R.id.video_player_center_play).getVisibility());
        PlayerSeekBar bar = p.findViewById(R.id.video_player_seekbar);
        assertEquals("本地文件应显示完整缓冲", PlayerSeekBar.MAX, bar.getSecondaryProgress());

        assertTrue("播放中控制条应在 3.5 秒后自动隐藏", waitUntil(
                () -> p.findViewById(R.id.video_player_bottom_bar).getVisibility() == View.INVISIBLE,
                9000));
        assertFalse(p.controlsVisible());

        final View gesture = p.findViewById(R.id.video_player_gesture_layer);
        final float cx = gesture.getWidth() / 2f;
        final float cy = gesture.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        onMain(() -> dispatchTap(gesture, cx, cy, now, now));
        assertTrue("单击视频区应重新显示控制条", waitUntil(p::controlsVisible, 2500));
        assertTrue(waitUntil(
                () -> p.findViewById(R.id.video_player_bottom_bar).getVisibility() == View.VISIBLE,
                1500));
    }

    // ------------------------------------------------------------------
    // 2. 播放 / 暂停与大号中央按钮
    // ------------------------------------------------------------------

    public void testPlayPauseShowsCenterButtonAndResumes() throws Exception {
        VideoPlayerActivity p = openPlayer("暂停恢复");
        waitPrepared(p);
        assertTrue(p.isPlayingForTest());
        assertTrue(waitUntil(() -> p.currentPositionMsForTest() >= 150, 5000));

        onMain(p::togglePlayPause);
        assertFalse("点击暂停后应停止播放", p.isPlayingForTest());
        assertTrue("暂停后中央应淡入播放按钮", waitUntil(() -> {
            View center = p.findViewById(R.id.video_player_center_play);
            return center.getVisibility() == View.VISIBLE && center.getAlpha() == 1f;
        }, 3000));
        int pausedAt = p.currentPositionMsForTest();
        SystemClock.sleep(500);
        int later = p.currentPositionMsForTest();
        assertTrue("暂停后进度不应继续前进: " + pausedAt + " -> " + later,
                Math.abs(later - pausedAt) < 350);
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_bottom_bar).getVisibility());
        assertTrue(p.controlsVisible());

        onMain(p::togglePlayPause);
        assertTrue("再次点击应继续播放", p.isPlayingForTest());
        assertTrue("继续播放后中央按钮应收起", waitUntil(
                () -> p.findViewById(R.id.video_player_center_play).getVisibility() == View.GONE,
                3000));
        assertTrue("继续后进度应继续推进", waitUntil(
                () -> p.currentPositionMsForTest() > later + 100, 5000));
    }

    // ------------------------------------------------------------------
    // 3. 拖动进度条：气泡预览 + 真实跳转
    // ------------------------------------------------------------------

    public void testSeekBarDragShowsBubbleAndSeeks() throws Exception {
        final VideoPlayerActivity p = openPlayer("进度拖动");
        waitPrepared(p);
        onMain(p::togglePlayPause);
        assertTrue(waitUntil(() -> !p.isPlayingForTest(), 3000));

        final PlayerSeekBar bar = p.findViewById(R.id.video_player_seekbar);
        assertTrue("进度条应完成布局", waitUntil(() -> bar.getWidth() > 100, 5000));
        final int width = bar.getWidth();
        final float y = bar.getHeight() / 2f;
        final String[] bubbleText = new String[1];
        final boolean[] bubbleVisible = new boolean[1];
        final boolean[] trackingVisible = new boolean[1];
        onMain(() -> {
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN,
                    width * 0.2f, y, 0);
            bar.dispatchTouchEvent(down);
            down.recycle();
            for (int i = 1; i <= 4; i++) {
                MotionEvent move = MotionEvent.obtain(now, now + i * 30L,
                        MotionEvent.ACTION_MOVE, width * (0.2f + 0.45f * i / 4f), y, 0);
                bar.dispatchTouchEvent(move);
                move.recycle();
            }
            TextView bubble = p.findViewById(R.id.video_player_seek_bubble);
            bubbleVisible[0] = bubble.getVisibility() == View.VISIBLE;
            bubbleText[0] = bubble.getText().toString();
            trackingVisible[0] = bar.isTracking();
            MotionEvent up = MotionEvent.obtain(now, now + 160L, MotionEvent.ACTION_UP,
                    width * 0.65f, y, 0);
            bar.dispatchTouchEvent(up);
            up.recycle();
        });
        assertTrue("拖动时应显示进度气泡", bubbleVisible[0]);
        assertFalse("拖动时气泡应有时间文字", bubbleText[0].isEmpty());
        assertTrue("拖动中进度条应处于 tracking 状态", trackingVisible[0]);
        assertFalse(bar.isTracking());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_seek_bubble).getVisibility());
        assertEquals("松手后应跳到约 65% 位置", 650, bar.getProgress(), 25);

        final int expected = PlayerGestureMath.positionFromPermille(bar.getProgress(),
                p.durationMsForTest());
        assertTrue("暂停状态下也应真实 seek 到目标位置: expected=" + expected,
                waitUntil(() -> Math.abs(p.currentPositionMsForTest() - expected) < 1500, 5000));
        assertFalse("暂停状态下拖动进度条不应自动播放", p.isPlayingForTest());
        String current = textOf(p, R.id.video_player_time_current);
        assertFalse(current.equals("00:00"));
    }

    // ------------------------------------------------------------------
    // 4. 倍速菜单与暂停时保持暂停
    // ------------------------------------------------------------------

    public void testSpeedDialogChangesSpeedAndKeepsPausedState() throws Exception {
        final VideoPlayerActivity p = openPlayer("倍速测试");
        waitPrepared(p);
        assertEquals("1.0x", textOf(p, R.id.video_player_speed));
        assertTrue(p.isPlayingForTest());

        onMain(p::showSpeedDialog);
        assertTrue("应弹出倍速选择框", waitUntil(p::isSpeedDialogShowing, 2000));
        final AlertDialog dialog = p.speedDialogForTest();
        assertNotNull(dialog);
        onMain(() -> dialog.getListView().performItemClick(null, 3, 3));
        assertTrue("选择 1.25x 后对话框应关闭", waitUntil(() -> !p.isSpeedDialogShowing(), 3000));
        assertEquals("1.25x", textOf(p, R.id.video_player_speed));
        assertEquals(1.25f, p.playbackSpeed(), 0.001f);
        assertTrue("播放中改倍速应保持播放", p.isPlayingForTest());

        onMain(p::togglePlayPause);
        assertTrue(waitUntil(() -> !p.isPlayingForTest(), 3000));
        onMain(() -> p.setPlaybackSpeed(2.0f));
        assertEquals("2.0x", textOf(p, R.id.video_player_speed));
        assertEquals(2.0f, p.playbackSpeed(), 0.001f);
        SystemClock.sleep(400);
        assertFalse("暂停时切换倍速不应自动开始播放", p.isPlayingForTest());
        assertEquals(2.0f, p.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
                .getFloat("playback_speed", 1.0f), 0.001f);
        assertTrue(waitUntil(
                () -> p.findViewById(R.id.video_player_center_play).getVisibility() == View.VISIBLE,
                2000));
    }

    // ------------------------------------------------------------------
    // 5. 全屏、屏幕锁定、返回键退出全屏
    // ------------------------------------------------------------------

    public void testFullscreenLockAndBackExitsFullscreen() throws Exception {
        final VideoPlayerActivity p = openPlayer("全屏锁定");
        waitPrepared(p);
        assertFalse(p.isLandscape());
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_title_bar).getVisibility());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_exit_fullscreen).getVisibility());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_lock).getVisibility());

        onMain(p::toggleFullscreen);
        assertTrue(p.isLandscape());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_title_bar).getVisibility());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_fullscreen).getVisibility());
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_exit_fullscreen).getVisibility());
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_lock).getVisibility());
        int flags = p.getWindow().getDecorView().getSystemUiVisibility();
        assertTrue("全屏应进入沉浸式（隐藏状态栏）",
                (flags & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0);
        assertTrue("全屏应隐藏导航栏",
                (flags & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) != 0);
        assertTrue("全屏应使用 IMMERSIVE_STICKY",
                (flags & View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY) != 0);

        onMain(() -> p.findViewById(R.id.video_player_lock).performClick());
        assertTrue("点击锁屏应进入锁定状态", p.isControlsLocked());
        assertEquals(View.INVISIBLE, p.findViewById(R.id.video_player_bottom_bar).getVisibility());
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_lock).getVisibility());
        onMain(p::toggleControls);
        assertTrue("锁定后点击/手势不应唤出控制条", p.isControlsLocked());
        assertFalse(p.controlsVisible());

        onMain(p::onBackPressed);
        assertFalse("全屏时返回键应先退出全屏", p.isLandscape());
        assertFalse("退出全屏不应关闭播放器", p.isFinishing());
        assertFalse("退出全屏应解除锁定", p.isControlsLocked());
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_title_bar).getVisibility());
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_fullscreen).getVisibility());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_exit_fullscreen).getVisibility());
        assertEquals(View.GONE, p.findViewById(R.id.video_player_lock).getVisibility());
    }

    // ------------------------------------------------------------------
    // 6. 播完显示重播按钮，点击后从头播放
    // ------------------------------------------------------------------

    public void testCompletionShowsReplayAndRestartsFromBeginning() throws Exception {
        final VideoPlayerActivity p = openPlayer("播完重播");
        waitPrepared(p);
        assertTrue(waitUntil(p::isPlayingForTest, 3000));
        // Let the 12s clip finish naturally (also covers the completion callback).
        assertTrue("播放到结尾后应进入完成状态: pos=" + p.currentPositionMsForTest()
                + " playing=" + p.isPlayingForTest(),
                waitUntil(p::isCompletedForTest, 25000));
        assertFalse(p.isPlayingForTest());
        assertTrue(waitUntil(() -> {
            View center = p.findViewById(R.id.video_player_center_play);
            return center.getVisibility() == View.VISIBLE && center.getAlpha() == 1f;
        }, 3000));
        assertTrue(waitUntil(
                () -> p.findViewById(R.id.video_player_bottom_bar).getVisibility() == View.VISIBLE,
                2000));

        onMain(() -> p.findViewById(R.id.video_player_center_play).performClick());
        assertTrue("点击重播应重新开始播放", p.isPlayingForTest());
        assertFalse(p.isCompletedForTest());
        assertTrue("重播应从开头附近开始", waitUntil(
                () -> p.currentPositionMsForTest() < 2500 && p.currentPositionMsForTest() > 0,
                5000));
        assertTrue("重播后进度应重新前进", waitUntil(
                () -> p.currentPositionMsForTest() >= 300, 5000));
    }

    // ------------------------------------------------------------------
    // 6. 双击快进/快退/暂停与滑动快进、亮度、音量手势
    // ------------------------------------------------------------------

    public void testDoubleTapAndSwipeGestures() throws Exception {
        final VideoPlayerActivity p = openPlayer("手势测试");
        waitPrepared(p);
        final View gesture = p.findViewById(R.id.video_player_gesture_layer);
        assertTrue(waitUntil(() -> gesture.getWidth() > 0 && gesture.getHeight() > 0, 3000));
        final float w = gesture.getWidth();
        final float h = gesture.getHeight();
        assertTrue(p.isPlayingForTest());

        // 双击中间：暂停；再次双击中间：继续播放。
        onMain(() -> dispatchDoubleTap(gesture, w * 0.5f, h * 0.5f));
        assertTrue("双击中间应暂停", waitUntil(() -> !p.isPlayingForTest(), 3000));
        onMain(() -> dispatchDoubleTap(gesture, w * 0.5f, h * 0.5f));
        assertTrue("再次双击中间应继续播放", waitUntil(p::isPlayingForTest, 3000));
        onMain(p::togglePlayPause);
        assertTrue(waitUntil(() -> !p.isPlayingForTest(), 3000));

        // 双击右侧：+5 秒。
        onMain(() -> {
            p.seekToMs(1000);
            dispatchDoubleTap(gesture, w * 0.85f, h * 0.5f);
        });
        TextView hud = p.findViewById(R.id.video_player_hud_text);
        assertEquals(View.VISIBLE, p.findViewById(R.id.video_player_hud).getVisibility());
        assertEquals("+5 秒", hud.getText().toString());
        assertTrue("双击右侧应前进约 5 秒: " + p.currentPositionMsForTest(),
                waitUntil(() -> p.currentPositionMsForTest() >= 5000
                        && p.currentPositionMsForTest() <= 7500, 5000));

        // 双击左侧：-5 秒。
        onMain(() -> dispatchDoubleTap(gesture, w * 0.15f, h * 0.5f));
        assertEquals("-5 秒", hud.getText().toString());
        assertTrue("双击左侧应后退约 5 秒", waitUntil(
                () -> p.currentPositionMsForTest() <= 3000, 5000));

        // 水平右滑：约 8% 宽度 = 7.2 秒。
        final String[] seekHud = new String[1];
        onMain(() -> {
            p.seekToMs(2000);
            long now = SystemClock.uptimeMillis();
            float x0 = w * 0.3f;
            float x1 = w * 0.38f;
            float y = h * 0.5f;
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x0, y, 0);
            gesture.dispatchTouchEvent(down);
            down.recycle();
            MotionEvent move = MotionEvent.obtain(now, now + 30, MotionEvent.ACTION_MOVE, x1, y, 0);
            gesture.dispatchTouchEvent(move);
            move.recycle();
            seekHud[0] = hud.getText().toString();
            MotionEvent up = MotionEvent.obtain(now, now + 80, MotionEvent.ACTION_UP, x1, y, 0);
            gesture.dispatchTouchEvent(up);
            up.recycle();
        });
        assertTrue("滑动时应显示时间预览: " + seekHud[0], seekHud[0].contains(" / "));
        assertTrue("水平右滑应快进约 7.2 秒: " + p.currentPositionMsForTest(),
                waitUntil(() -> p.currentPositionMsForTest() >= 8000
                        && p.currentPositionMsForTest() <= 11500, 5000));

        // 左半屏上滑：亮度增加。
        onMain(() -> dispatchDrag(gesture, w * 0.2f, h * 0.65f, w * 0.2f, h * 0.25f, 120));
        WindowManager.LayoutParams lp = p.getWindow().getAttributes();
        assertTrue("上滑后应设置窗口亮度: " + lp.screenBrightness, lp.screenBrightness > 0.5f);
        assertTrue("亮度手势应显示 HUD: " + hud.getText(),
                hud.getText().toString().startsWith("亮度 "));

        // 右半屏下滑：音量降低。
        final AudioManager audio = (AudioManager) p.getSystemService(Context.AUDIO_SERVICE);
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int half = Math.max(1, max / 2);
        onMain(() -> {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, half, 0);
            dispatchDrag(gesture, w * 0.8f, h * 0.3f, w * 0.8f, h * 0.65f, 120);
        });
        assertTrue("下滑后音量应降低: before=" + half + " after="
                        + audio.getStreamVolume(AudioManager.STREAM_MUSIC),
                audio.getStreamVolume(AudioManager.STREAM_MUSIC) < half);
        assertTrue("音量手势应显示 HUD: " + hud.getText(),
                hud.getText().toString().startsWith("音量 "));
        onMain(() -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, half, 0));
    }
}
