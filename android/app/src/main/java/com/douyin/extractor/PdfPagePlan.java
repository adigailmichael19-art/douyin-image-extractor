package com.douyin.extractor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure page arrangement model for {@link PdfEditorActivity}: each item points
 * at an original page index (0-based) and a clockwise rotation in quarter turns.
 */
final class PdfPagePlan {

    static final class Item {
        final int pageIndex;
        int rotation;

        Item(int pageIndex, int rotation) {
            this.pageIndex = pageIndex;
            this.rotation = ((rotation % 4) + 4) % 4;
        }
    }

    private final int originalCount;
    private final List<Item> items = new ArrayList<>();

    PdfPagePlan(int pageCount) {
        this.originalCount = Math.max(0, pageCount);
        for (int i = 0; i < originalCount; i++) {
            items.add(new Item(i, 0));
        }
    }

    int originalCount() {
        return originalCount;
    }

    int size() {
        return items.size();
    }

    boolean isEmpty() {
        return items.isEmpty();
    }

    Item get(int position) {
        return items.get(position);
    }

    /** Rotates item at {@code position} clockwise (+1) or counter-clockwise (-1). */
    void rotate(int position, int delta) {
        Item item = items.get(position);
        item.rotation = ((item.rotation + delta) % 4 + 4) % 4;
    }

    boolean moveUp(int position) {
        if (position <= 0 || position >= items.size()) {
            return false;
        }
        Collections.swap(items, position, position - 1);
        return true;
    }

    boolean moveDown(int position) {
        if (position < 0 || position >= items.size() - 1) {
            return false;
        }
        Collections.swap(items, position, position + 1);
        return true;
    }

    Item remove(int position) {
        if (position < 0 || position >= items.size()) {
            return null;
        }
        return items.remove(position);
    }

    /** Deep copy for a stable background snapshot. */
    List<Item> snapshot() {
        List<Item> copy = new ArrayList<>(items.size());
        for (Item item : items) {
            copy.add(new Item(item.pageIndex, item.rotation));
        }
        return copy;
    }

    static String rotationLabel(int rotation) {
        int normalized = ((rotation % 4) + 4) % 4;
        return (normalized * 90) + "°";
    }
}
