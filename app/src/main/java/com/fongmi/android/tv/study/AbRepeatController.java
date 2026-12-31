package com.fongmi.android.tv.study;

import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 连接 {@link AbRepeatStore} 与 {@link PlayerManager} 的 AB 复读运行时驱动：
 * 执行 A/B 设置后的跳转与自动播放、循环到 B 点跳回 A（含保护窗）、换集自动清空，并统一弹出状态 Toast。
 */
public final class AbRepeatController {

    private static final long TICK_INTERVAL_MS = 120L;
    private static final AbRepeatController INSTANCE = new AbRepeatController();

    private final AbRepeatStore store = AbRepeatStore.shared();
    private final List<Runnable> uiListeners = new CopyOnWriteArrayList<>();
    private final Runnable tickRunnable = this::onTick;

    private PlayerManager player;
    private boolean tickScheduled;
    private long guardUntilElapsed;
    private String lastMediaKey;

    private AbRepeatController() {
        store.addChangeListener(this::ensureTickForStoreState);
    }

    public static AbRepeatController shared() {
        return INSTANCE;
    }

    public AbRepeatStore store() {
        return store;
    }

    /** 绑定当前播放页的 PlayerManager，并注册动作栏按钮刷新回调（可重复调用）。 */
    public void attach(@Nullable PlayerManager manager, @Nullable Runnable uiSync) {
        if (uiSync != null && !uiListeners.contains(uiSync)) uiListeners.add(uiSync);
        if (manager != null) {
            this.player = manager;
            this.lastMediaKey = currentMediaKey(manager);
        }
        ensureTickForStoreState();
        notifyUi();
    }

    public void attach(@Nullable PlayerManager manager) {
        attach(manager, null);
    }

    /** 仅解除指定 UI 回调；循环本身只要播放器还活着就继续生效（关闭面板/弹窗不中断复读）。 */
    public void detachUi(@Nullable Runnable uiSync) {
        if (uiSync != null) uiListeners.remove(uiSync);
    }

    /** 字幕行右侧点击「A」。 */
    public void setLoopA(@Nullable PlayerManager manager, long rowStartMs, int rowNumber) {
        if (manager != null) this.player = manager;
        execute(manager != null ? manager : player, AbRepeatPolicy.setA(store.a(), store.b(), rowStartMs, rowNumber));
    }

    /** 字幕行右侧点击「B」。 */
    public void setLoopB(@Nullable PlayerManager manager, long rowEndMs, int rowNumber) {
        if (manager != null) this.player = manager;
        execute(manager != null ? manager : player, AbRepeatPolicy.setB(store.a(), store.b(), rowEndMs, rowNumber));
    }

    /** 动作栏按钮：未设 A 设 A → 已设 A 设 B → 循环中取消复读。 */
    public void onActionButton(@Nullable PlayerManager manager) {
        PlayerManager p = manager != null ? manager : player;
        if (p != null) this.player = p;
        long currentCueMs = p != null
                ? AbRepeatPolicy.cuePosition(p.getPosition(), p.getTextOffsetMs())
                : 0L;
        execute(p, AbRepeatPolicy.onActionButton(store.a(), store.b(), currentCueMs));
    }

    public void clear(@Nullable PlayerManager manager) {
        execute(manager != null ? manager : player, AbRepeatPolicy.clear(store.a(), store.b()));
    }

    private void execute(@Nullable PlayerManager p, AbRepeatPolicy.Decision d) {
        store.apply(d);
        if (d.seekToA && d.a != null) {
            if (!canSeek(p)) {
                store.clearQuietly();
                Notify.show(R.string.player_study_ab_seek_unsupported);
                notifyUi();
                return;
            }
            seekToA(p, d.a);
            if (d.autoPlay && !p.isPlaying()) p.play();
        }
        ensureTickForStoreState();
        showToast(p, d);
        notifyUi();
    }

    private void seekToA(PlayerManager p, long aMs) {
        guardUntilElapsed = SystemClock.elapsedRealtime() + AbRepeatPolicy.GUARD_START_MS;
        p.seekTo(AbRepeatPolicy.seekPositionFor(aMs, p.getTextOffsetMs(), p.getDuration()));
    }

    private boolean canSeek(@Nullable PlayerManager p) {
        if (p == null || p.isReleased()) return false;
        androidx.media3.common.Player nativePlayer = p.getPlayer();
        return nativePlayer != null
                && nativePlayer.isCommandAvailable(androidx.media3.common.Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                && nativePlayer.isCurrentMediaItemSeekable();
    }

    private void onTick() {
        tickScheduled = false;
        PlayerManager p = player;
        if (p == null || p.isReleased()) return;

        String mediaKey = currentMediaKey(p);
        if (mediaKey != null && lastMediaKey != null && !mediaKey.equals(lastMediaKey)) {
            lastMediaKey = mediaKey;
            if (store.clearQuietly()) Notify.show(R.string.player_study_ab_toast_cleared);
            notifyUi();
            return;
        }
        lastMediaKey = mediaKey;

        Long a = store.a();
        Long b = store.b();
        if (a != null && b != null && canSeek(p)) {
            long now = SystemClock.elapsedRealtime();
            long cuePos = AbRepeatPolicy.cuePosition(p.getPosition(), p.getTextOffsetMs());
            if (AbRepeatPolicy.shouldSeekBack(a, b, cuePos, now, guardUntilElapsed)) {
                guardUntilElapsed = now + AbRepeatPolicy.GUARD_LOOP_MS;
                p.seekTo(AbRepeatPolicy.seekPositionFor(a, p.getTextOffsetMs(), p.getDuration()));
            }
        }
        if (a != null) {
            tickScheduled = true;
            App.post(tickRunnable, TICK_INTERVAL_MS);
        }
    }

    private synchronized void ensureTickForStoreState() {
        if (tickScheduled || !store.hasA()) return;
        PlayerManager p = player;
        if (p == null || p.isReleased()) return;
        tickScheduled = true;
        App.post(tickRunnable, TICK_INTERVAL_MS);
    }

    private String currentMediaKey(PlayerManager p) {
        if (p == null) return null;
        try {
            androidx.media3.common.Player nativePlayer = p.getPlayer();
            if (nativePlayer == null) return "released";
            androidx.media3.common.MediaItem item = nativePlayer.getCurrentMediaItem();
            String id = item != null ? item.mediaId : "";
            return nativePlayer.getCurrentMediaItemIndex() + ":" + id;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void showToast(@Nullable PlayerManager p, AbRepeatPolicy.Decision d) {
        long offset = p != null ? p.getTextOffsetMs() : 0L;
        String aText = d.a != null ? AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(d.a, offset, 0L)) : "";
        String bText = d.b != null ? AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(d.b, offset, 0L)) : "";
        switch (d.message) {
            case AbRepeatPolicy.MSG_A_CANCELLED -> Notify.show(R.string.player_study_ab_toast_a_cancelled);
            case AbRepeatPolicy.MSG_A_SET -> {
                if (d.rowNumber > 0) {
                    Notify.show(ResUtil.getString(R.string.player_study_ab_toast_a_set, aText, d.rowNumber));
                } else {
                    Notify.show(ResUtil.getString(R.string.player_study_ab_toast_a_set_current, aText));
                }
            }
            case AbRepeatPolicy.MSG_RANGE_STARTED -> Notify.show(ResUtil.getString(R.string.player_study_ab_toast_range, aText, bText));
            case AbRepeatPolicy.MSG_B_NEED_A -> Notify.show(R.string.player_study_ab_toast_b_need_a);
            case AbRepeatPolicy.MSG_B_CANCELLED -> Notify.show(R.string.player_study_ab_toast_b_cancelled);
            case AbRepeatPolicy.MSG_B_INVALID -> Notify.show(R.string.player_study_ab_toast_b_invalid);
            case AbRepeatPolicy.MSG_AB_CLEARED -> Notify.show(R.string.player_study_ab_toast_cleared);
            default -> {
            }
        }
    }

    private void notifyUi() {
        for (Runnable listener : uiListeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
                // 忽略单个页面回调异常
            }
        }
    }

    /** 动作栏按钮当前应显示的文案资源。 */
    public int actionLabelRes() {
        if (store.hasRange()) return R.string.player_study_ab_cancel;
        if (store.hasA()) return R.string.player_study_ab_action_set_b;
        return R.string.player_study_ab_repeat;
    }
}
