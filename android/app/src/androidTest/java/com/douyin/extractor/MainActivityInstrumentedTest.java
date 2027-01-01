package com.douyin.extractor;

import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Device-side regression tests for the main user workflows.
 *
 * The suite drives the real Activity through its public views. Completion
 * dialogs are dismissed through UiAutomation because the Activity does not
 * keep a reference to them.
 */
public class MainActivityInstrumentedTest extends MainActivityTestBase {


    public void testEmptyInputDoesNotStartWorker() throws Throwable {
        click(R.id.extract_button);
        getInstrumentation().waitForIdleSync();
        assertNull(field("worker").get(activity));
        assertEquals(READY, text(R.id.status_view));
        assertTrue(activity.findViewById(R.id.extract_button).isEnabled());
        assertFalse(activity.findViewById(R.id.stop_button).isEnabled());
    }

    public void testStopExtractionReportsStopped() throws Throwable {
        final EditText input = activity.findViewById(R.id.links_input);
        final EditText cookie = activity.findViewById(R.id.cookie_input);
        getInstrumentation().runOnMainSync(() -> {
            input.setText("https://example.com/video/1234567890123456789");
            // A seeded visitor cookie skips the bootstrap round so the stop
            // command is honoured at the first share-page check.
            cookie.setText("ttwid=instrumented-stop-probe");
        });
        click(R.id.extract_button);

        Field extractorField = field("extractor");
        long extractorDeadline = SystemClock.uptimeMillis() + 15000;
        while (extractorField.get(activity) == null
                && SystemClock.uptimeMillis() < extractorDeadline) {
            SystemClock.sleep(50);
        }
        assertNotNull("提取线程未启动", extractorField.get(activity));
        click(R.id.stop_button);
        waitForExtractionFinished(120000);
        dismissDialogs();

        assertTrue("日志应包含 [停止]: " + text(R.id.log_view),
                text(R.id.log_view).contains("[停止]"));
        assertEquals("已停止", text(R.id.status_view));
        assertTrue(activity.findViewById(R.id.extract_button).isEnabled());
        assertFalse(activity.findViewById(R.id.stop_button).isEnabled());
    }

    /**
     * The system picker runs in another process, so an ActivityMonitor never
     * receives its Activity instance and waitForMonitorWithTimeout() cannot
     * return it. Assert on the request the app sent instead, then close the
     * picker so it cannot stay in front of the activity under test.
     */
    public void testImagePickerCanOpen() throws Throwable {
        IntentFilter filter = new IntentFilter(Intent.ACTION_OPEN_DOCUMENT);
        filter.addCategory(Intent.CATEGORY_OPENABLE);
        filter.addDataType("image/*");
        Instrumentation.ActivityMonitor monitor =
                new Instrumentation.ActivityMonitor(filter, null, false);
        getInstrumentation().addMonitor(monitor);
        try {
            getInstrumentation().runOnMainSync(() -> activity.tools().toolButton().performClick());
            long openDeadline = SystemClock.uptimeMillis() + 10000;
            while (!activity.tools().isOpen() && SystemClock.uptimeMillis() < openDeadline) {
                SystemClock.sleep(50);
            }
            assertTrue("底部工具面板应能打开", activity.tools().isOpen());
            getInstrumentation().runOnMainSync(() -> {
                View item = activity.tools().toolItem(ToolCatalog.TOOL_IMAGE_PDF);
                assertNotNull("工具面板中应有图片转 PDF", item);
                item.performClick();
            });
            long deadline = SystemClock.uptimeMillis() + 60000;
            while (monitor.getHits() == 0 && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(100);
            }
            assertTrue("未发起系统图片选择器请求 (ACTION_OPEN_DOCUMENT, image/*)",
                    monitor.getHits() > 0);
        } finally {
            getInstrumentation().removeMonitor(monitor);
            closeSystemPicker();
        }
    }

    public void testMultipleImagesProduceTwoPagePdf() throws Throwable {
        File first = createImage("first.png", false, false);
        File second = createImage("second.png", false, false);
        List<Uri> uris = new ArrayList<>();
        uris.add(Uri.fromFile(first));
        uris.add(Uri.fromFile(second));

        File pdf = exportAndWait(uris);
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                pdf, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer renderer = new PdfRenderer(descriptor);
        try {
            assertEquals(2, renderer.getPageCount());
        } finally {
            renderer.close();
            descriptor.close();
        }
    }

    public void testTransparentImageIsFlattenedOnWhite() throws Throwable {
        File image = createImage("transparent.png", true, false);
        File pdf = exportAndWait(java.util.Collections.singletonList(Uri.fromFile(image)));
        Bitmap rendered = renderFirstPage(pdf);
        try {
            assertEquals("透明区域应铺白底", Color.WHITE, rendered.getPixel(2, 2));
            assertEquals("彩色主体应保留", Color.RED, rendered.getPixel(
                    rendered.getWidth() / 2, rendered.getHeight() / 2));
        } finally {
            rendered.recycle();
        }
    }

    public void testExifRotationChangesContentOrientation() throws Throwable {
        File image = createImage("rotated.jpg", false, true);
        File pdf = exportAndWait(java.util.Collections.singletonList(Uri.fromFile(image)));
        Bitmap rendered = renderFirstPage(pdf);
        try {
            int[] bounds = nonWhiteBounds(rendered);
            int contentWidth = bounds[2] - bounds[0] + 1;
            int contentHeight = bounds[3] - bounds[1] + 1;
            assertTrue("EXIF 旋转 90 度后内容应为竖向, bounds="
                    + java.util.Arrays.toString(bounds), contentHeight > contentWidth);
        } finally {
            rendered.recycle();
        }
    }
}
