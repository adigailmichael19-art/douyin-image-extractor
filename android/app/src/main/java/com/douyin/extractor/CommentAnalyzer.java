package com.douyin.extractor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 1.02 评论区离线分析：统计、热评、关键词词频、轻量情感倾向与 Markdown/TXT 报告。 */
final class CommentAnalyzer {
    static final class Keyword {
        final String word;
        final int count;

        Keyword(String word, int count) {
            this.word = word;
            this.count = count;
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
        String source = "";
        final List<CommentItem> topComments = new ArrayList<>();
        final List<Keyword> keywords = new ArrayList<>();
        String report = "";
    }

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "的", "了", "是", "我", "你", "他", "她", "它", "们", "在", "有", "和", "就", "不", "也",
            "都", "这", "那", "一个", "我们", "你们", "他们", "这个", "那个", "就是", "可以", "什么",
            "没有", "不是", "但是", "还是", "已经", "自己", "这么", "那么", "知道", "时候", "现在",
            "感觉", "真的", "觉得", "因为", "所以", "如果", "然后", "视频", "评论", "回复", "不是",
            "the", "and", "for", "that", "this", "with", "you", "are", "was", "have", "but", "not",
            "https", "http", "www", "com", "from", "they", "will", "just", "your", "very", "can"
    ));
    private static final String[] POSITIVE = {
            "好", "喜欢", "爱", "支持", "赞", "棒", "牛", "强", "可爱", "开心", "感谢", "厉害",
            "优秀", "笑死", "哈哈", "不错", "精彩", "美", "帅", "好看", "好听", "治愈", "实用",
            "有用", "温暖", "感动", "学到了", "经典", "期待", "好看", "love", "good", "great",
            "awesome", "nice", "best", "amazing", "funny", "thanks", "perfect", "beautiful"
    };
    private static final String[] NEGATIVE = {
            "差", "烂", "垃圾", "讨厌", "恶心", "失望", "愤怒", "无语", "难看", "难听", "不行",
            "失败", "抄袭", "骗子", "低俗", "举报", "滚", "尴尬", "离谱", "假的", "骗", "气死",
            "hate", "bad", "worst", "trash", "scam", "boring", "terrible", "awful", "stupid"
    };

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
        Map<String, Integer> frequencies = new HashMap<>();
        long totalLikes = 0;
        long totalLength = 0;
        int questions = 0;
        int positive = 0;
        int negative = 0;
        int neutral = 0;
        for (CommentItem comment : list) {
            if (comment == null) continue;
            if (comment.author != null && !comment.author.isEmpty()) authors.add(comment.author);
            totalLikes += Math.max(0, comment.likes);
            String text = comment.text == null ? "" : comment.text.trim();
            totalLength += text.length();
            if (text.contains("?") || text.contains("？") || text.contains("吗")
                    || text.contains("怎么") || text.contains("为什么") || text.contains("如何")) {
                questions++;
            }
            int score = sentimentScore(text);
            if (score > 0) positive++;
            else if (score < 0) negative++;
            else neutral++;
            tokenize(text, frequencies);
        }
        result.uniqueAuthors = authors.size();
        result.totalLikes = totalLikes;
        result.avgLength = result.total == 0 ? 0 : (int) (totalLength / result.total);
        result.questions = questions;
        result.positive = positive;
        result.negative = negative;
        result.neutral = neutral;
        List<CommentItem> sorted = new ArrayList<>();
        for (CommentItem c : list) if (c != null) sorted.add(c);
        Collections.sort(sorted, new Comparator<CommentItem>() {
            @Override
            public int compare(CommentItem a, CommentItem b) {
                int likeCmp = Integer.compare(b.likes, a.likes);
                return likeCmp != 0 ? likeCmp : Long.compare(a.timeSeconds, b.timeSeconds);
            }
        });
        for (int i = 0; i < sorted.size() && i < 5; i++) result.topComments.add(sorted.get(i));
        List<Keyword> keywords = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : frequencies.entrySet()) {
            if (entry.getValue() >= 2 || frequencies.size() < 12) {
                keywords.add(new Keyword(entry.getKey(), entry.getValue()));
            }
        }
        Collections.sort(keywords, new Comparator<Keyword>() {
            @Override
            public int compare(Keyword a, Keyword b) {
                int count = Integer.compare(b.count, a.count);
                return count != 0 ? count : a.word.compareTo(b.word);
            }
        });
        for (int i = 0; i < keywords.size() && i < 15; i++) result.keywords.add(keywords.get(i));
        result.report = buildReport(result, timestamp);
        return result;
    }

    private static int sentimentScore(String text) {
        String low = text.toLowerCase(Locale.ROOT);
        int score = 0;
        for (String word : POSITIVE) if (low.contains(word)) score++;
        for (String word : NEGATIVE) if (low.contains(word)) score--;
        return score;
    }

    private static void tokenize(String text, Map<String, Integer> frequencies) {
        if (text == null || text.isEmpty()) return;
        String lower = text.toLowerCase(Locale.ROOT);
        // ASCII / 数字词
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                word.append(c);
            } else {
                addToken(word.toString(), frequencies);
                word.setLength(0);
            }
        }
        addToken(word.toString(), frequencies);
        // 中文连续片段 → 二元组
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < lower.length(); ) {
            int cp = lower.codePointAt(i);
            i += Character.charCount(cp);
            if (cp >= 0x4E00 && cp <= 0x9FFF) {
                cjk.appendCodePoint(cp);
            } else {
                addCjkBigrams(cjk.toString(), frequencies);
                cjk.setLength(0);
            }
        }
        addCjkBigrams(cjk.toString(), frequencies);
    }

    private static void addToken(String token, Map<String, Integer> frequencies) {
        if (token == null || token.length() < 2 || STOP_WORDS.contains(token)) return;
        Integer old = frequencies.get(token);
        frequencies.put(token, old == null ? 1 : old + 1);
    }

    private static void addCjkBigrams(String run, Map<String, Integer> frequencies) {
        if (run.length() < 2) return;
        for (int i = 0; i + 1 < run.length(); i++) {
            String bigram = run.substring(i, i + 2);
            if (STOP_WORDS.contains(bigram)) continue;
            Integer old = frequencies.get(bigram);
            frequencies.put(bigram, old == null ? 1 : old + 1);
        }
    }

    private static String buildReport(Analysis a, long timestamp) {
        StringBuilder out = new StringBuilder();
        out.append("评论区分析报告\n");
        out.append("来源：").append(a.source == null || a.source.isEmpty() ? "未提供" : a.source).append('\n');
        out.append("抓取时间：").append(DocumentFormatter.class == null ? "" : new java.text.SimpleDateFormat(
                "yyyy-MM-dd HH:mm", Locale.ROOT).format(new java.util.Date(timestamp))).append('\n');
        out.append("────────────────────────────────────────\n\n");
        out.append("【概览】\n");
        out.append("评论数：").append(a.total).append(" 条\n");
        out.append("参与用户：").append(a.uniqueAuthors).append(" 人\n");
        out.append("总点赞：").append(a.totalLikes).append('\n');
        out.append("平均字数：").append(a.avgLength).append(" 字\n");
        out.append("提问/求助评论：").append(a.questions).append(" 条\n");
        out.append("情感倾向（轻量词典）：正面 ").append(a.positive).append(" · 中性 ").append(a.neutral)
                .append(" · 负面 ").append(a.negative).append("\n\n");
        out.append("【热门评论 Top ").append(a.topComments.size()).append("】\n");
        int rank = 1;
        for (CommentItem comment : a.topComments) {
            String text = comment.text == null ? "" : comment.text.replaceAll("\\s+", " ").trim();
            if (text.length() > 120) text = text.substring(0, 120) + "…";
            out.append(rank++).append(". [赞 ").append(comment.likes).append("] @")
                    .append(comment.author == null || comment.author.isEmpty() ? "匿名" : comment.author)
                    .append(comment.location == null || comment.location.isEmpty() ? "" : " · " + comment.location)
                    .append("：").append(text).append('\n');
        }
        if (a.topComments.isEmpty()) out.append("（暂无评论数据）\n");
        out.append("\n【高频关键词 Top ").append(a.keywords.size()).append("】\n");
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
        out.append("\n提示：关键词为中文二元组 / 英文分词统计；情感倾向是离线词典启发式结果，仅供快速浏览，不代表精确语义判断。\n");
        return out.toString();
    }
}
