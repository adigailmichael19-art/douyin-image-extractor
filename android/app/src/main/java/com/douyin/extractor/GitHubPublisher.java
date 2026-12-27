package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Publishes an extracted work to a GitHub repository through the Git Data API.
 *
 * One push is a single atomic commit: blobs, then a tree on top of the current
 * branch head, then a commit, then a fast-forward ref update. A conflicting ref
 * update is retried once on the fresh head. The token is only ever sent in the
 * Authorization header; it never appears in a URL, a body or a log line.
 */
final class GitHubPublisher {

    interface Listener {
        void onProgress(int done, int total);
    }

    static final class Result {
        final boolean ok;
        final String message;
        final int pushedFiles;
        final String commitSha;

        Result(boolean ok, String message, int pushedFiles, String commitSha) {
            this.ok = ok;
            this.message = message;
            this.pushedFiles = pushedFiles;
            this.commitSha = commitSha;
        }
    }

    /** Overridden by tests to point at a local mock of the GitHub API. */
    static volatile String apiBase = "https://api.github.com";

    /** GitHub rejects blobs above 100 MB; stay well below that. */
    static final long MAX_FILE_BYTES = 45L * 1024 * 1024;

    private static final int TIMEOUT_MS = 30000;
    private static final String USER_AGENT = "douyin-image-extractor/2.0";
    private static final String ACCEPT = "application/vnd.github+json";
    private static final String API_VERSION = "2022-11-28";
    private static final Pattern REPO_PATTERN = Pattern.compile("[A-Za-z0-9._-]+/[A-Za-z0-9._-]+");
    private static final String[] SKIPPED_EXTENSIONS = {".mp4", ".mov", ".m4v", ".webm"};

    private GitHubPublisher() {
    }

    static Result validate(String token, String repo, String branch) {
        try {
            checkArguments(token, repo);
            String target = normalizeBranch(branch);
            HttpResponse repoResponse = request("GET", "/repos/" + repo, token, null);
            if (!repoResponse.isSuccess()) {
                return classify(repoResponse, "仓库");
            }
            String defaultBranch = new JSONObject(repoResponse.body).optString("default_branch", "main");
            HttpResponse ref = request("GET", refPath(repo, target), token, null);
            if (ref.status == 404) {
                return new Result(true, "仓库可访问；分支 " + target + " 不存在，推送时会自动从 "
                        + defaultBranch + " 创建", 0, null);
            }
            if (!ref.isSuccess()) {
                return classify(ref, "分支");
            }
            return new Result(true, "仓库和分支 " + target + " 均可访问", 0, null);
        } catch (IOException e) {
            return networkFailure(e);
        } catch (JSONException e) {
            return new Result(false, "GitHub 返回了无法解析的响应", 0, null);
        } catch (IllegalArgumentException e) {
            return new Result(false, e.getMessage(), 0, null);
        }
    }

    static Result pushWork(String token, String repo, String branch, String prefix,
                           String awemeId, List<File> files, Listener listener) {
        try {
            checkArguments(token, repo);
            List<File> upload = selectFiles(files);
            if (upload.isEmpty()) {
                return new Result(false, "没有可推送的文件", 0, null);
            }
            String target = normalizeBranch(branch);
            String pathPrefix = buildPrefix(prefix, awemeId);

            HttpResponse repoResponse = request("GET", "/repos/" + repo, token, null);
            if (!repoResponse.isSuccess()) {
                return classify(repoResponse, "仓库");
            }
            String defaultBranch = new JSONObject(repoResponse.body).optString("default_branch", "main");

            String headSha = readHead(repo, target, token);
            if (headSha == null) {
                String baseSha = readHead(repo, defaultBranch, token);
                if (baseSha == null) {
                    return new Result(false, "默认分支 " + defaultBranch + " 不存在，无法创建 " + target,
                            0, null);
                }
                JSONObject ref = new JSONObject();
                ref.put("ref", "refs/heads/" + target);
                ref.put("sha", baseSha);
                HttpResponse created = request("POST", "/repos/" + repo + "/git/refs", token, ref.toString());
                if (!created.isSuccess()) {
                    return classify(created, "分支");
                }
                headSha = baseSha;
            }

            String baseTree = readTree(repo, headSha, token);

            JSONArray tree = new JSONArray();
            int done = 0;
            for (File file : upload) {
                String blobSha = createBlob(repo, token, file);
                JSONObject entry = new JSONObject();
                entry.put("path", pathPrefix + "/" + sanitizeFileName(file.getName()));
                entry.put("mode", "100644");
                entry.put("type", "blob");
                entry.put("sha", blobSha);
                tree.put(entry);
                done++;
                if (listener != null) {
                    listener.onProgress(done, upload.size());
                }
            }

            String treeSha = createTree(repo, token, baseTree, tree);
            String commitSha = createCommit(repo, token, treeSha, headSha, awemeId, upload.size());

            JSONObject update = new JSONObject();
            update.put("sha", commitSha);
            update.put("force", false);
            HttpResponse updated = request("PATCH", refUpdatePath(repo, target), token, update.toString());
            if (updated.status == 409) {
                // Someone pushed to the branch meanwhile: rebuild the commit on
                // the fresh head and retry the fast-forward once.
                String freshHead = readHead(repo, target, token);
                if (freshHead == null) {
                    return new Result(false, "分支 " + target + " 在推送过程中被删除", 0, null);
                }
                String freshTree = readTree(repo, freshHead, token);
                treeSha = createTree(repo, token, freshTree, tree);
                commitSha = createCommit(repo, token, treeSha, freshHead, awemeId, upload.size());
                update.put("sha", commitSha);
                updated = request("PATCH", refUpdatePath(repo, target), token, update.toString());
            }
            if (!updated.isSuccess()) {
                return classify(updated, "分支");
            }
            return new Result(true, "已推送 " + upload.size() + " 个文件", upload.size(), commitSha);
        } catch (ApiException e) {
            return e.result;
        } catch (IOException e) {
            return networkFailure(e);
        } catch (JSONException e) {
            return new Result(false, "GitHub 返回了无法解析的响应", 0, null);
        } catch (IllegalArgumentException e) {
            return new Result(false, e.getMessage(), 0, null);
        }
    }

    // ------------------------------------------------------------------
    // Git Data API steps
    // ------------------------------------------------------------------

    /** @return the head commit of the branch, or null when it does not exist. */
    private static String readHead(String repo, String branch, String token)
            throws IOException, JSONException, ApiException {
        HttpResponse response = request("GET", refPath(repo, branch), token, null);
        if (response.status == 404) {
            return null;
        }
        if (!response.isSuccess()) {
            throw new ApiException(classify(response, "分支"));
        }
        return new JSONObject(response.body).getJSONObject("object").getString("sha");
    }

    private static String readTree(String repo, String commitSha, String token)
            throws IOException, JSONException, ApiException {
        HttpResponse response = request("GET", "/repos/" + repo + "/git/commits/" + commitSha, token, null);
        if (!response.isSuccess()) {
            throw new ApiException(classify(response, "提交"));
        }
        return new JSONObject(response.body).getJSONObject("tree").getString("sha");
    }

    /** Streams the file as a base64 blob so large images never sit in memory twice. */
    private static String createBlob(String repo, String token, File file)
            throws IOException, JSONException, ApiException {
        byte[] head = "{\"content\":\"".getBytes(StandardCharsets.UTF_8);
        byte[] tail = "\",\"encoding\":\"base64\"}".getBytes(StandardCharsets.UTF_8);
        long encodedLength = (file.length() + 2) / 3 * 4;
        long contentLength = head.length + encodedLength + tail.length;

        HttpURLConnection connection = open("POST", "/repos/" + repo + "/git/blobs", token);
        connection.setDoOutput(true);
        connection.setFixedLengthStreamingMode(contentLength);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        OutputStream output = connection.getOutputStream();
        try {
            output.write(head);
            InputStream input = new FileInputStream(file);
            try {
                Base64Codec.encodeTo(input, output);
            } finally {
                input.close();
            }
            output.write(tail);
        } finally {
            output.close();
        }
        HttpResponse response = read(connection);
        if (!response.isSuccess()) {
            throw new ApiException(classify(response, "文件 " + file.getName()));
        }
        return new JSONObject(response.body).getString("sha");
    }

    private static String createTree(String repo, String token, String baseTree, JSONArray entries)
            throws IOException, JSONException, ApiException {
        JSONObject body = new JSONObject();
        body.put("base_tree", baseTree);
        body.put("tree", entries);
        HttpResponse response = request("POST", "/repos/" + repo + "/git/trees", token, body.toString());
        if (!response.isSuccess()) {
            throw new ApiException(classify(response, "目录树"));
        }
        return new JSONObject(response.body).getString("sha");
    }

    private static String createCommit(String repo, String token, String treeSha, String parentSha,
                                       String awemeId, int fileCount)
            throws IOException, JSONException, ApiException {
        JSONObject body = new JSONObject();
        body.put("message", "chore: 导出抖音图文 " + sanitizeSegment(awemeId) + "（" + fileCount + " 个文件）");
        body.put("tree", treeSha);
        body.put("parents", new JSONArray().put(parentSha));
        HttpResponse response = request("POST", "/repos/" + repo + "/git/commits", token, body.toString());
        if (!response.isSuccess()) {
            throw new ApiException(classify(response, "提交"));
        }
        return new JSONObject(response.body).getString("sha");
    }

    // ------------------------------------------------------------------
    // HTTP
    // ------------------------------------------------------------------

    private static HttpResponse request(String method, String path, String token, String body)
            throws IOException {
        HttpURLConnection connection = open(method, path, token);
        if (body != null) {
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            OutputStream output = connection.getOutputStream();
            try {
                output.write(payload);
            } finally {
                output.close();
            }
        }
        return read(connection);
    }

    private static HttpURLConnection open(String method, String path, String token) throws IOException {
        URL url = new URL(apiBase + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        setMethod(connection, method);
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        connection.setRequestProperty("Accept", ACCEPT);
        connection.setRequestProperty("X-GitHub-Api-Version", API_VERSION);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        return connection;
    }

    private static void setMethod(HttpURLConnection connection, String method) throws IOException {
        try {
            connection.setRequestMethod(method);
        } catch (ProtocolException e) {
            // The JDK's HttpURLConnection has no PATCH (Android's does). Set the
            // field directly so the same code path runs in JVM tests.
            try {
                Field field = HttpURLConnection.class.getDeclaredField("method");
                field.setAccessible(true);
                field.set(connection, method);
            } catch (ReflectiveOperationException | RuntimeException fallbackFailure) {
                throw new IOException("当前运行环境不支持 " + method + " 请求", e);
            }
        }
    }

    private static HttpResponse read(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        String body = "";
        if (stream != null) {
            try {
                body = readAll(stream);
            } finally {
                stream.close();
            }
        }
        connection.disconnect();
        return new HttpResponse(status, body);
    }

    private static String readAll(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void checkArguments(String token, String repo) {
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalArgumentException("请先保存 GitHub 令牌");
        }
        if (repo == null || !REPO_PATTERN.matcher(repo.trim()).matches()) {
            throw new IllegalArgumentException("仓库格式应为 owner/repo");
        }
    }

    private static List<File> selectFiles(List<File> files) {
        List<File> selected = new ArrayList<>();
        if (files == null) {
            return selected;
        }
        for (File file : files) {
            if (file == null || !file.isFile()) {
                continue;
            }
            String lower = file.getName().toLowerCase(Locale.ROOT);
            boolean video = false;
            for (String extension : SKIPPED_EXTENSIONS) {
                if (lower.endsWith(extension)) {
                    video = true;
                    break;
                }
            }
            if (video || file.length() > MAX_FILE_BYTES) {
                continue;
            }
            selected.add(file);
        }
        return selected;
    }

    static String normalizeBranch(String branch) {
        String value = branch == null ? "" : branch.trim();
        if (value.isEmpty()) {
            return AppSettings.DEFAULT_BRANCH;
        }
        StringBuilder cleaned = new StringBuilder();
        for (String part : value.split("/")) {
            String segment = sanitizeSegment(part);
            if (segment.isEmpty()) {
                continue;
            }
            if (cleaned.length() > 0) {
                cleaned.append('/');
            }
            cleaned.append(segment);
        }
        return cleaned.length() == 0 ? AppSettings.DEFAULT_BRANCH : cleaned.toString();
    }

    /** {@code <prefix>/<awemeId>} with every segment reduced to safe characters. */
    static String buildPrefix(String prefix, String awemeId) {
        StringBuilder path = new StringBuilder();
        if (prefix != null) {
            for (String part : prefix.trim().split("/")) {
                if (part.trim().isEmpty()) {
                    continue;
                }
                if (path.length() > 0) {
                    path.append('/');
                }
                path.append(sanitizeSegment(part));
            }
        }
        String id = sanitizeSegment(awemeId);
        if (path.length() > 0) {
            path.append('/');
        }
        return path.append(id).toString();
    }

    /** Web link to a commit, or null when the repository name or commit id looks wrong. */
    static String commitUrl(String repo, String sha) {
        if (repo == null || sha == null || sha.isEmpty()) {
            return null;
        }
        String[] parts = repo.trim().split("/");
        if (parts.length != 2) {
            return null;
        }
        for (String part : parts) {
            if (part.isEmpty() || !part.matches("[A-Za-z0-9_.-]+")) {
                return null;
            }
        }
        if (!sha.matches("[A-Za-z0-9-]+")) {
            return null;
        }
        return "https://github.com/" + parts[0] + "/" + parts[1] + "/commit/" + sha;
    }

    static String sanitizeSegment(String value) {
        String source = value == null ? "" : value.trim();
        StringBuilder cleaned = new StringBuilder(source.length());
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            boolean safe = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_';
            cleaned.append(safe ? c : '_');
        }
        return cleaned.toString();
    }

    private static String sanitizeFileName(String name) {
        StringBuilder cleaned = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean safe = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.';
            cleaned.append(safe ? c : '_');
        }
        String result = cleaned.toString();
        return result.isEmpty() ? "file" : result;
    }

    private static String refPath(String repo, String branch) {
        return refPath(repo, "ref", branch);
    }

    /** Updating a reference uses the plural /git/refs/{ref} endpoint. */
    private static String refUpdatePath(String repo, String branch) {
        return refPath(repo, "refs", branch);
    }

    private static String refPath(String repo, String segment, String branch) {
        StringBuilder path = new StringBuilder("/repos/").append(repo)
                .append("/git/").append(segment).append("/heads/");
        String[] parts = branch.split("/");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                path.append('/');
            }
            path.append(encode(parts[i]));
        }
        return path.toString();
    }

    private static String encode(String segment) {
        try {
            return URLEncoder.encode(segment, "UTF-8").replace("+", "%20");
        } catch (IOException e) {
            return segment;
        }
    }

    private static Result networkFailure(IOException e) {
        String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return new Result(false, "网络异常: " + reason, 0, null);
    }

    private static Result classify(HttpResponse response, String what) {
        String detail = response.message();
        switch (response.status) {
            case 401:
                return new Result(false, "令牌无效或已过期（401），请在设置里重新保存令牌", 0, null);
            case 403:
                return new Result(false, "令牌权限不足（403），需要仓库写入权限", 0, null);
            case 404:
                return new Result(false, what + "不存在或令牌无权访问（404）", 0, null);
            case 409:
                return new Result(false, what + "更新冲突（409），请稍后重试", 0, null);
            case 422:
                return new Result(false, what + "被 GitHub 拒绝（422）: " + detail, 0, null);
            default:
                return new Result(false, what + "请求失败（" + response.status + "）: " + detail, 0, null);
        }
    }

    private static final class HttpResponse {
        final int status;
        final String body;

        HttpResponse(int status, String body) {
            this.status = status;
            this.body = body == null ? "" : body;
        }

        boolean isSuccess() {
            return status >= 200 && status < 300;
        }

        String message() {
            try {
                return new JSONObject(body).optString("message", body);
            } catch (JSONException e) {
                return body;
            }
        }
    }

    private static final class ApiException extends Exception {
        final Result result;

        ApiException(Result result) {
            super(result.message);
            this.result = result;
        }
    }
}
