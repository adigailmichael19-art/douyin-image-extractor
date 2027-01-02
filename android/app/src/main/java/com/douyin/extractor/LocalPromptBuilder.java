package com.douyin.extractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.15：为本地指令小模型构建紧凑提示词与 GBNF 语法，支持 Qwen2.5 / Qwen3（ChatML）、Gemma 3、
 * Llama 3.2、Phi-3.5、Mistral 与 SmolLM2（ChatML）等模型家族。
 * 只取点赞最高的 24 条评论（单条 140 字、总计 1400 字），保证 2048 上下文内可容纳提示词与 720 token 输出。
 */
final class LocalPromptBuilder {
    static final int MAX_COMMENTS = 24;
    static final int MAX_COMMENT_CHARS = 140;
    static final int MAX_TOTAL_CHARS = 1400;
    static final int MAX_TITLE_CHARS = 80;
    static final int CONTEXT_SIZE = 2048;
    static final int MAX_OUTPUT_TOKENS = 720;
    static final String PROMPT_VERSION = "omni-local-text-v1.15";

    enum PromptFamily {
        CHATML, QWEN3, GEMMA, LLAMA3, PHI3, MISTRAL
    }

    static final class Built {
        final String prompt;
        final String grammar;
        final List<TextAnalysisContract.Sample> samples;
        final boolean hasQuestions;
        final int topicMin;
        final int topicMax;
        final int highlightMin;
        final int highlightMax;
        final int suggestionMin;
        final int suggestionMax;
        final int maxTokens;

        Built(String prompt, String grammar, List<TextAnalysisContract.Sample> samples,
              boolean hasQuestions, int topicMin, int topicMax, int highlightMin, int highlightMax,
              int suggestionMin, int suggestionMax, int maxTokens) {
            this.prompt = prompt;
            this.grammar = grammar;
            this.samples = samples;
            this.hasQuestions = hasQuestions;
            this.topicMin = topicMin;
            this.topicMax = topicMax;
            this.highlightMin = highlightMin;
            this.highlightMax = highlightMax;
            this.suggestionMin = suggestionMin;
            this.suggestionMax = suggestionMax;
            this.maxTokens = maxTokens;
        }
    }

    private LocalPromptBuilder() {
    }

    static Built build(TextAnalysisContract.Request request, String modelFileName) {
        List<TextAnalysisContract.Sample> input = request == null || request.comments == null
                ? new ArrayList<TextAnalysisContract.Sample>() : request.comments;
        List<TextAnalysisContract.Sample> samples = new ArrayList<>();
        int totalChars = 0;
        for (TextAnalysisContract.Sample s : input) {
            if (s == null || s.text == null || s.text.trim().isEmpty()) continue;
            if (samples.size() >= MAX_COMMENTS) break;
            String text = s.text.replaceAll("\\s+", " ").trim();
            if (text.length() > MAX_COMMENT_CHARS) {
                text = text.substring(0, MAX_COMMENT_CHARS) + "…";
            }
            if (!samples.isEmpty() && totalChars + text.length() > MAX_TOTAL_CHARS) break;
            samples.add(new TextAnalysisContract.Sample(String.valueOf(samples.size() + 1), s.author,
                    text, s.likes, s.timeSeconds, s.location, s.parentId));
            totalChars += text.length();
        }
        int n = samples.size();
        boolean hasQuestions = false;
        for (TextAnalysisContract.Sample s : samples) {
            if (looksLikeQuestion(s.text)) { hasQuestions = true; break; }
        }
        int topicMin;
        int topicMax;
        if (n >= 12) { topicMin = 3; topicMax = 4; }
        else if (n >= 6) { topicMin = 2; topicMax = 3; }
        else if (n >= 3) { topicMin = 1; topicMax = 2; }
        else { topicMin = 1; topicMax = 1; }
        int highlightMin = n >= 3 ? 3 : Math.max(1, n);
        int highlightMax = Math.min(3, Math.max(1, n));
        if (highlightMax < highlightMin) highlightMin = highlightMax;
        int suggestionMin = n >= 2 ? 2 : 1;
        int suggestionMax = 2;
        boolean requireQuestions = hasQuestions;
        int maxTokens = topicMax >= 4 ? MAX_OUTPUT_TOKENS : 560;

        String title = request == null || request.sourceTitle == null ? "" : request.sourceTitle.trim();
        if (title.length() > MAX_TITLE_CHARS) title = title.substring(0, MAX_TITLE_CHARS) + "…";
        String platform = request == null || request.platform == null ? "" : request.platform.trim();
        String system = systemPrompt(topicMin, topicMax, highlightMin, highlightMax,
                suggestionMin, suggestionMax, requireQuestions);
        StringBuilder user = new StringBuilder();
        user.append("来源标题：").append(title.isEmpty() ? "未提供" : title).append('\n');
        user.append("平台：").append(platform.isEmpty() ? "未知" : platform).append('\n');
        user.append("评论样本（共").append(n).append("条）：\n");
        for (TextAnalysisContract.Sample s : samples) {
            String author = s.author == null || s.author.trim().isEmpty() ? "匿名" : s.author.trim();
            user.append('#').append(s.id).append(" [赞").append(s.likes).append("] @")
                    .append(author).append('：').append(s.text).append('\n');
        }
        StringBuilder prompt = new StringBuilder();
        PromptFamily family = promptFamilyFor(modelFileName);
        switch (family) {
            case GEMMA:
                // Gemma 3 模板：system 指令并入首个 user turn，以两个换行分隔。
                prompt.append("<start_of_turn>user\n").append(system).append("\n\n").append(user)
                        .append("<end_of_turn>\n<start_of_turn>model\n");
                break;
            case LLAMA3:
                // Llama 3.2 Instruct 模板（BOS 由 llama_tokenize 自动添加）。
                prompt.append("<|start_header_id|>system<|end_header_id|>\n\n").append(system)
                        .append("<|eot_id|><|start_header_id|>user<|end_header_id|>\n\n").append(user)
                        .append("<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n");
                break;
            case PHI3:
                // Phi-3.5-mini-instruct 模板。
                prompt.append("<|system|>\n").append(system).append("<|end|>\n<|user|>\n")
                        .append(user).append("<|end|>\n<|assistant|>\n");
                break;
            case MISTRAL:
                // Mistral v0.3 模板：system 指令放入首个 [INST] 段，BOS 由分词器自动添加。
                prompt.append("[INST] ").append(system).append("\n\n").append(user).append("[/INST]");
                break;
            case QWEN3:
            case CHATML:
            default:
                prompt.append("<|im_start|>system\n").append(system).append("\n<|im_end|>\n");
                prompt.append("<|im_start|>user\n").append(user).append("<|im_end|>\n");
                prompt.append("<|im_start|>assistant\n");
                if (family == PromptFamily.QWEN3) {
                    // Qwen3 非思考模式：追加空 think 块，避免把输出预算花在推理过程上。
                    prompt.append("<think>\n\n</think>\n\n");
                }
                break;
        }
        String grammar = LocalGrammar.build(topicMin, topicMax, highlightMin, highlightMax,
                suggestionMin, suggestionMax, requireQuestions);
        return new Built(prompt.toString(), grammar, samples, hasQuestions, topicMin, topicMax,
                highlightMin, highlightMax, suggestionMin, suggestionMax, maxTokens);
    }

    static String systemPrompt(int topicMin, int topicMax, int highlightMin, int highlightMax,
                               int suggestionMin, int suggestionMax, boolean requireQuestions) {
        String topicsCount = topicMin == topicMax ? ("必须输出" + topicMin + "个") : ("必须输出" + topicMin + "到" + topicMax + "个");
        String highlightsCount = highlightMin == highlightMax ? ("输出" + highlightMin + "条") : ("输出" + highlightMin + "到" + highlightMax + "条");
        String suggestionsCount = suggestionMin == suggestionMax ? ("输出" + suggestionMin + "条") : ("输出" + suggestionMin + "到" + suggestionMax + "条");
        String questionRule = requireQuestions
                ? "输出1到3条评论中真实出现的提问（优先摘录评论原句，可删去称呼）"
                : "评论中没有明显提问时填空数组[]，有提问则输出1到3条真实提问";
        return "你是评论区分析助手。只依据编号评论原文，不编造评论里没有的事实。直接输出一个JSON对象，不要Markdown、解释或换行。\n"
                + "字段要求：\n"
                + "- summary：24-80字，概括评论区整体评价，兼顾正反两面，不要复述标题。\n"
                + "- sentiment：overall取positive/neutral/negative/mixed（好评和差评都明显时填mixed）。positive、neutral、negative填三类评论的大致条数（整数，按评论条数估计，三者相加约等于总条数），程序会换算成占比。\n"
                + "- topics：" + topicsCount + "讨论主题，按热度排序；label为2-8字主题名；summary为12-40字概括该主题下的具体观点；keywords为2-3个评论中出现的原词；evidence为1-2个真实评论编号（如\"#3\"），必须引用确实谈到该主题的评论。\n"
                + "- highlights：" + highlightsCount + "代表性评论观点，每条不超过28字，使用评论里的说法或简短概括。\n"
                + "- questions：" + questionRule + "，每条不超过28字；不要把陈述句改成问句。\n"
                + "- suggestions：" + suggestionsCount + "给内容作者或商家的可执行建议，每条不超过32字。\n"
                + "- risk_flags：输出0到2条争议、风险或劝退点，每条不超过24字；没有则空数组[]。";
    }

    static boolean isQwen3Model(String fileName) {
        return promptFamilyFor(fileName) == PromptFamily.QWEN3;
    }

    /** 根据模型文件名识别对话模板；未知模型默认 ChatML（与 Qwen2.5 / SmolLM2 兼容）。 */
    static PromptFamily promptFamilyFor(String fileName) {
        if (fileName == null) return PromptFamily.CHATML;
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.contains("qwen3") || lower.contains("qwen-3")) return PromptFamily.QWEN3;
        if (lower.contains("gemma")) return PromptFamily.GEMMA;
        if (lower.contains("llama-3") || lower.contains("llama3") || lower.contains("llama_3")) {
            return PromptFamily.LLAMA3;
        }
        if (lower.contains("phi-3") || lower.contains("phi3")) return PromptFamily.PHI3;
        if (lower.contains("mistral")) return PromptFamily.MISTRAL;
        return PromptFamily.CHATML;
    }

    static boolean looksLikeQuestion(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        if (t.contains("?") || t.contains("？")) return true;
        String[] markers = {"请问", "吗", "怎么", "多少", "多久", "哪", "能不能", "有没有", "是否", "如何", "值不值", "可不可以", "想问"};
        for (String m : markers) if (t.contains(m)) return true;
        return false;
    }
}
