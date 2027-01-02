package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 1.14：本地大模型下载目录扩展到 8 个模型，校验元数据、下载源与提示词模式。 */
public class LocalModelCatalogTest {

    @Test
    public void catalogOffersEightUniqueDownloadableModels() {
        List<LocalModelCatalog.ModelSpec> models = LocalModelCatalog.all();
        assertEquals("1.14 提供 8 个可下载模型", 8, models.size());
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
    }

    @Test
    public void qwen3AndQwen25ChooseExpectedPromptMode() {
        for (LocalModelCatalog.ModelSpec spec : LocalModelCatalog.all()) {
            boolean qwen3 = spec.id.startsWith("qwen3-");
            assertEquals("文件名决定是否追加空思考块: " + spec.id,
                    qwen3, LocalPromptBuilder.isQwen3Model(spec.fileName));
        }
    }

    private static void assertPinned(String id, long size, String sha256) {
        LocalModelCatalog.ModelSpec spec = LocalModelCatalog.byId(id);
        assertNotNull(spec);
        assertEquals(size, spec.sizeBytes);
        assertEquals(sha256, spec.sha256);
    }
}
