package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;

/**
 * Mock of the public Douyin endpoints the extractor talks to, for on-device
 * end-to-end tests. It mirrors the share page shape used by ExtractorTest.
 */
final class MockDouyin {

    static final String AWEME_ID = "7710508486577620859";
    static final String TTWID = "device-visitor-ttwid";
    static final String DESC = "场强叠加问题。测试用例";

    private final String base;
    private final byte[] firstImage;
    private final byte[] secondImage;

    MockDouyin(String base, byte[] firstImage, byte[] secondImage) {
        this.base = base;
        this.firstImage = firstImage;
        this.secondImage = secondImage;
    }

    String shareText() {
        return "8.48 复制打开抖音 " + base + "/note/" + AWEME_ID + " K@W.ZM";
    }

    Extractor.Config config() {
        Extractor.Config config = new Extractor.Config();
        config.douyinHome = base + "/";
        config.iesdouyinHome = base + "/";
        config.shareBase = base + "/share";
        config.desktopBase = base;
        config.ttwidRegister = base + "/ttwid/union/register/";
        config.timeoutMs = 8000;
        return config;
    }

    MockHttpServer.Response handle(MockHttpServer.Request request) throws IOException {
        String path = request.path;
        if (path.equals("/ttwid/union/register/")) {
            return MockHttpServer.Response.of(200, "application/json", "{}")
                    .header("Set-Cookie", "ttwid=" + TTWID
                            + "; Path=/; Domain=bytedance.com; Max-Age=31536000; HttpOnly");
        }
        if (path.startsWith("/share/note/" + AWEME_ID + "/")
                || path.startsWith("/share/video/" + AWEME_ID + "/")
                || path.startsWith("/note/" + AWEME_ID)
                || path.startsWith("/video/" + AWEME_ID)) {
            String cookie = request.header("cookie");
            if (cookie == null || !cookie.contains("ttwid=" + TTWID)) {
                return MockHttpServer.Response.of(200, "text/html; charset=utf-8",
                        "<html><body><script>window._ROUTER_DATA = "
                                + "{\"loaderData\":{\"note_page\":{\"page\":{\"ua\":\"iPhone\"}}}}"
                                + "</script></body></html>");
            }
            return MockHttpServer.Response.of(200, "text/html; charset=utf-8", sharePage());
        }
        if (path.equals("/media/1.jpg")) {
            return MockHttpServer.Response.ofBytes(200, "image/jpeg", firstImage);
        }
        if (path.equals("/media/2.jpg")) {
            return MockHttpServer.Response.ofBytes(200, "image/jpeg", secondImage);
        }
        if (path.equals("/")) {
            return MockHttpServer.Response.of(200, "text/html; charset=utf-8",
                    "<html><body>douyin home</body></html>");
        }
        return MockHttpServer.Response.ofBytes(404, "text/plain", new byte[0]);
    }

    private String sharePage() throws IOException {
        try {
            JSONObject image1 = new JSONObject();
            image1.put("uri", "img-1");
            image1.put("width", 1080);
            image1.put("height", 1440);
            image1.put("url_list", new JSONArray().put(base + "/media/1.jpg"));

            JSONObject image2 = new JSONObject();
            image2.put("uri", "img-2");
            image2.put("width", 1080);
            image2.put("height", 1440);
            image2.put("url_list", new JSONArray().put(base + "/media/2.jpg"));

            JSONObject author = new JSONObject();
            author.put("nickname", "L.");

            JSONObject item = new JSONObject();
            item.put("aweme_id", AWEME_ID);
            item.put("aweme_type", 2);
            item.put("desc", DESC);
            item.put("author", author);
            item.put("images", new JSONArray().put(image1).put(image2));

            JSONObject videoInfoRes = new JSONObject();
            videoInfoRes.put("item_list", new JSONArray().put(item));

            JSONObject page = new JSONObject();
            page.put("videoInfoRes", videoInfoRes);

            JSONObject loaderData = new JSONObject();
            loaderData.put("note_(" + AWEME_ID + ")/page", page);

            JSONObject router = new JSONObject();
            router.put("loaderData", loaderData);

            return "<!doctype html><html><head><script>window._ROUTER_DATA = "
                    + router.toString() + "</script></head><body></body></html>";
        } catch (Exception e) {
            throw new IOException("构造分享页失败", e);
        }
    }
}
