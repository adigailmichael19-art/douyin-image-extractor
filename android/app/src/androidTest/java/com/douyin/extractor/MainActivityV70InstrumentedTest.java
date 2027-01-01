package com.douyin.extractor;

import android.os.Environment;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;


/**
 * 7.0 on-device tests: arbitrary share-link extraction (generic adapter),
 * automatic formatted TXT output, and the new document-format tool entry.
 */
public class MainActivityV70InstrumentedTest extends MainActivityTestBase {

    private MockHttpServer server;
    private String base;
    private static final byte[] IMG1 = patternBytes(4096, 1);
    private static final byte[] IMG2 = patternBytes(4600, 2);

    private static byte[] patternBytes(int size, int seed) {
        byte[] data = new byte[size];
        for (int i = 0; i < size; i++) {
            data[i] = (byte) ((i * 31 + seed) % 251);
        }
        return data;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        MainActivity.bilibiliConfigOverride = null;
        UpdateController.apiUrlOverride = null;
        deleteTree(activity.galleryRoot());
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
        deleteTree(albumDirectory(Environment.DIRECTORY_PICTURES));
        deleteTree(albumDirectory(Environment.DIRECTORY_MOVIES));
        onMain(() -> {
            activity.settings().setConcurrencyCap(4);
            activity.settings().setAccountMaxPages(3);
            activity.settings().setDownloadMusic(true);
            activity.settings().setSelectiveDownload(false);
            activity.history().clearAll();
            activity.history().history().clear();
            if (activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            activity.taskQueue().reset();
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        waitUntil(() -> activity.findViewById(R.id.panel_extract).getAlpha() == 1f, 5000);
        server = new MockHttpServer(this::handle);
        base = server.baseUrl();
    }

    @Override
    protected void tearDown() throws Exception {
        dismissDialogs();
        if (server != null) {
            server.close();
            server = null;
        }
        onMain(() -> {
            if (activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            activity.taskQueue().reset();
            activity.history().clearAll();
            activity.history().history().clear();
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        MainActivity.extractorConfigOverride = null;
        MainActivity.bilibiliConfigOverride = null;
        deleteTree(activity.galleryRoot());
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
        deleteTree(albumDirectory(Environment.DIRECTORY_PICTURES));
        deleteTree(albumDirectory(Environment.DIRECTORY_MOVIES));
        super.tearDown();
    }

    private MockHttpServer.Response serveRange(MockHttpServer.Request request, byte[] data,
                                              String contentType) {
        String range = request.header("range");
        if (range != null && range.startsWith("bytes=")) {
            String spec = range.substring("bytes=".length()).split(",")[0].trim();
            String[] parts = spec.split("-", -1);
            int start;
            int end;
            try {
                start = parts[0].isEmpty() ? Math.max(0, data.length - Integer.parseInt(parts[1]))
                        : Integer.parseInt(parts[0]);
                end = parts.length > 1 && !parts[1].isEmpty()
                        ? Math.min(Integer.parseInt(parts[1]), data.length - 1)
                        : data.length - 1;
            } catch (NumberFormatException e) {
                start = 0;
                end = data.length - 1;
            }
            if (start < 0 || end >= data.length || start > end) {
                return MockHttpServer.Response.of(416, "text/plain", "range");
            }
            byte[] slice = new byte[end - start + 1];
            System.arraycopy(data, start, slice, 0, slice.length);
            return MockHttpServer.Response.ofBytes(206, contentType, slice)
                    .header("Accept-Ranges", "bytes")
                    .header("Content-Range", "bytes " + start + "-" + end + "/" + data.length);
        }
        return MockHttpServer.Response.ofBytes(200, contentType, data)
                .header("Accept-Ranges", "bytes");
    }

    private MockHttpServer.Response handle(MockHttpServer.Request request) {
        String path = request.path;
        if (path.equals("/generic/article")) {
            String html = "<!doctype html><html><head><meta charset=\"utf-8\">"
                    + "<title>设备测试</title>"
                    + "<meta property=\"og:title\" content=\"通用平台测试文章\">"
                    + "<meta property=\"og:site_name\" content=\"设备测试站\">"
                    + "<meta property=\"og:description\" content=\"从任意公开分享链接抽取正文\">"
                    + "<meta property=\"og:image\" content=\"/media/cover.jpg\">"
                    + "<meta name=\"author\" content=\"设备作者\">"
                    + "<script type=\"application/ld+json\">{\"@context\":\"https://schema.org\","
                    + "\"@type\":\"Article\",\"headline\":\"通用平台测试文章\","
                    + "\"articleBody\":\"JSON-LD 正文用于设备端验证自动排版输出。\"}</script>"
                    + "</head><body><nav>导航噪声</nav><article><h1>通用平台测试文章</h1>"
                    + "<p>第一段正文：任何公开分享链接都能解析媒体与文字。</p>"
                    + "<p>第二段正文：提取后自动输出排版 TXT 文档。</p>"
                    + "<img src=\"/media/2.jpg\" width=\"800\" height=\"600\" alt=\"正文插图\">"
                    + "</article></body></html>";
            return MockHttpServer.Response.of(200, "text/html; charset=utf-8", html);
        }
        if (path.equals("/generic/text")) {
            String html = "<html><head><title>纯文字设备文章</title></head><body>"
                    + "<article><h1>纯文字设备文章</h1>"
                    + "<p>设备端纯文字正文第一段。</p><p>设备端纯文字正文第二段。</p>"
                    + "</article></body></html>";
            return MockHttpServer.Response.of(200, "text/html; charset=utf-8", html);
        }
        if (path.equals("/media/cover.jpg")) {
            return serveRange(request, IMG1, "image/jpeg");
        }
        if (path.equals("/media/2.jpg")) {
            return serveRange(request, IMG2, "image/jpeg");
        }
        return MockHttpServer.Response.of(404, "text/plain", "not found");
    }

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
        getInstrumentation().waitForIdleSync();
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        file.delete();
    }

    private static File albumDirectory(String type) {
        File root = Environment.getExternalStoragePublicDirectory(type);
        return new File(root, "DouyinExtractor");
    }

    private void setInput(String text) {
        onMain(() -> {
            EditText input = activity.findViewById(R.id.links_input);
            input.setText(text);
        });
    }

    private List<TaskQueue.Entry> queueSnapshot() {
        return activity.taskQueue().snapshot();
    }

    private void waitForFinished(long timeoutMs) {
        assertTrue("提取应在超时前结束", waitUntil(() -> {
            if (activity.findViewById(R.id.extract_button).getVisibility() != View.VISIBLE) {
                return false;
            }
            List<TaskQueue.Entry> queue = queueSnapshot();
            if (queue.isEmpty()) {
                return false;
            }
            for (TaskQueue.Entry entry : queue) {
                if (!entry.terminal()) {
                    return false;
                }
            }
            return true;
        }, timeoutMs));
    }

    private List<File> workDirs() {
        List<File> out = new ArrayList<>();
        File[] children = activity.galleryRoot().listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    out.add(child);
                }
            }
        }
        return out;
    }

    public void testGenericShareLinkExtractsMediaAndWritesFormattedTxt() throws Exception {
        setInput(base + "/generic/article");
        click(R.id.extract_button);
        assertTrue("应显示任务队列", waitUntil(
                () -> activity.findViewById(R.id.pause_button).getVisibility() == View.VISIBLE,
                30000));
        waitForFinished(120000);
        dismissDialogs();

        assertTrue("状态应全部成功: " + text(R.id.status_view) + "\n" + text(R.id.log_view),
                text(R.id.status_view).startsWith("全部成功"));
        List<TaskQueue.Entry> queue = queueSnapshot();
        assertEquals(1, queue.size());
        assertEquals("generic", queue.get(0).platform);
        assertEquals(TaskQueue.STATUS_COMPLETED, queue.get(0).status);
        List<File> works = workDirs();
        assertEquals("应生成一个作品目录", 1, works.size());
        File work = works.get(0);
        JSONObject info = new JSONObject(new String(Files.readAllBytes(
                new File(work, "info.json").toPath()), StandardCharsets.UTF_8));
        assertEquals("generic", info.optString("platform"));
        assertEquals("note", info.optString("kind"));
        assertEquals("通用平台测试文章", info.optString("title"));
        assertTrue("应保存封面图", new File(work, "001.jpg").exists());
        assertTrue("应保存正文图", new File(work, "002.jpg").exists());
        File txt = new File(work, "content.txt");
        assertTrue("应自动生成 content.txt", txt.exists() && txt.length() > 0);
        String content = new String(Files.readAllBytes(txt.toPath()), StandardCharsets.UTF_8);
        assertTrue(content, content.contains("标题：通用平台测试文章"));
        assertTrue(content, content.contains("作者：设备作者"));
        assertTrue(content, content.contains("平台：通用平台（设备测试站）"));
        assertTrue(content, content.contains("【正文】"));
        assertTrue(content, content.contains("第一段正文"));
        assertTrue(content, content.contains("第二段正文"));
        assertFalse(content, content.contains("导航噪声"));
        assertTrue(text(R.id.log_view).contains("文字排版 TXT"));
    }

    public void testGenericTextOnlyLinkCompletesWithFormattedTxt() throws Exception {
        setInput(base + "/generic/text");
        click(R.id.extract_button);
        waitForFinished(120000);
        dismissDialogs();
        assertTrue("状态应全部成功: " + text(R.id.status_view) + "\n" + text(R.id.log_view),
                text(R.id.status_view).startsWith("全部成功"));
        List<File> works = workDirs();
        assertEquals(1, works.size());
        File txt = new File(works.get(0), "content.txt");
        assertTrue(txt.exists());
        String content = new String(Files.readAllBytes(txt.toPath()), StandardCharsets.UTF_8);
        assertTrue(content.contains("纯文字设备文章"));
        assertTrue(content.contains("纯文字正文第一段"));
        assertTrue(content.contains("【正文】"));
        assertFalse(new File(works.get(0), "001.jpg").exists());
    }

    public void testDocumentFormatToolVisibleAndFormatterWorksOnDevice() throws Exception {
        onMain(() -> activity.findViewById(R.id.tool_dock_button).performClick());
        assertTrue("工具面板应展开", waitUntil(() -> activity.tools().isOpen()
                && visibility(R.id.tool_sheet) == View.VISIBLE, 5000));
        assertEquals(10, activity.tools().toolItemCount());
        View docTool = activity.tools().toolItem(ToolCatalog.TOOL_DOC);
        assertNotNull("底部工具面板应有文档排版入口", docTool);
        assertEquals("排", ((TextView) docTool.findViewById(R.id.tool_glyph)).getText().toString());
        assertEquals("文档排版", ((TextView) docTool.findViewById(R.id.tool_title))
                .getText().toString());
        assertTrue(String.valueOf(docTool.getContentDescription()).contains("HTML / MD 转 TXT"));

        String html = DocumentFormatter.htmlToFormattedText(
                "<article><h1>设备排版标题</h1><p>设备排版正文第一段。</p></article>", 38);
        assertTrue(html.contains("设备排版标题"));
        assertTrue(html.contains("设备排版正文第一段"));
        String md = DocumentFormatter.markdownToFormattedText(
                "# Markdown 标题\n\n- **加粗**条目\n\n[链接](https://example.com)", 38);
        assertTrue(md.contains("Markdown 标题"));
        assertTrue(md.contains("加粗条目"));
        assertTrue(md.contains("https://example.com"));
        File out = DocumentFormatter.writeDocument(activity.docDirectory(),
                "设备排版测试.txt", html + "\n");
        assertTrue(out.exists());
        String saved = new String(Files.readAllBytes(out.toPath()), StandardCharsets.UTF_8);
        assertTrue(saved.contains("设备排版标题"));
    }
}
