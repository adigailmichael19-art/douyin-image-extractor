package com.douyin.extractor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Contract of the GitHub publisher against a mock of the Git Data API:
 * one push is one atomic commit, a missing branch is created from the default
 * branch, a conflicting ref update is retried once, and nothing is uploaded
 * when the token cannot write.
 */
public class GitHubPublisherTest {

    private static final String TOKEN = "ghp_unit_test_token";
    private static final String AWEME_ID = "7710508486577620859";
    private static final String INITIAL_HEAD = "1111111111111111111111111111111111111111";

    private MockHttpServer server;
    private MockGitHubApi github;
    private File tempRoot;

    @Before
    public void setUp() throws Exception {
        github = new MockGitHubApi();
        server = new MockHttpServer(github::handle);
        GitHubPublisher.apiBase = server.baseUrl();
        tempRoot = Files.createTempDirectory("github-publisher-test").toFile();
    }

    @After
    public void tearDown() {
        GitHubPublisher.apiBase = "https://api.github.com";
        server.close();
        deleteRecursive(tempRoot);
    }

    @Test
    public void validateAcceptsRepositoryAndExistingBranch() {
        GitHubPublisher.Result result = GitHubPublisher.validate(TOKEN, MockGitHubApi.FULL_NAME, "exports");

        assertTrue(result.message, result.ok);
        assertEquals(1, github.repoReads);
        assertEquals(1, github.refReads);
        MockHttpServer.Request first = server.requests().get(0);
        assertEquals("Bearer " + TOKEN, first.header("authorization"));
        assertTrue(first.header("accept").contains("application/vnd.github+json"));
        assertFalse(first.header("user-agent").isEmpty());
    }

    @Test
    public void validateRejectsInvalidToken() {
        github.repoStatus = 401;
        GitHubPublisher.Result result = GitHubPublisher.validate(TOKEN, MockGitHubApi.FULL_NAME, "exports");

        assertFalse(result.ok);
        assertTrue(result.message, result.message.contains("令牌"));
        assertEquals(0, github.blobCount);
    }

    @Test
    public void validateRejectsMissingRepository() {
        github.repoStatus = 404;
        GitHubPublisher.Result result = GitHubPublisher.validate(TOKEN, MockGitHubApi.FULL_NAME, "exports");

        assertFalse(result.ok);
        assertTrue(result.message, result.message.contains("仓库"));
    }

    @Test
    public void validateExplainsMissingBranch() {
        github.branchExists = false;
        GitHubPublisher.Result result = GitHubPublisher.validate(TOKEN, MockGitHubApi.FULL_NAME, "exports");

        assertTrue(result.message, result.ok);
        assertTrue(result.message, result.message.contains("分支"));
        assertEquals("校验不应创建分支", 0, github.refCreates);
    }

    @Test
    public void pushCreatesSingleCommitWithAllFiles() throws Exception {
        List<File> files = Arrays.asList(
                write("001.jpg", "image-one"),
                write("002.jpg", "image-two"),
                write("info.json", "{\"aweme_id\":\"" + AWEME_ID + "\"}"),
                write("caption.txt", "文案"));

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID, files, null);

        assertTrue(result.message, result.ok);
        assertEquals(4, result.pushedFiles);
        assertEquals("commit-1", result.commitSha);
        assertEquals(4, github.blobCount);
        assertEquals(1, github.treeCount);
        assertEquals(1, github.commitCount);
        assertEquals(1, github.patchCount);
        assertEquals(0, github.refCreates);

        assertTrue(github.lastTreeBody, github.lastTreeBody.contains("exports/" + AWEME_ID + "/001.jpg"));
        assertTrue(github.lastTreeBody, github.lastTreeBody.contains("exports/" + AWEME_ID + "/002.jpg"));
        assertTrue(github.lastTreeBody, github.lastTreeBody.contains("exports/" + AWEME_ID + "/info.json"));
        assertTrue(github.lastTreeBody, github.lastTreeBody.contains("exports/" + AWEME_ID + "/caption.txt"));
        assertTrue(github.lastTreeBody, github.lastTreeBody.contains("\"base_tree\":\"" + github.treeSha + "\""));
        assertTrue(github.lastCommitBody, github.lastCommitBody.contains("\"parents\":[\"" + INITIAL_HEAD + "\"]"));
        assertTrue(github.lastPatchBody, github.lastPatchBody.contains("commit-1"));
        assertTrue(github.lastPatchBody, github.lastPatchBody.contains("\"force\":false"));

        for (MockHttpServer.Request request : server.requests()) {
            assertFalse(request.body.contains(TOKEN));
            assertFalse(request.path.contains(TOKEN));
        }
    }

    @Test
    public void pushEncodesFileContentAsBase64Blobs() throws Exception {
        File file = write("001.jpg", "binary-bytes");

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID,
                Collections.singletonList(file), null);

        assertTrue(result.message, result.ok);
        assertTrue(github.lastBlobBody, github.lastBlobBody.contains("\"encoding\":\"base64\""));
        assertTrue(github.lastBlobBody,
                github.lastBlobBody.contains(Base64Codec.encode("binary-bytes".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    public void pushCreatesBranchFromDefaultBranchWhenMissing() throws Exception {
        github.branchExists = false;
        List<File> files = Collections.singletonList(write("001.jpg", "image"));

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID, files, null);

        assertTrue(result.message, result.ok);
        assertEquals(1, github.refCreates);
        assertEquals(1, github.patchCount);
    }

    @Test
    public void pushRetriesOnceAfterConflict() throws Exception {
        github.conflictOnce = true;
        List<File> files = Collections.singletonList(write("001.jpg", "image"));

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID, files, null);

        assertTrue(result.message, result.ok);
        assertEquals(2, github.patchCount);
        assertTrue("冲突后应重新读取分支头", github.refReads >= 2);
        // The orphaned first commit cannot be fast-forwarded, so the retry
        // rebuilds the tree and the commit on the fresh head.
        assertEquals("重试时应在新的分支头上重建提交", 2, github.commitCount);
        assertEquals(2, github.treeCount);
        assertEquals("commit-2", result.commitSha);
        assertTrue(github.lastCommitBody.contains("\"parents\":[\"" + INITIAL_HEAD + "\"]"));
    }

    @Test
    public void pushSkipsVideosAndOversizedFiles() throws Exception {
        File image = write("001.jpg", "image");
        File video = write("video.mp4", "video-bytes");
        File huge = new File(tempRoot, "huge.jpg");
        RandomAccessFile sparse = new RandomAccessFile(huge, "rw");
        try {
            sparse.setLength(46L * 1024 * 1024);
        } finally {
            sparse.close();
        }

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID,
                Arrays.asList(image, video, huge), null);

        assertTrue(result.message, result.ok);
        assertEquals(1, result.pushedFiles);
        assertEquals(1, github.blobCount);
        assertTrue(github.lastTreeBody, github.lastTreeBody.contains("/001.jpg\""));
        assertFalse(github.lastTreeBody, github.lastTreeBody.contains("video.mp4"));
        assertFalse(github.lastTreeBody, github.lastTreeBody.contains("huge.jpg"));
    }

    @Test
    public void pushSkipsMissingFiles() throws Exception {
        File present = write("001.jpg", "image");
        File missing = new File(tempRoot, "gone.jpg");

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID,
                Arrays.asList(present, missing), null);

        assertTrue(result.message, result.ok);
        assertEquals(1, result.pushedFiles);
    }

    @Test
    public void pushRejectsEmptyFileList() {
        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID,
                new ArrayList<>(), null);

        assertFalse(result.ok);
        assertEquals(0, server.requests().size());
    }

    @Test
    public void pushFailsWhenTokenLacksWritePermission() throws Exception {
        github.repoStatus = 403;
        List<File> files = Collections.singletonList(write("001.jpg", "image"));

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID, files, null);

        assertFalse(result.ok);
        assertTrue(result.message, result.message.contains("权限"));
        assertEquals(0, github.blobCount);
        assertEquals(0, github.patchCount);
    }

    @Test
    public void pushReportsNetworkFailure() throws Exception {
        server.close();
        List<File> files = Collections.singletonList(write("001.jpg", "image"));

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID, files, null);

        assertFalse(result.ok);
        assertTrue(result.message, result.message.contains("网络"));
    }

    @Test
    public void pushSanitizesAwemeIdInPath() throws Exception {
        List<File> files = Collections.singletonList(write("001.jpg", "image"));

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", "../evil", files, null);

        assertTrue(result.message, result.ok);
        assertFalse(github.lastTreeBody, github.lastTreeBody.contains(".."));
        assertTrue(github.lastTreeBody, github.lastTreeBody.contains("exports/___evil/001.jpg"));
    }

    @Test
    public void pushOmitsEmptyPrefixSegment() throws Exception {
        List<File> files = Collections.singletonList(write("001.jpg", "image"));

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "", AWEME_ID, files, null);

        assertTrue(result.message, result.ok);
        assertTrue(github.lastTreeBody, github.lastTreeBody.contains("\"path\":\"" + AWEME_ID + "/001.jpg\""));
    }

    @Test
    public void pushReportsProgress() throws Exception {
        List<File> files = Arrays.asList(write("001.jpg", "a"), write("002.jpg", "b"),
                write("003.jpg", "c"));
        List<Integer> seen = Collections.synchronizedList(new ArrayList<>());

        GitHubPublisher.Result result = GitHubPublisher.pushWork(
                TOKEN, MockGitHubApi.FULL_NAME, "exports", "exports", AWEME_ID, files,
                (done, total) -> seen.add(done));

        assertTrue(result.message, result.ok);
        assertEquals(Arrays.asList(1, 2, 3), new ArrayList<>(seen));
    }

    private File write(String name, String content) throws IOException {
        File file = new File(tempRoot, name);
        FileOutputStream output = new FileOutputStream(file);
        try {
            output.write(content.getBytes(StandardCharsets.UTF_8));
        } finally {
            output.close();
        }
        return file;
    }

    @Test
    public void commitUrlBuildsWebLink() {
        assertEquals("https://github.com/owner/repo/commit/abc123",
                GitHubPublisher.commitUrl("owner/repo", "abc123"));
        assertEquals("https://github.com/owner/repo/commit/commit-1",
                GitHubPublisher.commitUrl("  owner/repo  ", "commit-1"));
    }

    @Test
    public void commitUrlRejectsMalformedInput() {
        assertNull(GitHubPublisher.commitUrl(null, "abc123"));
        assertNull(GitHubPublisher.commitUrl("owner/repo", null));
        assertNull(GitHubPublisher.commitUrl("owner/repo", ""));
        assertNull(GitHubPublisher.commitUrl("owner", "abc123"));
        assertNull(GitHubPublisher.commitUrl("owner/repo/extra", "abc123"));
        assertNull(GitHubPublisher.commitUrl("owner/re po", "abc123"));
        assertNull(GitHubPublisher.commitUrl("/repo", "abc123"));
        assertNull(GitHubPublisher.commitUrl("owner/repo", "abc/../x"));
    }

    private static void deleteRecursive(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursive(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
