package com.douyin.extractor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.ToLongFunction;

/**
 * Pure-Java search and sort rules shared by the gallery, video library and
 * file manager lists (3.0).
 *
 * A query is split on whitespace into keywords; every keyword has to appear in
 * the item's searchable text (case-insensitive AND). An empty query keeps the
 * whole list in its original order, so the default view is unchanged from 2.5.
 */
final class ListQuery {

    /** Sort choices offered by the sort chip, cycling in declaration order. */
    enum SortMode {
        DEFAULT("默认"),
        RECENT("最新"),
        NAME("名称"),
        SIZE("大小");

        private final String label;

        SortMode(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }

        SortMode next() {
            switch (this) {
                case DEFAULT:
                    return RECENT;
                case RECENT:
                    return NAME;
                case NAME:
                    return SIZE;
                default:
                    return DEFAULT;
            }
        }

        static SortMode fromName(String name) {
            if (name != null) {
                for (SortMode mode : values()) {
                    if (mode.name().equals(name)) {
                        return mode;
                    }
                }
            }
            return DEFAULT;
        }
    }

    /** Returns the text an item can be searched by. */
    interface TextProvider<T> {
        String text(T item);
    }

    private ListQuery() {
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String lower = text.trim().toLowerCase(Locale.ROOT);
        return lower.replaceAll("\\s+", " ");
    }

    static boolean isBlank(String query) {
        return normalize(query).isEmpty();
    }

    /** True when every keyword of {@code query} appears in at least one field. */
    static boolean matches(String query, String... fields) {
        String normalized = normalize(query);
        if (normalized.isEmpty()) {
            return true;
        }
        StringBuilder haystack = new StringBuilder();
        if (fields != null) {
            for (String field : fields) {
                if (field == null) {
                    continue;
                }
                if (haystack.length() > 0) {
                    haystack.append('\n');
                }
                haystack.append(normalize(field));
            }
        }
        String text = haystack.toString();
        for (String token : normalized.split(" ")) {
            if (!token.isEmpty() && !text.contains(token)) {
                return false;
            }
        }
        return true;
    }

    /** Filters {@code source} by {@code query}; a blank query copies the list. */
    static <T> List<T> filter(List<T> source, String query, TextProvider<T> provider) {
        List<T> out = new ArrayList<>();
        if (source == null) {
            return out;
        }
        String normalized = normalize(query);
        if (normalized.isEmpty()) {
            out.addAll(source);
            return out;
        }
        for (T item : source) {
            String text = provider == null ? null : provider.text(item);
            if (matches(normalized, text)) {
                out.add(item);
            }
        }
        return out;
    }

    /** Case-insensitive name order with a deterministic case-sensitive tie-breaker. */
    static int compareNames(String a, String b) {
        String left = normalize(a);
        String right = normalize(b);
        int byName = left.compareTo(right);
        if (byName != 0) {
            return byName;
        }
        return String.valueOf(a == null ? "" : a).compareTo(String.valueOf(b == null ? "" : b));
    }

    /**
     * Sorts {@code list} in place. DEFAULT keeps the caller's original order
     * (the 2.5 behaviour), so callers can skip this call for DEFAULT as well.
     * Ties: RECENT -> name ascending, NAME -> time descending,
     * SIZE -> name ascending.
     */
    static <T> void sort(List<T> list, SortMode mode, TextProvider<T> name,
                         ToLongFunction<T> recent, ToLongFunction<T> size) {
        if (list == null || list.size() < 2 || mode == null || mode == SortMode.DEFAULT) {
            return;
        }
        final Comparator<T> comparator;
        switch (mode) {
            case RECENT:
                comparator = (a, b) -> {
                    int byTime = Long.compare(recent.applyAsLong(b), recent.applyAsLong(a));
                    return byTime != 0 ? byTime : compareNames(name.text(a), name.text(b));
                };
                break;
            case NAME:
                comparator = (a, b) -> {
                    int byName = compareNames(name.text(a), name.text(b));
                    return byName != 0
                            ? byName : Long.compare(recent.applyAsLong(b), recent.applyAsLong(a));
                };
                break;
            case SIZE:
                comparator = (a, b) -> {
                    int bySize = Long.compare(size.applyAsLong(b), size.applyAsLong(a));
                    return bySize != 0 ? bySize : compareNames(name.text(a), name.text(b));
                };
                break;
            default:
                return;
        }
        Collections.sort(list, comparator);
    }
}
