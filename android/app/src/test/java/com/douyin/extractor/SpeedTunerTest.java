package com.douyin.extractor;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 5.0 本地迭代训练：从历史耗时里学习最优图片下载并发数。 */
public class SpeedTunerTest {

    @Test
    public void defaultStartsFromFourAndCapsAtImageCount() {
        SpeedTuner tuner = new SpeedTuner();
        assertEquals(1, tuner.chooseConcurrency(1));
        assertEquals(2, tuner.chooseConcurrency(2));
        assertEquals(4, tuner.chooseConcurrency(4));
        assertEquals(4, tuner.chooseConcurrency(9));
        assertEquals(0, tuner.totalTrials());
    }

    @Test
    public void exploresEveryArmBeforeExploiting() {
        SpeedTuner tuner = new SpeedTuner();
        int first = tuner.chooseConcurrency(6);
        assertEquals(4, first);
        tuner.observe(first, 900, 6, true);
        int second = tuner.chooseConcurrency(6);
        tuner.observe(second, 600, 6, true);
        int third = tuner.chooseConcurrency(6);
        tuner.observe(third, 1300, 6, true);
        assertEquals(3, tuner.totalTrials());
        assertEquals("三个臂都应被探索一次", 3, distinct(first, second, third));
    }

    @Test
    public void convergesToFastestConcurrencyFromIterativeExtractionData() {
        SpeedTuner tuner = new SpeedTuner();
        long[] latencies = new long[30];
        for (int run = 0; run < latencies.length; run++) {
            int c = tuner.chooseConcurrency(6);
                // Simulated device/network: wall time drops as concurrency grows.
            long perImage = c == 2 ? 800 : c == 4 ? 400 : 150;
            long duration = perImage * 6L + (run % 3) * 10L;
            tuner.observe(c, duration, 6, true);
            latencies[run] = duration;
        }
        assertEquals("训练后应稳定选择并发 6", 6, tuner.chooseConcurrency(6));
        double early = 0;
        for (int i = 0; i < 3; i++) {
            early += latencies[i];
        }
        early /= 3.0;
        double late = 0;
        for (int i = 20; i < 30; i++) {
            late += latencies[i];
        }
        late /= 10.0;
        assertTrue("迭代训练后平均耗时应明显下降: " + early + " -> " + late, late < early * 0.6);
        assertTrue(tuner.preferredPerImageMs() > 0);
        assertEquals(6, tuner.preferredConcurrency());
    }

    @Test
    public void smallWorksRespectImageCountCap() {
        SpeedTuner tuner = new SpeedTuner();
        for (int i = 0; i < 6; i++) {
            tuner.observe(2, 600, 6, true);
            tuner.observe(4, 800, 6, true);
            tuner.observe(6, 500, 6, true);
        }
        assertEquals(2, tuner.chooseConcurrency(2));
        int forFour = tuner.chooseConcurrency(4);
        assertTrue("4 张图不应选择并发 6: " + forFour, forFour == 2 || forFour == 4);
        assertEquals(6, tuner.chooseConcurrency(6));
    }

    @Test
    public void ignoresFailedOrInvalidObservations() {
        SpeedTuner tuner = new SpeedTuner();
        tuner.observe(6, 100, 4, false);
        tuner.observe(1, 100, 4, true);
        tuner.observe(4, 0, 4, true);
        tuner.observe(4, -5, 4, true);
        tuner.observe(6, 100, 0, true);
        assertEquals(0, tuner.totalTrials());
    }

    @Test
    public void normalisesDurationByImageCount() {
        SpeedTuner tuner = new SpeedTuner();
        tuner.observe(4, 400, 2, true);
        tuner.observe(6, 300, 6, true);
        assertEquals(50.0, tuner.preferredPerImageMs(), 0.01);
        assertEquals(6, tuner.preferredConcurrency());
    }

    @Test
    public void jsonRoundTripAndCorruptInput() {
        SpeedTuner tuner = new SpeedTuner();
        tuner.observe(4, 800, 4, true);
        tuner.observe(6, 600, 6, true);
        SpeedTuner restored = SpeedTuner.fromJson(tuner.toJson());
        assertEquals(2, restored.totalTrials());
        assertEquals(tuner.chooseConcurrency(6), restored.chooseConcurrency(6));
        assertEquals(800, restored.arms()[1].lastDurationMs);
        assertEquals(0, SpeedTuner.fromJson(null).totalTrials());
        assertEquals(0, SpeedTuner.fromJson("not json").totalTrials());
        assertEquals(0, SpeedTuner.fromJson("{\"arms\":[{\"c\":99,\"n\":-1}]}").totalTrials());
        assertFalse(SpeedTuner.fromJson("[]").totalTrials() > 0);
    }

    @Test
    public void armsSnapshotIsDefensiveCopy() {
        SpeedTuner tuner = new SpeedTuner();
        tuner.observe(4, 500, 5, true);
        SpeedTuner.Arm[] copy = tuner.arms();
        copy[1].trials = 99;
        assertEquals(1, tuner.totalTrials());
    }

    private static int distinct(int a, int b, int c) {
        int count = 1;
        if (b != a) {
            count++;
        }
        if (c != a && c != b) {
            count++;
        }
        return count;
    }
}
