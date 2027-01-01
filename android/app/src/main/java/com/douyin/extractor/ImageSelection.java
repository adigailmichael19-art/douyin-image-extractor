package com.douyin.extractor;

import java.util.Arrays;

/** Pure-Java selection state for choosing which images of a note to save. */
final class ImageSelection {

    private final boolean[] selected;

    ImageSelection(int total) {
        if (total < 0) {
            throw new IllegalArgumentException("total must be >= 0");
        }
        selected = new boolean[total];
        selectAll();
    }

    int total() {
        return selected.length;
    }

    int selectedCount() {
        int count = 0;
        for (boolean value : selected) {
            if (value) {
                count++;
            }
        }
        return count;
    }

    boolean isSelected(int index) {
        return index >= 0 && index < selected.length && selected[index];
    }

    boolean toggle(int index) {
        if (index < 0 || index >= selected.length) {
            return false;
        }
        selected[index] = !selected[index];
        return selected[index];
    }

    void setSelected(int index, boolean value) {
        if (index >= 0 && index < selected.length) {
            selected[index] = value;
        }
    }

    void selectAll() {
        Arrays.fill(selected, true);
    }

    void clear() {
        Arrays.fill(selected, false);
    }

    void invert() {
        for (int i = 0; i < selected.length; i++) {
            selected[i] = !selected[i];
        }
    }

    boolean allSelected() {
        return selectedCount() == selected.length;
    }

    boolean noneSelected() {
        return selectedCount() == 0;
    }

    /** Zero-based indexes in ascending source order. */
    int[] selectedIndices() {
        int[] out = new int[selectedCount()];
        int at = 0;
        for (int i = 0; i < selected.length; i++) {
            if (selected[i]) {
                out[at++] = i;
            }
        }
        return out;
    }
}
