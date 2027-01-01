package com.douyin.extractor;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * On-device tests for the 5.2 in-app share feature: FileProvider metadata and
 * traversal protection, single / multiple / mixed share intents, the bottom
 * share sheet opened from gallery, video library, file manager, image viewer
 * and the video player.
 */
public class ShareV52InstrumentedTest extends MainActivityTestBase {

    private File workDir;
    private File imageA;
    private File imageB;
    private File video;
    private File pdf;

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
        wipe();
        workDir = new File(activity.galleryRoot(), "分享测试作品_51880002");
        assertTrue(workDir.exists() || workDir.mkdirs());
        imageA = writeBytes(new File(workDir, "001.jpg"), "JPEG-A".getBytes(StandardCharsets.UTF_8));
        imageB = writeBytes(new File(workDir, "002.png"), "PNG-B-DATA".getBytes(StandardCharsets.UTF_8));
        video = writeBytes(new File(workDir, "clip.mp4"), new byte[4096]);
        File pdfDir = activity.pdfDirectory();
        assertTrue(pdfDir.exists() || pdfDir.mkdirs());
        pdf = writeBytes(new File(pdfDir, "分享样例.pdf"), "%PDF-1.4 share".getBytes(StandardCharsets.UTF_8));
    }

    @Override
    protected void tearDown() throws Exception {
        onMain(() -> {
            if (activity.shareSheet() != null) {
                activity.shareSheet().dismiss();
            }
            if (activity.tools() != null && activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
        });
        dismissDialogs();
        wipe();
        MainActivity.extractorConfigOverride = null;
        super.tearDown();
    }

    private void wipe() {
        deleteTree(activity.galleryRoot());
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
    }

    private static void deleteTree(File file) {
        if (file == null) {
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
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private File writeBytes(File file, byte[] data) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            assertTrue(parent.mkdirs());
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
        return file;
    }

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = stream.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String viewText(Activity target, int id) {
        return ((TextView) target.findViewById(id)).getText().toString();
    }

    // ------------------------------------------------------------------
    // 1. FileProvider：元数据、读取与类型
    // ------------------------------------------------------------------

    public void testShareFileProviderServesFilesMetadataAndTypes() throws Exception {
        ContentResolver resolver = activity.getContentResolver();
        Uri imageUri = ShareFileProvider.getUriForFile(activity, imageA);
        assertEquals("content", imageUri.getScheme());
        assertEquals("com.douyin.extractor.sharefileprovider", imageUri.getAuthority());
        assertEquals("JPEG-A", readAll(resolver.openInputStream(imageUri)));
        assertEquals("image/jpeg", resolver.getType(imageUri));
        try (Cursor cursor = resolver.query(imageUri,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            assertNotNull(cursor);
            assertTrue(cursor.moveToFirst());
            assertEquals("001.jpg", cursor.getString(0));
            assertEquals(imageA.length(), cursor.getLong(1));
        }
        assertEquals("image/png", resolver.getType(ShareFileProvider.getUriForFile(activity, imageB)));
        Uri videoUri = ShareFileProvider.getUriForFile(activity, video);
        assertEquals("video/mp4", resolver.getType(videoUri));
        Uri pdfUri = ShareFileProvider.getUriForFile(activity, pdf);
        assertEquals("application/pdf", resolver.getType(pdfUri));
        assertEquals("%PDF-1.4 share", readAll(resolver.openInputStream(pdfUri)));

        // Internal files directory is also allowed.
        File internal = writeBytes(new File(activity.getFilesDir(), "share-internal.txt"), "hi".getBytes());
        Uri internalUri = ShareFileProvider.getUriForFile(activity, internal);
        assertEquals("hi", readAll(resolver.openInputStream(internalUri)));
        //noinspection ResultOfMethodCallIgnored
        internal.delete();
    }

    // ------------------------------------------------------------------
    // 2. 分享 Intent：单文件 / 多图 / 多视频 / 混合
    // ------------------------------------------------------------------

    public void testShareIntentsSingleMultipleAndMixed() throws Exception {
        // Single image.
        SharePlan single = SharePlan.fromFiles(Collections.singletonList(imageA));
        Intent one = ShareIntentFactory.build(activity, single);
        assertEquals(Intent.ACTION_SEND, one.getAction());
        assertEquals("image/jpeg", one.getType());
        assertTrue((one.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        Uri stream = one.getParcelableExtra(Intent.EXTRA_STREAM);
        assertNotNull(stream);
        assertEquals("content", stream.getScheme());
        assertEquals("JPEG-A", readAll(activity.getContentResolver().openInputStream(stream)));
        assertNotNull(one.getClipData());
        assertEquals(1, one.getClipData().getItemCount());
        Intent chooser = ShareIntentFactory.chooser(activity, one);
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        assertEquals(one, chooser.getParcelableExtra(Intent.EXTRA_INTENT));
        assertTrue((chooser.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);

        // Multiple images (jpg + png).
        SharePlan images = SharePlan.fromFiles(Arrays.asList(imageA, imageB));
        Intent multiple = ShareIntentFactory.build(activity, images);
        assertEquals(Intent.ACTION_SEND_MULTIPLE, multiple.getAction());
        assertEquals("image/*", multiple.getType());
        ArrayList<Uri> imageUris = multiple.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        assertNotNull(imageUris);
        assertEquals(2, imageUris.size());
        assertEquals("image/jpeg", activity.getContentResolver().getType(imageUris.get(0)));
        assertEquals("image/png", activity.getContentResolver().getType(imageUris.get(1)));
        String[] imageTypes = multiple.getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
        assertNotNull(imageTypes);
        assertEquals(2, imageTypes.length);
        assertEquals(2, multiple.getClipData().getItemCount());

        // Multiple videos.
        File video2 = writeBytes(new File(workDir, "clip2.mp4"), new byte[1024]);
        Intent videos = ShareIntentFactory.build(activity, SharePlan.fromFiles(Arrays.asList(video, video2)));
        assertEquals(Intent.ACTION_SEND_MULTIPLE, videos.getAction());
        assertEquals("video/*", videos.getType());
        ArrayList<Uri> videoUris = videos.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        assertNotNull(videoUris);
        assertEquals(2, videoUris.size());
        assertEquals("video/mp4", activity.getContentResolver().getType(videoUris.get(0)));

        // Mixed image + video.
        Intent mixed = ShareIntentFactory.build(activity, SharePlan.fromFiles(Arrays.asList(imageA, video)));
        assertEquals(Intent.ACTION_SEND_MULTIPLE, mixed.getAction());
        assertEquals("*/*", mixed.getType());
        assertEquals(2, mixed.getParcelableArrayListExtra(Intent.EXTRA_STREAM).size());
        List<String> mixedTypes = Arrays.asList(mixed.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
        assertTrue(mixedTypes.contains("image/jpeg"));
        assertTrue(mixedTypes.contains("video/mp4"));
    }

    // ------------------------------------------------------------------
    // 3. 安全边界：越权路径与只读
    // ------------------------------------------------------------------

    public void testShareProviderRejectsTraversalAndOutsideFiles() throws Exception {
        String authority = ShareFileProvider.authority(activity);
        Uri traversal = Uri.parse("content://" + authority
                + "/external/..%2F..%2Fshared_prefs%2Fsecret.xml");
        try {
            InputStream in = activity.getContentResolver().openInputStream(traversal);
            if (in != null) {
                in.close();
                fail("路径穿越 URI 不应能打开");
            }
            fail("路径穿越 URI 应被拒绝");
        } catch (IOException | SecurityException expected) {
            // expected
        }
        Uri traversal2 = Uri.parse("content://" + authority
                + "/pictures/..%2F..%2F..%2Fetc%2Fhosts");
        try {
            InputStream in = activity.getContentResolver().openInputStream(traversal2);
            if (in != null) {
                in.close();
                fail("相册根目录外的 URI 不应能打开");
            }
            fail("相册根目录外的 URI 应被拒绝");
        } catch (IOException | SecurityException expected) {
            // expected
        }
        assertNull(activity.getContentResolver().getType(traversal));
        // Files outside the allowed roots cannot even be turned into URIs.
        File outside = writeBytes(new File(activity.getCacheDir(), "outside-share.jpg"), new byte[4]);
        try {
            ShareFileProvider.getUriForFile(activity, outside);
            fail("缓存目录不在分享白名单内");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        //noinspection ResultOfMethodCallIgnored
        outside.delete();
        try {
            ShareFileProvider.getUriForFile(activity, new File("/system/build.prop"));
            fail("系统文件不在分享白名单内");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    // ------------------------------------------------------------------
    // 4. 图库多选分享（混合图片与视频）+ 底部分享面板
    // ------------------------------------------------------------------

    public void testGalleryShareSelectedShowsSheetWithMixedSummary() throws Exception {
        onMain(() -> {
            activity.gallery().refresh();
            activity.showTab(MainActivity.TAB_GALLERY);
            assertTrue(activity.gallery().openWork(0));
            assertEquals("打开作品应清空旧选择", 0, activity.gallery().selectedCount());
        });
        Button share = activity.findViewById(R.id.gallery_share);
        assertFalse("未选择时分享按钮应禁用", share.isEnabled());
        onMain(() -> activity.gallery().selectAllFiles());
        assertTrue("全选后分享按钮应启用", share.isEnabled());
        clickView(R.id.gallery_share);
        ShareSheet sheet = activity.shareSheet();
        assertTrue("应弹出应用内分享面板", waitUntil(sheet::isShowing, 3000));
        Dialog dialog = sheet.dialogForTest();
        assertNotNull(dialog);
        assertEquals("分享到", ((TextView) dialog.findViewById(R.id.share_sheet_title)).getText().toString());
        String summary = ((TextView) dialog.findViewById(R.id.share_sheet_summary)).getText().toString();
        assertTrue("混合选择摘要应分别显示图片与视频: " + summary,
                summary.startsWith("图片 2 · 视频 1 · 共 "));
        assertEquals("*/*", sheet.planForTest().mimeType());
        assertEquals(3, sheet.urisForTest().size());
        for (Uri uri : sheet.urisForTest()) {
            assertEquals("content", uri.getScheme());
        }
        assertEquals("*/*", sheet.shareIntentForTest().getType());
        assertEquals(Intent.ACTION_SEND_MULTIPLE, sheet.shareIntentForTest().getAction());
        assertNotNull(dialog.findViewById(R.id.share_system_button));
        assertTrue(dialog.findViewById(R.id.share_cancel).isEnabled());
        if (sheet.targetCountForTest() > 0) {
            assertEquals(View.VISIBLE, dialog.findViewById(R.id.share_targets_container).getVisibility());
        } else {
            assertEquals(View.VISIBLE, dialog.findViewById(R.id.share_empty).getVisibility());
        }
        onMain(() -> dialog.findViewById(R.id.share_cancel).performClick());
        assertTrue("取消后分享面板应关闭", waitUntil(() -> !sheet.isShowing(), 3000));
        assertFalse(activity.shareSheet().isShowing());
    }

    // ------------------------------------------------------------------
    // 5. 视频库多选分享
    // ------------------------------------------------------------------

    public void testVideoLibraryShareSelectedShowsVideoSheet() throws Exception {
        onMain(() -> {
            activity.showTab(MainActivity.TAB_VIDEOS);
            activity.videos().refresh();
        });
        assertTrue(waitUntil(() -> activity.videos().entryCount() >= 1, 5000));
        Button share = activity.videos().shareButton();
        assertFalse("未选择视频时分享按钮应禁用", share.isEnabled());
        onMain(() -> activity.videos().toggleSelection(0));
        assertTrue("选择视频后分享按钮应启用", waitUntil(share::isEnabled, 2000));
        clickView(R.id.videos_share);
        ShareSheet sheet = activity.shareSheet();
        assertTrue(waitUntil(sheet::isShowing, 3000));
        String summary = ((TextView) sheet.dialogForTest()
                .findViewById(R.id.share_sheet_summary)).getText().toString();
        assertTrue("视频摘要: " + summary, summary.startsWith("1 个视频 · 共 "));
        assertEquals("video/mp4", sheet.shareIntentForTest().getType());
        assertEquals(Intent.ACTION_SEND, sheet.shareIntentForTest().getAction());
        Uri stream = sheet.shareIntentForTest().getParcelableExtra(Intent.EXTRA_STREAM);
        assertNotNull(stream);
        assertEquals("video/mp4", activity.getContentResolver().getType(stream));
        onMain(() -> activity.shareSheet().dismiss());
        assertFalse(sheet.isShowing());
    }

    // ------------------------------------------------------------------
    // 6. 文件页多选分享（PDF）
    // ------------------------------------------------------------------

    public void testFileManagerShareSelectedShowsPdfSheet() throws Exception {
        onMain(() -> {
            activity.showTab(MainActivity.TAB_FILES);
            activity.files().refresh();
        });
        final int[] index = new int[]{-1};
        assertTrue(waitUntil(() -> {
            index[0] = activity.files().entryIndexByName("分享样例.pdf");
            return index[0] >= 0;
        }, 5000));
        Button share = activity.files().shareButton();
        assertFalse("未选择文件时分享按钮应禁用", share.isEnabled());
        onMain(() -> activity.files().toggleSelection(index[0]));
        assertTrue(waitUntil(share::isEnabled, 2000));
        clickView(R.id.files_share);
        ShareSheet sheet = activity.shareSheet();
        assertTrue(waitUntil(sheet::isShowing, 3000));
        String summary = ((TextView) sheet.dialogForTest()
                .findViewById(R.id.share_sheet_summary)).getText().toString();
        assertTrue("PDF 摘要: " + summary, summary.startsWith("1 个文件 · 共 "));
        assertEquals("application/pdf", sheet.shareIntentForTest().getType());
        assertEquals(Intent.ACTION_SEND, sheet.shareIntentForTest().getAction());
        onMain(() -> activity.shareSheet().dismiss());
    }

    // ------------------------------------------------------------------
    // 7. 图片查看器分享当前图片
    // ------------------------------------------------------------------

    public void testImageViewerShareButtonSharesCurrentImage() throws Exception {
        File realImage = createImage("share-viewer.png", false, false);
        Instrumentation instrumentation = getInstrumentation();
        Instrumentation.ActivityMonitor monitor =
                instrumentation.addMonitor(ImageViewerActivity.class.getName(), null, false);
        ImageViewerActivity viewer = null;
        try {
            onMain(() -> activity.startActivity(ImageViewerActivity.intentFor(
                    activity, Collections.singletonList(realImage.getAbsolutePath()), 0)));
            Activity opened = instrumentation.waitForMonitorWithTimeout(monitor, 10000);
            assertNotNull("图片查看器未打开", opened);
            viewer = (ImageViewerActivity) opened;
            final ImageViewerActivity target = viewer;
            waitUntil(() -> target.findViewById(R.id.viewer_share) != null, 3000);
            onMain(() -> target.findViewById(R.id.viewer_share).performClick());
            final ImageViewerActivity shareTarget = viewer;
            assertTrue(waitUntil(() -> shareTarget.shareSheet().isShowing(), 3000));
            ShareSheet sheet = viewer.shareSheet();
            assertTrue(sheet.isShowing());
            String summary = ((TextView) sheet.dialogForTest()
                    .findViewById(R.id.share_sheet_summary)).getText().toString();
            assertTrue("查看器分享摘要: " + summary, summary.startsWith("1 张图片 · 共 "));
            assertEquals("image/png", sheet.shareIntentForTest().getType());
            assertEquals(Intent.ACTION_SEND, sheet.shareIntentForTest().getAction());
            Uri stream = sheet.shareIntentForTest().getParcelableExtra(Intent.EXTRA_STREAM);
            assertNotNull(stream);
            assertEquals("content", stream.getScheme());
            onMain(() -> shareTarget.shareSheet().dismiss());
        } finally {
            if (viewer != null) {
                final ImageViewerActivity target = viewer;
                onMain(target::finish);
            }
            instrumentation.removeMonitor(monitor);
            //noinspection ResultOfMethodCallIgnored
            realImage.delete();
        }
    }

    // ------------------------------------------------------------------
    // 8. 视频播放器标题栏分享当前视频
    // ------------------------------------------------------------------

    public void testVideoPlayerShareButtonSharesCurrentMp4() throws Exception {
        File sample = new File(activity.getFilesDir(), "share-player-sample.mp4");
        try (InputStream in = getInstrumentation().getContext().getAssets()
                .open("player_sample.mp4");
             OutputStream out = new FileOutputStream(sample)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }
        Instrumentation instrumentation = getInstrumentation();
        Instrumentation.ActivityMonitor monitor =
                instrumentation.addMonitor(VideoPlayerActivity.class.getName(), null, false);
        VideoPlayerActivity player = null;
        try {
            final String path = sample.getAbsolutePath();
            onMain(() -> activity.startActivity(VideoPlayerActivity.intentFor(activity, path, "分享视频")));
            Activity opened = instrumentation.waitForMonitorWithTimeout(monitor, 15000);
            assertNotNull("视频播放器未打开", opened);
            player = (VideoPlayerActivity) opened;
            final VideoPlayerActivity target = player;
            assertTrue(waitUntil(target::isPreparedForTest, 20000));
            onMain(() -> target.findViewById(R.id.video_player_share).performClick());
            final VideoPlayerActivity shareTarget = player;
            assertTrue(waitUntil(() -> shareTarget.shareSheet().isShowing(), 3000));
            ShareSheet sheet = player.shareSheet();
            String summary = ((TextView) sheet.dialogForTest()
                    .findViewById(R.id.share_sheet_summary)).getText().toString();
            assertTrue("播放器分享摘要: " + summary, summary.startsWith("1 个视频 · 共 "));
            assertEquals("video/mp4", sheet.shareIntentForTest().getType());
            assertEquals(Intent.ACTION_SEND, sheet.shareIntentForTest().getAction());
            Uri stream = sheet.shareIntentForTest().getParcelableExtra(Intent.EXTRA_STREAM);
            assertNotNull(stream);
            assertEquals("content", stream.getScheme());
            assertEquals("video/mp4", activity.getContentResolver().getType(stream));
            onMain(() -> shareTarget.shareSheet().dismiss());
        } finally {
            if (player != null) {
                final VideoPlayerActivity target = player;
                onMain(target::finish);
            }
            instrumentation.removeMonitor(monitor);
            //noinspection ResultOfMethodCallIgnored
            sample.delete();
        }
    }

    // ------------------------------------------------------------------
    // 9. 空列表不弹面板
    // ------------------------------------------------------------------

    public void testEmptyShareDoesNotOpenSheet() {
        onMain(() -> activity.shareSheet().showFiles(Collections.emptyList()));
        assertFalse(activity.shareSheet().isShowing());
        assertNull(activity.shareSheet().dialogForTest());
    }
}
