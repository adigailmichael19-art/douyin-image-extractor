package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 1.15：本地大模型下载目录扩展到 15 个模型（含 7 个非千问模型），校验元数据、下载源与对话模板。 */
public class LocalModelCatalogTest {

    @Test
    public void catalogOffersFifteenUniqueDownloadableModels() {
        List<LocalModelCatalog.ModelSpec> models = LocalModelCatalog.all();
        assertEquals("1.15 提供 15 个可下载模型", 15, models.size());
        Set<String> ids = new HashSet<>();
        Set<String> files = new HashSet<>();
        int recommended = 0;
        for (LocalModelCatalog.ModelSpec spec : models) {
            assertTrue("模型 id 不能重复: " + spec.id, ids.add(spec.id));
            assertTrue("模型文件名不能重复: " + spec.fileName, files.add(spec.fileName));
            if (spec.recommended) recommended++;
        }
        assertEquals("只标记一个推荐模型", 1, recommended);
        assertEquals(LocalModelCatalog.RECOMMENDED_ID, LocalModelCatalog.recommended().id);
        assertEquals("qwen3-1.7b-q3km", LocalModelCatalog.RECOMMENDED_ID);
        assertEquals("qwen3-0.6b-q4km", LocalModelCatalog.FAST_ID);
        assertNotNull(LocalModelCatalog.byId(LocalModelCatalog.FAST_ID));
        assertNotNull(LocalModelCatalog.byId("qwen3-4b-q3km"));
        assertNotNull(LocalModelCatalog.byId("qwen3-4b-q4km"));
        assertNotNull(LocalModelCatalog.byId("qwen3-8b-q3km"));
        assertNotNull(LocalModelCatalog.byId("qwen2.5-3b-q4km"));
        assertNotNull(LocalModelCatalog.byId("qwen2.5-1.5b-q4km"));
        assertNotNull(LocalModelCatalog.byId("qwen2.5-0.5b-q4km"));
        assertNotNull(LocalModelCatalog.byId("gemma3-1b-q4km"));
        assertNotNull(LocalModelCatalog.byId("gemma3-4b-q4km"));
        assertNotNull(LocalModelCatalog.byId("llama3.2-1b-q4km"));
        assertNotNull(LocalModelCatalog.byId("llama3.2-3b-q4km"));
        assertNotNull(LocalModelCatalog.byId("smollm2-1.7b-q4km"));
        assertNotNull(LocalModelCatalog.byId("phi3.5-mini-q4km"));
        assertNotNull(LocalModelCatalog.byId("mistral-7b-v0.3-q4km"));
    }

    @Test
    public void everyModelHasPinnedMetadataAndThreeSources() {
        for (LocalModelCatalog.ModelSpec spec : LocalModelCatalog.all()) {
            assertFalse(spec.id.trim().isEmpty());
            assertFalse(spec.displayName.trim().isEmpty());
            assertFalse(spec.shortName.trim().isEmpty());
            assertFalse(spec.quantization.trim().isEmpty());
            assertFalse(spec.description.trim().isEmpty());
            assertTrue(spec.fileName.endsWith(".gguf"));
            assertTrue("模型大小应大于 300 MB: " + spec.id, spec.sizeBytes > 300L * 1024L * 1024L);
            assertTrue("SHA-256 必须为 64 位小写十六进制: " + spec.id,
                    spec.sha256 != null && spec.sha256.matches("[0-9a-f]{64}"));
            assertEquals("每个模型保持三路下载源: " + spec.id, 3, spec.urls.size());
            assertTrue(spec.urls.get(0).startsWith("https://modelscope.cn/")
                    && spec.urls.get(0).endsWith("/" + spec.fileName));
            assertTrue(spec.urls.get(1).startsWith("https://hf-mirror.com/")
                    && spec.urls.get(1).endsWith("/" + spec.fileName));
            assertTrue(spec.urls.get(2).startsWith("https://huggingface.co/")
                    && spec.urls.get(2).endsWith("/" + spec.fileName));
        }
    }

    @Test
    public void sizeLabelsUseGbAboveOneGiB() {
        assertEquals("896 MB", LocalModelCatalog.byId("qwen3-1.7b-q3km").sizeLabel());
        assertEquals("378 MB", LocalModelCatalog.byId("qwen3-0.6b-q4km").sizeLabel());
        assertEquals("1.93 GB", LocalModelCatalog.byId("qwen3-4b-q3km").sizeLabel());
        assertEquals("2.33 GB", LocalModelCatalog.byId("qwen3-4b-q4km").sizeLabel());
        assertEquals("3.84 GB", LocalModelCatalog.byId("qwen3-8b-q3km").sizeLabel());
        assertEquals("469 MB", LocalModelCatalog.byId("qwen2.5-0.5b-q4km").sizeLabel());
        assertEquals("769 MB", LocalModelCatalog.byId("gemma3-1b-q4km").sizeLabel());
        assertEquals("2.32 GB", LocalModelCatalog.byId("gemma3-4b-q4km").sizeLabel());
        assertEquals("770 MB", LocalModelCatalog.byId("llama3.2-1b-q4km").sizeLabel());
        assertEquals("1.88 GB", LocalModelCatalog.byId("llama3.2-3b-q4km").sizeLabel());
        assertEquals("0.98 GB", LocalModelCatalog.byId("smollm2-1.7b-q4km").sizeLabel());
        assertEquals("2.23 GB", LocalModelCatalog.byId("phi3.5-mini-q4km").sizeLabel());
        assertEquals("4.07 GB", LocalModelCatalog.byId("mistral-7b-v0.3-q4km").sizeLabel());
    }

    @Test
    public void newModelsKeepExactPinnedSizeAndSha256() {
        assertPinned("qwen3-4b-q3km", 2075618592L,
                "e78ff54a67f3b3f57e637fbf0770d5b73c1e215ea7c0153980f1e8140c2b2486");
        assertPinned("qwen3-4b-q4km", 2497281312L,
                "f6f851777709861056efcdad3af01da38b31223a3ba26e61a4f8bf3a2195813a");
        assertPinned("qwen3-8b-q3km", 4124161856L,
                "4924cf38a3b3c4b27ead5ccb93e27027f9418738506ac50a24a70dfe8581a007");
        assertPinned("qwen2.5-3b-q4km", 2104932768L,
                "626b4a6678b86442240e33df819e00132d3ba7dddfe1cdc4fbb18e0a9615c62d");
        assertPinned("qwen2.5-1.5b-q4km", 1117320736L,
                "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e");
        assertPinned("qwen2.5-0.5b-q4km", 491400032L,
                "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db");
        assertPinned("gemma3-1b-q4km", 806058272L,
                "8270790f3ab69fdfe860b7b64008d9a19986d8df7e407bb018184caa08798ebd");
        assertPinned("gemma3-4b-q4km", 2489894016L,
                "04a43a22e8d2003deda5acc262f68ec1005fa76c735a9962a8c77042a74a7d19");
        assertPinned("llama3.2-1b-q4km", 807694368L,
                "3f5a22426976ab26cfe84dba63c1d08391717abb1af893e10f1b2968d862dcc1");
        assertPinned("llama3.2-3b-q4km", 2019377600L,
                "6c99cc00ae910f6a532a80022cb4bc1939094527a089c29294b841c0bd87f74d");
        assertPinned("smollm2-1.7b-q4km", 1055609536L,
                "decd2598bc2c8ed08c19adc3c8fdd461ee19ed5708679d1c54ef54a5a30d4f33");
        assertPinned("phi3.5-mini-q4km", 2393232672L,
                "e4165e3a71af97f1b4820da61079826d8752a2088e313af0c7d346796c38eff5");
        assertPinned("mistral-7b-v0.3-q4km", 4372812000L,
                "1270d22c0fbb3d092fb725d4d96c457b7b687a5f5a715abe1e818da303e562b6");
    }

    @Test
    public void everyCatalogModelMapsToExpectedPromptFamily() {
        for (LocalModelCatalog.ModelSpec spec : LocalModelCatalog.all()) {
            LocalPromptBuilder.PromptFamily expected;
            if (spec.id.startsWith("qwen3-")) expected = LocalPromptBuilder.PromptFamily.QWEN3;
            else if (spec.id.startsWith("gemma3-")) expected = LocalPromptBuilder.PromptFamily.GEMMA;
            else if (spec.id.startsWith("llama3.")) expected = LocalPromptBuilder.PromptFamily.LLAMA3;
            else if (spec.id.startsWith("phi3.")) expected = LocalPromptBuilder.PromptFamily.PHI3;
            else if (spec.id.startsWith("mistral-")) expected = LocalPromptBuilder.PromptFamily.MISTRAL;
            else expected = LocalPromptBuilder.PromptFamily.CHATML;
            assertEquals("对话模板匹配: " + spec.id,
                    expected, LocalPromptBuilder.promptFamilyFor(spec.fileName));
        }
        assertEquals(LocalPromptBuilder.PromptFamily.CHATML, LocalPromptBuilder.promptFamilyFor(null));
        assertEquals(LocalPromptBuilder.PromptFamily.CHATML,
                LocalPromptBuilder.promptFamilyFor("custom-model-q4.gguf"));
    }

    private static void assertPinned(String id, long size, String sha256) {
        LocalModelCatalog.ModelSpec spec = LocalModelCatalog.byId(id);
        assertNotNull(spec);
        assertEquals(size, spec.sizeBytes);
        assertEquals(sha256, spec.sha256);
    }
}
