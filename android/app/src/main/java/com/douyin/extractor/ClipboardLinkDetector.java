package com.douyin.extractor;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides what to do with the text currently on the clipboard.
 *
 * Pure logic, so the behaviour is covered by JVM unit tests. Only text that
 * carries a link on a Douyin host is ever offered to the input box.
 */
final class ClipboardLinkDetector {

    enum Kind {
        NONE,
        FILL,
        APPEND
    }

    static final class Decision {
        final Kind kind;
        final String text;
        final String link;

        Decision(Kind kind, String text, String link) {
            this.kind = kind;
            this.text = text;
            this.link = link;
        }
    }

    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^\\s，。；、“”‘’）)】\"'<>]+");
    private static final String TRAILING_PUNCTUATION = ".,;:!?)]}'\"";
    private static final String[] DOUYIN_HOSTS = {"douyin.com", "iesdouyin.com"};

    private ClipboardLinkDetector() {
    }

    static boolean containsDouyinLink(String text) {
        return extractDouyinLink(text) != null;
    }

    /** First URL in the text whose host is Douyin, or null. */
    static String extractDouyinLink(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = URL_PATTERN.matcher(text);
        while (matcher.find()) {
            String url = trimTrailingPunctuation(matcher.group());
            if (isDouyinUrl(url)) {
                return url;
            }
        }
        return null;
    }

    /**
     * @param clipText     current clipboard text
     * @param currentInput what the input box holds right now
     * @param lastHandled  the clipboard text already applied, so the same text is
     *                     never applied twice
     */
    static Decision decide(String clipText, String currentInput, String lastHandled) {
        String clip = clipText == null ? "" : clipText.trim();
        if (clip.isEmpty()) {
            return none();
        }
        if (clip.equals(lastHandled == null ? "" : lastHandled.trim())) {
            return none();
        }
        String link = extractDouyinLink(clip);
        if (link == null) {
            return none();
        }
        String current = currentInput == null ? "" : currentInput.trim();
        if (current.isEmpty()) {
            return new Decision(Kind.FILL, clip, link);
        }
        if (current.contains(link)) {
            return none();
        }
        return new Decision(Kind.APPEND, clip, link);
    }

    private static Decision none() {
        return new Decision(Kind.NONE, "", null);
    }

    private static String trimTrailingPunctuation(String url) {
        int end = url.length();
        while (end > 0 && TRAILING_PUNCTUATION.indexOf(url.charAt(end - 1)) >= 0) {
            end--;
        }
        return url.substring(0, end);
    }

    private static boolean isDouyinUrl(String url) {
        int schemeEnd = url.indexOf("://");
        if (schemeEnd < 0) {
            return false;
        }
        int hostStart = schemeEnd + 3;
        int hostEnd = hostStart;
        while (hostEnd < url.length() && "/?#".indexOf(url.charAt(hostEnd)) < 0) {
            hostEnd++;
        }
        String authority = url.substring(hostStart, hostEnd);
        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            authority = authority.substring(at + 1);
        }
        int port = authority.indexOf(':');
        if (port >= 0) {
            authority = authority.substring(0, port);
        }
        String host = authority.toLowerCase(Locale.ROOT);
        if (host.startsWith("www.")) {
            host = host.substring(4);
        }
        for (String douyin : DOUYIN_HOSTS) {
            if (host.equals(douyin) || host.endsWith("." + douyin)) {
                return true;
            }
        }
        return false;
    }
}
