package com.douyin.extractor;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.test.ActivityInstrumentationTestCase2;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared plumbing for the on-device suites: activity launch, completion-dialog
 * handling, the cross-process picker cleanup, a hang watchdog and the PDF
 * helpers.
 */
abstract class MainActivityTestBase extends ActivityInstrumentationTestCase2<MainActivity> {

    protected static final String READY = "准备就绪";
    private static final long WATCHDOG_MS = 300000L;

    protected MainActivity activity;
    private Thread watchdog;

    MainActivityTestBase() {
        super(MainActivity.class);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        startWatchdog();
        setActivityInitialTouchMode(true);
        clearClipboard();
        activity = getActivity();
        getInstrumentation().waitForIdleSync();
        dismissDialogs();
        resetStatus();
    }

    @Override
    protected void tearDown() throws Exception {
        // A watchdog interrupt that fired between blocking calls leaves the flag
        // set on the instrumentation thread; clear it before the next test.
        Thread.interrupted();
        stopWatchdog();
        dismissDialogs();
        closeSystemPicker();
        super.tearDown();
    }

    /**
     * Interrupts the instrumentation thread when a test hangs in a blocking
     * framework call (for example startActivitySync), so the suite cannot stall
     * forever on a device-side regression.
     */
    private void startWatchdog() {
        final Thread testThread = Thread.currentThread();
        watchdog = new Thread(() -> {
            try {
                Thread.sleep(WATCHDOG_MS);
                testThread.interrupt();
            } catch (InterruptedException ignored) {
                // cancelled by tearDown
            }
        }, "test-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    private void stopWatchdog() {
        if (watchdog != null) {
            watchdog.interrupt();
            watchdog = null;
        }
    }

    /** Empties the clipboard so a previous test cannot leak into the next one. */
    protected void clearClipboard() {
        final Context context = getInstrumentation().getTargetContext();
        getInstrumentation().runOnMainSync(() -> {
            ClipboardManager clipboard =
                    (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("test", ""));
            }
        });
    }

    protected void setClipboard(String text) {
        getInstrumentation().runOnMainSync(() -> {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(
                    Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("test", text));
        });
    }

    protected void clickView(int id) {
        getInstrumentation().runOnMainSync(() -> activity.findViewById(id).performClick());
        getInstrumentation().waitForIdleSync();
    }

    protected int visibility(int id) {
        return activity.findViewById(id).getVisibility();
    }

    protected boolean waitUntil(Condition condition, long timeoutMs) {
        long deadline = SystemClock.uptimeMillis() + timeoutMs;
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition.isTrue()) {
                return true;
            }
            SystemClock.sleep(100);
        }
        return condition.isTrue();
    }

    protected interface Condition {
        boolean isTrue();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    protected Field field(String name) throws NoSuchFieldException {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    protected String text(int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }

    protected void click(int id) {
        getInstrumentation().runOnMainSync(() ->
                ((Button) activity.findViewById(id)).performClick());
        getInstrumentation().waitForIdleSync();
    }

    protected void resetStatus() {
        getInstrumentation().runOnMainSync(() ->
                ((TextView) activity.findViewById(R.id.status_view)).setText(READY));
        getInstrumentation().waitForIdleSync();
    }

    /** Best-effort: clicks the positive button of a showing AlertDialog. */
    protected void dismissDialogs() {
        String label;
        try {
            label = getInstrumentation().getTargetContext().getString(android.R.string.ok);
        } catch (RuntimeException e) {
            return;
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            if (!clickDialogButton(label)) {
                return;
            }
            SystemClock.sleep(200);
            getInstrumentation().waitForIdleSync();
        }
    }

    protected boolean clickDialogButton(String label) {
        UiAutomation automation;
        try {
            automation = getInstrumentation().getUiAutomation();
        } catch (RuntimeException e) {
            return false;
        }
        if (automation == null) {
            return false;
        }
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        try {
            AccessibilityNodeInfo target = findButton(root, label);
            return target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } finally {
            root.recycle();
        }
    }

    protected AccessibilityNodeInfo findButton(AccessibilityNodeInfo node, String label) {
        if (node == null) {
            return null;
        }
        CharSequence className = node.getClassName();
        if (node.isClickable() && className != null
                && "android.widget.Button".contentEquals(className)
                && node.getText() != null && label.contentEquals(node.getText())) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) {
                continue;
            }
            AccessibilityNodeInfo found = findButton(child, label);
            if (found == null) {
                child.recycle();
            } else {
                return found;
            }
        }
        return null;
    }

    /** Closes the cross-process system picker (DocumentsUI) if it is open. */
    protected void closeSystemPicker() {
        UiAutomation automation;
        try {
            automation = getInstrumentation().getUiAutomation();
        } catch (RuntimeException e) {
            return;
        }
        if (automation == null) {
            return;
        }
        ParcelFileDescriptor descriptor = null;
        try {
            descriptor = automation.executeShellCommand("am force-stop com.android.documentsui");
            InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(descriptor);
            byte[] buffer = new byte[512];
            while (input.read(buffer) != -1) {
                // drain
            }
            input.close();
        } catch (IOException | RuntimeException ignored) {
            // best effort cleanup
        }
        getInstrumentation().waitForIdleSync();
    }

    protected void waitForExtractionFinished(long timeoutMs) {
        long deadline = SystemClock.uptimeMillis() + timeoutMs;
        Button extract = activity.findViewById(R.id.extract_button);
        while (!extract.isEnabled() && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100);
            getInstrumentation().waitForIdleSync();
        }
        assertTrue("提取未在超时时间前结束", extract.isEnabled());
        getInstrumentation().waitForIdleSync();
    }

    protected File exportAndWait(List<Uri> uris) throws Throwable {
        File directory = pdfDirectory();
        File[] before = directory.listFiles((dir, name) -> name.endsWith(".pdf"));
        int oldCount = before == null ? 0 : before.length;
        resetStatus();

        final Intent data = new Intent();
        if (uris.size() == 1) {
            data.setData(uris.get(0));
        } else {
            ClipData clip = ClipData.newUri(activity.getContentResolver(), "test", uris.get(0));
            for (int i = 1; i < uris.size(); i++) {
                clip.addItem(new ClipData.Item(uris.get(i)));
            }
            data.setClipData(clip);
        }
        Method method = MainActivity.class.getDeclaredMethod(
                "onActivityResult", int.class, int.class, Intent.class);
        method.setAccessible(true);
        getInstrumentation().runOnMainSync(() -> {
            try {
                method.invoke(activity, 1001, Activity.RESULT_OK, data);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });

        long deadline = SystemClock.uptimeMillis() + 60000;
        String status;
        while (!(status = text(R.id.status_view)).equals("PDF 转换完成")
                && !status.equals("PDF 转换失败")
                && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100);
            getInstrumentation().waitForIdleSync();
        }
        dismissDialogs();
        assertEquals("PDF 导出失败: " + text(R.id.log_view), "PDF 转换完成",
                text(R.id.status_view));
        File[] after = directory.listFiles((dir, name) -> name.endsWith(".pdf"));
        assertNotNull(after);
        assertEquals(oldCount + 1, after.length);
        File newest = after[0];
        for (File candidate : after) {
            if (candidate.lastModified() > newest.lastModified()) {
                newest = candidate;
            }
        }
        assertTrue(newest.length() > 0);
        return newest;
    }

    protected File pdfDirectory() {
        File base = activity.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (base == null) {
            base = activity.getExternalFilesDir(null);
        }
        if (base == null) {
            base = activity.getFilesDir();
        }
        return new File(base, "douyin_pdfs");
    }

    protected File createImage(String name, boolean transparent, boolean exifRotate90)
            throws Exception {
        File directory = new File(activity.getFilesDir(), "test-images");
        assertTrue(directory.exists() || directory.mkdirs());
        File file = new File(directory, name);
        Bitmap bitmap = Bitmap.createBitmap(120, 60, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(transparent ? Color.TRANSPARENT : Color.WHITE);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint();
        paint.setColor(transparent ? Color.RED : Color.BLUE);
        canvas.drawRect(0, 0, 120, 60, paint);
        if (transparent) {
            canvas.drawColor(Color.TRANSPARENT);
            canvas.drawRect(20, 10, 100, 50, paint);
        }
        FileOutputStream output = new FileOutputStream(file);
        try {
            bitmap.compress(exifRotate90 ? Bitmap.CompressFormat.JPEG
                    : Bitmap.CompressFormat.PNG, 100, output);
        } finally {
            output.close();
            bitmap.recycle();
        }
        if (exifRotate90) {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            exif.setAttribute(ExifInterface.TAG_ORIENTATION,
                    String.valueOf(ExifInterface.ORIENTATION_ROTATE_90));
            exif.saveAttributes();
        }
        return file;
    }

    protected Bitmap renderFirstPage(File pdf) throws Exception {
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                pdf, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer renderer = new PdfRenderer(descriptor);
        try {
            PdfRenderer.Page page = renderer.openPage(0);
            Bitmap bitmap = Bitmap.createBitmap(
                    page.getWidth(), page.getHeight(), Bitmap.Config.ARGB_8888);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            page.close();
            return bitmap;
        } finally {
            renderer.close();
            descriptor.close();
        }
    }

    protected int[] nonWhiteBounds(Bitmap bitmap) {
        int left = bitmap.getWidth();
        int top = bitmap.getHeight();
        int right = -1;
        int bottom = -1;
        for (int y = 0; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < bitmap.getWidth(); x++) {
                int pixel = bitmap.getPixel(x, y);
                if ((pixel & 0x00FFFFFF) != 0x00FFFFFF) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
            }
        }
        assertTrue("PDF 页面没有可见图片内容", right >= left && bottom >= top);
        return new int[]{left, top, right, bottom};
    }
}
