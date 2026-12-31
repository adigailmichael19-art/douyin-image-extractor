package com.douyin.extractor;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * On-device tests for the 4.0 upgrade: glass bottom dock + bottom tool sheet,
 * 8 document tools, real PDF operations (merge, split, page edit, watermark,
 * images, compress), text document editing and the smoother animations/blur.
 */
public class MainActivityV40InstrumentedTest extends MainActivityTestBase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        UpdateController.apiUrlOverride = null;
        onMain(() -> {
            if (activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        waitUntil(() -> activity.findViewById(R.id.panel_extract).getAlpha() == 1f, 5000);
        wipeTools();
    }

    @Override
    protected void tearDown() throws Exception {
        onMain(() -> {
            if (activity.tools() != null && activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
        });
        dismissDialogs();
        wipeTools();
        super.tearDown();
    }

    private void wipeTools() {
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
    }

    private void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteTree(child);
                }
            }
        }
        file.delete();
    }

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
        getInstrumentation().waitForIdleSync();
    }

    private View toolItem(int id) {
        return activity.tools().toolItem(id);
    }

    private void openSheetAndWait() {
        onMain(() -> activity.tools().toolButton().performClick());
        assertTrue("工具面板应完全展开", waitUntil(() -> {
            View sheet = activity.tools().sheet();
            return sheet.getVisibility() == View.VISIBLE
                    && sheet.getTranslationY() == 0f
                    && sheet.getAlpha() == 1f
                    && activity.tools().scrim().getAlpha() == 1f;
        }, 5000));
    }

    private void closeSheetAndWait() {
        onMain(() -> activity.tools().closeSheet(false));
    }

    // ------------------------------------------------------------------
    // 1. 底部玻璃导航坞与工具入口
    // ------------------------------------------------------------------

    public void testDockKeepsFiveTabsAndAddsGlassToolEntry() {
        // 5.0：底部玻璃坞保留三个主入口（提取 / 资源库 / 设置）+ 工具入口；
        // 原图库 / 视频库 / 文件三个页面合并进资源库的分段控件。
        ViewGroup bar = activity.findViewById(R.id.tab_bar);
        assertEquals(3, bar.getChildCount());
        assertEquals(R.id.tab_extract, bar.getChildAt(0).getId());
        assertEquals(R.id.tab_library, bar.getChildAt(1).getId());
        assertEquals(R.id.tab_settings, bar.getChildAt(2).getId());
        ViewGroup segments = activity.findViewById(R.id.library_segment_items);
        assertEquals(3, segments.getChildCount());
        assertEquals(R.id.tab_gallery, segments.getChildAt(0).getId());
        assertEquals(R.id.tab_videos, segments.getChildAt(1).getId());
        assertEquals(R.id.tab_files, segments.getChildAt(2).getId());
        assertEquals(View.VISIBLE, visibility(R.id.bottom_dock));
        assertEquals(View.VISIBLE, visibility(R.id.tool_dock_button));
        assertEquals(View.VISIBLE, visibility(R.id.dock_blur));
        assertEquals(View.GONE, visibility(R.id.tool_sheet));
        assertEquals(View.GONE, visibility(R.id.tool_scrim));
        assertEquals("工具", text(R.id.tool_dock_label));
        assertTrue("底部玻璃坞应完成背景采样", waitUntil(
                () -> activity.tools().dockBlur().hasSnapshot(), 5000));
        BlurBackdropView blur = activity.tools().dockBlur();
        assertTrue(blur.snapshotWidth() > 0);
        if (android.os.Build.VERSION.SDK_INT < 31) {
            assertTrue("旧系统应使用 StackBlur 回退", blur.usedStackBlur());
        }
    }

    // ------------------------------------------------------------------
    // 2. 底部工具面板：8 个工具与展开动画
    // ------------------------------------------------------------------

    public void testToolSheetOpensWithEightToolsAndStaggeredAnimation() {
        final float[] startTranslation = new float[1];
        final float[] startHeaderAlpha = new float[1];
        final float[] startItemAlpha = new float[1];
        getInstrumentation().runOnMainSync(() -> {
            activity.tools().toolButton().performClick();
            startTranslation[0] = activity.tools().sheet().getTranslationY();
            startHeaderAlpha[0] = activity.tools().header().getAlpha();
            startItemAlpha[0] = toolItem(ToolCatalog.TOOL_IMAGE_PDF).getAlpha();
        });
        assertEquals(View.VISIBLE, visibility(R.id.tool_sheet));
        assertEquals(View.VISIBLE, visibility(R.id.tool_scrim));
        assertEquals(8, activity.tools().toolItemCount());
        assertTrue("面板应从下方滑入: " + startTranslation[0], startTranslation[0] > 0f);
        assertTrue("标题应从透明淡入: " + startHeaderAlpha[0], startHeaderAlpha[0] < 1f);
        assertTrue("工具卡片应错峰淡入: " + startItemAlpha[0], startItemAlpha[0] < 1f);
        assertTrue("工具面板应完全展开", waitUntil(() -> {
            View sheet = activity.tools().sheet();
            View scrim = activity.tools().scrim();
            if (sheet.getTranslationY() != 0f || sheet.getAlpha() != 1f
                    || scrim.getAlpha() != 1f) {
                return false;
            }
            for (ToolCatalog.Spec spec : ToolCatalog.ALL) {
                View item = toolItem(spec.id);
                if (item == null || item.getAlpha() != 1f
                        || item.getTranslationY() != 0f || item.getScaleX() != 1f) {
                    return false;
                }
            }
            return true;
        }, 6000));
        View merge = toolItem(ToolCatalog.TOOL_MERGE);
        assertNotNull(merge);
        assertTrue(String.valueOf(merge.getContentDescription()).contains("合并 PDF"));
        assertEquals("合", ((TextView) merge.findViewById(R.id.tool_glyph)).getText().toString());
        assertTrue("玻璃工具面板应完成模糊采样", waitUntil(
                () -> activity.tools().sheetBlur().hasSnapshot(), 5000));
    }

    public void testToolSheetClosesByButtonScrimAndBack() {
        openSheetAndWait();
        onMain(() -> activity.findViewById(R.id.tool_sheet_close).performClick());
        assertTrue("关闭按钮应收起工具面板", waitUntil(() ->
                visibility(R.id.tool_sheet) == View.GONE
                        && visibility(R.id.tool_scrim) == View.GONE, 3000));

        openSheetAndWait();
        onMain(() -> activity.tools().scrim().performClick());
        assertTrue("点击遮罩应收起工具面板", waitUntil(() ->
                visibility(R.id.tool_sheet) == View.GONE, 3000));

        openSheetAndWait();
        onMain(() -> activity.onBackPressed());
        assertTrue("返回键应先关闭工具面板", waitUntil(() ->
                visibility(R.id.tool_sheet) == View.GONE, 3000));
        assertEquals("关闭面板不应切换页签", MainActivity.TAB_EXTRACT, activity.currentTab());
    }

    // ------------------------------------------------------------------
    // 3. 页签动画与滑动胶囊
    // ------------------------------------------------------------------

    public void testTabIndicatorSlidesAndPanelAnimationSettles() {
        final float[] panelAlpha = new float[1];
        final float[] panelScale = new float[1];
        final float[] iconScale = new float[1];
        getInstrumentation().runOnMainSync(() -> {
            activity.showTab(MainActivity.TAB_GALLERY);
            panelAlpha[0] = activity.findViewById(R.id.panel_gallery).getAlpha();
            panelScale[0] = activity.findViewById(R.id.panel_gallery).getScaleX();
            iconScale[0] = activity.findViewById(R.id.tab_gallery_icon).getScaleX();
        });
        assertTrue("切入面板应从淡入开始: " + panelAlpha[0], panelAlpha[0] < 1f);
        assertTrue("切入面板应轻微缩放: " + panelScale[0], panelScale[0] < 1f);
        assertTrue("页签图标应从回弹起始值开始: " + iconScale[0], iconScale[0] < 1f);
        assertTrue(waitUntil(() -> {
            View panel = activity.findViewById(R.id.panel_gallery);
            View icon = activity.findViewById(R.id.tab_gallery_icon);
            return panel.getAlpha() == 1f && panel.getTranslationY() == 0f
                    && panel.getScaleX() == 1f && panel.getScaleY() == 1f
                    && icon.getScaleX() == 1f && icon.getScaleY() == 1f;
        }, 5000));
        final float galleryIndicator = activity.findViewById(R.id.tab_indicator).getTranslationX();
        assertTrue("滑动胶囊应有宽度", activity.findViewById(R.id.tab_indicator).getWidth() > 0);
        assertTrue("滑动胶囊应移动到图库页签",
                galleryIndicator > activity.findViewById(R.id.tab_extract).getLeft());

        onMain(() -> activity.showTab(MainActivity.TAB_FILES));
        onMain(() -> activity.showTab(MainActivity.TAB_SETTINGS));
        assertEquals("被打断面板应复位透明度", 1f,
                ((View) activity.findViewById(R.id.panel_files)).getAlpha());
        assertEquals(View.GONE, visibility(R.id.panel_files));
        assertTrue(waitUntil(() -> {
            View indicator = activity.findViewById(R.id.tab_indicator);
            View settings = activity.findViewById(R.id.tab_settings);
            View tabBar = activity.findViewById(R.id.tab_bar);
            float expected = tabBar.getLeft() + settings.getLeft()
                    + Math.round(6 * activity.getResources().getDisplayMetrics().density);
            return indicator.getTranslationX() == expected && indicator.getScaleX() == 1f;
        }, 5000));
        assertTrue(activity.currentTab() == MainActivity.TAB_SETTINGS);
        assertTrue(((View) activity.findViewById(R.id.panel_settings)).getAlpha() == 1f);
    }

    // ------------------------------------------------------------------
    // 4. PDF 合并 / 拆分 / 页面编辑 / 水印 / 转图片 / 压缩
    // ------------------------------------------------------------------

    private File writeSamplePdf(String name, int[] colors, int width, int height)
            throws Exception {
        File dir = pdfDirectory();
        assertTrue(dir.exists() || dir.mkdirs());
        File out = new File(dir, name);
        PdfDocument document = new PdfDocument();
        try {
            for (int i = 0; i < colors.length; i++) {
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                        width, height, i + 1).create();
                PdfDocument.Page page = document.startPage(info);
                Canvas canvas = page.getCanvas();
                canvas.drawColor(Color.WHITE);
                Paint paint = new Paint();
                paint.setColor(colors[i]);
                canvas.drawRect(width * 0.15f, height * 0.15f,
                        width * 0.85f, height * 0.85f, paint);
                document.finishPage(page);
            }
            try (FileOutputStream stream = new FileOutputStream(out)) {
                document.writeTo(stream);
            }
        } finally {
            document.close();
        }
        return out;
    }

    private File writeNoisePdf(String name, int pageCount) throws Exception {
        File dir = pdfDirectory();
        assertTrue(dir.exists() || dir.mkdirs());
        File out = new File(dir, name);
        int w = 700;
        int h = 990;
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[w * h];
        int seed = 1234567;
        for (int i = 0; i < pixels.length; i++) {
            seed = seed * 1103515245 + 12345;
            int r = (seed >>> 16) & 0xFF;
            int g = (seed >>> 8) & 0xFF;
            int b = seed & 0xFF;
            pixels[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h);
        PdfDocument document = new PdfDocument();
        try {
            for (int i = 0; i < pageCount; i++) {
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(595, 842, i + 1).create();
                PdfDocument.Page page = document.startPage(info);
                Canvas canvas = page.getCanvas();
                canvas.drawColor(Color.WHITE);
                canvas.drawBitmap(bitmap, null, new android.graphics.RectF(0, 0, 595, 842), null);
                document.finishPage(page);
            }
            try (FileOutputStream stream = new FileOutputStream(out)) {
                document.writeTo(stream);
            }
        } finally {
            bitmap.recycle();
            document.close();
        }
        return out;
    }

    private Bitmap renderPage(File pdf, int index) throws Exception {
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                pdf, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(pfd)) {
            PdfRenderer.Page page = renderer.openPage(index);
            Bitmap bitmap = Bitmap.createBitmap(page.getWidth(), page.getHeight(),
                    Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            page.close();
            return bitmap;
        }
    }

    private String fileText(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    public void testPdfMerge() throws Exception {
        File a = writeSamplePdf("合并A.pdf", new int[]{Color.RED}, 300, 400);
        File b = writeSamplePdf("合并B.pdf", new int[]{Color.GREEN, Color.BLUE}, 300, 400);
        File out = new File(pdfDirectory(), "合并结果.pdf");
        final AtomicInteger last = new AtomicInteger();
        PdfTools.merge(Arrays.asList(a, b), out, (current, total) -> {
            assertEquals(3, total);
            last.set(current);
        });
        assertEquals(3, last.get());
        assertEquals(3, PdfTools.pageCount(out));
        Bitmap first = renderPage(out, 0);
        assertTrue(Color.red(first.getPixel(first.getWidth() / 2, first.getHeight() / 2)) > 150);
        first.recycle();
        Bitmap third = renderPage(out, 2);
        assertTrue(Color.blue(third.getPixel(third.getWidth() / 2, third.getHeight() / 2)) > 150);
        third.recycle();
    }

    public void testPdfSplitExtractAndSplitEach() throws Exception {
        File source = writeSamplePdf("拆分源.pdf",
                new int[]{Color.RED, Color.GREEN, Color.BLUE}, 300, 400);
        List<Integer> pages = PageRange.parse("1,3", 3);
        assertEquals(Arrays.asList(0, 2), pages);
        File extracted = new File(pdfDirectory(), "拆分_提取.pdf");
        PdfTools.extractPages(source, extracted, pages, null);
        assertEquals(2, PdfTools.pageCount(extracted));
        Bitmap first = renderPage(extracted, 0);
        assertTrue(Color.red(first.getPixel(first.getWidth() / 2, first.getHeight() / 2)) > 150);
        first.recycle();
        Bitmap second = renderPage(extracted, 1);
        assertTrue(Color.blue(second.getPixel(second.getWidth() / 2, second.getHeight() / 2)) > 150);
        second.recycle();

        File outDir = new File(pdfDirectory(), "逐页");
        List<File> parts = PdfTools.splitEachPage(source, outDir, "拆分源_拆分", null);
        assertEquals(3, parts.size());
        for (int i = 0; i < parts.size(); i++) {
            assertEquals(1, PdfTools.pageCount(parts.get(i)));
            assertTrue(parts.get(i).getName().contains("第" + (i + 1) + "页"));
        }
    }

    public void testPdfPagePlanSaveEditedRotatesReordersAndDeletes() throws Exception {
        File source = writeSamplePdf("编辑源.pdf",
                new int[]{Color.RED, Color.GREEN, Color.BLUE}, 300, 400);
        PdfPagePlan plan = new PdfPagePlan(3);
        plan.rotate(0, 1);      // page 1 -> landscape
        plan.moveDown(0);       // order: 2, 1(90°), 3
        plan.remove(2);         // order: 2, 1(90°)
        assertEquals(2, plan.size());
        File out = new File(pdfDirectory(), "编辑源_已编辑.pdf");
        PdfTools.saveEdited(source, out, plan.snapshot(), null);
        assertEquals(2, PdfTools.pageCount(out));
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                out, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(pfd)) {
            PdfRenderer.Page p0 = renderer.openPage(0);
            assertEquals(300, p0.getWidth());
            assertEquals(400, p0.getHeight());
            p0.close();
            PdfRenderer.Page p1 = renderer.openPage(1);
            assertEquals("旋转后页面宽高应交换", 400, p1.getWidth());
            assertEquals(300, p1.getHeight());
            p1.close();
        }
        Bitmap first = renderPage(out, 0);
        assertTrue(Color.green(first.getPixel(first.getWidth() / 2, first.getHeight() / 2)) > 150);
        first.recycle();
    }

    public void testPdfWatermarkAndFooterModifyPages() throws Exception {
        File source = writeSamplePdf("水印源.pdf", new int[]{Color.WHITE}, 300, 400);
        File footerOut = new File(pdfDirectory(), "水印源_页脚.pdf");
        PdfTools.addText(source, footerOut, "仅供个人学习", PdfTools.TEXT_FOOTER, null);
        assertEquals(1, PdfTools.pageCount(footerOut));
        Bitmap footer = renderPage(footerOut, 0);
        boolean ink = false;
        for (int y = footer.getHeight() * 3 / 4; y < footer.getHeight() && !ink; y++) {
            for (int x = 0; x < footer.getWidth(); x++) {
                if ((footer.getPixel(x, y) & 0x00FFFFFF) != 0x00FFFFFF) {
                    ink = true;
                    break;
                }
            }
        }
        footer.recycle();
        assertTrue("页脚区域应有文字像素", ink);

        File diagonalOut = new File(pdfDirectory(), "水印源_水印.pdf");
        PdfTools.addText(source, diagonalOut, "仅供个人学习", PdfTools.TEXT_DIAGONAL, null);
        assertEquals(1, PdfTools.pageCount(diagonalOut));
        Bitmap diagonal = renderPage(diagonalOut, 0);
        int nonWhite = 0;
        for (int y = 0; y < diagonal.getHeight(); y += 2) {
            for (int x = 0; x < diagonal.getWidth(); x += 2) {
                if ((diagonal.getPixel(x, y) & 0x00FFFFFF) != 0x00FFFFFF) {
                    nonWhite++;
                }
            }
        }
        diagonal.recycle();
        assertTrue("斜向水印应在页面留下文字像素: " + nonWhite, nonWhite > 20);
    }

    public void testPdfExportImages() throws Exception {
        File source = writeSamplePdf("导出源.pdf",
                new int[]{Color.RED, Color.BLUE}, 300, 400);
        File dir = new File(pdfDirectory(), "导出结果");
        List<File> images = PdfTools.exportImages(source, dir, null);
        assertEquals(2, images.size());
        assertEquals("第1页.jpg", images.get(0).getName());
        assertEquals("第2页.jpg", images.get(1).getName());
        for (File image : images) {
            assertTrue(image.length() > 0);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(image.getAbsolutePath(), options);
            assertEquals(600, options.outWidth);
            assertEquals(800, options.outHeight);
        }
    }

    public void testPdfCompressProducesSmallerValidPdf() throws Exception {
        File source = writeNoisePdf("压缩源.pdf", 2);
        File out = new File(pdfDirectory(), "压缩源_压缩.pdf");
        PdfTools.compress(source, out, null);
        assertEquals(2, PdfTools.pageCount(out));
        assertTrue("压缩输出应有效", out.length() > 0);
        assertTrue("压缩后应比原文件更小: " + source.length() + " -> " + out.length(),
                out.length() < source.length());
        Bitmap page = renderPage(out, 0);
        assertTrue(page.getWidth() > 0 && page.getHeight() > 0);
        page.recycle();
    }

    // ------------------------------------------------------------------
    // 5. 文本编辑器
    // ------------------------------------------------------------------

    public void testTextEditorCreatesAndModifiesDocuments() throws Exception {
        File dir = activity.docDirectory();
        assertTrue(dir.exists() || dir.mkdirs());
        File existing = new File(dir, "笔记.txt");
        Files.write(existing.toPath(), "原始内容".getBytes(StandardCharsets.UTF_8));

        Instrumentation instrumentation = getInstrumentation();
        Intent intent = new Intent(activity, TextEditorActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(TextEditorActivity.EXTRA_PATH, existing.getAbsolutePath());
        TextEditorActivity editor = (TextEditorActivity) instrumentation.startActivitySync(intent);
        instrumentation.waitForIdleSync();
        try {
            assertEquals("笔记.txt", editor.nameInput().getText().toString());
            assertEquals("原始内容", editor.bodyInput().getText().toString());
            final boolean[] saved = new boolean[1];
            instrumentation.runOnMainSync(() -> {
                editor.bodyInput().setText("修改后的内容\n第二行");
                saved[0] = editor.saveDocument();
            });
            assertTrue(saved[0]);
            assertEquals("修改后的内容\n第二行", fileText(existing));

            instrumentation.runOnMainSync(() -> {
                editor.nameInput().setText("新建文档.md");
                editor.bodyInput().setText("# 标题\n正文");
                saved[0] = editor.saveDocument();
            });
            assertTrue(saved[0]);
            File created = new File(dir, "新建文档.md");
            assertTrue(created.exists());
            assertEquals("# 标题\n正文", fileText(created));

            instrumentation.runOnMainSync(() -> {
                editor.nameInput().setText("错误后缀.pdf");
                saved[0] = editor.saveDocument();
            });
            assertFalse("非 txt/md 后缀应被拒绝", saved[0]);
        } finally {
            instrumentation.runOnMainSync(editor::finish);
            instrumentation.waitForIdleSync();
        }
    }

    // ------------------------------------------------------------------
    // 6. PDF 页面编辑 Activity
    // ------------------------------------------------------------------

    public void testPdfEditorActivityEditsAndSaves() throws Exception {
        File source = writeSamplePdf("页面编辑源.pdf",
                new int[]{Color.RED, Color.GREEN, Color.BLUE}, 300, 400);
        Instrumentation instrumentation = getInstrumentation();
        Intent editorIntent = PdfEditorActivity.intentFor(activity, source);
        editorIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PdfEditorActivity editor = (PdfEditorActivity) instrumentation.startActivitySync(editorIntent);
        instrumentation.waitForIdleSync();
        try {
            assertTrue("页面缩略图应加载完成", waitUntil(() ->
                    editor.plan() != null && editor.plan().size() == 3
                            && editor.pagesContainer().getChildCount() == 3, 8000));
            final PdfPagePlan plan = editor.plan();
            onMain(() -> {
                View first = editor.pagesContainer().getChildAt(0);
                first.findViewById(R.id.page_rotate_right).performClick();
            });
            assertEquals(1, plan.get(0).rotation);
            assertTrue(((TextView) editor.pagesContainer().getChildAt(0)
                    .findViewById(R.id.page_label)).getText().toString().contains("90°"));
            onMain(() -> editor.pagesContainer().getChildAt(0)
                    .findViewById(R.id.page_move_down).performClick());
            assertEquals(1, plan.get(0).pageIndex);
            assertEquals(0, plan.get(1).pageIndex);
            onMain(() -> editor.pagesContainer().getChildAt(2)
                    .findViewById(R.id.page_delete).performClick());
            assertEquals(2, plan.size());
            assertEquals(2, editor.pagesContainer().getChildCount());
            assertTrue(editor.saveButton().isEnabled());
            onMain(() -> editor.saveButton().performClick());
            assertTrue("保存应生成新 PDF", waitUntil(() ->
                    editor.savedFile() != null && editor.savedFile().exists()
                            && !editor.isSaving(), 15000));
            assertEquals(2, PdfTools.pageCount(editor.savedFile()));
            assertTrue(editor.savedFile().getName().contains("已编辑"));
            dismissDialogs();
        } finally {
            instrumentation.runOnMainSync(editor::finish);
            instrumentation.waitForIdleSync();
        }
    }

    // ------------------------------------------------------------------
    // 7. 工具项点击打开流程对话框
    // ------------------------------------------------------------------

    private AccessibilityNodeInfo findNodeWithText(AccessibilityNodeInfo node, String text) {
        if (node == null) {
            return null;
        }
        CharSequence nodeText = node.getText();
        if (nodeText != null && text.contentEquals(nodeText)) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            AccessibilityNodeInfo found = findNodeWithText(child, text);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    public void testClickingTextToolOpensPickerDialogAfterClosingSheet() throws Exception {
        File dir = activity.docDirectory();
        assertTrue(dir.exists() || dir.mkdirs());
        Files.write(new File(dir, "演示.txt").toPath(), "hello".getBytes(StandardCharsets.UTF_8));
        openSheetAndWait();
        onMain(() -> toolItem(ToolCatalog.TOOL_TEXT).performClick());
        assertEquals("选择工具后底部工具面板应收起", View.GONE, visibility(R.id.tool_sheet));
        UiAutomation automation = getInstrumentation().getUiAutomation();
        final AtomicBoolean foundTitle = new AtomicBoolean(false);
        final AtomicBoolean foundDoc = new AtomicBoolean(false);
        assertTrue("应弹出文本文档选择框", waitUntil(() -> {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root == null) {
                return false;
            }
            foundTitle.set(findNodeWithText(root, "打开或新建文本文档") != null);
            if (findNodeWithText(root, "演示.txt") != null) {
                foundDoc.set(true);
            }
            root.recycle();
            return foundTitle.get() && foundDoc.get();
        }, 5000));
        getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        getInstrumentation().waitForIdleSync();
    }
}
