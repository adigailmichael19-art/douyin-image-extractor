package com.douyin.extractor;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 3.0 检查更新：版本号比较、Release 解析与 HTTP 行为。 */
public class UpdateCheckerTest {

    @Test
    public void comparesSemanticVersions() {
        assertTrue(UpdateChecker.compareVersion("3.0", "2.5") > 0);
        assertTrue(UpdateChecker.compareVersion("2.5", "3.0") < 0);
        assertEquals(0, UpdateChecker.compareVersion("3.0", "3.0"));
        assertEquals(0, UpdateChecker.compareVersion("v3.0", "3.0.0"));
        assertEquals(0, UpdateChecker.compareVersion("V3.0.0", "3.0"));
        assertTrue(UpdateChecker.compareVersion("2.5.1", "2.5") > 0);
        assertTrue(UpdateChecker.compareVersion("10.0", "9.9.9") > 0);
        assertTrue(UpdateChecker.compareVersion("3.0.1", "3.0") > 0);
        assertEquals(0, UpdateChecker.compareVersion("3.0.0-rc1", "3.0"));
        assertEquals(0, UpdateChecker.compareVersion("3.0+build7", "3.0"));
        assertTrue(UpdateChecker.compareVersion("3.0.1", "3.0-rc1") > 0);
        assertEquals(0, UpdateChecker.compareVersion(null, ""));
        assertEquals(0, UpdateChecker.compareVersion("", "0"));
    }

    @Test
    public void stripsLeadingV() {
        assertEquals("3.0", UpdateChecker.stripPrefix("v3.0"));
        assertEquals("3.0", UpdateChecker.stripPrefix(" V3.0 "));
        assertEquals("", UpdateChecker.stripPrefix(null));
    }

    @Test
    public void parsesReleaseJson() {
        UpdateChecker.Release release = UpdateChecker.parseRelease(
                "{\"tag_name\":\"v3.0\",\"html_url\":\"https://example.com/r\"}");
        assertNotNull(release);
        assertEquals("v3.0", release.tagName);
        assertEquals("3.0", release.version);
        assertEquals("https://example.com/r", release.htmlUrl);
    }

    @Test
    public void rejectsInvalidReleaseJson() {
        assertNull(UpdateChecker.parseRelease(null));
        assertNull(UpdateChecker.parseRelease(""));
        assertNull(UpdateChecker.parseRelease("not json"));
        assertNull(UpdateChecker.parseRelease("{\"html_url\":\"https://example.com\"}"));
        assertNull(UpdateChecker.parseRelease("{\"tag_name\":\"   \"}"));
    }

    @Test
    public void checkReportsNewerReleaseFromServer() throws Exception {
        MockHttpServer server = new MockHttpServer(request ->
                MockHttpServer.Response.of(200, "application/json",
                        "{\"tag_name\":\"v9.9.0\",\"html_url\":\"https://example.com/dl\"}"));
        try {
            UpdateChecker.Result result = UpdateChecker.check(
                    server.baseUrl() + "/latest", "3.0", 3000);
            assertTrue(result.ok);
            assertTrue(result.hasUpdate);
            assertEquals("9.9.0", result.latestVersion);
            assertEquals("https://example.com/dl", result.releaseUrl);
            assertEquals("", result.error);

            MockHttpServer.Request request = server.requests().get(0);
            assertEquals("GET", request.method);
            assertEquals("/latest", request.path);
            assertTrue("应请求 GitHub JSON: " + request.header("accept"),
                    request.header("accept").contains("application/vnd.github+json"));
            assertTrue("应带 User-Agent: " + request.header("user-agent"),
                    request.header("user-agent").contains("douyin-image-extractor/3.0"));
        } finally {
            server.close();
        }
    }

    @Test
    public void checkReportsWhenAlreadyLatest() throws Exception {
        MockHttpServer server = new MockHttpServer(request ->
                MockHttpServer.Response.of(200, "application/json",
                        "{\"tag_name\":\"v3.0\",\"html_url\":\"https://example.com/v3.0\"}"));
        try {
            UpdateChecker.Result result = UpdateChecker.check(
                    server.baseUrl() + "/latest", "3.0", 3000);
            assertTrue(result.ok);
            assertFalse(result.hasUpdate);
            assertEquals("3.0", result.latestVersion);
        } finally {
            server.close();
        }
    }

    @Test
    public void nonOkResponseAndBadJsonAreFailures() throws Exception {
        MockHttpServer server = new MockHttpServer(request -> {
            if (request.path.equals("/missing")) {
                return MockHttpServer.Response.of(404, "application/json", "{}");
            }
            if (request.path.equals("/bad")) {
                return MockHttpServer.Response.of(200, "application/json", "not json");
            }
            return MockHttpServer.Response.of(500, "text/plain", "boom");
        });
        try {
            UpdateChecker.Result missing = UpdateChecker.check(
                    server.baseUrl() + "/missing", "3.0", 3000);
            assertFalse(missing.ok);
            assertTrue(missing.error, missing.error.contains("404"));

            UpdateChecker.Result bad = UpdateChecker.check(
                    server.baseUrl() + "/bad", "3.0", 3000);
            assertFalse(bad.ok);
            assertFalse(bad.error.isEmpty());

            UpdateChecker.Result boom = UpdateChecker.check(
                    server.baseUrl() + "/boom", "3.0", 3000);
            assertFalse(boom.ok);
            assertTrue(boom.error, boom.error.contains("500"));
        } finally {
            server.close();
        }
    }

    @Test
    public void connectionFailureIsReportedNotThrown() throws Exception {
        MockHttpServer server = new MockHttpServer(request ->
                MockHttpServer.Response.of(200, "application/json", "{}"));
        int port = server.port();
        server.close();
        UpdateChecker.Result result = UpdateChecker.check(
                "http://127.0.0.1:" + port + "/latest", "3.0", 500);
        assertFalse(result.ok);
        assertFalse(result.error.isEmpty());

        UpdateChecker.Result empty = UpdateChecker.check("  ", "3.0", 500);
        assertFalse(empty.ok);
    }

    @Test
    public void badUrlIsReportedNotThrown() throws Exception {
        UpdateChecker.Result result = UpdateChecker.check("not a url", "3.0", 500);
        assertFalse(result.ok);
        assertFalse(result.error.isEmpty());
    }

    @Test
    public void handlerExceptionDoesNotLeak() throws Exception {
        // Sanity: the mock server turns handler exceptions into HTTP 500 bodies we treat as failure.
        MockHttpServer server = new MockHttpServer(request -> {
            throw new IOException("boom");
        });
        try {
            UpdateChecker.Result result = UpdateChecker.check(
                    server.baseUrl() + "/latest", "3.0", 3000);
            assertFalse(result.ok);
        } finally {
            server.close();
        }
    }
}
