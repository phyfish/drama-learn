package com.fongmi.android.tv.ui.dialog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;

import androidx.fragment.app.FragmentActivity;

import com.fongmi.android.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = MobileNonModalWordCardDialogTest.TestApp.class, qualifiers = "w400dp-h850dp-port-mdpi")
public class MobileNonModalWordCardDialogTest {

    public static class TestApp extends com.fongmi.android.tv.App {
        @Override
        public void onCreate() {
        }
    }

    @Test
    public void anchoredCardIsNonModalAndRefreshesInPlaceBeforeFiringCallbacksOnce() {
        try (var host = Robolectric.buildActivity(FragmentActivity.class)) {
            FragmentActivity activity = host.get();
            activity.setTheme(R.style.Theme_App);
            host.setup();

            AtomicInteger cb1 = new AtomicInteger();
            AtomicInteger cb2 = new AtomicInteger();
            WordCardDialog card = new WordCardDialog(activity, "boat", null, null);

            card.showAnchored("boat", 100f, 200f, cb1::incrementAndGet);
            Dialog rawDialog = ShadowDialog.getLatestDialog();
            assertNotNull(rawDialog);
            assertTrue(card.isShowing());
            Window window = rawDialog.getWindow();
            assertNotNull(window);

            int flags = window.getAttributes().flags;
            assertTrue("non-modal flag set", (flags & WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL) != 0);
            assertTrue("no dim behind", (flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) == 0);
            assertEquals(Gravity.TOP | Gravity.START, window.getAttributes().gravity);
            assertFalse(rawDialog.getWindow().getContext() == null);

            int firstX = window.getAttributes().x;
            int firstY = window.getAttributes().y;
            assertTrue("left stays inside screen", firstX >= 0);
            assertTrue("top is below word or clamped in screen", firstY >= 10);

            // 已打开时点第二个词：同一 Dialog 实例原位刷新，不 dismiss 也不重新 show
            card.showAnchored("boat", 280f, 520f, cb2::incrementAndGet);
            assertSame(rawDialog, ShadowDialog.getLatestDialog());
            assertTrue(card.isShowing());
            int secondX = window.getAttributes().x;
            int secondY = window.getAttributes().y;
            assertTrue("anchor X moves card horizontally", secondX != firstX);
            assertTrue("anchor Y moves card vertically", secondY > firstY);
            assertTrue("top stays inside 850dp host", secondY + window.getAttributes().height <= 850);

            // 真正关闭时：两次传入的 onDismiss 各执行一次，不重复、不遗漏
            card.dismiss();
            ShadowLooper.runUiThreadTasks();
            assertFalse(card.isShowing());
            assertEquals(1, cb1.get());
            assertEquals(1, cb2.get());

            // 宿主销毁式静默关闭不触发回调
            AtomicInteger cb3 = new AtomicInteger();
            card.showAnchored("boat", 120f, 240f, cb3::incrementAndGet);
            card.dismissWithoutCallbacks();
            ShadowLooper.runUiThreadTasks();
            assertEquals(0, cb3.get());
        }
    }
}
