package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 5.0 extraction speed: parallel image downloads, fast candidate failover and
 * the end-to-end mock latency budget (under five seconds).
 */
public class ExtractSpeedTest {

    private static final String AWEME_ID = "7720508486577620859";
    private static final String TTWID = "speed-ttwid";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private MockHttpServer server;
    private String base;
    private volatile long imageDelayMs = 150;
    private volatile long pageDelayMs = 0;

    @Before
    public void setUp() throws Exception {
        server = new MockHttpServer(this::handle);
        base = server.baseUrl();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    private MockHttpServer.Response handle(MockHttpServer.Request request) throws IOException {
        String path = request.path;
        if (path.equals("/ttwid/union/register/")) {
            return MockHttpServer.Response.of(200, "application/json", "{}")
                    .header("Set-Cookie", "ttwid=" + TTWID + "; Path=/; HttpOnly");
        }
        if (path.startsWith("/share/") || path.startsWith("/note/") || path.startsWith("/video/")) {
            if (pageDelayMs > 0) {
                sleep(pageDelayMs);
            }
            try {
                return MockHttpServer.Response.of(200, "text/html; charset=utf-8", shareHtml());
            } catch (Exception e) {
                throw new IOException(e);
            }
        }
        if (path.startsWith("/media/")) {
            if (imageDelayMs > 0) {
                sleep(imageDelayMs);
            }
            if (path.contains("dead")) {
                return MockHttpServer.Response.ofBytes(404, "text/plain", new byte[0]);
            }
            return MockHttpServer.Response.ofBytes(200, "image/jpeg", new byte[4096]);
        }
        return MockHttpServer.Response.of(404, "text/plain", "");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String shareHtml() throws Exception {
        JSONArray images = new JSONArray();
        int count = 4;
        for (int i = 1; i <= count; i++) {
            JSONObject image = new JSONObject();
            image.put("uri", "img-" + i);
            JSONObject normal = new JSONObject();
            normal.put("url_list", new JSONArray().put(base + "/media/" + i + ".jpg"));
            image.put("url_list", new JSONArray().put(base + "/media/" + i + ".jpg"));
            images.put(image);
        }
        JSONObject author = new JSONObject();
        author.put("nickname", "速度测试");
        JSONObject item = new JSONObject();
        item.put("aweme_id", AWEME_ID);
        item.put("desc", "并发提速测试");
        item.put("author", author);
        item.put("images", images);
        JSONObject info = new JSONObject();
        info.put("item_list", new JSONArray().put(item));
        JSONObject page = new JSONObject();
        page.put("videoInfoRes", info);
        JSONObject loader = new JSONObject();
        loader.put("note_(" + AWEME_ID + ")/page", page);
        JSONObject router = new JSONObject();
        router.put("loaderData", loader);
        return "<html><script>window._ROUTER_DATA = " + router + "</script></html>";
    }

    private Extractor.Config config() {
        Extractor.Config config = new Extractor.Config();
        config.douyinHome = base + "/";
        config.iesdouyinHome = base + "/";
        config.shareBase = base + "/share";
        config.desktopBase = base;
        config.ttwidRegister = base + "/ttwid/union/register/";
        config.timeoutMs = 8000;
        return config;
    }

    private Extractor.SavedResult downloadWithConcurrency(int concurrency, File root,
                                                         long[] elapsedOut) throws Exception {
        Extractor extractor = new Extractor("", true, config());
        extractor.setImageConcurrency(concurrency);
        Extractor.Result result = extractor.extract(
                base + "/share/note/" + AWEME_ID + "/", message -> {
                });
        long start = System.nanoTime();
        Extractor.SavedResult saved = extractor.saveResult(result, root, message -> {
        });
        long elapsed = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(4, saved.ok);
        assertEquals(4, saved.total);
        elapsedOut[0] = elapsed;
        return saved;
    }

    @Test
    public void parallelDownloadBeatsSequentialAndKeepsImageOrder() throws Exception {
        imageDelayMs = 150;
        File seqRoot = folder.newFolder("seq");
        File parRoot = folder.newFolder("par");
        long[] seqMs = new long[1];
        long[] parMs = new long[1];
        downloadWithConcurrency(1, seqRoot, seqMs);
        Extractor.SavedResult parSaved = downloadWithConcurrency(4, parRoot, parMs);
        long sequential = seqMs[0];
        long parallel = parMs[0];
        assertTrue("串行下载四张 150ms 图片应至少耗时约 600ms: " + sequential,
                sequential >= 520);
        assertTrue("并行下载四张图片应明显快于串行: " + parallel + " vs " + sequential,
                parallel < sequential - 200);
        assertTrue("并行下载应远低于 5 秒: " + parallel, parallel < 1500);
        File[] parFiles = parSaved.saveDir.listFiles();
        assertTrue(parFiles != null);
        List<String> names = new ArrayList<>();
        for (File f : parFiles) {
            names.add(f.getName());
        }
        assertTrue(names.contains("001.jpg"));
        assertTrue(names.contains("002.jpg"));
        assertTrue(names.contains("003.jpg"));
        assertTrue(names.contains("004.jpg"));
        assertTrue(names.contains("info.json"));
        for (String name : names) {
            assertFalse("不应残留临时文件: " + name, name.endsWith(".part"));
        }
        // Order is preserved in SavedResult.imageFiles regardless of completion order.
        Extractor ex = new Extractor("", true, config());
        ex.setImageConcurrency(4);
        Extractor.Result r = ex.extract(base + "/share/note/" + AWEME_ID + "/", m -> {
        });
        Extractor.SavedResult saved = ex.saveResult(r, folder.newFolder("order"), m -> {
        });
        for (int i = 0; i < 4; i++) {
            assertEquals(String.format(Locale.ROOT, "%03d.jpg", i + 1),
                    saved.imageFiles.get(i).getName());
        }
    }

    @Test
    public void deadCandidateFailsOverToNextUrlQuickly() throws Exception {
        imageDelayMs = 20;
        server.close();
        server = new MockHttpServer(request -> {
            if (request.path.equals("/ttwid/union/register/")) {
                return MockHttpServer.Response.of(200, "application/json", "{}")
                        .header("Set-Cookie", "ttwid=" + TTWID + "; Path=/; HttpOnly");
            }
            if (request.path.contains("/share/")) {
                try {
                    String html = "<html><script>window._ROUTER_DATA = "
                            + failoverJson() + "</script></html>";
                    return MockHttpServer.Response.of(200, "text/html; charset=utf-8", html);
                } catch (Exception e) {
                    throw new IOException(e);
                }
            }
            if (request.path.equals("/media/dead.jpg")) {
                return MockHttpServer.Response.ofBytes(404, "text/plain", new byte[0]);
            }
            return MockHttpServer.Response.ofBytes(200, "image/jpeg", new byte[4096]);
        });
        base = server.baseUrl();
        Extractor extractor = new Extractor("", true, config());
        Extractor.Result result = extractor.extract(base + "/share/note/" + AWEME_ID + "/", m -> {
        });
        long start = System.nanoTime();
        Extractor.SavedResult saved = extractor.saveResult(result, folder.newFolder("failover"), m -> {
        });
        long elapsed = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(1, saved.ok);
        assertTrue("候选失败切换应快速完成（旧实现带 3.6 秒退避）: " + elapsed, elapsed < 1500);
    }

    @Test
    public void endToEndMockExtractionStaysWithinFiveSecondBudget() throws Exception {
        imageDelayMs = 150;
        pageDelayMs = 80;
        Extractor extractor = new Extractor("", true, config());
        extractor.setImageConcurrency(new SpeedTuner().chooseConcurrency(4));
        long start = System.nanoTime();
        Extractor.Result result = extractor.extract(
                base + "/share/note/" + AWEME_ID + "/", m -> {
                });
        Extractor.SavedResult saved = extractor.saveResult(result, folder.newFolder("e2e"), m -> {
        });
        long elapsed = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(4, saved.ok);
        assertTrue("Mock 端到端提取应在 5 秒内（含访客 Cookie、页面、4 图下载）: " + elapsed,
                elapsed < 5000);
    }

    private String failoverJson() throws Exception {
        JSONArray images = new JSONArray();
        JSONObject image = new JSONObject();
        image.put("url_list", new JSONArray()
                .put(base + "/media/dead.jpg")
                .put(base + "/media/1.jpg"));
        images.put(image);
        return "{\"loaderData\":{\"note_(" + AWEME_ID + ")/page\":{\"videoInfoRes\":"
                + "{\"item_list\":[{\"desc\":\"failover\",\"author\":{\"nickname\":\"a\"},"
                + "\"images\":" + images + "}]}}}}";
    }

    @Test
    public void stoppedExtractorDuringParallelDownloadStopsCleanly() throws Exception {
        imageDelayMs = 400;
        File root = folder.newFolder("stop");
        final Extractor extractor = new Extractor("", true, config());
        extractor.setImageConcurrency(4);
        Extractor.Result result = extractor.extract(base + "/share/note/" + AWEME_ID + "/", m -> {
        });
        Thread stopper = new Thread(() -> {
            sleep(80);
            extractor.stop();
        });
        stopper.start();
        boolean interrupted = false;
        try {
            extractor.saveResult(result, root, m -> {
            });
        } catch (InterruptedException expected) {
            interrupted = true;
        }
        stopper.join(2000);
        assertTrue("停止后保存应抛出 InterruptedException", interrupted);
        File[] children = root.listFiles();
        assertEquals("停止后应清理本次创建的作品目录", 0, children == null ? 0 : children.length);
    }
}
