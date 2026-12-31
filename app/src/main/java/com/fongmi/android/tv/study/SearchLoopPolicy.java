package com.fongmi.android.tv.study;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 字幕搜索后「跳句连听」纯 Java 区间策略：只循环搜索命中的字幕句，句间无关内容直接跳过。
 * 与原 AB 复读 {@link AbRepeatPolicy} 完全独立；时间统一使用未加 textOffsetMs 的字幕原始时间轴毫秒。
 */
public final class SearchLoopPolicy {

    /** 句首/句尾缓冲，避免切掉单词起音与尾音。 */
    public static final long DEFAULT_PAD_BEFORE_MS = 120L;
    public static final long DEFAULT_PAD_AFTER_MS = 250L;
    /** 相邻命中句间隔小于该值时合并为一段，防止同句重复词被念两遍。 */
    public static final long MERGE_GAP_MS = 300L;
    /** seek 后的保护窗，避免位置尚未刷新时重复触发跳段。 */
    public static final long SEEK_GUARD_MS = 450L;

    public static final int ACTION_NONE = 0;
    public static final int ACTION_REPEAT_SAME = 1;
    public static final int ACTION_NEXT_SEGMENT = 2;

    public static final class Segment {
        public final long startMs;
        public final long endMs;

        public Segment(long startMs, long endMs) {
            this.startMs = startMs;
            this.endMs = endMs;
        }

        @Override
        public String toString() {
            return "[" + startMs + "," + endMs + "]";
        }
    }

    public static final class Decision {
        public final int action;
        public final int index;
        public final int repeatsDone;
        public final long seekCueMs;
        public final long guardUntilMs;

        Decision(int action, int index, int repeatsDone, long seekCueMs, long guardUntilMs) {
            this.action = action;
            this.index = index;
            this.repeatsDone = repeatsDone;
            this.seekCueMs = seekCueMs;
            this.guardUntilMs = guardUntilMs;
        }

        public boolean shouldSeek() {
            return action != ACTION_NONE;
        }
    }

    private SearchLoopPolicy() {
    }

    /** 用默认缓冲构建合并后的跳句区间。 */
    public static List<Segment> buildSegments(List<SubtitleTimeline.Row> matchedRows) {
        return buildSegments(matchedRows, DEFAULT_PAD_BEFORE_MS, DEFAULT_PAD_AFTER_MS);
    }

    /**
     * 由搜索命中的字幕行生成按时间排序、重叠或间隔 &lt; 300ms 合并后的区间列表。
     * 缓冲后 end &lt;= start 的无效区间被丢弃；padBefore 向下不越过 0。
     */
    public static List<Segment> buildSegments(List<SubtitleTimeline.Row> matchedRows,
                                              long padBeforeMs, long padAfterMs) {
        if (matchedRows == null || matchedRows.isEmpty()) return Collections.emptyList();
        long before = Math.max(0L, padBeforeMs);
        long after = Math.max(0L, padAfterMs);
        List<Segment> raw = new ArrayList<>(matchedRows.size());
        for (SubtitleTimeline.Row row : matchedRows) {
            if (row == null) continue;
            long start = row.startMs();
            long end = endMs(row);
            if (end <= start || end <= 0L) continue;
            long s = Math.max(0L, start - before);
            long e = end + after;
            if (e > s) raw.add(new Segment(s, e));
        }
        if (raw.isEmpty()) return Collections.emptyList();
        raw.sort((a, b) -> Long.compare(a.startMs, b.startMs));
        List<Segment> out = new ArrayList<>(raw.size());
        Segment cur = raw.get(0);
        for (int i = 1; i < raw.size(); i++) {
            Segment next = raw.get(i);
            if (next.startMs <= cur.endMs + MERGE_GAP_MS) {
                cur = new Segment(cur.startMs, Math.max(cur.endMs, next.endMs));
            } else {
                out.add(cur);
                cur = next;
            }
        }
        out.add(cur);
        return out;
    }

    private static long endMs(SubtitleTimeline.Row row) {
        long end = row.primary() != null ? row.primary().endMs() : 0L;
        if (row.primary() == null && row.secondary() != null) end = row.secondary().endMs();
        return Math.max(end, row.startMs());
    }

    /** 从最接近当前字幕位置的一段开始（找到首个 endMs >= cuePositionMs 的段；都早于当前位置则回首段）。 */
    public static int nearestStartIndex(List<Segment> segments, long cuePositionMs) {
        if (segments == null || segments.isEmpty()) return -1;
        for (int i = 0; i < segments.size(); i++) {
            if (segments.get(i).endMs >= cuePositionMs) return i;
        }
        return 0;
    }

    /**
     * 每 tick 判断是否需要跳段。
     *
     * @param index             当前段序号
     * @param repeatsDone       当前段已完成的播放遍数
     * @param repeatPerSegment  每段连听遍数（1～3）
     * @param cuePositionMs     当前播放位置换算的字幕原始时间（playerPositionMs - textOffsetMs）
     * @param nowElapsedMs      SystemClock.elapsedRealtime()
     * @param guardUntilMs      seek 保护截止时刻（elapsedRealtime 时钟）
     */
    public static Decision tick(List<Segment> segments, int index, int repeatsDone, int repeatPerSegment,
                                long cuePositionMs, long nowElapsedMs, long guardUntilMs) {
        if (segments == null || segments.isEmpty() || index < 0 || index >= segments.size()) {
            return new Decision(ACTION_NONE, index, repeatsDone, 0L, guardUntilMs);
        }
        if (nowElapsedMs < guardUntilMs) return new Decision(ACTION_NONE, index, repeatsDone, 0L, guardUntilMs);
        Segment seg = segments.get(index);
        if (cuePositionMs < seg.endMs) return new Decision(ACTION_NONE, index, repeatsDone, 0L, guardUntilMs);
        int repeat = Math.max(1, repeatPerSegment);
        if (repeatsDone + 1 < repeat) {
            long guard = nowElapsedMs + SEEK_GUARD_MS;
            return new Decision(ACTION_REPEAT_SAME, index, repeatsDone + 1, seg.startMs, guard);
        }
        int next = (index + 1) % segments.size();
        long guard = nowElapsedMs + SEEK_GUARD_MS;
        return new Decision(ACTION_NEXT_SEGMENT, next, 0, segments.get(next).startMs, guard);
    }

    /** 计算字幕时间轴上的 seek 目标（播放器时间 = 字幕原始时间 + textOffsetMs，并裁剪到时长内）。 */
    public static long seekPositionFor(long cueStartMs, long textOffsetMs, long durationMs) {
        return AbRepeatPolicy.seekPositionFor(cueStartMs, textOffsetMs, durationMs);
    }
}
