package com.fongmi.android.tv.study;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;

import java.util.List;

/**
 * 训练入口桥：字幕面板（main 源集，移动端 / leanback 共用）点击「片段单词」时通过它打开 AB 选词弹窗并启动训练，
 * 由移动端注册具体实现；leanback 未注册时不做处理。
 */
public final class WordTrainBridge {

    public interface Handler {
        void showAbWordPicker(Activity activity, List<AbWordPolicy.Item> items, String rangeLabel);

        void startScopedTraining(Activity activity, List<String> words, String scopeLabel);
    }

    private static volatile Handler handler;

    private WordTrainBridge() {
    }

    public static void setHandler(Handler h) {
        handler = h;
    }

    public static boolean isAvailable() {
        return handler != null;
    }

    public static boolean showAbWordPicker(Context context, List<AbWordPolicy.Item> items, String rangeLabel) {
        Handler h = handler;
        if (h == null || items == null || items.isEmpty()) return false;
        Activity activity = findActivity(context);
        if (activity == null || activity.isFinishing()) return false;
        h.showAbWordPicker(activity, items, rangeLabel);
        return true;
    }

    public static boolean startScopedTraining(Context context, List<String> words, String scopeLabel) {
        Handler h = handler;
        if (h == null || words == null || words.isEmpty()) return false;
        Activity activity = findActivity(context);
        if (activity == null || activity.isFinishing()) return false;
        h.startScopedTraining(activity, words, scopeLabel);
        return true;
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
