package com.douyin.extractor;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 1.063 评论区离线分析：
 * - 概览统计（含回复数、提问数、按点赞加权的情感词典与否定词翻转）；
 * - 改进的中文二元组关键词过滤、讨论主题聚类、高频提问与代表性热评；
 * - 报告包含完整评论摘录，保证输入链接后能直接看到可读文字；
 * - 为下个版本独立文字分析大模型预留结构化请求（见 TextAnalysisContract / TextAnalysisEngine）。
 */
final class CommentAnalyzer {
    static final class Keyword {
        final String word;
        final int count;
        final int docs;

        Keyword(String word, int count) {
            this(word, count, count);
        }

        Keyword(String word, int count, int docs) {
            this.word = word;
            this.count = count;
            this.docs = docs;
        }
    }

    static final class Topic {
        final String label;
        final int count;
        final String quote;
        final String author;
        final int likes;

        Topic(String label, int count, String quote, String author, int likes) {
            this.label = label;
            this.count = count;
            this.quote = quote == null ? "" : quote;
            this.author = author == null ? "" : author;
            this.likes = likes;
        }
    }

    static final class Question {
        final String text;
        final String author;
        final int likes;

        Question(String text, String author, int likes) {
            this.text = text == null ? "" : text;
            this.author = author == null ? "" : author;
            this.likes = likes;
        }
    }

    static final class Analysis {
        int total;
        int uniqueAuthors;
        long totalLikes;
        int avgLength;
        int questions;
        int positive;
        int negative;
        int neutral;
        int replies;
        int totalReported;
        String source = "";
        String platform = "";
        String strategy = "";
        String engine = TextAnalysisEngine.ENGINE_ID;
        final List<CommentItem> topComments = new ArrayList<>();
        final List<CommentItem> allComments = new ArrayList<>();
        final List<Keyword> keywords = new ArrayList<>();
        final List<Topic> topics = new ArrayList<>();
        final List<Question> questionList = new ArrayList<>();
        String report = "";
    }

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "的", "了", "是", "我", "你", "他", "她", "它", "们", "在", "有", "和", "就", "不", "也",
            "都", "这", "那", "一个", "我们", "你们", "他们", "这个", "那个", "就是", "可以", "什么",
            "没有", "不是", "但是", "还是", "已经", "自己", "这么", "那么", "知道", "时候", "现在",
            "感觉", "真的", "觉得", "因为", "所以", "如果", "然后", "视频", "评论", "回复", "不是",
            "一个", "一些", "一下", "一样", "一直", "一起", "一点", "有点", "可能", "应该", "需要",
            "非常", "特别", "十分", "比较", "还有", "而且", "或者", "不过", "只是", "只有", "以及",
            "the", "and", "for", "that", "this", "with", "you", "are", "was", "have", "but", "not",
            "https", "http", "www", "com", "from", "they", "will", "just", "your", "very", "can",
            "video", "comment", "comments", "reply", "like", "this", "that", "what", "how", "why"
    ));
    private static final String STOP_CHARS = "的了吗呢啊吧呀哦嗯哈嘛啦着过地被把给让对向从与及或而但却也就都还再又很太最更挺我你他她它们咱们自己这那哪谁什么怎么为如何一些个";
    private static final String[] POSITIVE = {
            "不错", "不差", "不赖", "没毛病", "好", "喜欢", "爱", "支持", "赞", "棒", "牛", "强",
            "可爱", "开心", "感谢", "厉害", "优秀", "笑死", "哈哈", "精彩", "美", "帅", "好看",
            "好听", "治愈", "实用", "有用", "温暖", "感动", "学到了", "经典", "期待", "推荐",
            "值得", "满意", "舒服", "流畅", "清晰", "用心", "良心", "干货", "收藏", "三连",
            "love", "good", "great", "awesome", "nice", "best", "amazing", "funny", "thanks",
            "perfect", "beautiful", "useful", "helpful"
    };
    private static final String[] NEGATIVE = {
            "差", "烂", "垃圾", "讨厌", "恶心", "失望", "愤怒", "无语", "难看", "难听", "不行",
            "失败", "抄袭", "骗子", "低俗", "举报", "滚", "尴尬", "离谱", "假的", "骗", "气死",
            "浪费", "敷衍", "劣质", "避雷", "劝退", "难用", "卡顿", "误导", "标题党",
            "hate", "bad", "worst", "trash", "scam", "boring", "terrible", "awful", "stupid",
            "useless", "disappointed", "annoying"
    };
    private static final String[] NEUTRAL_PHRASES = {
            "差不多", "差别", "差距", "好像", "好久", "只好", "正好", "还好", "好奇", "爱好",
            "出差", "时差", "反差", "好意思", "不好意思"
    };
    private static final String[] POSITIVE_EMOJI = {"😂", "🤣", "😊", "😄", "😍", "🥰", "👍", "❤", "🔥", "✨", "🎉"};
    private static final String[] NEGATIVE_EMOJI = {"😡", "😠", "🤮", "👎", "💔", "😢", "😭", "🙄", "😤"};
    private static final String NEGATION_CHARS = "不没别未";

    private CommentAnalyzer() {
    }

    static Analysis analyze(List<CommentItem> comments, String source) {
        return analyze(comments, source, System.currentTimeMillis());
    }

    static Analysis analyze(List<CommentItem> comments, String source, long timestamp) {
        Analysis result = new Analysis();
        result.source = source == null ? "" : source;
        List<CommentItem> list = comments == null ? Collections.<CommentItem>emptyList() : comments;
        result.total = list.size();
        Set<String> authors = new HashSet<>();
        Map<String, Integer> frequencies = new LinkedHashMap<>();
        Map<String, Integer> docFreq = new HashMap<>();
        long totalLikes = 0;
        long totalLength = 0;
        int questions = 0;
        int positive = 0;
        int negative = 0;
        int neutral = 0;
        int replies = 0;
        for (CommentItem comment : list) {
            if (comment == null) continue;
            if (comment.author != null && !comment.author.isEmpty()) authors.add(comment.author);
            totalLikes += Math.max(0, comment.likes);
            if (comment.isReply()) replies++;
            String text = comment.text == null ? "" : comment.text.trim();
            totalLength += text.length();
            boolean isQuestion = looksLikeQuestion(text);
            if (isQuestion) questions++;
            int score = sentimentScore(text);
            if (score > 0) positive++;
            else if (score < 0) negative++;
            else neutral++;
            Set<String> perComment = new HashSet<>();
            tokenize(text, frequencies, perComment);
            for (String token : perComment) {
                Integer old = docFreq.get(token);
                docFreq.put(token, old == null ? 1 : old + 1);
            }
        }
        result.uniqueAuthors = authors.size();
        result.totalLikes = totalLikes;
        result.avgLength = result.total == 0 ? 0 : (int) (totalLength / Math.max(1, countNonNull(list)));
        result.questions = questions;
        result.positive = positive;
        result.negative = negative;
        result.neutral = neutral;
        result.replies = replies;
        List<CommentItem> sorted = new ArrayList<>();
        for (CommentItem c : list) if (c != null && c.text != null && !c.text.trim().isEmpty()) sorted.add(c);
        Collections.sort(sorted, new Comparator<CommentItem>() {
            @Override
            public int compare(CommentItem a, CommentItem b) {
                int likeCmp = Integer.compare(b.likes, a.likes);
                return likeCmp != 0 ? likeCmp : Long.compare(a.timeSeconds, b.timeSeconds);
            }
        });
        result.allComments.addAll(sorted);
        for (int i = 0; i < sorted.size() && i < 5; i++) result.topComments.add(sorted.get(i));
        List<Keyword> keywords = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : frequencies.entrySet()) {
            int count = entry.getValue();
            if (count >= 2 || frequencies.size() < 12) {
                Integer docs = docFreq.get(entry.getKey());
                keywords.add(new Keyword(entry.getKey(), count, docs == null ? count : docs));
            }
        }
        Collections.sort(keywords, new Comparator<Keyword>() {
            @Override
            public int compare(Keyword a, Keyword b) {
                int docCmp = Integer.compare(b.docs, a.docs);
                if (docCmp != 0) return docCmp;
                int count = Integer.compare(b.count, a.count);
                return count != 0 ? count : a.word.compareTo(b.word);
            }
        });
        for (int i = 0; i < keywords.size() && i < 15; i++) result.keywords.add(keywords.get(i));
        // 讨论主题：选择覆盖至少 2 条评论（或高频）的关键词，取最高赞评论作为代表句。
        for (Keyword keyword : keywords) {
            if (result.topics.size() >= 4) break;
            if (keyword.docs < 2 && keyword.count < 2) continue;
            if (isRedundantTopic(result.topics, keyword.word)) continue;
            CommentItem best = null;
            int mentions = 0;
            for (CommentItem c : sorted) {
                String lower = c.text.toLowerCase(Locale.ROOT);
                if (lower.contains(keyword.word)) {
                    mentions++;
                    if (best == null || c.likes > best.likes) best = c;
                }
            }
            if (best != null && mentions >= 2) {
                result.topics.add(new Topic(keyword.word, mentions,
                        truncate(best.text.replaceAll("\\s+", " ").trim(), 100),
                        best.author, best.likes));
            }
        }
        if (result.topics.isEmpty()) {
            // 少量评论时也给出最热的一条主题线索，避免报告出现空泛结论。
            for (Keyword keyword : keywords) {
                CommentItem best = null;
                for (CommentItem c : sorted) {
                    if (c.text.toLowerCase(Locale.ROOT).contains(keyword.word)) {
                        if (best == null || c.likes > best.likes) best = c;
                    }
                }
                if (best != null) {
                    result.topics.add(new Topic(keyword.word, 1,
                            truncate(best.text.replaceAll("\\s+", " ").trim(), 100),
                            best.author, best.likes));
                    break;
                }
            }
        }
        for (CommentItem c : sorted) {
            if (result.questionList.size() >= 5) break;
            if (looksLikeQuestion(c.text)) {
                result.questionList.add(new Question(truncate(c.text.replaceAll("\\s+", " ").trim(), 120),
                        c.author, c.likes));
            }
        }
        result.report = buildReport(result, timestamp);
        return result;
    }

    /** 从抓取结果直接分析，自动带入平台/抓取方式/页面显示总数。 */
    static Analysis analyze(CommentFetcher.Result fetched, long timestamp) {
        if (fetched == null) return analyze(Collections.<CommentItem>emptyList(), "", timestamp);
        String source = fetched.sourceTitle == null || fetched.sourceTitle.isEmpty()
                ? fetched.sourceUrl : fetched.sourceTitle + " · " + fetched.sourceUrl;
        Analysis result = analyze(fetched.comments, source, timestamp);
        result.platform = fetched.platform == null ? "" : fetched.platform;
        result.strategy = fetched.strategy == null ? "" : fetched.strategy;
        result.totalReported = fetched.totalReported;
        // 重新生成报告，让平台与抓取方式进入页眉。
        result.report = buildReport(result, timestamp);
        return result;
    }

    private static int countNonNull(List<CommentItem> list) {
        int n = 0;
        for (CommentItem c : list) if (c != null) n++;
        return n;
    }

    private static boolean looksLikeQuestion(String text) {
        if (text == null || text.isEmpty()) return false;
        return text.contains("?") || text.contains("？") || text.contains("吗")
                || text.contains("怎么") || text.contains("为什么") || text.contains("如何")
                || text.contains("能不能") || text.contains("有没有") || text.contains("请问")
                || text.contains("求助") || text.contains("哪里") || text.contains("哪个")
                || text.contains("多少") || text.contains("求推荐");
    }

    private static boolean isRedundantTopic(List<Topic> topics, String word) {
        for (Topic topic : topics) {
            if (topic.label.equals(word) || topic.label.contains(word) || word.contains(topic.label)) {
                return true;
            }
        }
        return false;
    }

    /** 否定词/程度词/常见表情的轻量情感打分：正数偏正面，负数偏负面。 */
    static int sentimentScore(String text) {
        if (text == null || text.isEmpty()) return 0;
        String low = text.toLowerCase(Locale.ROOT);
        for (String neutral : NEUTRAL_PHRASES) low = low.replace(neutral, " ");
        int score = 0;
        score += lexiconScore(low, POSITIVE, +1);
        score += lexiconScore(low, NEGATIVE, -1);
        for (String emoji : POSITIVE_EMOJI) if (low.contains(emoji)) score++;
        for (String emoji : NEGATIVE_EMOJI) if (low.contains(emoji)) score--;
        return score;
    }

    private static int lexiconScore(String text, String[] words, int polarity) {
        int score = 0;
        for (String word : words) {
            int from = 0;
            while (true) {
                int idx = text.indexOf(word, from);
                if (idx < 0) break;
                from = idx + Math.max(1, word.length());
                boolean startsWithNeg = word.startsWith("不") || word.startsWith("没");
                boolean negated = !startsWithNeg && hasNegationBefore(text, idx);
                score += negated ? -polarity : polarity;
            }
        }
        return score;
    }

    private static boolean hasNegationBefore(String text, int index) {
        int start = Math.max(0, index - 4);
        String prefix = text.substring(start, index);
        for (int i = 0; i < prefix.length(); i++) {
            if (NEGATION_CHARS.indexOf(prefix.charAt(i)) >= 0) return true;
        }
        return false;
    }

    private static void tokenize(String text, Map<String, Integer> frequencies, Set<String> perComment) {
        if (text == null || text.isEmpty()) return;
        String lower = text.toLowerCase(Locale.ROOT);
        // ASCII / 数字词
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                word.append(c);
            } else {
                addToken(word.toString(), frequencies, perComment);
                word.setLength(0);
            }
        }
        addToken(word.toString(), frequencies, perComment);
        // 中文连续片段 → 二元组（过滤虚词/停用字组成的噪声二元组）
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < lower.length(); ) {
            int cp = lower.codePointAt(i);
            i += Character.charCount(cp);
            if (cp >= 0x4E00 && cp <= 0x9FFF) {
                cjk.appendCodePoint(cp);
            } else {
                addCjkBigrams(cjk.toString(), frequencies, perComment);
                cjk.setLength(0);
            }
        }
        addCjkBigrams(cjk.toString(), frequencies, perComment);
    }

    private static void addToken(String token, Map<String, Integer> frequencies, Set<String> perComment) {
        if (token == null || token.length() < 2 || STOP_WORDS.contains(token)) return;
        if (token.chars().allMatch(Character::isDigit)) return;
        Integer old = frequencies.get(token);
        frequencies.put(token, old == null ? 1 : old + 1);
        perComment.add(token);
    }

    private static void addCjkBigrams(String run, Map<String, Integer> frequencies, Set<String> perComment) {
        if (run.length() < 2) return;
        for (int i = 0; i + 1 < run.length(); i++) {
            String bigram = run.substring(i, i + 2);
            if (STOP_WORDS.contains(bigram)) continue;
            if (STOP_CHARS.indexOf(bigram.charAt(0)) >= 0 || STOP_CHARS.indexOf(bigram.charAt(1)) >= 0) continue;
            Integer old = frequencies.get(bigram);
            frequencies.put(bigram, old == null ? 1 : old + 1);
            perComment.add(bigram);
        }
    }

    private static String truncate(String text, int max) {
        if (text == null) return "";
        String trimmed = text.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max) + "…";
    }

    static String buildReport(Analysis a, long timestamp) {
        StringBuilder out = new StringBuilder();
        out.append("评论区分析报告\n");
        out.append("来源：").append(a.source == null || a.source.isEmpty() ? "未提供" : a.source).append('\n');
        if (a.platform != null && !a.platform.isEmpty()) out.append("平台：").append(platformLabel(a.platform)).append('\n');
        if (a.strategy != null && !a.strategy.isEmpty()) out.append("抓取方式：").append(a.strategy).append('\n');
        out.append("抓取时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
                .format(new Date(timestamp))).append('\n');
        out.append("────────────────────────────────────────\n\n");
        out.append("【概览】\n");
        out.append("评论数：").append(a.total).append(" 条");
        if (a.totalReported > a.total) out.append("（页面显示共 ").append(a.totalReported).append(" 条）");
        out.append('\n');
        out.append("参与用户：").append(a.uniqueAuthors).append(" 人\n");
        out.append("总点赞：").append(a.totalLikes).append('\n');
        out.append("平均字数：").append(a.avgLength).append(" 字\n");
        out.append("回复/楼中楼：").append(a.replies).append(" 条\n");
        out.append("提问/求助评论：").append(a.questions).append(" 条\n");
        out.append("情感倾向（轻量词典）：正面 ").append(a.positive)
                .append(" (").append(percent(a.positive, a.total)).append(")")
                .append(" · 中性 ").append(a.neutral).append(" (").append(percent(a.neutral, a.total)).append(")")
                .append(" · 负面 ").append(a.negative).append(" (").append(percent(a.negative, a.total)).append(")\n\n");

        out.append("【讨论主题 Top ").append(a.topics.size()).append("】\n");
        if (a.topics.isEmpty()) {
            out.append("（评论样本较少，暂未形成重复主题）\n");
        } else {
            int rank = 1;
            for (Topic topic : a.topics) {
                out.append(rank++).append(". 「").append(topic.label).append("」提及 ").append(topic.count)
                        .append(" 条 · 代表热评（赞 ").append(topic.likes).append("）@")
                        .append(topic.author == null || topic.author.isEmpty() ? "匿名" : topic.author)
                        .append("：").append(topic.quote).append('\n');
            }
        }
        out.append('\n');

        out.append("【高频关键词 Top ").append(a.keywords.size()).append("】\n");
        if (a.keywords.isEmpty()) {
            out.append("（评论内容过少，未形成高频词）\n");
        } else {
            StringBuilder line = new StringBuilder();
            for (Keyword keyword : a.keywords) {
                if (line.length() > 0) line.append(" · ");
                line.append(keyword.word).append("(").append(keyword.count).append(")");
            }
            out.append(DocumentFormatter.wrapParagraphs(line.toString(), 38)).append('\n');
        }
        out.append('\n');

        out.append("【代表性热评 Top ").append(a.topComments.size()).append("】\n");
        int rank = 1;
        for (CommentItem comment : a.topComments) {
            String text = truncate(comment.text == null ? "" : comment.text.replaceAll("\\s+", " "), 180);
            out.append(rank++).append(". [赞 ").append(comment.likes).append("] @")
                    .append(comment.author == null || comment.author.isEmpty() ? "匿名" : comment.author)
                    .append(comment.location == null || comment.location.isEmpty() ? "" : " · " + comment.location)
                    .append("：").append(text).append('\n');
        }
        if (a.topComments.isEmpty()) out.append("（暂无评论数据）\n");
        out.append('\n');

        out.append("【高频提问 Top ").append(a.questionList.size()).append("】\n");
        if (a.questionList.isEmpty()) {
            out.append("（暂无明确提问）\n");
        } else {
            int qRank = 1;
            for (Question q : a.questionList) {
                out.append(qRank++).append(". [赞 ").append(q.likes).append("] @")
                        .append(q.author == null || q.author.isEmpty() ? "匿名" : q.author)
                        .append("：").append(q.text).append('\n');
            }
        }
        out.append('\n');

        out.append("【评论摘录（按热度，共 ").append(a.allComments.size()).append(" 条）】\n");
        if (a.allComments.isEmpty()) {
            out.append("（暂无评论数据）\n");
        } else {
            int index = 1;
            int limit = Math.min(a.allComments.size(), 100);
            for (CommentItem comment : a.allComments) {
                if (index > limit) break;
                String text = truncate(comment.text == null ? "" : comment.text.replaceAll("\\s+", " "), 300);
                out.append(index++).append(". [赞 ").append(comment.likes).append("] @")
                        .append(comment.author == null || comment.author.isEmpty() ? "匿名" : comment.author)
                        .append(comment.location == null || comment.location.isEmpty() ? "" : " · " + comment.location)
                        .append(comment.isReply() ? "（回复）" : "")
                        .append("：").append(text).append('\n');
            }
            if (a.allComments.size() > limit) {
                out.append("……其余 ").append(a.allComments.size() - limit).append(" 条已保留在「导出 AI 数据」JSON 中。\n");
            }
        }
        out.append('\n');
        out.append("说明：本报告由 Omni ").append(a.engine).append(" 离线规则引擎生成；关键词为中文二元组 / 英文分词统计，情感倾向是词典启发式结果，仅供快速浏览，不代表精确语义判断。\n");
        out.append("已为下个版本独立文字分析大模型预留 TextAnalysisContract v").append(TextAnalysisContract.SCHEMA_VERSION)
                .append(" 数据接口；点击「导出 AI 数据」可保存包含评论样本、统计指标与提示词的结构化 JSON。\n");
        return out.toString();
    }

    private static String platformLabel(String id) {
        if (id == null) return "";
        if (ContentItem.PLATFORM_BILIBILI.equals(id)) return "B站（bilibili）";
        if (ContentItem.PLATFORM_REDDIT.equals(id)) return "Reddit";
        if (ContentItem.PLATFORM_DOUYIN.equals(id)) return "抖音";
        if (ContentItem.PLATFORM_XGIF.equals(id)) return "X / Twitter";
        if (ContentItem.PLATFORM_YOUTUBE.equals(id)) return "YouTube";
        PlatformApp app = PlatformApp.forId(id);
        return app == null || app.id.equals(ContentItem.PLATFORM_GENERIC) ? "通用网页" : app.label;
    }

    private static String percent(int part, int total) {
        if (total <= 0) return "0%";
        return String.format(Locale.ROOT, "%.0f%%", part * 100.0 / total);
    }
}
