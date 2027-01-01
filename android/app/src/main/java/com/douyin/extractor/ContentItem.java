package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 6.0 跨平台统一内容模型。字段与 info.json 的 JSON 一一对应。
 */
final class ContentItem {

    static final String PLATFORM_DOUYIN = "douyin";
    static final String PLATFORM_BILIBILI = "bilibili";
    static final String PLATFORM_GENERIC = "generic";
    static final String PLATFORM_XGIF = "xgif";
    static final String PLATFORM_YOUTUBE = "youtube";
    static final String PLATFORM_REDDIT = "reddit";

    static final String KIND_NOTE = "note";
    static final String KIND_VIDEO = "video";
    static final String KIND_AUDIO = "audio";
    static final String KIND_TEXT = "text";

    String id = "";
    String platform = PLATFORM_DOUYIN;
    String kind = KIND_VIDEO;
    String title = "";
    String author = "";
    String authorId = "";
    String sourceUrl = "";
    String coverUrl = "";
    List<String> imageUrls = new ArrayList<>();
    List<List<String>> imageCandidates = new ArrayList<>();
    List<String> videoUrls = new ArrayList<>();
    List<String> audioUrls = new ArrayList<>();
    String musicTitle = "";
    String musicAuthor = "";
    long durationMs = 0L;
    JSONObject stats = new JSONObject();
    JSONObject extra = new JSONObject();

    String dedupeKey() {
        return platform + ":" + id;
    }

    static ContentItem fromExtractorResult(Extractor.Result result, String sourceUrl) {
        ContentItem item = new ContentItem();
        item.id = result.awemeId == null ? "" : result.awemeId;
        item.platform = PLATFORM_DOUYIN;
        item.kind = result.kind == null || result.kind.isEmpty() ? KIND_VIDEO : result.kind;
        item.title = result.desc == null ? "" : result.desc;
        item.author = result.author == null ? "" : result.author;
        item.authorId = result.authorId == null ? "" : result.authorId;
        item.sourceUrl = sourceUrl != null && !sourceUrl.isEmpty()
                ? sourceUrl : (result.sourceUrl == null ? "" : result.sourceUrl);
        item.imageUrls = new ArrayList<>(result.imageUrls);
        for (List<String> candidates : result.imageCandidates) {
            item.imageCandidates.add(new ArrayList<>(candidates));
        }
        item.videoUrls = new ArrayList<>(result.videoCandidates);
        if (result.audioCandidates != null) {
            item.audioUrls = new ArrayList<>(result.audioCandidates);
        }
        item.musicTitle = result.musicTitle == null ? "" : result.musicTitle;
        item.musicAuthor = result.musicAuthor == null ? "" : result.musicAuthor;
        item.durationMs = result.durationMs;
        if (!item.imageCandidates.isEmpty() && item.coverUrl.isEmpty()) {
            List<String> first = item.imageCandidates.get(0);
            if (!first.isEmpty()) {
                item.coverUrl = first.get(0);
            }
        }
        try {
            item.extra.put("download_referer", "https://www.douyin.com/");
        } catch (JSONException ignored) {
            // JSONObject.put(String, String) never fails in practice.
        }
        return item;
    }

    JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("platform", platform);
            json.put("kind", kind);
            json.put("title", title);
            json.put("author", author);
            json.put("author_id", authorId);
            json.put("source_url", sourceUrl);
            json.put("cover_url", coverUrl);
            json.put("image_urls", new JSONArray(imageUrls));
            JSONArray candidates = new JSONArray();
            for (List<String> list : imageCandidates) {
                candidates.put(new JSONArray(list));
            }
            json.put("image_candidates", candidates);
            json.put("video_urls", new JSONArray(videoUrls));
            json.put("audio_urls", new JSONArray(audioUrls));
            json.put("music_title", musicTitle);
            json.put("music_author", musicAuthor);
            json.put("duration_ms", durationMs);
            json.put("stats", stats == null ? new JSONObject() : stats);
            json.put("extra", extra == null ? new JSONObject() : extra);
        } catch (JSONException ignored) {
            // Defensive: all values are non-null primitives / JSON objects.
        }
        return json;
    }

    static ContentItem fromJson(JSONObject json) {
        ContentItem item = new ContentItem();
        if (json == null) {
            return item;
        }
        item.id = json.optString("id", "");
        item.platform = json.optString("platform", PLATFORM_DOUYIN);
        item.kind = json.optString("kind", KIND_VIDEO);
        item.title = json.optString("title", "");
        item.author = json.optString("author", "");
        item.authorId = json.optString("author_id", "");
        item.sourceUrl = json.optString("source_url", "");
        item.coverUrl = json.optString("cover_url", "");
        item.imageUrls = stringList(json.optJSONArray("image_urls"));
        JSONArray candidates = json.optJSONArray("image_candidates");
        if (candidates != null) {
            for (int i = 0; i < candidates.length(); i++) {
                List<String> urls = stringList(candidates.optJSONArray(i));
                if (!urls.isEmpty()) {
                    item.imageCandidates.add(urls);
                }
            }
        }
        if (item.imageCandidates.isEmpty() && !item.imageUrls.isEmpty()) {
            for (String url : item.imageUrls) {
                List<String> one = new ArrayList<>();
                one.add(url);
                item.imageCandidates.add(one);
            }
        }
        item.videoUrls = stringList(json.optJSONArray("video_urls"));
        item.audioUrls = stringList(json.optJSONArray("audio_urls"));
        item.musicTitle = json.optString("music_title", "");
        item.musicAuthor = json.optString("music_author", "");
        item.durationMs = json.optLong("duration_ms", 0L);
        item.stats = json.optJSONObject("stats") == null
                ? new JSONObject() : json.optJSONObject("stats");
        item.extra = json.optJSONObject("extra") == null
                ? new JSONObject() : json.optJSONObject("extra");
        return item;
    }

    private static List<String> stringList(JSONArray array) {
        List<String> out = new ArrayList<>();
        if (array == null) {
            return out;
        }
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, "");
            if (!value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }
}
