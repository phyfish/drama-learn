package com.fongmi.android.tv.study;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * #6 非模态词卡：placeDictCard 定位数学 + 手机端非模态/原位刷新接线契约（纯 JVM）。
 */
public class MobileNonModalWordCardTest {

    @Test
    public void placementCentersBelowWordAndClampsToHostBounds() {
        // 居中放在词底下方 18px（与网页 left = relX - rect.width/2, top = relY + 18 一致）
        assertArrayEquals(new int[]{50, 318}, WordCardPlacement.place(150, 300, 200, 100, 400, 850, 10, 18));

        // 左边缘：不越过 pad=10
        assertArrayEquals(new int[]{10, 118}, WordCardPlacement.place(5, 100, 200, 100, 400, 850, 10, 18));

        // 右边缘：不越过 hostW - cardW - pad = 400 - 200 - 10 = 190
        assertArrayEquals(new int[]{190, 118}, WordCardPlacement.place(395, 100, 200, 100, 400, 850, 10, 18));

        // 底部溢出：夹在 hostH - cardH - pad = 850 - 300 - 10 = 540
        assertArrayEquals(new int[]{50, 540}, WordCardPlacement.place(150, 800, 200, 300, 400, 850, 10, 18));

        // 顶部极端坐标：夹在 pad=10
        assertArrayEquals(new int[]{10, 10}, WordCardPlacement.place(0, -500, 200, 100, 400, 850, 10, 18));

        // 超窄宿主 / 卡片比宿主还宽或高：仍给非负合理坐标不崩
        int[] tiny = WordCardPlacement.place(50, 50, 500, 600, 200, 180, 10, 18);
        assertTrue(tiny[0] >= 0 && tiny[1] >= 0);
        assertTrue(tiny[0] <= 10 && tiny[1] <= 10);

        // 横屏矮窗口（如 850x400）
        int[] land = WordCardPlacement.place(700, 360, 420, 200, 850, 400, 10, 18);
        assertArrayEquals(new int[]{420, 190}, land);
    }

    @Test
    public void bridgeAddsPassiveAnchoredOverloadsWithoutBreakingOldHandler() throws Exception {
        String bridge = read("app/src/main/java/com/fongmi/android/tv/study/WordLookupBridge.java");
        assertTrue(bridge.contains("public interface Handler"));
        assertTrue(bridge.contains("void show(Activity activity, String word, Runnable onDismiss);"));
        assertTrue(bridge.contains("public static void setHandler(Handler h)"));
        assertTrue(bridge.contains("public static boolean show(Context context, String word, Runnable onDismiss) {"));
        assertTrue(bridge.contains("public interface AnchoredHandler"));
        assertTrue(bridge.contains("public static boolean show(Context context, String word, Runnable onDismiss, float anchorX, float anchorY)"));
        assertTrue(bridge.contains("public static boolean show(Context context, String word, Runnable onDismiss, android.view.View anchorView)"));
        // 未注册 AnchoredHandler 时回落原 Handler
        assertTrue(bridge.contains("if (ah == null) return show(context, word, onDismiss);"));

        String panel = read("app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java");
        assertTrue(panel.contains("}, view);"));
        // leanback 源集已移除：点词查词只在手机端生效
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    @Test
    public void mobileWordCardSupportsNonModalAnchoredAndInPlaceRefresh() throws Exception {
        String card = read("app/src/mobile/java/com/fongmi/android/tv/ui/dialog/WordCardDialog.java");
        assertTrue(card.contains("WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL"));
        assertTrue(card.contains("window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)"));
        assertTrue(card.contains("Gravity.TOP | Gravity.START"));
        assertTrue(card.contains("MotionEvent.ACTION_OUTSIDE"));
        assertTrue(card.contains("uiHandler.postDelayed(outsideDismissTask, 100L)"));
        assertTrue(card.contains("public void showAnchored(String targetWord, float rawX, float rawY, Runnable extraOnDismiss)"));
        assertTrue(card.contains("if (!dialog.isShowing()) {"));
        assertTrue(card.contains("WordCardPlacement.place(anchorX, anchorY"));
        // 已打开时不再走 dismiss+show 闪断，token 作废旧联网回调仍在
        assertTrue(card.contains("if (myToken != token || !dialog.isShowing()) return;"));
        // 外部点击关闭延迟防抖、加入单词集子弹窗期间挂起外部关闭
        assertTrue(card.contains("suppressOutsideDismiss = true;"));
        assertTrue(card.contains("picker.setOnDismissCallback"));
        assertTrue(card.contains("dismissWithoutCallbacks()"));

        String video = read("app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
        assertTrue(video.contains("WordLookupBridge.setAnchoredHandler((activity, word, onDismiss, anchorX, anchorY) -> showStudyWordCard(word, onDismiss, anchorX, anchorY));"));
        assertTrue(video.contains("mStudyWordCard.showAnchored(word, anchorX, anchorY, onDismiss);"));
        assertTrue(video.contains("mStudyWordCard.dismissWithoutCallbacks();"));
        assertFalse(video.contains("if (mOverlayWordCardShowing || isLock()"));

        // leanback 源集已移除：不再存在旧 flavor 的词卡实现
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    private static String read(String path) throws Exception {
        Path p = Paths.get(path);
        if (!Files.exists(p)) p = Paths.get(path.replaceFirst("^app/", ""));
        if (!Files.exists(p)) p = Path.of("..").resolve(path).normalize();
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }
}
