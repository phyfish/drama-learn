package com.fongmi.android.tv.study;

/**
 * 字幕 AB 复读纯状态机（与网页预览 setLoopA / setLoopB / clearAB / tick 规则一致）。
 * <p>
 * 时间统一使用未加播放器字幕偏移的「字幕原始时间轴」毫秒值（字幕行 startMs / endMs），
 * 播放位置换算与画面跳转由外层加 textOffsetMs 处理。
 */
public final class AbRepeatPolicy {

    /** seek 到 A 后的保护窗，避免位置尚未更新时立刻触发回跳。 */
    public static final long GUARD_START_MS = 500L;
    /** 循环回跳 A 后的保护窗（对应网页 abGuardUntil = now + 400）。 */
    public static final long GUARD_LOOP_MS = 400L;
    /** 动作栏直接设 B 时，当前位置相对 A 点至少要超出的毫秒数。 */
    public static final long MIN_ACTION_SPAN_MS = 200L;

    public static final int MSG_NONE = 0;
    public static final int MSG_A_CANCELLED = 1;
    public static final int MSG_A_SET = 2;
    public static final int MSG_RANGE_STARTED = 3;
    public static final int MSG_B_NEED_A = 4;
    public static final int MSG_B_CANCELLED = 5;
    public static final int MSG_B_INVALID = 6;
    public static final int MSG_AB_CLEARED = 7;

    public static final class Decision {
        public final Long a;
        public final Long b;
        public final int message;
        public final boolean seekToA;
        public final boolean autoPlay;
        public final int rowNumber;

        public Decision(Long a, Long b, int message, boolean seekToA, boolean autoPlay, int rowNumber) {
            this.a = a;
            this.b = b;
            this.message = message;
            this.seekToA = seekToA;
            this.autoPlay = autoPlay;
            this.rowNumber = rowNumber;
        }

        public boolean stateChangedFrom(Long oldA, Long oldB) {
            return !equalsNullable(a, oldA) || !equalsNullable(b, oldB);
        }

        public boolean hasA() {
            return a != null;
        }

        public boolean hasRange() {
            return a != null && b != null;
        }
    }

    private AbRepeatPolicy() {
    }

    /** 点击字幕行右侧「A」（对应网页 setLoopA）。 */
    public static Decision setA(Long currentA, Long currentB, long rowStartMs, int rowNumber) {
        if (currentA != null && currentA.longValue() == rowStartMs && currentB == null) {
            return new Decision(null, null, MSG_A_CANCELLED, false, false, rowNumber);
        }
        Long newA = rowStartMs;
        Long newB = currentB != null && currentB.longValue() <= rowStartMs ? null : currentB;
        if (newB != null) {
            return new Decision(newA, newB, MSG_RANGE_STARTED, true, true, rowNumber);
        }
        return new Decision(newA, null, MSG_A_SET, true, false, rowNumber);
    }

    /** 点击字幕行右侧「B」（对应网页 setLoopB）。 */
    public static Decision setB(Long currentA, Long currentB, long rowEndMs, int rowNumber) {
        if (currentA == null) {
            return new Decision(null, null, MSG_B_NEED_A, false, false, rowNumber);
        }
        if (currentB != null && currentB.longValue() == rowEndMs) {
            return new Decision(currentA, null, MSG_B_CANCELLED, false, false, rowNumber);
        }
        if (rowEndMs <= currentA.longValue()) {
            return new Decision(currentA, currentB, MSG_B_INVALID, false, false, rowNumber);
        }
        return new Decision(currentA, rowEndMs, MSG_RANGE_STARTED, true, true, rowNumber);
    }

    /** 取消复读（对应网页 clearAB）。 */
    public static Decision clear(Long currentA, Long currentB) {
        boolean hadAny = currentA != null || currentB != null;
        return new Decision(null, null, hadAny ? MSG_AB_CLEARED : MSG_NONE, false, false, 0);
    }

    /**
     * 动作栏循环按钮（不开字幕列表也能用）：
     * 未设 A → 以当前播放位置设 A；已设 A 未设 B → 以当前位置设 B 并开始循环；
     * 已设完整区间 → 取消复读。
     */
    public static Decision onActionButton(Long currentA, Long currentB, long currentCueMs) {
        if (currentA != null && currentB != null) {
            return clear(currentA, currentB);
        }
        if (currentA == null) {
            return new Decision(currentCueMs, null, MSG_A_SET, true, false, 0);
        }
        if (currentCueMs <= currentA.longValue() + MIN_ACTION_SPAN_MS) {
            return new Decision(currentA, currentB, MSG_B_INVALID, false, false, 0);
        }
        return new Decision(currentA, currentCueMs, MSG_RANGE_STARTED, true, true, 0);
    }

    /** 是否应在本次 tick 跳回 A 点（含 seek 保护窗判断）。 */
    public static boolean shouldSeekBack(Long a, Long b, long cuePositionMs, long nowElapsedMs, long guardUntilMs) {
        return a != null && b != null
                && b.longValue() > a.longValue()
                && nowElapsedMs >= guardUntilMs
                && cuePositionMs >= b.longValue();
    }

    /** 字幕行是否落在 A-B 复读区间内（对应网页 c.startMs >= abA && c.endMs <= abB）。 */
    public static boolean inRange(Long a, Long b, long rowStartMs, long rowEndMs) {
        return a != null && b != null
                && b.longValue() > a.longValue()
                && rowStartMs >= a.longValue()
                && rowEndMs <= b.longValue();
    }

    public static boolean isAActive(Long a, long rowStartMs) {
        return a != null && a.longValue() == rowStartMs;
    }

    public static boolean isBActive(Long b, long rowEndMs) {
        return b != null && b.longValue() == rowEndMs;
    }

    /** 字幕行 B 点结束毫秒（优先主轨结束时间，单副轨时用副轨结束时间）。 */
    public static long rowEndMs(long primaryEndMs, long secondaryEndMs, boolean hasPrimary) {
        return hasPrimary ? primaryEndMs : secondaryEndMs;
    }

    /** 计算 A 点在播放器时间轴上的 seek 目标位置（含字幕偏移与时长边界裁剪）。 */
    public static long seekPositionFor(long cueStartMs, long textOffsetMs, long durationMs) {
        long shifted = saturatingAdd(cueStartMs, textOffsetMs);
        if (shifted <= 0L) return 0L;
        if (durationMs > 0L && shifted > durationMs) return durationMs;
        return shifted;
    }

    public static long cuePosition(long playerPositionMs, long textOffsetMs) {
        return playerPositionMs - textOffsetMs;
    }

    /** 与网页 fmtTime 一致的 HH:MM:SS。 */
    public static String formatTime(long ms) {
        long totalSeconds = Math.max(0L, ms) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds / 60L) % 60L;
        long seconds = totalSeconds % 60L;
        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private static long saturatingAdd(long a, long b) {
        long result = a + b;
        if (((a ^ result) & (b ^ result)) < 0L) return a >= 0L ? Long.MAX_VALUE : Long.MIN_VALUE;
        return result;
    }

    private static boolean equalsNullable(Long a, Long b) {
        return a == null ? b == null : a.equals(b);
    }
}
