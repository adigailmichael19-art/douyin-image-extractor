package com.douyin.extractor;

import java.util.ArrayList;
import java.util.List;

/** Parses page ranges like "1-3,5" into zero-based page indices. */
final class PageRange {

    private PageRange() {
    }

    /**
     * Returns the selected zero-based page indices in the order the user wrote
     * them, or {@code null} when the expression is empty, malformed or outside
     * {@code 1..pageCount}. Duplicate pages are kept once (first occurrence).
     */
    static List<Integer> parse(String spec, int pageCount) {
        if (spec == null || pageCount <= 0) {
            return null;
        }
        String cleaned = spec.trim()
                .replace('，', ',')
                .replace('、', ',')
                .replace('；', ',')
                .replace(';', ',')
                .replace('　', ' ');
        // Keep spaces around an en dash attached to the range (" 1 - 3 " -> "1-3");
        // any remaining whitespace separates page numbers.
        cleaned = cleaned.replaceAll("\\s*-\\s*", "-").replaceAll("\\s+", ",");
        if (cleaned.isEmpty()) {
            return null;
        }
        List<Integer> out = new ArrayList<>();
        String[] parts = cleaned.split(",", -1);
        for (String raw : parts) {
            String part = raw.trim();
            if (part.isEmpty()) {
                continue;
            }
            int dash = part.indexOf('-');
            int start;
            int end;
            try {
                if (dash < 0) {
                    start = Integer.parseInt(part);
                    end = start;
                } else {
                    if (part.indexOf('-', dash + 1) >= 0) {
                        return null;
                    }
                    start = Integer.parseInt(part.substring(0, dash).trim());
                    end = Integer.parseInt(part.substring(dash + 1).trim());
                }
            } catch (NumberFormatException e) {
                return null;
            }
            if (start < 1 || end < 1 || start > pageCount || end > pageCount || start > end) {
                return null;
            }
            for (int page = start; page <= end; page++) {
                Integer value = page - 1;
                if (!out.contains(value)) {
                    out.add(value);
                }
            }
        }
        return out.isEmpty() ? null : out;
    }

    /** Normalises a range expression into a compact display form. */
    static String normalize(String spec, int pageCount) {
        List<Integer> pages = parse(spec, pageCount);
        if (pages == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < pages.size()) {
            int runStart = pages.get(i);
            int runEnd = runStart;
            while (i + 1 < pages.size() && pages.get(i + 1) == runEnd + 1) {
                i++;
                runEnd = pages.get(i);
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            if (runStart == runEnd) {
                sb.append(runStart + 1);
            } else {
                sb.append(runStart + 1).append('-').append(runEnd + 1);
            }
            i++;
        }
        return sb.toString();
    }
}
