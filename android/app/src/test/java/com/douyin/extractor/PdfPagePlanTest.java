package com.douyin.extractor;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PdfPagePlanTest {

    @Test
    public void startsWithOriginalPagesInOrder() {
        PdfPagePlan plan = new PdfPagePlan(3);
        assertEquals(3, plan.size());
        assertEquals(3, plan.originalCount());
        for (int i = 0; i < 3; i++) {
            assertEquals(i, plan.get(i).pageIndex);
            assertEquals(0, plan.get(i).rotation);
        }
        assertFalse(plan.isEmpty());
    }

    @Test
    public void rotatesClockwiseAndCounterClockwiseWithWrap() {
        PdfPagePlan plan = new PdfPagePlan(2);
        plan.rotate(0, 1);
        assertEquals(1, plan.get(0).rotation);
        plan.rotate(0, 1);
        plan.rotate(0, 1);
        assertEquals(3, plan.get(0).rotation);
        plan.rotate(0, 1);
        assertEquals(0, plan.get(0).rotation);
        plan.rotate(0, -1);
        assertEquals(3, plan.get(0).rotation);
    }

    @Test
    public void movesPagesUpAndDownWithinBounds() {
        PdfPagePlan plan = new PdfPagePlan(3);
        assertFalse(plan.moveUp(0));
        assertTrue(plan.moveDown(0));
        assertEquals(1, plan.get(0).pageIndex);
        assertEquals(0, plan.get(1).pageIndex);
        assertTrue(plan.moveUp(1));
        assertEquals(0, plan.get(0).pageIndex);
        assertFalse(plan.moveDown(2));
    }

    @Test
    public void removesPagesAndKeepsOthers() {
        PdfPagePlan plan = new PdfPagePlan(4);
        plan.rotate(2, 1);
        PdfPagePlan.Item removed = plan.remove(1);
        assertNotNull(removed);
        assertEquals(1, removed.pageIndex);
        assertEquals(3, plan.size());
        assertEquals(2, plan.get(1).pageIndex);
        assertEquals(1, plan.get(1).rotation);
        assertEquals(null, plan.remove(9));
        assertEquals(null, plan.remove(-1));
    }

    @Test
    public void snapshotIsIndependentCopy() {
        PdfPagePlan plan = new PdfPagePlan(2);
        plan.rotate(1, 1);
        List<PdfPagePlan.Item> snapshot = plan.snapshot();
        plan.rotate(1, 1);
        plan.remove(0);
        assertEquals(2, snapshot.size());
        assertEquals(1, snapshot.get(1).rotation);
        assertEquals(0, snapshot.get(0).pageIndex);
    }

    @Test
    public void rotationLabelsUseDegrees() {
        assertEquals("0°", PdfPagePlan.rotationLabel(0));
        assertEquals("90°", PdfPagePlan.rotationLabel(1));
        assertEquals("180°", PdfPagePlan.rotationLabel(2));
        assertEquals("270°", PdfPagePlan.rotationLabel(-1));
        assertEquals("0°", PdfPagePlan.rotationLabel(4));
    }

    @Test
    public void emptyPlanIsReported() {
        PdfPagePlan plan = new PdfPagePlan(0);
        assertTrue(plan.isEmpty());
        assertEquals(0, plan.size());
    }
}
