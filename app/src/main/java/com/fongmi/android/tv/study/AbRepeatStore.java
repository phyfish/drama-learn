package com.fongmi.android.tv.study;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * AB 复读会话内共享状态（与网页 state.abA / state.abB 一致：进程内存态，不跨启动持久化，换集清空）。
 * <p>
 * 播放页、字幕弹窗与学习分屏内嵌面板共享同一个实例，使 A/B 改动在多处界面即时同步。
 */
public final class AbRepeatStore {

    private static final AbRepeatStore INSTANCE = new AbRepeatStore();

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private Long a;
    private Long b;

    public AbRepeatStore() {
    }

    public static AbRepeatStore shared() {
        return INSTANCE;
    }

    public synchronized Long a() {
        return a;
    }

    public synchronized Long b() {
        return b;
    }

    public synchronized boolean hasA() {
        return a != null;
    }

    public synchronized boolean hasRange() {
        return a != null && b != null;
    }

    /** 应用一次状态决策；若 A/B 值发生变化则通知监听者。返回是否发生变化。 */
    public boolean apply(AbRepeatPolicy.Decision decision) {
        if (decision == null) return false;
        boolean changed;
        synchronized (this) {
            changed = decision.stateChangedFrom(a, b);
            a = decision.a;
            b = decision.b;
        }
        if (changed) notifyListeners();
        return changed;
    }

    /** 直接清空 A/B（用于换集自动清理，不弹 toast）。 */
    public boolean clearQuietly() {
        return apply(AbRepeatPolicy.clear(a(), b()));
    }

    public void addChangeListener(Runnable listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    public void removeChangeListener(Runnable listener) {
        if (listener != null) listeners.remove(listener);
    }

    private void notifyListeners() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
                // 单个界面回调异常不影响其它监听者
            }
        }
    }

    @Override
    public String toString() {
        return "AbRepeatStore{a=" + Objects.toString(a(), "-") + ", b=" + Objects.toString(b(), "-") + "}";
    }
}
