package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Online speed tuner that learns the best parallel image-download concurrency
 * from the app's own extraction timings.
 *
 * <p>Pure Java and tiny enough to run on-device. It is a deterministic
 * lower-confidence-bound (UCB-style) multi-armed bandit over the concurrency
 * choices 2 / 4 / 6: every successful extraction reports how long downloading
 * one work took and how many images it had; durations are normalised per image
 * so works of different sizes are comparable. Untried arms are explored first
 * (starting from the sensible default of 4), then the arm with the lowest
 * exploration-adjusted per-image time is chosen. The formula is the standard
 * UCB1 confidence term from Auer et al. / lilianweng's multi-armed-bandit
 * examples, inverted for a cost-minimisation problem. Everything stays local
 * in SharedPreferences; no data leaves the device.</p>
 */
final class SpeedTuner {

    static final int[] ARMS = {2, 4, 6};
    static final int DEFAULT_CONCURRENCY = 4;
    static final double EXPLORATION = 0.25;

    static final class Arm {
        final int concurrency;
        int trials;
        long totalNormalizedMs;
        long lastDurationMs;

        Arm(int concurrency) {
            this.concurrency = concurrency;
        }

        /** Average wall time per image in milliseconds, normalised by image count. */
        double meanPerImageMs() {
            return trials == 0 ? 0.0 : totalNormalizedMs / 1000.0 / trials;
        }
    }

    private final Arm[] arms;

    SpeedTuner() {
        arms = new Arm[ARMS.length];
        for (int i = 0; i < ARMS.length; i++) {
            arms[i] = new Arm(ARMS[i]);
        }
    }

    /**
     * Picks how many images to download in parallel for a work with
     * {@code imageCount} images. Single-image works never use more than one
     * connection; small works are capped at their own image count.
     */
    int chooseConcurrency(int imageCount) {
        if (imageCount <= 1) {
            return 1;
        }
        int total = totalTrials();
        if (total == 0) {
            return Math.min(DEFAULT_CONCURRENCY, imageCount);
        }
        // Explore arms that are eligible for this work but have no data yet.
        for (Arm arm : arms) {
            if (arm.concurrency <= imageCount && arm.trials == 0) {
                return arm.concurrency;
            }
        }
        double logTotal = Math.log(total + 1.0);
        Arm best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (Arm arm : arms) {
            if (arm.concurrency > imageCount) {
                continue;
            }
            double score;
            if (arm.trials == 0) {
                score = -1.0e9 - arm.concurrency;
            } else {
                double mean = arm.meanPerImageMs();
                double exploration = EXPLORATION * Math.sqrt(logTotal / arm.trials);
                score = mean - exploration;
            }
            if (score < bestScore) {
                bestScore = score;
                best = arm;
            }
        }
        if (best == null) {
            return Math.min(DEFAULT_CONCURRENCY, imageCount);
        }
        return best.concurrency;
    }

    /** Records one extraction's image-download timing. Failed runs are ignored. */
    void observe(int concurrency, long durationMs, int imageCount, boolean ok) {
        if (!ok || concurrency <= 1 || durationMs <= 0 || imageCount <= 0) {
            return;
        }
        Arm arm = nearestArm(concurrency);
        arm.trials++;
        arm.totalNormalizedMs += Math.round(durationMs * 1000.0 / imageCount);
        arm.lastDurationMs = durationMs;
    }

    private Arm nearestArm(int concurrency) {
        Arm best = arms[0];
        int distance = Math.abs(concurrency - best.concurrency);
        for (int i = 1; i < arms.length; i++) {
            int candidate = Math.abs(concurrency - arms[i].concurrency);
            if (candidate < distance) {
                best = arms[i];
                distance = candidate;
            }
        }
        return best;
    }

    int totalTrials() {
        int total = 0;
        for (Arm arm : arms) {
            total += arm.trials;
        }
        return total;
    }

    Arm[] arms() {
        Arm[] copy = new Arm[arms.length];
        for (int i = 0; i < arms.length; i++) {
            Arm source = arms[i];
            Arm clone = new Arm(source.concurrency);
            clone.trials = source.trials;
            clone.totalNormalizedMs = source.totalNormalizedMs;
            clone.lastDurationMs = source.lastDurationMs;
            copy[i] = clone;
        }
        return copy;
    }

    /** Best estimated arm across all explored arms; used for the settings summary. */
    int preferredConcurrency() {
        Arm best = null;
        for (Arm arm : arms) {
            if (arm.trials == 0) {
                continue;
            }
            if (best == null || arm.meanPerImageMs() < best.meanPerImageMs()) {
                best = arm;
            }
        }
        return best == null ? DEFAULT_CONCURRENCY : best.concurrency;
    }

    /** Average per-image time of the currently preferred arm, or 0 without data. */
    double preferredPerImageMs() {
        Arm best = null;
        for (Arm arm : arms) {
            if (arm.trials == 0) {
                continue;
            }
            if (best == null || arm.meanPerImageMs() < best.meanPerImageMs()) {
                best = arm;
            }
        }
        return best == null ? 0.0 : best.meanPerImageMs();
    }

    String toJson() {
        JSONObject root = new JSONObject();
        JSONArray array = new JSONArray();
        try {
            for (Arm arm : arms) {
                JSONObject item = new JSONObject();
                item.put("c", arm.concurrency);
                item.put("n", arm.trials);
                item.put("t", arm.totalNormalizedMs);
                item.put("last", arm.lastDurationMs);
                array.put(item);
            }
            root.put("arms", array);
        } catch (JSONException ignored) {
            // All fields are primitives; this cannot happen in practice.
        }
        return root.toString();
    }

    static SpeedTuner fromJson(String json) {
        SpeedTuner tuner = new SpeedTuner();
        if (json == null || json.trim().isEmpty()) {
            return tuner;
        }
        try {
            JSONObject root = new JSONObject(json);
            JSONArray array = root.optJSONArray("arms");
            if (array == null) {
                return tuner;
            }
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                int c = item.optInt("c", -1);
                int trials = item.optInt("n", 0);
                long total = item.optLong("t", 0L);
                long last = item.optLong("last", 0L);
                if (c <= 1 || trials < 0 || total < 0) {
                    continue;
                }
                Arm arm = tuner.nearestArm(c);
                if (arm.concurrency == c) {
                    arm.trials = trials;
                    arm.totalNormalizedMs = total;
                    arm.lastDurationMs = Math.max(0L, last);
                }
            }
        } catch (JSONException | RuntimeException ignored) {
            return new SpeedTuner();
        }
        return tuner;
    }
}
