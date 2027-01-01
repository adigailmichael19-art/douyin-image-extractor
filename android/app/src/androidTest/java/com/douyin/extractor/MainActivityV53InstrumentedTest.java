package com.douyin.extractor;

import android.graphics.Rect;
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;

/**
 * On-device regression tests for 5.3: the primary extract action must stay
 * pinned above the floating glass dock (5.2 placed the action bar underneath
 * the dock, hiding the button and bleeding its bright surface into the blur),
 * and the dock backdrop must sample a border around itself before blurring.
 */
public class MainActivityV53InstrumentedTest extends MainActivityTestBase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        UpdateController.apiUrlOverride = null;
        onMain(() -> {
            if (activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        waitUntil(() -> activity.findViewById(R.id.panel_extract).getAlpha() == 1f, 5000);
    }

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
        getInstrumentation().waitForIdleSync();
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private int[] locationOf(int id) {
        int[] location = new int[2];
        activity.findViewById(id).getLocationOnScreen(location);
        return location;
    }

    public void testExtractButtonIsFullyVisibleAboveBottomDock() {
        getInstrumentation().waitForIdleSync();
        final View button = activity.findViewById(R.id.extract_button);
        final View dock = activity.findViewById(R.id.bottom_dock);
        assertTrue("开始提取按钮应显示", button.isShown());
        assertEquals(View.VISIBLE, button.getVisibility());
        assertEquals(View.VISIBLE, visibility(R.id.bottom_dock));
        assertTrue("开始提取按钮应有可点击尺寸", button.getWidth() > 0 && button.getHeight() > 0);
        assertEquals("开始提取", ((Button) button).getText().toString());

        int[] buttonLoc = locationOf(R.id.extract_button);
        int[] dockLoc = locationOf(R.id.bottom_dock);
        int buttonBottom = buttonLoc[1] + button.getHeight();
        int buttonTop = buttonLoc[1];
        assertTrue("按钮顶部不应超出屏幕: " + buttonTop, buttonTop >= 0);
        assertTrue("开始提取按钮不应被底部导航坞遮挡或压住: buttonBottom="
                        + buttonBottom + " dockTop=" + dockLoc[1],
                buttonBottom <= dockLoc[1] - dp(4));
        assertTrue("按钮应与导航坞保持呼吸间距: buttonBottom=" + buttonBottom
                        + " dockTop=" + dockLoc[1],
                dockLoc[1] - buttonBottom >= dp(8));

        Rect visible = new Rect();
        assertTrue("开始提取按钮应完整落在窗口可见区域内", button.getGlobalVisibleRect(visible));
        assertEquals("按钮宽度应完整可见", button.getWidth(), visible.width());
        assertEquals("按钮高度应完整可见", button.getHeight(), visible.height());
        assertTrue("按钮应在导航坞上方完整显示", visible.bottom <= dockLoc[1]);
    }

    public void testExtractButtonStaysAboveDockAfterScrollingToBottom() {
        final ScrollView scroll = activity.findViewById(R.id.extract_scroll);
        assertNotNull(scroll);
        onMain(() -> scroll.fullScroll(View.FOCUS_DOWN));
        getInstrumentation().waitForIdleSync();
        assertTrue("提取页内容应可滚动", scroll.getScrollY() > 0);

        final View button = activity.findViewById(R.id.extract_button);
        int[] buttonLoc = locationOf(R.id.extract_button);
        int[] dockLoc = locationOf(R.id.bottom_dock);
        int buttonBottom = buttonLoc[1] + button.getHeight();
        assertTrue("滚动到底部后开始提取按钮仍完整可见", button.isShown());
        assertTrue("滚动后开始提取按钮仍应位于导航坞上方: buttonBottom="
                        + buttonBottom + " dockTop=" + dockLoc[1],
                buttonBottom <= dockLoc[1] - dp(4));
        assertTrue("滚动后按钮不应移出屏幕顶部", buttonLoc[1] >= 0);
    }

    public void testDockBlurSamplesExpandedBorderForCleanEdges() {
        final View dock = activity.findViewById(R.id.bottom_dock);
        final BlurBackdropView blur = activity.tools().dockBlur();
        assertTrue("底部导航坞应完成背景采样",
                waitUntil(() -> blur.hasSnapshot(), 5000));
        float density = activity.getResources().getDisplayMetrics().density;
        int radiusPx = Math.round(18f * density);
        int minSnapshotHeight = Math.max(1,
                Math.round((dock.getHeight() + 2 * radiusPx) / 4f) - 1);
        int minSnapshotWidth = Math.max(1,
                Math.round((dock.getWidth() + 2 * radiusPx) / 4f) - 1);
        assertTrue("模糊快照应包含按钮外扩的采样边缘: h=" + blur.snapshotHeight()
                        + " expected>=" + minSnapshotHeight,
                blur.snapshotHeight() >= minSnapshotHeight);
        assertTrue("模糊快照应包含按钮外扩的采样边缘: w=" + blur.snapshotWidth()
                        + " expected>=" + minSnapshotWidth,
                blur.snapshotWidth() >= minSnapshotWidth);
        assertTrue("模糊统一使用带外扩采样的 StackBlur", blur.usedStackBlur());

        // 快照包含外扩边缘，但绘制时只裁切中间区域，因此视图尺寸本身不变。
        assertEquals(0, blur.getLeft());
        assertTrue(blur.getWidth() >= dock.getWidth());
        assertTrue(blur.getHeight() >= dock.getHeight());
    }
}
