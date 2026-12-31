package com.douyin.extractor;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Pure-Java update check against the repository's latest GitHub release.
 *
 * The network call is synchronous and must be run off the UI thread by the
 * caller ({@link UpdateController}). A timeout, non-200 response or malformed
 * body is reported as a failed {@link Result} instead of throwing.
 */
final class UpdateChecker {

    static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/adigailmichael19-art/douyin-image-extractor/releases/latest";
    static final int DEFAULT_TIMEOUT_MS = 8000;

    static final class Release {
        final String tagName;
        final String version;
        final String htmlUrl;

        Release(String tagName, String htmlUrl) {
            this.tagName = tagName == null ? "" : tagName.trim();
            this.version = stripPrefix(this.tagName);
            this.htmlUrl = htmlUrl == null ? "" : htmlUrl.trim();
        }
    }

    static final class Result {
        final boolean ok;
        final boolean hasUpdate;
        final String latestVersion;
        final String releaseUrl;
        final String error;

        Result(boolean ok, boolean hasUpdate, String latestVersion, String releaseUrl,
               String error) {
            this.ok = ok;
            this.hasUpdate = hasUpdate;
            this.latestVersion = latestVersion == null ? "" : latestVersion;
            this.releaseUrl = releaseUrl == null ? "" : releaseUrl;
            this.error = error == null ? "" : error;
        }

        static Result failure(String error) {
            return new Result(false, false, "", "", error);
        }
    }

    private UpdateChecker() {
    }

    static String stripPrefix(String version) {
        String value = version == null ? "" : version.trim();
        while (value.startsWith("v") || value.startsWith("V")) {
            value = value.substring(1).trim();
        }
        return value;
    }

    /**
     * Semantic-ish version comparison: leading "v" ignored, dot-separated
     * numeric parts compared left to right, missing parts treated as 0 and any
     * "-rc"/"+build" suffix ignored. Returns -1, 0 or 1.
     */
    static int compareVersion(String a, String b) {
        int[] left = numericParts(a);
        int[] right = numericParts(b);
        int count = Math.max(left.length, right.length);
        for (int i = 0; i < count; i++) {
            int l = i < left.length ? left[i] : 0;
            int r = i < right.length ? right[i] : 0;
            if (l != r) {
                return l < r ? -1 : 1;
            }
        }
        return 0;
    }

    private static int[] numericParts(String version) {
        String stripped = stripPrefix(version);
        int cut = stripped.length();
        for (int i = 0; i < stripped.length(); i++) {
            char c = stripped.charAt(i);
            if (c == '-' || c == '+') {
                cut = i;
                break;
            }
        }
        String core = stripped.substring(0, cut);
        if (core.isEmpty()) {
            return new int[0];
        }
        String[] tokens = core.split("\\.");
        int[] parts = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i].trim();
            int value = 0;
            int digits = 0;
            for (int j = 0; j < token.length() && digits < 9; j++) {
                char c = token.charAt(j);
                if (c < '0' || c > '9') {
                    break;
                }
                value = value * 10 + (c - '0');
                digits++;
            }
            parts[i] = value;
        }
        return parts;
    }

    /** Parses the fields we need from GitHub's release JSON; null when invalid. */
    static Release parseRelease(String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            JSONObject object = new JSONObject(json);
            String tag = object.optString("tag_name", "").trim();
            if (tag.isEmpty()) {
                return null;
            }
            return new Release(tag, object.optString("html_url", ""));
        } catch (JSONException | RuntimeException e) {
            return null;
        }
    }

    static Result check(String apiUrl, String currentVersion) {
        return check(apiUrl, currentVersion, DEFAULT_TIMEOUT_MS);
    }

    static Result check(String apiUrl, String currentVersion, int timeoutMs) {
        if (apiUrl == null || apiUrl.trim().isEmpty()) {
            return Result.failure("empty url");
        }
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(apiUrl.trim()).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent",
                    "douyin-image-extractor/" + stripPrefix(currentVersion));
            connection.setRequestProperty("Cache-Control", "no-cache");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                drain(code >= 400 ? connection.getErrorStream() : connection.getInputStream());
                return Result.failure("HTTP " + code);
            }
            String body = readAll(connection.getInputStream());
            Release release = parseRelease(body);
            if (release == null) {
                return Result.failure("无法解析版本信息");
            }
            boolean hasUpdate = compareVersion(release.version, currentVersion) > 0;
            return new Result(true, hasUpdate, release.version, release.htmlUrl, "");
        } catch (IOException | RuntimeException e) {
            String reason = e.getMessage() == null
                    ? e.getClass().getSimpleName() : e.getMessage();
            return Result.failure(reason);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readAll(InputStream input) throws IOException {
        if (input == null) {
            return "";
        }
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            input.close();
        }
    }

    private static void drain(InputStream input) {
        if (input == null) {
            return;
        }
        try {
            byte[] buffer = new byte[4096];
            while (input.read(buffer) != -1) {
                // discard the error body
            }
        } catch (IOException ignored) {
            // nothing else to read
        } finally {
            try {
                input.close();
            } catch (IOException ignored) {
                // already closed
            }
        }
    }
}
