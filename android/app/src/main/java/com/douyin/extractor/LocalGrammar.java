package com.douyin.extractor;

/**
 * 1.10：本地小模型的 GBNF 输出语法（llama.cpp grammar sampler）。
 * 用语法约束保证 7 个字段完整、主题数量与数组长度可控，避免 0.5B/0.6B 常见的长重复、缺字段、
 * 非合法 JSON 与情感比例超过 1 等问题；字符串是否截断与内容质量由提示词 + 后处理继续校正。
 */
final class LocalGrammar {
    private LocalGrammar() {
    }

    static String build(int topicMin, int topicMax, int highlightMin, int highlightMax,
                        int suggestionMin, int suggestionMax, boolean questionsRequired) {
        int tMin = Math.max(1, topicMin);
        int tMax = Math.max(tMin, topicMax);
        int hMin = Math.max(1, highlightMin);
        int hMax = Math.max(hMin, highlightMax);
        int sMin = Math.max(1, suggestionMin);
        int sMax = Math.max(sMin, suggestionMax);
        StringBuilder g = new StringBuilder();
        g.append("root ::= \"{\" ws \"\\\"summary\\\":\" ws summary \",\" ws \"\\\"sentiment\\\":\" ws sentiment \",\" ws \"\\\"topics\\\":\" ws topics \",\" ws \"\\\"highlights\\\":\" ws highlights \",\" ws \"\\\"questions\\\":\" ws questions \",\" ws \"\\\"suggestions\\\":\" ws suggestions \",\" ws \"\\\"risk_flags\\\":\" ws risks \"}\" ws\n");
        g.append("sentiment ::= \"{\" ws \"\\\"overall\\\":\" ws overall \",\" ws \"\\\"positive\\\":\" ws cnt \",\" ws \"\\\"neutral\\\":\" ws cnt \",\" ws \"\\\"negative\\\":\" ws cnt \"}\" ws\n");
        g.append("overall ::= \"\\\"positive\\\"\" | \"\\\"neutral\\\"\" | \"\\\"negative\\\"\" | \"\\\"mixed\\\"\"\n");
        g.append("cnt ::= [0-9]{1,2}\n");
        g.append("topics ::= \"[\" ws topic (ws \",\" ws topic){").append(tMin - 1).append(',').append(tMax - 1).append("} ws \"]\"\n");
        g.append("topic ::= \"{\" ws \"\\\"label\\\":\" ws label \",\" ws \"\\\"summary\\\":\" ws topicsum \",\" ws \"\\\"keywords\\\":\" ws keylist \",\" ws \"\\\"evidence\\\":\" ws evlist \"}\" ws\n");
        g.append("keylist ::= \"[\" ws (key (ws \",\" ws key){0,2})? ws \"]\"\n");
        g.append("key ::= \"\\\"\" char{1,8} \"\\\"\"\n");
        g.append("evlist ::= \"[\" ws (ev (ws \",\" ws ev){0,1})? ws \"]\"\n");
        g.append("ev ::= \"\\\"#\" [0-9]{1,2} \"\\\"\"\n");
        g.append("highlights ::= \"[\" ws q (ws \",\" ws q){").append(hMin - 1).append(',').append(hMax - 1).append("} ws \"]\"\n");
        if (questionsRequired) {
            g.append("questions ::= \"[\" ws q (ws \",\" ws q){0,2} ws \"]\"\n");
        } else {
            g.append("questions ::= \"[\" ws (q (ws \",\" ws q){0,2})? ws \"]\"\n");
        }
        g.append("suggestions ::= \"[\" ws s32 (ws \",\" ws s32){").append(sMin - 1).append(',').append(sMax - 1).append("} ws \"]\"\n");
        g.append("q ::= \"\\\"\" char{2,28} \"\\\"\"\n");
        g.append("s32 ::= \"\\\"\" char{2,32} \"\\\"\"\n");
        g.append("risks ::= \"[\" ws (s24 (ws \",\" ws s24){0,1})? ws \"]\"\n");
        g.append("s24 ::= \"\\\"\" char{2,24} \"\\\"\"\n");
        g.append("summary ::= \"\\\"\" char{24,80} \"\\\"\"\n");
        g.append("topicsum ::= \"\\\"\" char{12,40} \"\\\"\"\n");
        g.append("label ::= \"\\\"\" char{2,8} \"\\\"\"\n");
        g.append("char ::= [^\"\\\\\\x7F\\x00-\\x1F]\n");
        g.append("ws ::= | \" \" | \"\\n\" [ \\t]{0,6}\n");
        return g.toString();
    }
}
