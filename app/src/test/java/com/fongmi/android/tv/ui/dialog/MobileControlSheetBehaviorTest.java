package com.fongmi.android.tv.ui.dialog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.fragment.app.FragmentActivity;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = MobileControlSheetBehaviorTest.TestApp.class, qualifiers = "w400dp-h850dp-port-mdpi")
public class MobileControlSheetBehaviorTest {

    public static class TestApp extends App {
        @Override
        public void onCreate() {
        }
    }

    /** 与 mobile ControlDialog.setSheetHeight 完全相同的 BottomSheet 配置（不改 gravity、无手动 offset）。 */
    private static void applyNativeFixedSheet(FrameLayout sheet, int preferredHeight) {
        ViewGroup.LayoutParams raw = sheet.getLayoutParams();
        ViewGroup.MarginLayoutParams margins = raw instanceof ViewGroup.MarginLayoutParams mlp ? mlp : null;
        int marginV = margins != null ? margins.topMargin + margins.bottomMargin : 0;
        int height = Math.max(1, preferredHeight);
        if (sheet.getParent() instanceof View parent && parent.getHeight() > 0) {
            height = Math.max(1, Math.min(height, parent.getHeight() - marginV));
        }
        raw.height = height;
        sheet.setLayoutParams(raw);
        BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
        behavior.setFitToContents(true);
        behavior.setMaxHeight(height);
        behavior.setPeekHeight(height);
        behavior.setSkipCollapsed(true);
        behavior.setDraggable(false);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    @Test
    public void fixedSheetStartsOffBottomAndSettlesBottomAlignedAcrossOrientations() {
        int[][] cases = {{400, 850, 500}, {850, 400, 260}, {400, 220, 220}, {400, 850, 500}};
        for (int[] c : cases) {
            try (var host = Robolectric.buildActivity(FragmentActivity.class)) {
                FragmentActivity activity = host.get();
                activity.setTheme(R.style.Theme_App);
                host.setup();
                BottomSheetDialog dialog = new BottomSheetDialog(activity);
                dialog.setContentView(new FrameLayout(activity));
                dialog.setOnShowListener(d -> {
                    FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
                    applyNativeFixedSheet(sheet, c[2]);
                });
                dialog.show();
                FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
                layoutParentOnce(sheet, c[0], c[1]);

                // 入场起点在展开终点之下（从下往上滑出，而不是提前贴死在终点再跳变）
                int startTop = sheet.getTop();
                int expectedH = Math.min(c[2], c[1]);
                assertTrue("sheet must start at or below expanded top, startTop=" + startTop, startTop >= c[1] - expectedH);

                ShadowLooper.idleMainLooper(1000);
                int measuredParentH = ((View) sheet.getParent()).getHeight();
                assertEquals(expectedH, sheet.getHeight());
                assertEquals("expanded bottom must align to measured parent bottom", measuredParentH, sheet.getBottom());
                assertEquals(measuredParentH - expectedH, sheet.getTop());
                assertEquals(BottomSheetBehavior.STATE_EXPANDED, BottomSheetBehavior.from(sheet).getState());

                // 容器尺寸变化（如旋转/分屏）后仍按实测父容器底部对齐，不依赖手动 post offset
                layoutParentOnce(sheet, c[0], c[1]);
                assertEquals(expectedH, sheet.getHeight());
                assertEquals(c[1], sheet.getBottom());
                assertEquals(c[1] - expectedH, sheet.getTop());
                ShadowLooper.runUiThreadTasks();
                assertEquals("posted tasks must not cause a second jump", c[1], sheet.getBottom());
                dialog.dismiss();
            }
        }
    }

    @Test
    public void sheetHonorsFixedHeightWithoutPostOffset() {
        try (var host = Robolectric.buildActivity(FragmentActivity.class)) {
            FragmentActivity activity = host.get();
            activity.setTheme(R.style.Theme_App);
            host.setup();
            BottomSheetDialog dialog = new BottomSheetDialog(activity);
            dialog.setContentView(new FrameLayout(activity));
            dialog.setOnShowListener(d -> {
                FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
                applyNativeFixedSheet(sheet, 400);
            });
            dialog.show();
            FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            ShadowLooper.idleMainLooper(1000);
            int parentH = ((View) sheet.getParent()).getHeight();
            assertEquals(400, sheet.getHeight());
            assertEquals(parentH, sheet.getBottom());
            assertEquals(parentH - 400, sheet.getTop());
            dialog.dismiss();
        }
    }

    private static void layoutParentOnce(FrameLayout sheet, int width, int height) {
        View parent = (View) sheet.getParent();
        parent.forceLayout();
        sheet.forceLayout();
        parent.measure(makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY), makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, width, height);
    }

    private static int makeMeasureSpec(int size, int mode) {
        return View.MeasureSpec.makeMeasureSpec(size, mode);
    }
}
