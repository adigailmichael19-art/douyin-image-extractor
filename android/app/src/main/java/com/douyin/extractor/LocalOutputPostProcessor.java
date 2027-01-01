package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.10：本地小模型输出后处理。
 * - 情感：把模型给出的三类评论条数归一化为比例，按比例推导 overall，避免比例和不为 1；
 * - 主题：按关键词/主题名/摘要与原评论的匹配度重排或修正 evidence，输出「#编号 + 原句摘录」；
 * - 提问：优先从评论原句抽取真实疑问句，再用模型提问补齐，过滤“把观点改成问句”；
 * - 代表观点/建议/风险：去重、限长、补齐最低数量，避免截断的半句和重复项。
 */
final class LocalOutputPostProcessor {
    private static final Pattern EVIDENCE_REF = Pattern.compile("#\\s*(\\d{1,3})");
    private static final Pattern LEADING_REF = Pattern.compile(
            "^#\\s*\\d{1,3}(?:\\s*\\[赞\\d+\\])?(?:\\s*@[^：:\\s]{1,16}[：:])?\\s*[、,，:：\\-]?\\s*"
                    + "|^\\s*\\d{1,3}\\s*(?:\\[赞\\d+\\]|@[^：:\\s]{1,16}[：:])\\s*[、,，:：\\-]?\\s*");

    private LocalOutputPostProcessor() {
    }

    static String process(String raw, List<TextAnalysisContract.Sample> samples,
                          JSONObject offlineStats, boolean requireQuestions) throws JSONException {
        JSONObject src = extractObject(raw);
        if (src == null) throw new JSONException("模型输出不是合法 JSON");
        List<TextAnalysisContract.Sample> safeSamples = samples == null
                ? new ArrayList<TextAnalysisContract.Sample>() : samples;
        JSONObject out = new JSONObject();

        JSONArray topics = processTopics(src.optJSONArray("topics"), safeSamples);
        if (topics.length() == 0) throw new JSONException("模型没有返回有效讨论主题");

        String summary = clean(src.optString("summary", ""));
        if (summary.length() > 140) summary = summary.substring(0, 140);
        if (summary.isEmpty()) summary = fallbackSummary(topics, safeSamples.size());

        out.put("summary", summary);
        out.put("sentiment", processSentiment(src.opt("sentiment"), offlineStats));
        out.put("topics", topics);
        out.put("highlights", processHighlights(src.opt("highlights"), safeSamples));
        out.put("questions", processQuestions(src.opt("questions"), safeSamples, requireQuestions));
        out.put("suggestions", processSuggestions(src.opt("suggestions"), safeSamples.size()));
        out.put("risk_flags", processRisks(src.opt("risk_flags")));
        out.put("postprocessed", true);
        out.put("prompt_version", LocalPromptBuilder.PROMPT_VERSION);
        return out.toString();
    }

    private static JSONObject extractObject(String raw) {
        if (raw == null) return null;
        String text = raw.trim();
        if (text.startsWith("```")) {
            int nl = text.indexOf('\n');
            if (nl >= 0) text = text.substring(nl + 1).trim();
            if (text.endsWith("```")) text = text.substring(0, text.length() - 3).trim();
        }
        int a = text.indexOf('{');
        int b = text.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        try {
            return new JSONObject(text.substring(a, b + 1));
        } catch (JSONException e) {
            return null;
        }
    }

    private static JSONObject processSentiment(Object value, JSONObject offlineStats) throws JSONException {
        double p = 0, n = 0, g = 0;
        boolean valid = false;
        String explicitOverall = "";
        if (value instanceof JSONObject) {
            JSONObject s = (JSONObject) value;
            String ov = s.optString("overall", "").trim().toLowerCase(Locale.ROOT);
            if ("positive".equals(ov) || "neutral".equals(ov) || "negative".equals(ov) || "mixed".equals(ov)) {
                explicitOverall = ov;
            }
            double rawP = s.optDouble("positive", Double.NaN);
            double rawN = s.optDouble("neutral", Double.NaN);
            double rawG = s.optDouble("negative", Double.NaN);
            if (!Double.isNaN(rawP) && !Double.isNaN(rawN) && !Double.isNaN(rawG)
                    && rawP >= 0 && rawN >= 0 && rawG >= 0 && rawP + rawN + rawG > 0) {
                double sum = rawP + rawN + rawG;
                p = rawP / sum; n = rawN / sum; g = rawG / sum;
                valid = true;
            }
        }
        if (!valid && offlineStats != null) {
            JSONObject s = offlineStats.optJSONObject("sentiment");
            if (s != null) {
                double rawP = s.optDouble("positive", 0);
                double rawN = s.optDouble("neutral", 0);
                double rawG = s.optDouble("negative", 0);
                double sum = rawP + rawN + rawG;
                if (sum > 0) {
                    p = rawP / sum; n = rawN / sum; g = rawG / sum;
                    valid = true;
                }
            }
        }
        if (!valid) { p = 1.0 / 3; n = 1.0 / 3; g = 1.0 / 3; }
        String overall;
        if (!explicitOverall.isEmpty()) {
            // 1.10 Round 2 实测：小模型对评论条数的估计常偏离真实条数，直接用计数推导 overall
            // 会把原本正确的 mixed/positive 判错；因此优先保留模型显式给出的 overall，
            // 仅当显式标签非 mixed 但正、负比例都 >=20% 时纠正为 mixed；缺失/非法时才回退计数推导。
            overall = explicitOverall;
            if (!"mixed".equals(overall) && p >= 0.20 && g >= 0.20) overall = "mixed";
        } else if (p >= 0.20 && g >= 0.20) overall = "mixed";
        else if (p >= n && p >= g) overall = "positive";
        else if (g >= p && g >= n) overall = "negative";
        else overall = "neutral";
        double rp = round3(p);
        double rg = round3(g);
        double rn = round3(Math.max(0, 1.0 - rp - rg));
        if (rp + rn + rg != 1.0) rn = round3(1.0 - rp - rg);
        JSONObject out = new JSONObject();
        out.put("overall", overall);
        out.put("positive", rp);
        out.put("neutral", rn);
        out.put("negative", rg);
        return out;
    }

    private static JSONArray processTopics(JSONArray source, List<TextAnalysisContract.Sample> samples) throws JSONException {
        JSONArray result = new JSONArray();
        Set<String> seenLabels = new HashSet<>();
        if (source == null) return result;
        for (int i = 0; i < source.length() && result.length() < 4; i++) {
            Object item = source.opt(i);
            if (!(item instanceof JSONObject)) continue;
            JSONObject t = (JSONObject) item;
            String label = clean(t.optString("label", ""));
            String summary = clean(t.optString("summary", ""));
            if (label.length() > 10) label = label.substring(0, 10);
            if (summary.length() > 60) summary = summary.substring(0, 60);
            if (label.isEmpty() && summary.isEmpty()) continue;
            List<String> keywords = uniqueStrings(t.optJSONArray("keywords"), 4, 12);
            if (isPromptLeakLabel(label)) {
                // 小模型偶发照搬提示词里的“3到4个主题”：用该主题首个关键词或摘要开头补成正常主题名。
                String fallback = keywords.isEmpty() ? "" : keywords.get(0);
                if (fallback.isEmpty()) fallback = summary;
                if (fallback.length() > 8) fallback = fallback.substring(0, 8);
                label = clean(fallback);
            }
            if (label.isEmpty() && summary.isEmpty()) continue;
            String dedupeKey = label + "|" + summary;
            if (!seenLabels.add(dedupeKey)) continue;
            List<String> refs = readStringArray(t.opt("evidence"));
            JSONArray evidence = repairEvidence(keywords, label, summary, refs, samples);
            JSONObject out = new JSONObject();
            out.put("label", label);
            out.put("summary", summary);
            out.put("keywords", new JSONArray(keywords));
            out.put("evidence", evidence);
            result.put(out);
        }
        return result;
    }

    private static JSONArray repairEvidence(List<String> keywords, String label, String summary,
                                            List<String> modelRefs,
                                            List<TextAnalysisContract.Sample> samples) throws JSONException {
        JSONArray out = new JSONArray();
        if (samples == null || samples.isEmpty()) return out;
        Set<Integer> cited = new HashSet<>();
        for (String ref : modelRefs) {
            Integer idx = parseRef(ref);
            if (idx != null && idx >= 1 && idx <= samples.size()) cited.add(idx);
        }
        List<ScoredSample> candidates = new ArrayList<>();
        String labelGrams = label;
        for (int i = 0; i < samples.size(); i++) {
            TextAnalysisContract.Sample s = samples.get(i);
            String text = s.text == null ? "" : s.text.toLowerCase(Locale.ROOT);
            if (text.isEmpty()) continue;
            double score = 0;
            int kwHits = 0;
            for (String kw : keywords) {
                String k = kw.toLowerCase(Locale.ROOT);
                if (k.length() >= 1 && text.contains(k)) {
                    score += 3.0;
                    kwHits++;
                }
            }
            for (String gram : uniqueBigrams(labelGrams)) {
                if (text.contains(gram)) score += 2.0;
            }
            for (String gram : uniqueBigrams(summary)) {
                if (text.contains(gram)) score += 0.35;
            }
            if (cited.contains(i + 1)) score += 1.5;
            if (score >= 2.0) candidates.add(new ScoredSample(i + 1, s, score));
        }
        Collections.sort(candidates, new Comparator<ScoredSample>() {
            @Override
            public int compare(ScoredSample a, ScoredSample b) {
                int c = Double.compare(b.score, a.score);
                if (c != 0) return c;
                c = Integer.compare(b.sample.likes, a.sample.likes);
                if (c != 0) return c;
                return Integer.compare(a.index, b.index);
            }
        });
        for (ScoredSample c : candidates) {
            if (out.length() >= 2) break;
            String snippet = c.sample.text == null ? "" : c.sample.text.replaceAll("\\s+", " ").trim();
            if (snippet.length() > 18) snippet = snippet.substring(0, 18) + "…";
            out.put("#" + c.index + "「" + snippet.replace("「", "").replace("」", "") + "」");
        }
        return out;
    }

    private static boolean hasMeaningfulText(String s) {
        if (s == null) return false;
        int meaningful = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x4E00 && c <= 0x9FFF) || Character.isLetter(c)) meaningful++;
        }
        return meaningful >= 2;
    }

    private static boolean isPromptLeakLabel(String label) {
        if (label == null) return false;
        String s = label.trim();
        if (s.matches("^\\d+\\s*(?:到|至|-|~|—)\\s*\\d+\\s*个.*")) return true;
        return s.matches("^(?:讨论)?主题(?:名|标签)?$");
    }

    private static JSONArray processHighlights(Object value, List<TextAnalysisContract.Sample> samples) throws JSONException {
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<>();
        List<String> raw = readStringArray(value);
        for (String item : raw) {
            String s = stripRefAndQuotes(item);
            if (s.length() > 32) s = s.substring(0, 32);
            if (s.isEmpty()) continue;
            if (seen.add(normalizeDedupe(s))) out.put(s);
            if (out.length() >= 3) break;
        }
        int desired = Math.min(3, samples == null ? 0 : samples.size());
        if (samples != null) {
            for (TextAnalysisContract.Sample sample : samples) {
                if (out.length() >= desired) break;
                String s = sample.text == null ? "" : sample.text.replaceAll("\\s+", " ").trim();
                if (s.length() < 4) continue;
                if (s.length() > 26) s = s.substring(0, 26) + "…";
                if (seen.add(normalizeDedupe(s))) out.put(s);
            }
        }
        return out;
    }

    private static JSONArray processQuestions(Object value, List<TextAnalysisContract.Sample> samples,
                                              boolean requireQuestions) throws JSONException {
        List<String> ruleQuestions = extractRuleQuestions(samples);
        List<String> modelQuestions = new ArrayList<>();
        for (String item : readStringArray(value)) {
            String q = stripRefAndQuotes(item);
            if (q.length() > 32) q = q.substring(0, 32);
            if (q.isEmpty() || !looksLikeQuestion(q)) continue;
            if (!SuggestionText.groundsInSamples(q, samples)) continue;
            if (!containsSimilar(modelQuestions, q)) modelQuestions.add(q);
        }
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (String q : ruleQuestions) {
            if (out.length() >= 3) break;
            if (seen.add(normalizeDedupe(q))) out.put(q);
        }
        for (String q : modelQuestions) {
            if (out.length() >= 3) break;
            if (seen.add(normalizeDedupe(q))) out.put(q);
        }
        if (out.length() == 0 && requireQuestions) {
            for (String item : readStringArray(value)) {
                String q = stripRefAndQuotes(item);
                if (q.isEmpty() || !looksLikeQuestion(q)) continue;
                if (seen.add(normalizeDedupe(q))) out.put(q);
                if (out.length() >= 3) break;
            }
        }
        return out;
    }

    private static List<String> extractRuleQuestions(List<TextAnalysisContract.Sample> samples) {
        final List<ScoredQuestion> found = new ArrayList<>();
        if (samples == null) return new ArrayList<>();
        for (TextAnalysisContract.Sample s : samples) {
            if (s == null || s.text == null) continue;
            String text = s.text.replaceAll("\\s+", " ").trim();
            String[] parts = text.split("(?<=[。！？!?；;])|\\n");
            for (String part : parts) {
                String q = part == null ? "" : part.trim();
                if (q.length() < 4 || q.length() > 80) continue;
                if (!LocalPromptBuilder.looksLikeQuestion(q)) continue;
                if (q.contains("http://") || q.contains("https://")) continue;
                q = q.replaceFirst("^@[^：:]{1,16}[：:]\\s*", "");
                if (q.length() > 28) q = q.substring(0, 28) + "…";
                found.add(new ScoredQuestion(q, s.likes));
            }
        }
        Collections.sort(found, new Comparator<ScoredQuestion>() {
            @Override
            public int compare(ScoredQuestion a, ScoredQuestion b) {
                int c = Integer.compare(b.likes, a.likes);
                return c != 0 ? c : a.text.compareTo(b.text);
            }
        });
        List<String> result = new ArrayList<>();
        for (ScoredQuestion q : found) {
            if (result.size() >= 3) break;
            boolean duplicate = false;
            for (String existing : result) {
                if (normalizeDedupe(existing).equals(normalizeDedupe(q.text))
                        || existing.contains(q.text) || q.text.contains(existing)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) result.add(q.text);
        }
        return result;
    }

    private static JSONArray processSuggestions(Object value, int sampleCount) throws JSONException {
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (String item : readStringArray(value)) {
            String s = stripRefAndQuotes(item);
            if (s.length() > 36) s = s.substring(0, 36);
            if (s.isEmpty()) continue;
            if (seen.add(normalizeDedupe(s))) out.put(s);
            if (out.length() >= 2) break;
        }
        int desired = sampleCount >= 2 ? 2 : 1;
        if (sampleCount > 0) {
            String[] fallback = {"建议作者置顶高频疑问的统一回复", "建议内容方针对争议点补充说明"};
            for (String f : fallback) {
                if (out.length() >= desired) break;
                if (seen.add(normalizeDedupe(f))) out.put(f);
            }
        }
        return out;
    }

    private static JSONArray processRisks(Object value) throws JSONException {
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (String item : readStringArray(value)) {
            String s = stripRefAndQuotes(item);
            if (s.matches("^#?\\d+$")) continue;
            if (s.length() > 28) s = s.substring(0, 28);
            if (s.isEmpty() || !hasMeaningfulText(s)) continue;
            if (seen.add(normalizeDedupe(s))) out.put(s);
            if (out.length() >= 2) break;
        }
        return out;
    }

    private static String fallbackSummary(JSONArray topics, int sampleCount) {
        StringBuilder sb = new StringBuilder("基于 ").append(sampleCount).append(" 条评论，讨论集中在");
        for (int i = 0; i < topics.length() && i < 3; i++) {
            JSONObject t = topics.optJSONObject(i);
            if (t == null) continue;
            if (i > 0) sb.append("、");
            sb.append(t.optString("label", "主题"));
        }
        sb.append("。");
        return sb.toString();
    }

    private static boolean looksLikeQuestion(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.endsWith("?")) return true;
        for (String marker : new String[]{"?", "？", "吗", "怎么", "多少", "多久", "哪", "能不能", "有没有", "是否", "如何", "值不值"}) {
            if (t.contains(marker)) return true;
        }
        return false;
    }

    private static boolean containsSimilar(List<String> list, String candidate) {
        String c = normalizeDedupe(candidate);
        for (String existing : list) {
            if (normalizeDedupe(existing).equals(c)) return true;
        }
        return false;
    }

    private static String normalizeDedupe(String s) {
        return s == null ? "" : s.replaceAll("[\\s，。！？!?、：:；;,.\\-—\"'“”‘’（）()]", "").toLowerCase(Locale.ROOT);
    }

    private static List<String> uniqueBigrams(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String clean = text.replaceAll("[\\s，。！？!?、：:；;,.\\-—\"'“”‘’（）()A-Za-z0-9]", "");
        for (int i = 0; i + 1 < clean.length(); i++) {
            String bg = clean.substring(i, i + 2);
            if (!out.contains(bg)) out.add(bg);
        }
        return out;
    }

    private static Integer parseRef(String ref) {
        if (ref == null) return null;
        Matcher m = EVIDENCE_REF.matcher(ref);
        if (!m.find()) return null;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static List<String> readStringArray(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            for (int i = 0; i < arr.length(); i++) {
                Object item = arr.opt(i);
                if (item instanceof JSONObject) {
                    JSONObject o = (JSONObject) item;
                    String s = clean(o.optString("text", o.optString("quote", o.optString("label", ""))));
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
        return out;
    }

    private static List<String> uniqueStrings(JSONArray array, int max, int maxLen) {
        List<String> out = new ArrayList<>();
        if (array == null) return out;
        for (int i = 0; i < array.length() && out.size() < max; i++) {
            String s = clean(array.optString(i, ""));
            if (s.isEmpty()) continue;
            if (s.length() > maxLen) s = s.substring(0, maxLen);
            if (!out.contains(s)) out.add(s);
        }
        return out;
    }

    private static String stripRefAndQuotes(String value) {
        String s = clean(value);
        s = LEADING_REF.matcher(s).replaceFirst("");
        s = s.replaceAll("^[\"“”'‘’]+|[\"“”'‘’]+$", "").trim();
        return s;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private static final class ScoredSample {
        final int index;
        final TextAnalysisContract.Sample sample;
        final double score;

        ScoredSample(int index, TextAnalysisContract.Sample sample, double score) {
            this.index = index;
            this.sample = sample;
            this.score = score;
        }
    }

    private static final class ScoredQuestion {
        final String text;
        final int likes;

        ScoredQuestion(String text, int likes) {
            this.text = text;
            this.likes = likes;
        }
    }

    /** 分词/接地辅助。 */
    private static final class SuggestionText {
        static boolean groundsInSamples(String text, List<TextAnalysisContract.Sample> samples) {
            if (text == null || samples == null) return false;
            String t = text.toLowerCase(Locale.ROOT);
            for (TextAnalysisContract.Sample s : samples) {
                if (s == null || s.text == null) continue;
                String c = s.text.toLowerCase(Locale.ROOT);
                for (int i = 0; i + 1 < t.length(); i++) {
                    String gram = t.substring(i, i + 2);
                    if (gram.matches(".*[\\u4e00-\\u9fa5A-Za-z0-9].*") && c.contains(gram)) return true;
                }
            }
            return false;
        }
    }
}
