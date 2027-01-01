package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 独立文字分析大模型的输出模型（1.063 引入，1.10 增强）：
 * 容错解析模型返回的 JSON，支持情感比例与主题证据摘录，并转成报告段落。
 */
final class TextAnalysisResult {
    String summary = "";
    String overallSentiment = "";
    String modelId = "";
    long latencyMs = 0;
    double positiveRatio = -1;
    double neutralRatio = -1;
    double negativeRatio = -1;
    final List<String> topics = new ArrayList<>();
    final List<String> highlights = new ArrayList<>();
    final List<String> questions = new ArrayList<>();
    final List<String> suggestions = new ArrayList<>();
    final List<String> riskFlags = new ArrayList<>();

    static TextAnalysisResult fromJson(String raw) {
        TextAnalysisResult result = new TextAnalysisResult();
        if (raw == null) return result;
        String text = raw.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline >= 0) text = text.substring(firstNewline + 1).trim();
            if (text.endsWith("```")) text = text.substring(0, text.length() - 3).trim();
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) text = text.substring(start, end + 1);
        JSONObject obj;
        try {
            obj = new JSONObject(text);
        } catch (JSONException e) {
            return result;
        }
        result.summary = clean(obj.optString("summary", ""));
        Object sentiment = obj.opt("sentiment");
        if (sentiment instanceof JSONObject) {
            JSONObject s = (JSONObject) sentiment;
            result.overallSentiment = clean(s.optString("overall", ""));
            double p = s.optDouble("positive", Double.NaN);
            double n = s.optDouble("neutral", Double.NaN);
            double g = s.optDouble("negative", Double.NaN);
            if (!Double.isNaN(p) && !Double.isNaN(n) && !Double.isNaN(g)) {
                double sum = p + n + g;
                if (sum > 0 && p >= 0 && n >= 0 && g >= 0) {
                    boolean ratio = p <= 1.001 && n <= 1.001 && g <= 1.001 && sum <= 1.5;
                    result.positiveRatio = p / sum;
                    result.neutralRatio = n / sum;
                    result.negativeRatio = g / sum;
                    if (!ratio) {
                        // 计数形式也归一化为比例。
                    }
                    if (result.overallSentiment.isEmpty()) {
                        if (result.positiveRatio >= 0.20 && result.negativeRatio >= 0.20) {
                            result.overallSentiment = "mixed";
                        } else if (result.positiveRatio >= result.neutralRatio
                                && result.positiveRatio >= result.negativeRatio) {
                            result.overallSentiment = "positive";
                        } else if (result.negativeRatio >= result.positiveRatio
                                && result.negativeRatio >= result.neutralRatio) {
                            result.overallSentiment = "negative";
                        } else {
                            result.overallSentiment = "neutral";
                        }
                    }
                }
            } else if (result.overallSentiment.isEmpty()) {
                double sum = 0, max = 0;
                String best = "neutral";
                String[] names = {"positive", "neutral", "negative"};
                for (String name : names) {
                    double v = s.optDouble(name, 0);
                    sum += v;
                    if (v > max) { max = v; best = name; }
                }
                result.overallSentiment = sum > 0 ? best : "";
            }
        } else if (sentiment != null) {
            result.overallSentiment = clean(String.valueOf(sentiment));
        }
        result.modelId = clean(firstNonEmpty(obj.optString("model_id", ""), obj.optString("modelId", "")));
        result.latencyMs = Math.max(0L, obj.optLong("latency_ms", obj.optLong("latencyMs", 0L)));
        readTopics(obj.optJSONArray("topics"), result.topics);
        readStrings(obj.opt("highlights"), result.highlights);
        readStrings(obj.opt("questions"), result.questions);
        readStrings(obj.opt("suggestions"), result.suggestions);
        readStrings(obj.opt("risk_flags"), result.riskFlags);
        if (result.riskFlags.isEmpty()) readStrings(obj.opt("riskFlags"), result.riskFlags);
        return result;
    }

    boolean hasSentimentRatios() {
        return positiveRatio >= 0 && neutralRatio >= 0 && negativeRatio >= 0;
    }

    String toJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("summary", summary);
            JSONObject sentiment = new JSONObject();
            sentiment.put("overall", overallSentiment);
            if (hasSentimentRatios()) {
                sentiment.put("positive", positiveRatio);
                sentiment.put("neutral", neutralRatio);
                sentiment.put("negative", negativeRatio);
            }
            obj.put("sentiment", sentiment);
            obj.put("topics", new JSONArray(topics));
            obj.put("highlights", new JSONArray(highlights));
            obj.put("questions", new JSONArray(questions));
            obj.put("suggestions", new JSONArray(suggestions));
            obj.put("risk_flags", new JSONArray(riskFlags));
            obj.put("model_id", modelId);
            obj.put("latency_ms", latencyMs);
        } catch (JSONException ignored) {
            // 字段均为字符串/数字，不会失败。
        }
        return obj.toString();
    }

    String toReportSection() {
        if (summary.isEmpty() && topics.isEmpty() && highlights.isEmpty() && questions.isEmpty()
                && suggestions.isEmpty() && riskFlags.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        out.append("【文字分析大模型】\n");
        if (!modelId.isEmpty()) out.append("模型：").append(modelId);
        if (latencyMs > 0) out.append(modelId.isEmpty() ? "" : " · ").append("耗时 ").append(latencyMs).append(" ms");
        if (!modelId.isEmpty() || latencyMs > 0) out.append('\n');
        if (!summary.isEmpty()) out.append("摘要：").append(summary).append('\n');
        if (!overallSentiment.isEmpty()) {
            out.append("整体情感：").append(overallSentiment);
            if (hasSentimentRatios()) {
                out.append(String.format(Locale.ROOT, "（正 %d%% / 中 %d%% / 负 %d%%）",
                        Math.round(positiveRatio * 100), Math.round(neutralRatio * 100),
                        Math.round(negativeRatio * 100)));
            }
            out.append('\n');
        }
        appendList(out, "讨论主题", topics, true);
        appendList(out, "代表性观点", highlights, false);
        appendList(out, "高频提问", questions, false);
        appendList(out, "建议", suggestions, false);
        appendList(out, "风险提示", riskFlags, false);
        return out.toString().trim();
    }

    private static void appendList(StringBuilder out, String title, List<String> items, boolean numbered) {
        if (items.isEmpty()) return;
        out.append("【").append(title).append("】\n");
        int i = 1;
        for (String item : items) {
            out.append(numbered ? (i++ + ". ") : "- ").append(item).append('\n');
        }
    }

    private static void readTopics(JSONArray array, List<String> out) {
        if (array == null) return;
        for (int i = 0; i < array.length(); i++) {
            Object item = array.opt(i);
            if (item instanceof JSONObject) {
                JSONObject o = (JSONObject) item;
                String label = clean(o.optString("label", ""));
                String summary = clean(o.optString("summary", ""));
                String keywords = joinArray(o.optJSONArray("keywords"));
                String evidence = joinArray(o.optJSONArray("evidence"));
                StringBuilder line = new StringBuilder();
                if (!label.isEmpty()) line.append("「").append(label).append("」");
                if (!summary.isEmpty()) line.append("：").append(summary);
                if (!keywords.isEmpty()) line.append("（关键词：").append(keywords).append("）");
                if (!evidence.isEmpty()) line.append("（依据：").append(evidence).append("）");
                if (line.length() > 0) out.add(line.toString());
            } else if (item != null) {
                String s = clean(String.valueOf(item));
                if (!s.isEmpty()) out.add(s);
            }
        }
    }

    private static void readStrings(Object value, List<String> out) {
        if (value == null) return;
        if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            for (int i = 0; i < arr.length(); i++) {
                Object item = arr.opt(i);
                if (item instanceof JSONObject) {
                    JSONObject o = (JSONObject) item;
                    String s = firstNonEmpty(o.optString("text", ""), o.optString("quote", ""),
                            o.optString("content", ""), o.optString("label", ""));
                    s = clean(s);
                    if (!s.isEmpty()) out.add(s);
                } else if (item != null) {
                    String s = clean(String.valueOf(item));
                    if (!s.isEmpty()) out.add(s);
                }
            }
        } else if (value instanceof String) {
            String s = clean((String) value);
            if (!s.isEmpty()) out.add(s);
        }
    }

    private static String joinArray(JSONArray array) {
        if (array == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < array.length(); i++) {
            String s = clean(array.optString(i, ""));
            if (s.isEmpty()) continue;
            if (out.length() > 0) out.append("、");
            out.append(s);
        }
        return out.toString();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }
}
