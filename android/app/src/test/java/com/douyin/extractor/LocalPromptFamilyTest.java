package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Collections;

/** 1.15：非千问模型的对话模板（Gemma 3 / Llama 3.2 / Phi-3.5 / Mistral）与 ChatML 兼容性。 */
public class LocalPromptFamilyTest {

    private static TextAnalysisContract.Request request() throws Exception {
        JSONObject stats = new JSONObject();
        stats.put("sentiment", new JSONObject().put("positive", 1).put("neutral", 1).put("negative", 0));
        TextAnalysisContract.Sample sample = new TextAnalysisContract.Sample(
                "1", "作者", "这个产品很好用，请问怎么用？", 10, 0, "", "");
        return new TextAnalysisContract.Request("测试标题", "https://example.com/v", "bilibili",
                "test", "2027-01-02 00:00:00", stats, Collections.singletonList(sample),
                false, "", "", new JSONObject());
    }

    @Test
    public void gemmaPromptUsesGemmaTemplateAndFoldsSystemIntoUser() throws Exception {
        LocalPromptBuilder.Built built = LocalPromptBuilder.build(request(), "gemma-3-1b-it-Q4_K_M.gguf");
        assertTrue(built.prompt.startsWith("<start_of_turn>user\n你是评论区分析助手"));
        assertTrue("system 与 user 之间用两个换行分隔", built.prompt.contains("\n\n来源标题：测试标题\n"));
        assertFalse(built.prompt.contains("<|im_start|>"));
        assertFalse(built.prompt.contains("<think>"));
        assertTrue(built.prompt.endsWith("<end_of_turn>\n<start_of_turn>model\n"));
        assertTrue(built.grammar.contains("summary ::="));
    }

    @Test
    public void llama3PromptUsesHeaderTemplate() throws Exception {
        LocalPromptBuilder.Built built = LocalPromptBuilder.build(request(), "Llama-3.2-1B-Instruct-Q4_K_M.gguf");
        assertTrue(built.prompt.startsWith(
                "<|start_header_id|>system<|end_header_id|>\n\n你是评论区分析助手"));
        assertTrue(built.prompt.contains("<|eot_id|><|start_header_id|>user<|end_header_id|>\n\n来源标题：测试标题"));
        assertTrue(built.prompt.endsWith(
                "<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n"));
        assertFalse(built.prompt.contains("<|im_start|>"));
        assertFalse(built.prompt.contains("<think>"));
        assertEquals(LocalPromptBuilder.PromptFamily.LLAMA3,
                LocalPromptBuilder.promptFamilyFor("Llama-3.2-3B-Instruct-Q4_K_M.gguf"));
    }

    @Test
    public void phi3PromptUsesSystemUserAssistantTags() throws Exception {
        LocalPromptBuilder.Built built = LocalPromptBuilder.build(request(), "Phi-3.5-mini-instruct-Q4_K_M.gguf");
        assertTrue(built.prompt.startsWith("<|system|>\n你是评论区分析助手"));
        assertTrue(built.prompt.contains("<|end|>\n<|user|>\n来源标题：测试标题"));
        assertTrue(built.prompt.endsWith("<|end|>\n<|assistant|>\n"));
        assertFalse(built.prompt.contains("<|im_start|>"));
        assertEquals(LocalPromptBuilder.PromptFamily.PHI3,
                LocalPromptBuilder.promptFamilyFor("Phi-3.5-mini-instruct-Q4_K_M.gguf"));
    }

    @Test
    public void mistralPromptUsesInstTemplate() throws Exception {
        LocalPromptBuilder.Built built = LocalPromptBuilder.build(request(), "Mistral-7B-Instruct-v0.3-Q4_K_M.gguf");
        assertTrue(built.prompt.startsWith("[INST] 你是评论区分析助手"));
        assertTrue(built.prompt.contains("\n\n来源标题：测试标题\n"));
        assertTrue(built.prompt.endsWith("[/INST]"));
        assertFalse(built.prompt.contains("<|im_start|>"));
        assertFalse(built.prompt.contains("<think>"));
        assertEquals(LocalPromptBuilder.PromptFamily.MISTRAL,
                LocalPromptBuilder.promptFamilyFor("Mistral-7B-Instruct-v0.3-Q4_K_M.gguf"));
    }

    @Test
    public void chatmlFamiliesAndQwen3ThinkingRemainIntact() throws Exception {
        LocalPromptBuilder.Built smol = LocalPromptBuilder.build(request(), "smollm2-1.7b-instruct-q4_k_m.gguf");
        assertTrue(smol.prompt.startsWith("<|im_start|>system\n"));
        assertTrue(smol.prompt.endsWith("<|im_start|>assistant\n"));
        assertFalse(smol.prompt.contains("<think>"));
        assertEquals(LocalPromptBuilder.PromptFamily.CHATML,
                LocalPromptBuilder.promptFamilyFor("smollm2-1.7b-instruct-q4_k_m.gguf"));

        LocalPromptBuilder.Built qwen25 = LocalPromptBuilder.build(request(), "qwen2.5-1.5b-instruct-q4_k_m.gguf");
        assertTrue(qwen25.prompt.startsWith("<|im_start|>system\n"));
        assertTrue(qwen25.prompt.endsWith("<|im_start|>assistant\n"));
        assertFalse(qwen25.prompt.contains("<think>"));

        LocalPromptBuilder.Built qwen3 = LocalPromptBuilder.build(request(), "Qwen3-4B-Q3_K_M.gguf");
        assertTrue(qwen3.prompt.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"));
        assertTrue(LocalPromptBuilder.isQwen3Model("Qwen3-8B-Q3_K_M.gguf"));
        assertFalse(LocalPromptBuilder.isQwen3Model("smollm2-1.7b-instruct-q4_k_m.gguf"));
    }
}
