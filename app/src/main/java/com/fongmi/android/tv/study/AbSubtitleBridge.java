package com.fongmi.android.tv.study;

/**
 * 生词本页「AB 片段单词」读取当前播放器字幕的桥（与 WordTrainBridge 同模式）：
 * 纯 Java 接口，移动端在播放页注册实现（弱引用 Activity/PlayerManager），leanback 未注册时不可用。
 * 不依赖打开字幕面板即可触发后台字幕加载，结果写入 AbWordStore 缓存。
 */
public final class AbSubtitleBridge {

    /** 当前字幕轨道状态：tag 为缓存 key（无可用外挂字幕时为空串），offsetMs 为当前字幕偏移。 */
    public static final class State {
        public final String tag;
        public final long offsetMs;

        public State(String tag, long offsetMs) {
            this.tag = tag == null ? "" : tag;
            this.offsetMs = offsetMs;
        }
    }

    public interface Provider {
        /** 主线程同步调用，轻量返回当前字幕缓存 tag 与字幕偏移。 */
        State currentState();

        /** 异步确保当前字幕行写入 AbWordStore 后，在主线程调用 onDone（无参数、不可为 null）。 */
        void requestRows(Runnable onDone);
    }

    private static volatile Provider provider;

    private AbSubtitleBridge() {
    }

    public static void setProvider(Provider next) {
        provider = next;
    }

    /** 仅当当前注册的还是 expected 时才清除，避免旧 Activity 的 onDestroy 误清新 Activity 的桥。 */
    public static void clearIfCurrent(Provider expected) {
        if (expected != null && provider == expected) provider = null;
    }

    public static boolean isAvailable() {
        return provider != null;
    }

    public static State currentState() {
        Provider p = provider;
        if (p == null) return new State("", 0L);
        try {
            State s = p.currentState();
            return s != null ? s : new State("", 0L);
        } catch (Throwable t) {
            return new State("", 0L);
        }
    }

    /** @return true 表示已由 provider 受理异步读取（稍后在主线程回调 onDone）；false 表示无可用 provider 或异常（未回调 onDone，由调用方兜底）。 */
    public static boolean requestRows(Runnable onDone) {
        final Runnable done = onDone != null ? onDone : () -> { };
        Provider p = provider;
        if (p == null) return false;
        try {
            p.requestRows(done);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
