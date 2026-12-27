package com.douyin.extractor;

import org.json.JSONObject;

import java.io.IOException;

/**
 * In-memory stand-in for the GitHub REST endpoints the publisher uses.
 *
 * It answers with the same shapes as the real API and keeps counters plus the
 * last request bodies so tests can assert on the commit that was created.
 */
final class MockGitHubApi {

    static final String FULL_NAME = "owner/repo";
    static final String DEFAULT_BRANCH = "main";

    String headSha = "1111111111111111111111111111111111111111";
    String treeSha = "2222222222222222222222222222222222222222";
    String lastCommitSha = "";
    boolean branchExists = true;
    boolean conflictOnce = false;
    int repoStatus = 200;

    int repoReads;
    int refReads;
    int refCreates;
    int commitReads;
    int blobCount;
    int treeCount;
    int commitCount;
    int patchCount;

    String lastTreeBody = "";
    String lastCommitBody = "";
    String lastPatchBody = "";
    String lastBlobBody = "";

    MockHttpServer.Response handle(MockHttpServer.Request request) throws IOException {
        String path = request.path;
        String method = request.method;
        String repoPrefix = "/repos/" + FULL_NAME;

        if (path.equals(repoPrefix)) {
            repoReads++;
            if (repoStatus != 200) {
                return error(repoStatus, messageFor(repoStatus));
            }
            try {
                JSONObject body = new JSONObject();
                body.put("full_name", FULL_NAME);
                body.put("default_branch", DEFAULT_BRANCH);
                JSONObject permissions = new JSONObject();
                permissions.put("push", true);
                body.put("permissions", permissions);
                return json(200, body.toString());
            } catch (Exception e) {
                throw new IOException(e);
            }
        }

        String refPrefix = repoPrefix + "/git/ref/heads/";
        if (method.equals("GET") && path.startsWith(refPrefix)) {
            String branch = path.substring(refPrefix.length());
            refReads++;
            if (!branchExists && !branch.equals(DEFAULT_BRANCH)) {
                return error(404, "Not Found");
            }
            return json(200, "{\"ref\":\"refs/heads/" + branch + "\","
                    + "\"object\":{\"sha\":\"" + headSha + "\",\"type\":\"commit\"}}");
        }

        if (method.equals("POST") && path.equals(repoPrefix + "/git/refs")) {
            refCreates++;
            branchExists = true;
            return json(201, "{\"ref\":\"refs/heads/exports\","
                    + "\"object\":{\"sha\":\"" + headSha + "\",\"type\":\"commit\"}}");
        }

        String commitPrefix = repoPrefix + "/git/commits/";
        if (method.equals("GET") && path.startsWith(commitPrefix)) {
            commitReads++;
            String sha = path.substring(commitPrefix.length());
            return json(200, "{\"sha\":\"" + sha + "\",\"tree\":{\"sha\":\"" + treeSha + "\"}}");
        }

        if (method.equals("POST") && path.equals(repoPrefix + "/git/blobs")) {
            blobCount++;
            lastBlobBody = request.body;
            return json(201, "{\"sha\":\"blob-" + blobCount + "\"}");
        }

        if (method.equals("POST") && path.equals(repoPrefix + "/git/trees")) {
            treeCount++;
            lastTreeBody = request.body;
            return json(201, "{\"sha\":\"tree-" + treeCount + "\"}");
        }

        if (method.equals("POST") && path.equals(repoPrefix + "/git/commits")) {
            commitCount++;
            lastCommitBody = request.body;
            lastCommitSha = "commit-" + commitCount;
            return json(201, "{\"sha\":\"" + lastCommitSha + "\"}");
        }

        String patchPrefix = repoPrefix + "/git/refs/heads/";
        if (method.equals("PATCH") && path.startsWith(patchPrefix)) {
            patchCount++;
            lastPatchBody = request.body;
            if (conflictOnce && patchCount == 1) {
                return error(409, "Update is not a fast forward");
            }
            headSha = lastCommitSha;
            return json(200, "{\"ref\":\"refs/heads/exports\","
                    + "\"object\":{\"sha\":\"" + headSha + "\",\"type\":\"commit\"}}");
        }

        return error(404, "Not Found: " + method + " " + path);
    }

    private static String messageFor(int status) {
        switch (status) {
            case 401:
                return "Bad credentials";
            case 403:
                return "Resource not accessible by integration";
            case 404:
                return "Not Found";
            default:
                return "Error";
        }
    }

    private static MockHttpServer.Response json(int status, String body) {
        return MockHttpServer.Response.of(status, "application/json", body);
    }

    private static MockHttpServer.Response error(int status, String message) {
        try {
            return json(status, new JSONObject().put("message", message).toString());
        } catch (Exception e) {
            return json(status, "{\"message\":\"" + message + "\"}");
        }
    }
}
