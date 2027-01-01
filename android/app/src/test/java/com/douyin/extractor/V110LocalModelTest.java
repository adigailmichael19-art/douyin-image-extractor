package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/** 1.10：本地文字分析大模型（语法/提示词/后处理/后端/下载器/存储）单元测试。 */
public class V110LocalModelTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static TextAnalysisContract.Sample sample(int id, String text, int likes) {
        return new TextAnalysisContract.Sample(String.valueOf(id), "u" + id, text, likes, 0, "", "");
    }

    private static TextAnalysisContract.Request request(List<TextAnalysisContract.Sample> samples,
                                                        boolean hasQuestion) throws Exception {
        JSONObject stats = new JSONObject();
        JSONObject sentiment = new JSONObject();
        sentiment.put("positive", 2);
        sentiment.put("neutral", 1);
        sentiment.put("negative", 1);
        stats.put("sentiment", sentiment);
        return new TextAnalysisContract.Request("星屿 X7 体验：续航强但发热明显，3999 值不值？",
                "https://example.com/v", "bilibili", "test", "2027-01-02 00:00:00", stats,
                samples, false, "", "", new JSONObject());
    }

    private static String fullJson(int highlights) throws Exception {
        JSONObject root = new JSONObject();
        root.put("summary", "评论认为续航强但发热明显，价格偏高，系统广告偏多。");
        JSONObject sentiment = new JSONObject();
        sentiment.put("overall", "neutral");
        sentiment.put("positive", 16);
        sentiment.put("neutral", 8);
        sentiment.put("negative", 9);
        root.put("sentiment", sentiment);
        JSONArray topics = new JSONArray();
        topics.put(new JSONObject().put("label", "性价比")
                .put("summary", "3999起售价配置不错，但高配偏贵")
                .put("keywords", new JSONArray(Arrays.asList("3999", "12+256")))
                .put("evidence", new JSONArray(Arrays.asList("#5"))));
        topics.put(new JSONObject().put("label", "续航与发热")
                .put("summary", "电池续航强但打游戏发热")
                .put("keywords", new JSONArray(Arrays.asList("电池", "发热")))
                .put("evidence", new JSONArray(Arrays.asList("#1", "#2"))));
        topics.put(new JSONObject().put("label", "系统广告")
                .put("summary", "系统广告较多")
                .put("keywords", new JSONArray(Arrays.asList("广告")))
                .put("evidence", new JSONArray(Arrays.asList("#5"))));
        root.put("topics", topics);
        JSONArray hl = new JSONArray();
        hl.put("#2 [赞210] @小北：拍照白天不错，夜景有点糊，长焦边缘涂抹严重。");
        hl.put("3999 起步这个配置还行吧，但 12+256 要 4499 就有点贵了。");
        hl.put("3999 起步这个配置还行吧，但 12+256 要 4499 就有点贵了。");
        while (hl.length() > highlights) hl.remove(hl.length() - 1);
        root.put("highlights", hl);
        root.put("questions", new JSONArray(Arrays.asList("这价格不如买上代旗舰，芯片还更强。", "拍照白天不错")));
        root.put("suggestions", new JSONArray(Arrays.asList("建议优化价格策略。", "建议加强散热。")));
        root.put("risk_flags", new JSONArray(Arrays.asList("#15", "价格偏高", "]1", "[]")));
        return root.toString();
    }

    private static List<TextAnalysisContract.Sample> phoneSamples() {
        return new ArrayList<>(Arrays.asList(
                sample(1, "用了三天，电池是真的顶，早上满电晚上还有40%，就是打游戏后盖烫手。", 328),
                sample(2, "拍照白天不错，夜景有点糊，长焦边缘涂抹严重。", 210),
                sample(3, "3999 起步这个配置还行吧，但 12+256 要 4499 就有点贵了。", 180),
                sample(4, "请问支持 80W 快充吗？充满要多久？", 45),
                sample(5, "系统广告太多了，设置里关了半天还有推荐。", 95),
                sample(6, "发热确实，刷视频都温热，夏天怎么办啊？", 67)));
    }

    @Test
    public void grammarEncodesCountsAndHasNoUnderscoreRuleNames() {
        String g = LocalGrammar.build(3, 4, 3, 3, 2, 2, true);
        assertTrue(g.contains("topics ::= \"[\" ws topic (ws \",\" ws topic){2,3} ws \"]\""));
        assertTrue(g.contains("highlights ::= \"[\" ws q (ws \",\" ws q){2,2} ws \"]\""));
        assertTrue(g.contains("suggestions ::= \"[\" ws s32 (ws \",\" ws s32){1,1} ws \"]\""));
        assertTrue(g.contains("questions ::= \"[\" ws q (ws \",\" ws q){0,2} ws \"]\""));
        assertTrue(g.contains("ev ::= \"\\\"#\" [0-9]{1,2} \"\\\"\""));
        String optionalQ = LocalGrammar.build(1, 2, 1, 2, 1, 2, false);
        assertTrue(optionalQ.contains("questions ::= \"[\" ws (q (ws \",\" ws q){0,2})? ws \"]\""));
        String optionalTopic = LocalGrammar.build(1, 2, 1, 2, 1, 2, false);
        assertTrue(optionalTopic.contains("topic (ws \",\" ws topic){0,1}"));
        for (String line : g.split("\n")) {
            String name = line.split(" ::=")[0];
            assertFalse("GBNF 规则名不能含下划线: " + name, name.contains("_"));
        }
    }

    @Test
    public void promptBuilderIsCompactAndSupportsQwen3NonThinking() throws Exception {
        List<TextAnalysisContract.Sample> many = new ArrayList<>();
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 300; i++) longText.append('评');
        for (int i = 0; i < 30; i++) {
            many.add(sample(i + 1, i == 0 ? longText.toString() : "这是第" + (i + 1) + "条评论，请问怎么用？", 100 - i));
        }
        TextAnalysisContract.Request req = request(many, true);
        LocalPromptBuilder.Built built = LocalPromptBuilder.build(req, "Qwen3-1.7B-Q3_K_M.gguf");
        assertEquals(24, built.samples.size());
        assertTrue(built.samples.get(0).text.length() <= LocalPromptBuilder.MAX_COMMENT_CHARS + 1);
        int total = 0;
        for (TextAnalysisContract.Sample s : built.samples) {
            total += s.text.length();
            assertNotNull(s.id);
        }
        assertTrue(total <= LocalPromptBuilder.MAX_TOTAL_CHARS);
        assertTrue(built.prompt.contains("<|im_start|>system\n"));
        assertTrue(built.prompt.contains("评论样本（共24条）"));
        assertTrue(built.prompt.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"));
        assertTrue(built.hasQuestions);
        assertEquals(3, built.topicMin);
        assertEquals(4, built.topicMax);
        assertTrue(built.grammar.contains("topic (ws \",\" ws topic){2,3}"));
        assertTrue(built.prompt.contains("必须输出3到4个讨论主题"));

        LocalPromptBuilder.Built qwen25 = LocalPromptBuilder.build(req, "qwen2.5-1.5b-instruct-q4_k_m.gguf");
        assertFalse(qwen25.prompt.contains("<think>"));
        assertFalse(LocalPromptBuilder.isQwen3Model("qwen2.5-1.5b.gguf"));
        assertTrue(LocalPromptBuilder.isQwen3Model("Qwen3-0.6B-Q4_K_M.gguf"));
        assertTrue(LocalPromptBuilder.looksLikeQuestion("请问怎么用？"));
        assertFalse(LocalPromptBuilder.looksLikeQuestion("这个产品还不错。"));
    }

    @Test
    public void promptBuilderHandlesFewCommentsAndNoQuestions() throws Exception {
        List<TextAnalysisContract.Sample> two = Arrays.asList(
                sample(1, "很好用，推荐。", 10), sample(2, "拍照不错。", 5));
        LocalPromptBuilder.Built built = LocalPromptBuilder.build(request(two, false), "Qwen3-0.6B-Q4_K_M.gguf");
        assertEquals(2, built.samples.size());
        assertEquals(1, built.topicMin);
        assertEquals(1, built.topicMax);
        assertEquals(2, built.highlightMax);
        assertFalse(built.hasQuestions);
        assertTrue(built.grammar.contains("questions ::= \"[\" ws (q (ws \",\" ws q){0,2})? ws \"]\""));
    }

    @Test
    public void postProcessorNormalizesSentimentRepairsEvidenceAndQuestions() throws Exception {
        List<TextAnalysisContract.Sample> samples = phoneSamples();
        JSONObject stats = new JSONObject().put("sentiment", new JSONObject()
                .put("positive", 2).put("neutral", 1).put("negative", 2));
        String cleaned = LocalOutputPostProcessor.process(fullJson(3), samples, stats, true);
        JSONObject out = new JSONObject(cleaned);
        JSONObject s = out.getJSONObject("sentiment");
        assertEquals("mixed", s.getString("overall"));
        double sum = s.getDouble("positive") + s.getDouble("neutral") + s.getDouble("negative");
        assertEquals(1.0, sum, 0.002);
        assertTrue(s.getDouble("positive") > 0.4 && s.getDouble("negative") > 0.2);

        JSONArray topics = out.getJSONArray("topics");
        assertEquals(3, topics.length());
        JSONObject price = topics.getJSONObject(0);
        assertEquals("性价比", price.getString("label"));
        String ev0 = price.getJSONArray("evidence").join(" ").replace("\"", "");
        assertTrue("价格证据应修正到 #3: " + ev0, ev0.contains("#3") && ev0.contains("3999"));
        assertFalse("不应保留无依据的 #5: " + ev0, ev0.contains("#5"));
        JSONObject heat = topics.getJSONObject(1);
        String ev1 = heat.getJSONArray("evidence").join(" ").replace("\"", "");
        assertTrue("续航发热应引用 #1: " + ev1, ev1.contains("#1"));
        assertFalse("不应保留不相关的 #2: " + ev1, ev1.contains("#2"));
        assertTrue("证据应带原句摘录: " + ev1, ev1.contains("「"));

        JSONArray highlights = out.getJSONArray("highlights");
        assertEquals(3, highlights.length());
        for (int i = 0; i < highlights.length(); i++) {
            String h = highlights.getString(i);
            assertFalse("高亮不应带 #评论编号/赞数: " + h, h.startsWith("#") || h.contains("[赞"));
        }
        assertTrue("应以 3999 开头的价格观点不能被误当编号截掉: " + highlights.getString(1),
                highlights.getString(1).startsWith("3999 起步"));
        JSONArray questions = out.getJSONArray("questions");
        assertTrue(questions.length() >= 1 && questions.length() <= 3);
        String qJoin = questions.join(" ");
        assertTrue("应抽取真实提问: " + qJoin, qJoin.contains("80W") || qJoin.contains("夏天怎么办"));
        assertFalse("观点不能当提问: " + qJoin, qJoin.contains("上代旗舰"));
        assertFalse("陈述不能当提问: " + qJoin, qJoin.contains("拍照白天不错"));
        JSONArray risks = out.getJSONArray("risk_flags");
        assertEquals(1, risks.length());
        assertEquals("价格偏高", risks.getString(0));
        assertEquals(2, out.getJSONArray("suggestions").length());
        assertTrue(out.getBoolean("postprocessed"));
    }

    @Test
    public void postProcessorRejectsGarbageAndHandlesRatioSentiment() throws Exception {
        List<TextAnalysisContract.Sample> samples = phoneSamples();
        try {
            LocalOutputPostProcessor.process("not-json", samples, new JSONObject(), true);
            throw new AssertionError("应拒绝非 JSON");
        } catch (org.json.JSONException expected) {
            // expected
        }
        JSONObject raw = new JSONObject(fullJson(3));
        raw.put("sentiment", new JSONObject().put("overall", "positive")
                .put("positive", 0.5).put("neutral", 0.3).put("negative", 0.2));
        JSONObject out = new JSONObject(LocalOutputPostProcessor.process(raw.toString(), samples,
                new JSONObject(), true));
        assertEquals("mixed", out.getJSONObject("sentiment").getString("overall"));
        assertTrue(TextAnalysisResult.fromJson(out.toString()).hasSentimentRatios());
        String section = TextAnalysisResult.fromJson(out.toString()).toReportSection();
        assertTrue(section.contains("整体情感：mixed"));
        assertTrue(section.contains("正 50%"));
        assertTrue(section.contains("中 30%"));
        assertTrue(section.contains("负 20%"));
        assertTrue(section.contains("依据："));

        // 显式 overall 优先：mixed 不因计数偏向负类被改判；非 mixed 但正负都 >=20% 时纠正为 mixed。
        JSONObject keepMixed = new JSONObject(fullJson(3));
        keepMixed.put("sentiment", new JSONObject().put("overall", "mixed")
                .put("positive", 1).put("neutral", 1).put("negative", 8));
        JSONObject mixedOut = new JSONObject(LocalOutputPostProcessor.process(keepMixed.toString(), samples,
                new JSONObject(), true));
        assertEquals("mixed", mixedOut.getJSONObject("sentiment").getString("overall"));
        JSONObject overrideNeutral = new JSONObject(fullJson(3));
        overrideNeutral.put("sentiment", new JSONObject().put("overall", "neutral")
                .put("positive", 16).put("neutral", 8).put("negative", 9));
        JSONObject overrideOut = new JSONObject(LocalOutputPostProcessor.process(overrideNeutral.toString(), samples,
                new JSONObject(), true));
        assertEquals("mixed", overrideOut.getJSONObject("sentiment").getString("overall"));
    }

    @Test
    public void postProcessorReplacesPromptLeakTopicLabel() throws Exception {
        JSONObject raw = new JSONObject(fullJson(3));
        raw.getJSONArray("topics").getJSONObject(0).put("label", "3到4个主题")
                .put("keywords", new JSONArray(Arrays.asList("电池", "发热")));
        raw.getJSONArray("topics").getJSONObject(1).put("label", "讨论主题");
        String cleaned = LocalOutputPostProcessor.process(raw.toString(), phoneSamples(), new JSONObject(), true);
        JSONArray topics = new JSONObject(cleaned).getJSONArray("topics");
        for (int i = 0; i < topics.length(); i++) {
            String label = topics.getJSONObject(i).getString("label");
            assertFalse("不应保留提示词泄漏标签: " + label, label.contains("主题"));
        }
        assertEquals("电池", topics.getJSONObject(0).getString("label"));
    }

    @Test
    public void backendRunsFakeRuntimeReusesHandleAndFallsBack() throws Exception {
        File model = tmp.newFile("Qwen3-1.7B-Q3_K_M.gguf");
        try (FileOutputStream out = new FileOutputStream(model)) {
            out.write("GGUF".getBytes(StandardCharsets.US_ASCII));
        }
        final File[] active = {model};
        LocalTextAnalysisBackend.ModelSource source = new LocalTextAnalysisBackend.ModelSource() {
            @Override public File activeFile() { return active[0]; }
            @Override public String activeId() { return "qwen3-1.7b-q3km"; }
            @Override public String activeTitle() { return "Qwen3 1.7B Q3_K_M"; }
        };
        final String[] capturedPrompt = new String[1];
        final String[] capturedGrammar = new String[1];
        final int[] maxTokens = new int[1];
        final int[] loadCount = new int[1];
        final int[] freeCount = new int[1];
        LlamaRuntime runtime = new LlamaRuntime() {
            @Override public boolean isSupported() { return true; }
            @Override public long load(String modelPath, int nCtx, int nThreads) {
                loadCount[0]++;
                assertEquals(LocalPromptBuilder.CONTEXT_SIZE, nCtx);
                return 4242L;
            }
            @Override public String generate(long handle, String prompt, int maxTok, float temperature,
                                            int topK, float topP, float minP, float repeatPenalty,
                                            int seed, String grammar) throws IOException {
                assertEquals(4242L, handle);
                capturedPrompt[0] = prompt;
                capturedGrammar[0] = grammar;
                maxTokens[0] = maxTok;
                try {
                    return fullJson(3);
                } catch (Exception e) {
                    throw new IOException(e);
                }
            }
            @Override public void free(long handle) { freeCount[0]++; }
        };
        LocalTextAnalysisBackend backend = new LocalTextAnalysisBackend(source, runtime);
        assertTrue(backend.isAvailable());
        assertTrue(backend.statusDetail().contains("已就绪"));
        TextAnalysisContract.Request req = request(phoneSamples(), true);
        TextAnalysisResult r1 = backend.analyze(req);
        assertEquals(1, loadCount[0]);
        assertNotNull(r1);
        assertTrue(r1.summary.contains("续航强"));
        assertTrue(r1.overallSentiment.equals("mixed"));
        assertTrue(r1.topics.size() >= 3);
        assertTrue(r1.topics.get(0).contains("依据："));
        assertTrue(r1.modelId.contains("Qwen3 1.7B"));
        assertTrue(r1.latencyMs >= 1);
        assertTrue(capturedPrompt[0].contains("电池是真的顶"));
        assertTrue(capturedGrammar[0].contains("topics ::="));
        assertTrue(maxTokens[0] >= 560);

        TextAnalysisResult r2 = backend.analyze(req);
        assertEquals("第二次应复用已加载模型", 1, loadCount[0]);
        assertNotNull(r2);

        active[0] = null;
        assertFalse(backend.isAvailable());
        assertEquals("模型被移除后应释放句柄", 1, freeCount[0]);
        try {
            backend.analyze(req);
            throw new AssertionError("模型不可用时应抛错");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("未就绪"));
        }
    }

    @Test
    public void engineFallsBackWhenRuntimeFails() throws Exception {
        File model = tmp.newFile("broken.gguf");
        try (FileOutputStream out = new FileOutputStream(model)) {
            out.write("GGUF".getBytes(StandardCharsets.US_ASCII));
        }
        LocalTextAnalysisBackend.ModelSource source = new LocalTextAnalysisBackend.ModelSource() {
            @Override public File activeFile() { return model; }
            @Override public String activeId() { return "imported"; }
            @Override public String activeTitle() { return "已导入本地模型"; }
        };
        LlamaRuntime runtime = new LlamaRuntime() {
            @Override public boolean isSupported() { return true; }
            @Override public long load(String modelPath, int nCtx, int nThreads) { return 7L; }
            @Override public String generate(long handle, String prompt, int maxTokens, float temperature,
                                            int topK, float topP, float minP, float repeatPenalty,
                                            int seed, String grammar) throws IOException {
                throw new IOException("模拟输出超时");
            }
            @Override public void free(long handle) { }
        };
        CommentFetcher.Result fetched = new CommentFetcher.Result();
        fetched.sourceTitle = "回退测试";
        fetched.comments.add(new CommentItem());
        fetched.comments.get(0).id = "1";
        fetched.comments.get(0).author = "甲";
        fetched.comments.get(0).text = "请问这个怎么用？";
        fetched.comments.get(0).likes = 3;
        CommentAnalyzer.Analysis analysis = CommentAnalyzer.analyze(fetched, 1700000000000L);
        TextAnalysisEngine.clearModelBackendForTests();
        try {
            LocalTextAnalysisBackend backend = new LocalTextAnalysisBackend(source, runtime);
            TextAnalysisEngine.registerModelBackend(backend);
            assertTrue(TextAnalysisEngine.isModelAvailable());
            assertTrue(TextAnalysisEngine.engineDescription().contains("已导入本地模型"));
            TextAnalysisEngine.Output out = TextAnalysisEngine.run(fetched, analysis, 1700000000000L);
            assertFalse(out.usedModel);
            assertTrue(out.report.startsWith(analysis.report));
            assertTrue(out.report.contains("已回退离线规则"));
            assertTrue(out.report.contains("模拟输出超时"));
        } finally {
            TextAnalysisEngine.clearModelBackendForTests();
        }
    }

    @Test
    public void catalogStoreAndSha256() throws Exception {
        byte[] magic = new byte[]{'G', 'G', 'U', 'F'};
        LocalModelCatalog.ModelSpec spec = new LocalModelCatalog.ModelSpec("unit", "Unit", "Unit", "Q4_0",
                "test", "u.gguf", magic.length, sha256(magic),
                Arrays.asList("https://a", "https://b"), false);
        File root = tmp.newFolder("models");
        File file = LocalModelStore.modelFile(root, spec);
        assertTrue(file.getParentFile().mkdirs());
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(magic);
        }
        assertTrue(LocalModelStore.isReady(root, spec));
        assertEquals(spec.sha256, LocalModelStore.sha256(file));
        assertEquals("4 B", LocalModelStore.humanSize(4));
        assertEquals("1.0 MB", LocalModelStore.humanSize(1024 * 1024));
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("xxxx".getBytes(StandardCharsets.US_ASCII));
        }
        assertFalse("GGUF 魔数不匹配应判为未就绪", LocalModelStore.isReady(root, spec));
        assertFalse(LocalModelStore.hasGgufMagic(file));
        assertTrue(LocalModelCatalog.recommended().recommended);
        assertFalse(LocalModelCatalog.recommended().sizeLabel().isEmpty());
    }

    @Test
    public void downloaderResumesAndFallsBackAcrossSources() throws Exception {
        byte[] data = new byte[200 * 1024];
        for (int i = 0; i < data.length; i++) data[i] = (byte) ((i * 31 + 7) & 0xFF);
        String sha = sha256(data);
        MiniHttpServer server = new MiniHttpServer(data);
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();
            File dir = tmp.newFolder("dl");
            File part = new File(dir, "model.gguf.part");
            File target = new File(dir, "model.gguf");
            List<String> urls = Arrays.asList(base + "/missing", base + "/flaky", base + "/redirect");
            LocalModelDownloader downloader = new LocalModelDownloader();
            LocalModelDownloader.Outcome outcome = downloader.download(urls, part, target, data.length, sha, null);
            assertTrue("应回退到可用源并续传完成: " + outcome.error, outcome.ok);
            assertFalse(outcome.cancelled);
            assertTrue(outcome.sourceUrl.endsWith("/redirect"));
            assertTrue(target.isFile());
            assertEquals(data.length, target.length());
            assertFalse(part.exists());
            assertTrue(Arrays.equals(data, readAll(target)));
            assertTrue("应发生 Range 续传请求", server.sawRange);
        } finally {
            server.close();
        }
    }

    @Test
    public void downloaderUsesExistingPartAndRejectsBadSha() throws Exception {
        byte[] data = new byte[64 * 1024];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i & 0xFF);
        String sha = sha256(data);
        MiniHttpServer server = new MiniHttpServer(data);
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.port();
            File dir = tmp.newFolder("dl2");
            File part = new File(dir, "m.part");
            File target = new File(dir, "m.gguf");
            try (FileOutputStream out = new FileOutputStream(part)) {
                out.write(data, 0, 20 * 1024);
            }
            LocalModelDownloader downloader = new LocalModelDownloader();
            LocalModelDownloader.Outcome ok = downloader.download(Collections.singletonList(base + "/file"),
                    part, target, data.length, sha, null);
            assertTrue(ok.error, ok.ok);
            assertTrue(server.sawRange);
            assertEquals(data.length, target.length());
            assertTrue(Arrays.equals(data, readAll(target)));

            File badPart = new File(dir, "bad.part");
            File badTarget = new File(dir, "bad.gguf");
            LocalModelDownloader.Outcome bad = downloader.download(Collections.singletonList(base + "/file"),
                    badPart, badTarget, data.length, "0000000000000000000000000000000000000000000000000000000000000000", null);
            assertFalse(bad.ok);
            assertFalse(bad.cancelled);
            assertTrue(bad.error.contains("SHA-256"));
            assertFalse(badTarget.exists());
            assertFalse(badPart.exists());
        } finally {
            server.close();
        }
    }

    private static byte[] readAll(File file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String sha256(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return sb.toString();
    }

    /** 极简 HTTP 测试服务器：/missing 404；/flaky 第一次只发一半就断开；/redirect 302 到 /file；/file 支持 Range。 */
    private static final class MiniHttpServer {
        private final byte[] data;
        private ServerSocket server;
        private volatile boolean running = true;
        volatile boolean sawRange;
        private final CopyOnWriteArrayList<Integer> flakyCount = new CopyOnWriteArrayList<>();

        MiniHttpServer(byte[] data) {
            this.data = data;
        }

        int port() {
            return server.getLocalPort();
        }

        void start() throws IOException {
            server = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(() -> {
                while (running) {
                    try {
                        Socket s = server.accept();
                        handle(s);
                    } catch (IOException e) {
                        if (!running) break;
                    }
                }
            }, "mini-http");
            t.setDaemon(true);
            t.start();
        }

        void close() {
            running = false;
            try { server.close(); } catch (IOException ignored) { }
        }

        private void handle(Socket socket) {
            try (Socket s = socket) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                String requestLine = reader.readLine();
                if (requestLine == null) return;
                String path = requestLine.split(" ")[1];
                String range = null;
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    if (line.toLowerCase(Locale.ROOT).startsWith("range:")) range = line.substring(6).trim();
                }
                OutputStream out = s.getOutputStream();
                if (path.equals("/missing")) {
                    respond(out, "404 Not Found", "Content-Length: 0\r\nConnection: close\r\n\r\n", null, 0, 0);
                    return;
                }
                if (path.equals("/redirect")) {
                    String headers = "HTTP/1.1 302 Found\r\nLocation: /file\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                    out.write(headers.getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    return;
                }
                if (path.equals("/flaky")) {
                    flakyCount.add(1);
                    if (flakyCount.size() == 1) {
                        String headers = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n"
                                + "Content-Length: " + data.length + "\r\nConnection: close\r\n\r\n";
                        out.write(headers.getBytes(StandardCharsets.US_ASCII));
                        out.write(data, 0, data.length / 2);
                        out.flush();
                        return;
                    }
                    // 第二次请求按正常逻辑处理，可用于续传。
                }
                int start = 0;
                if (range != null && range.startsWith("bytes=")) {
                    sawRange = true;
                    String v = range.substring("bytes=".length());
                    int dash = v.indexOf('-');
                    if (dash > 0) start = Integer.parseInt(v.substring(0, dash));
                }
                if (start < 0 || start > data.length) start = data.length;
                int len = data.length - start;
                StringBuilder head = new StringBuilder();
                if (range != null && start > 0) {
                    int end = data.length - 1;
                    head.append("HTTP/1.1 206 Partial Content\r\n");
                    head.append("Content-Range: bytes ").append(start).append('-').append(end)
                            .append('/').append(data.length).append("\r\n");
                } else {
                    head.append("HTTP/1.1 200 OK\r\n");
                }
                head.append("Content-Type: application/octet-stream\r\n")
                        .append("Content-Length: ").append(len).append("\r\n")
                        .append("Connection: close\r\n\r\n");
                out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
                out.write(data, start, len);
                out.flush();
            } catch (Exception ignored) {
            }
        }

        private void respond(OutputStream out, String status, String headers, byte[] body, int off, int len) throws IOException {
            String head = "HTTP/1.1 " + status + "\r\n" + headers;
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            if (body != null) out.write(body, off, len);
            out.flush();
        }
    }
}
