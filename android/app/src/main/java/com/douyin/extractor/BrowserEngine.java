package com.douyin.extractor;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.os.Build;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

/**
 * 1.12 内置浏览器内核封装：使用 Android System WebView（Chromium）在应用内渲染网页。
 * 内核不在 APK 内重复打包（避免 +100MB），由系统 WebView 提供并随系统安全更新；
 * 浏览器页面、地址栏、导航、下载、Cookie、起始页全部内置在 Omni 中，不依赖外部浏览器。
 */
final class BrowserEngine {

    static final String KERNEL_NAME = "Chromium WebView";

    private BrowserEngine() {
    }

    static WebView createWebView(Activity activity) {
        WebView web = new WebView(activity);
        configure(web.getSettings());
        web.setBackgroundColor(Color.WHITE);
        web.setOverScrollMode(WebView.OVER_SCROLL_IF_CONTENT_SCROLLS);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        return web;
    }

    @SuppressLint("SetJavaScriptEnabled")
    static void configure(WebSettings s) {
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        // 不加载混合内容，避免 HTTPS 页面降级请求被劫持。
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            s.setSafeBrowsingEnabled(true);
        }
    }

    @SuppressLint("WebViewApiAvailability")
    static String kernelLabel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                PackageInfo info = WebView.getCurrentWebViewPackage();
                if (info != null) {
                    String version = info.versionName == null ? "" : info.versionName;
                    return KERNEL_NAME + (version.isEmpty() ? "" : " " + version);
                }
            } catch (Throwable ignored) {
                // Fall through to generic label.
            }
        }
        return KERNEL_NAME;
    }

    @SuppressLint("WebViewApiAvailability")
    static boolean isAvailable(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                return WebView.getCurrentWebViewPackage() != null;
            } catch (Throwable ignored) {
                return false;
            }
        }
        return true;
    }
}
