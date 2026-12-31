package com.fongmi.android.tv.study;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;

/**
 * 查词入口桥：字幕面板（main 源集，移动端 / leanback 共用）点击单词时通过它弹出词条卡片，
 * 由移动端（{@code VideoActivity}）注册具体实现；leanback 未注册时点击单词不做处理。
 */
public final class WordLookupBridge {

    public interface Handler {
        void show(Activity activity, String word, Runnable onDismiss);
    }

    /** 被动可选扩展：带被点单词屏幕锚点的查词回调（anchorX 为中心 X、anchorY 为词底部 Y，屏幕像素）。 */
    public interface AnchoredHandler {
        void show(Activity activity, String word, Runnable onDismiss, float anchorX, float anchorY);
    }

    private static volatile Handler handler;
    private static volatile AnchoredHandler anchoredHandler;

    private WordLookupBridge() {
    }

    public static void setHandler(Handler h) {
        handler = h;
    }

    public static boolean isAvailable() {
        return handler != null;
    }

    /**
     * 弹出词条卡片。
     *
     * @param onDismiss 卡片关闭后的回调（用于恢复查词前的播放状态），可为 null
     * @return 是否成功打开（未注册实现或找不到 Activity 时返回 false）
     */
    public static boolean show(Context context, String word, Runnable onDismiss) {
        Handler h = handler;
        if (h == null || word == null || word.isEmpty()) return false;
        Activity activity = findActivity(context);
        if (activity == null || activity.isFinishing()) return false;
        h.show(activity, word, onDismiss);
        return true;
    }

    public static void setAnchoredHandler(AnchoredHandler h) {
        anchoredHandler = h;
    }

    /** 被动重载：未注册 AnchoredHandler 时回落到原 Handler 居中弹卡逻辑。 */
    public static boolean show(Context context, String word, Runnable onDismiss, float anchorX, float anchorY) {
        AnchoredHandler ah = anchoredHandler;
        if (ah == null) return show(context, word, onDismiss);
        if (word == null || word.isEmpty()) return false;
        Activity activity = findActivity(context);
        if (activity == null || activity.isFinishing()) return false;
        ah.show(activity, word, onDismiss, anchorX, anchorY);
        return true;
    }

    /** 被动重载：从被点击的单词所在 View 提取屏幕锚点（中心 X、底部 Y）。 */
    public static boolean show(Context context, String word, Runnable onDismiss, android.view.View anchorView) {
        if (anchorView == null) return show(context, word, onDismiss);
        int[] loc = new int[2];
        anchorView.getLocationOnScreen(loc);
        float anchorX = loc[0] + anchorView.getWidth() / 2f;
        float anchorY = loc[1] + anchorView.getHeight();
        return show(context, word, onDismiss, anchorX, anchorY);
    }

    private static Activity findActivity(Context context) {
        Context ctx = context;
        while (ctx instanceof ContextWrapper) {
            if (ctx instanceof Activity) return (Activity) ctx;
            ctx = ((ContextWrapper) ctx).getBaseContext();
            if (ctx == null) break;
        }
        return null;
    }
}
