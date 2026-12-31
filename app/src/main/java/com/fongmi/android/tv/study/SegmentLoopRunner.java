package com.fongmi.android.tv.study;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import java.util.Collections;
import java.util.List;

/**
 * 手机版「跳句连听」轻量运行时：每 120ms 检查播放位置，只跳过搜索命中的字幕段。
 * 与原 AB 复读互斥：启动时清掉 AB；运行中检测到 AB 的 A 点被设置即自动让位停止。
 */
public final class SegmentLoopRunner {

    public interface Host {
        long getPositionMs();
        long getDurationMs();
        long getTextOffsetMs();
        boolean canSeek();
        void seekTo(long playerPositionMs);
        /** 状态更新：running、当前段序号（0 起）、总段数、每段遍数、提示文案（可空）。 */
        void onLoopState(boolean running, int index, int total, int repeatPerSegment, @Nullable String message);
    }

    private static final long TICK_MS = 120L;

    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tickTask = this::tick;
    private List<SearchLoopPolicy.Segment> segments = Collections.emptyList();
    private int index = -1;
    private int repeatsDone;
    private int repeatPerSegment = 1;
    private long guardUntilMs;
    private boolean running;

    public SegmentLoopRunner(@Nullable Host host) {
        this.host = host;
    }

    public boolean isRunning() {
        return running;
    }

    public int repeatPerSegment() {
        return repeatPerSegment;
    }

    public int currentIndex() {
        return index;
    }

    public int totalSegments() {
        return segments.size();
    }

    /** 从 matchedRows 生成区间并开始连听；startIndex &lt; 0 时从最接近当前播放位置的一段开始。 */
    public boolean start(List<SubtitleTimeline.Row> matchedRows, int startIndex, int repeat) {
        List<SearchLoopPolicy.Segment> built = SearchLoopPolicy.buildSegments(matchedRows);
        if (built.isEmpty() || host == null || !host.canSeek()) {
            stop(host == null || host.canSeek() ? "当前播放源不支持跳转" : null);
            return false;
        }
        stopQuietly();
        segments = built;
        repeatPerSegment = Math.max(1, Math.min(3, repeat));
        long cuePos = host.getPositionMs() - host.getTextOffsetMs();
        int from = startIndex >= 0 && startIndex < built.size()
                ? startIndex : SearchLoopPolicy.nearestStartIndex(built, cuePos);
        index = Math.max(0, from);
        repeatsDone = 0;
        guardUntilMs = SystemClock.elapsedRealtime() + SearchLoopPolicy.SEEK_GUARD_MS;
        running = true;
        seekCurrent();
        notifyState("");
        handler.removeCallbacks(tickTask);
        handler.postDelayed(tickTask, TICK_MS);
        return true;
    }

    /** 切换当前段重复遍数（1～3），立即生效。 */
    public void setRepeatPerSegment(int repeat) {
        repeatPerSegment = Math.max(1, Math.min(3, repeat));
        repeatsDone = 0;
        notifyState("");
    }

    public void stop(@Nullable String message) {
        stopQuietly();
        notifyState(message);
    }

    private void stopQuietly() {
        running = false;
        handler.removeCallbacks(tickTask);
        index = -1;
        repeatsDone = 0;
        segments = Collections.emptyList();
    }

    private void seekCurrent() {
        if (host == null || index < 0 || index >= segments.size()) return;
        long cueMs = segments.get(index).startMs;
        long target = SearchLoopPolicy.seekPositionFor(cueMs, host.getTextOffsetMs(), host.getDurationMs());
        host.seekTo(target);
        guardUntilMs = SystemClock.elapsedRealtime() + SearchLoopPolicy.SEEK_GUARD_MS;
    }

    private void tick() {
        if (!running || host == null) return;
        // 与原 AB 互斥：用户点了行上的 A / 动作栏 AB，立即让位停止
        if (AbRepeatStore.shared().hasA()) {
            stop("已切换到 AB 复读");
            return;
        }
        if (!host.canSeek()) {
            stop("当前播放源不支持跳转");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long cuePos = host.getPositionMs() - host.getTextOffsetMs();
        SearchLoopPolicy.Decision d = SearchLoopPolicy.tick(segments, index, repeatsDone,
                repeatPerSegment, cuePos, now, guardUntilMs);
        if (d.shouldSeek()) {
            index = d.index;
            repeatsDone = d.repeatsDone;
            guardUntilMs = d.guardUntilMs;
            seekCurrent();
            notifyState("");
        }
        handler.postDelayed(tickTask, TICK_MS);
    }

    private void notifyState(@Nullable String message) {
        if (host != null) host.onLoopState(running, index + 1, segments.size(), repeatPerSegment, message);
    }

    public void release() {
        stopQuietly();
        handler.removeCallbacksAndMessages(null);
    }
}
