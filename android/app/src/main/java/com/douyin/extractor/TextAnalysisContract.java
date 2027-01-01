package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 1.063：为下个版本「独立文字分析大模型」预留的稳定数据契约（Schema v1.0）。
 *
 * 该契约只依赖 org.json，不绑定任何具体模型运行时；下一版接入本地大模型时：
 * 1) 实现 TextAnalysisBackend 并调用 TextAnalysisEngine.registerModelBackend(...)；
 * 2) 将 Request.toJson() 或 prompt.system / prompt.user 交给模型；
 * 3) 用 TextAnalysisResult.fromJson(...) 解析模型输出并追加到报告。
 */
final class TextAnalysisContract {
    static final String SCHEMA_VERSION = "1.0";
    static final String PROMPT_VERSION = "omni-text-analysis-v1";
    static final int MAX_MODEL_COMMENTS = 80;
    static final int MAX_COMMENT_CHARS = 500;
    static final int MAX_TOTAL_CHARS = 18000;

    static final class Sample {
        final String id;
        final String author;
        final String text;
        final int likes;
        final long timeSeconds;
        final String location;
        final String parentId;

        Sample(String id, String author, String text, int likes, long timeSeconds,
               String location, String parentId) {
            this.id = id == null ? "" : id;
            this.author = author == null ? "" : author;
            this.text = text == null ? "" : text;
            this.likes = Math.max(0, likes);
            this.timeSeconds = timeSeconds;
            this.location = location == null ? "" : location;
            this.parentId = parentId == null ? "" : parentId;
        }

        JSONObject toJson(int index) throws JSONException {
            JSONObject o = new JSONObject();
            o.put("index", index);
            o.put("id", id);
            o.put("author", author);
            o.put("text", text);
            o.put("likes", likes);
            o.put("time_seconds", timeSeconds);
            o.put("location", location);
            o.put("parent_id", parentId);
            o.put("is_reply", !parentId.isEmpty());
            return o;
        }
    }

    static final class Request {
        final String sourceTitle;
        final String sourceUrl;
        final String platform;
        final String strategy;
        final String capturedAt;
        final JSONObject stats;
        final List<Sample> comments;
        final boolean truncated;
        final String systemPrompt;
        final String userPrompt;
        final JSONObject outputSchema;

        Request(String sourceTitle, String sourceUrl, String platform, String strategy,
                String capturedAt, JSONObject stats, List<Sample> comments, boolean truncated,
                String systemPrompt, String userPrompt, JSONObject outputSchema) {
            this.sourceTitle = sourceTitle == null ? "" : sourceTitle;
            this.sourceUrl = sourceUrl == null ? "" : sourceUrl;
            this.platform = platform == null ? "" : platform;
            this.strategy = strategy == null ? "" : strategy;
            this.capturedAt = capturedAt == null ? "" : capturedAt;
            this.stats = stats == null ? new JSONObject() : stats;
            this.comments = comments == null ? new ArrayList<Sample>() : comments;
            this.truncated = truncated;
            this.systemPrompt = systemPrompt == null ? "" : systemPrompt;
            this.userPrompt = userPrompt == null ? "" : userPrompt;
            this.outputSchema = outputSchema == null ? new JSONObject() : outputSchema;
        }

        String toJson() {
            try {
                JSONObject root = new JSONObject();
                root.put("schema_version", SCHEMA_VERSION);
                root.put("prompt_version", PROMPT_VERSION);
                JSONObject source = new JSONObject();
                source.put("title", sourceTitle);
                source.put("url", sourceUrl);
                source.put("platform", platform);
                source.put("strategy", strategy);
                source.put("captured_at", capturedAt);
                root.put("source", source);
                root.put("stats", stats);
                JSONObject sampling = new JSONObject();
                sampling.put("max_comments", MAX_MODEL_COMMENTS);
                sampling.put("max_comment_chars", MAX_COMMENT_CHARS);
                sampling.put("max_total_chars", MAX_TOTAL_CHARS);
                sampling.put("selected_comments", comments.size());
                sampling.put("truncated", truncated);
                root.put("sampling", sampling);
                JSONArray arr = new JSONArray();
                for (int i = 0; i < comments.size(); i++) {
                    arr.put(comments.get(i).toJson(i + 1));
                }
                root.put("comments", arr);
                JSONObject prompt = new JSONObject();
                prompt.put("system", systemPrompt);
                prompt.put("user", userPrompt);
                prompt.put("output_schema", outputSchema);
                root.put("prompt", prompt);
                root.put("heuristic_engine", TextAnalysisEngine.ENGINE_ID);
                return root.toString(2);
            } catch (JSONException e) {
                return "{}";
            }
        }
    }

    private TextAnalysisContract() {
    }

    static Request buildRequest(CommentFetcher.Result fetched, CommentAnalyzer.Analysis analysis,
                                long timestamp) {
        CommentFetcher.Result result = fetched == null ? new CommentFetcher.Result() : fetched;
        List<CommentItem> source = analysis == null ? new ArrayList<CommentItem>() : analysis.allComments;
        if (source.isEmpty()) {
            for (CommentItem c : result.comments) if (c != null) source.add(c);
        }
        List<CommentItem> sorted = new ArrayList<>(source);
        java.util.Collections.sort(sorted, new java.util.Comparator<CommentItem>() {
            @Override
            public int compare(CommentItem a, CommentItem b) {
                int likeCmp = Integer.compare(b.likes, a.likes);
                return likeCmp != 0 ? likeCmp : Long.compare(a.timeSeconds, b.timeSeconds);
            }
        });
        List<Sample> samples = new ArrayList<>();
        int totalChars = 0;
        boolean truncated = false;
        for (CommentItem c : sorted) {
            if (c == null || c.text == null || c.text.trim().isEmpty()) continue;
            if (samples.size() >= MAX_MODEL_COMMENTS) { truncated = true; break; }
            String text = c.text.replaceAll("\\s+", " ").trim();
            if (text.length() > MAX_COMMENT_CHARS) {
                text = text.substring(0, MAX_COMMENT_CHARS) + "…";
                truncated = true;
            }
            if (!samples.isEmpty() && totalChars + text.length() > MAX_TOTAL_CHARS) {
                truncated = true;
                break;
            }
            samples.add(new Sample(c.id, c.author, text, c.likes, c.timeSeconds, c.location, c.parentId));
            totalChars += text.length();
        }
        String title = result.sourceTitle == null ? "" : result.sourceTitle;
        String url = result.sourceUrl == null ? "" : result.sourceUrl;
        if (title.isEmpty() && analysis != null && analysis.source != null) title = analysis.source;
        String platform = analysis == null || analysis.platform == null ? "" : analysis.platform;
        if (platform.isEmpty()) platform = result.platform == null ? "" : result.platform;
        String strategy = analysis == null || analysis.strategy == null ? "" : analysis.strategy;
        if (strategy.isEmpty()) strategy = result.strategy == null ? "" : result.strategy;
        JSONObject stats = buildStats(analysis, result, samples.size(), truncated);
        String capturedAt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                .format(new Date(timestamp));
        String system = systemPrompt();
        String user = userPrompt(title, url, platform, stats, samples);
        return new Request(title, url, platform, strategy, capturedAt, stats, samples, truncated,
                system, user, outputSchema());
    }

    private static JSONObject buildStats(CommentAnalyzer.Analysis a, CommentFetcher.Result r,
                                         int selected, boolean truncated) {
        JSONObject stats = new JSONObject();
        try {
            CommentAnalyzer.Analysis analysis = a == null ? new CommentAnalyzer.Analysis() : a;
            stats.put("total_comments", analysis.total);
            stats.put("total_reported", Math.max(analysis.totalReported, r == null ? 0 : r.totalReported));
            stats.put("unique_authors", analysis.uniqueAuthors);
            stats.put("total_likes", analysis.totalLikes);
            stats.put("avg_length", analysis.avgLength);
            stats.put("questions", analysis.questions);
            stats.put("replies", analysis.replies);
            JSONObject sentiment = new JSONObject();
            sentiment.put("positive", analysis.positive);
            sentiment.put("neutral", analysis.neutral);
            sentiment.put("negative", analysis.negative);
            sentiment.put("method", "lexicon-heuristic-1.063");
            stats.put("sentiment", sentiment);
            JSONArray keywords = new JSONArray();
            for (CommentAnalyzer.Keyword keyword : analysis.keywords) {
                JSONObject k = new JSONObject();
                k.put("word", keyword.word);
                k.put("count", keyword.count);
                k.put("comments", keyword.docs);
                keywords.put(k);
            }
            stats.put("keywords", keywords);
            JSONArray topics = new JSONArray();
            for (CommentAnalyzer.Topic topic : analysis.topics) {
                JSONObject t = new JSONObject();
                t.put("label", topic.label);
                t.put("count", topic.count);
                t.put("quote", topic.quote);
                t.put("author", topic.author);
                t.put("likes", topic.likes);
                topics.put(t);
            }
            stats.put("topics", topics);
            JSONArray questions = new JSONArray();
            for (CommentAnalyzer.Question q : analysis.questionList) {
                JSONObject o = new JSONObject();
                o.put("text", q.text);
                o.put("author", q.author);
                o.put("likes", q.likes);
                questions.put(o);
            }
            stats.put("top_questions", questions);
            stats.put("selected_comments", selected);
            stats.put("truncated", truncated);
        } catch (JSONException ignored) {
            // JSONObject.put(String,Object) 只在非法数值抛出；这里做防御。
        }
        return stats;
    }

    static String systemPrompt() {
        return "你是 Omni 的独立文字分析大模型。请基于给定的公开评论样本进行客观、可核验的中文内容分析。"
                + "只依据输入文本，不要编造未出现的观点、数据或人物；对反讽、口头禅、复制粘贴与引用保持谨慎，"
                + "区分事实陈述、主观评价与提问求助。输出必须是单个合法 JSON 对象，不要输出 Markdown 代码块或额外解释。";
    }

    private static String userPrompt(String title, String url, String platform, JSONObject stats,
                                     List<Sample> samples) {
        StringBuilder user = new StringBuilder();
        user.append("请分析以下公开评论区样本。\n");
        user.append("来源：").append(title == null || title.isEmpty() ? "未提供" : title);
        if (url != null && !url.isEmpty()) user.append("（").append(url).append("）");
        user.append('\n');
        if (platform != null && !platform.isEmpty()) user.append("平台：").append(platform).append('\n');
        user.append("离线统计：").append(stats.toString()).append('\n');
        user.append("【评论样本（按热度排序，最多 ").append(MAX_MODEL_COMMENTS).append(" 条）】\n");
        if (samples.isEmpty()) {
            user.append("（无评论样本）\n");
        } else {
            for (int i = 0; i < samples.size(); i++) {
                Sample s = samples.get(i);
                user.append(i + 1).append(". [赞 ").append(s.likes).append("] @")
                        .append(s.author.isEmpty() ? "匿名" : s.author)
                        .append(s.parentId.isEmpty() ? "" : "（回复）")
                        .append("：").append(s.text).append('\n');
            }
        }
        user.append("请输出 JSON，包含字段：summary（120-200 字摘要）、sentiment（overall 与 positive/neutral/negative 比例）、"
                + "topics（主题数组，每项含 label、summary、keywords、evidence）、highlights（代表性观点）、"
                + "questions（高频提问/求助）、suggestions（对内容方/读者的建议）、risk_flags（争议、攻击性、广告或误导风险）。"
                + "同时遵守 output_schema 的字段类型。");
        return user.toString();
    }

    static JSONObject outputSchema() {
        JSONObject schema = new JSONObject();
        try {
            schema.put("type", "object");
            JSONArray required = new JSONArray();
            for (String name : new String[]{"summary", "sentiment", "topics", "highlights",
                    "questions", "suggestions", "risk_flags"}) required.put(name);
            schema.put("required", required);
            JSONObject props = new JSONObject();
            props.put("summary", new JSONObject().put("type", "string").put("description", "120-200 字中文摘要"));
            JSONObject sentiment = new JSONObject().put("type", "object");
            JSONObject sentimentProps = new JSONObject();
            sentimentProps.put("overall", new JSONObject().put("type", "string").put("enum",
                    new JSONArray().put("positive").put("neutral").put("negative").put("mixed")));
            sentimentProps.put("positive", new JSONObject().put("type", "number"));
            sentimentProps.put("neutral", new JSONObject().put("type", "number"));
            sentimentProps.put("negative", new JSONObject().put("type", "number"));
            sentiment.put("properties", sentimentProps);
            props.put("sentiment", sentiment);
            JSONObject topicItem = new JSONObject().put("type", "object");
            JSONObject topicProps = new JSONObject();
            topicProps.put("label", new JSONObject().put("type", "string"));
            topicProps.put("summary", new JSONObject().put("type", "string"));
            topicProps.put("keywords", new JSONObject().put("type", "array").put("items",
                    new JSONObject().put("type", "string")));
            topicProps.put("evidence", new JSONObject().put("type", "array").put("items",
                    new JSONObject().put("type", "string")));
            topicItem.put("properties", topicProps);
            props.put("topics", new JSONObject().put("type", "array").put("items", topicItem));
            JSONObject stringArray = new JSONObject().put("type", "array").put("items",
                    new JSONObject().put("type", "string"));
            props.put("highlights", stringArray);
            props.put("questions", new JSONObject().put("type", "array").put("items",
                    new JSONObject().put("type", "string")));
            props.put("suggestions", new JSONObject().put("type", "array").put("items",
                    new JSONObject().put("type", "string")));
            props.put("risk_flags", new JSONObject().put("type", "array").put("items",
                    new JSONObject().put("type", "string")));
            schema.put("properties", props);
        } catch (JSONException ignored) {
            // 固定字段构造不会失败。
        }
        return schema;
    }
}
