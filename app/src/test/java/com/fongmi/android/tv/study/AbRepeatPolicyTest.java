package com.fongmi.android.tv.study;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AbRepeatPolicyTest {

    @Test public void setAOnlySetsStartAndSeeksWithoutAutoplay() {
        AbRepeatPolicy.Decision d = AbRepeatPolicy.setA(null, null, 12000L, 5);
        assertEquals(Long.valueOf(12000L), d.a);
        assertNull(d.b);
        assertEquals(AbRepeatPolicy.MSG_A_SET, d.message);
        assertTrue(d.seekToA);
        assertFalse(d.autoPlay);
        assertEquals(5, d.rowNumber);
        assertTrue(d.hasA());
        assertFalse(d.hasRange());
    }

    @Test public void setATwiceWithSameStartCancelsA() {
        AbRepeatPolicy.Decision d = AbRepeatPolicy.setA(12000L, null, 12000L, 5);
        assertNull(d.a);
        assertNull(d.b);
        assertEquals(AbRepeatPolicy.MSG_A_CANCELLED, d.message);
        assertFalse(d.seekToA);
    }

    @Test public void changingAInvalidatesEarlierOrEqualB() {
        AbRepeatPolicy.Decision earlier = AbRepeatPolicy.setA(5000L, 10000L, 11000L, 8);
        assertEquals(Long.valueOf(11000L), earlier.a);
        assertNull("B <= new A must be cleared", earlier.b);
        assertEquals(AbRepeatPolicy.MSG_A_SET, earlier.message);

        AbRepeatPolicy.Decision equal = AbRepeatPolicy.setA(5000L, 10000L, 10000L, 6);
        assertNull(equal.b);

        AbRepeatPolicy.Decision keepsB = AbRepeatPolicy.setA(5000L, 15000L, 6000L, 4);
        assertEquals(Long.valueOf(6000L), keepsB.a);
        assertEquals(Long.valueOf(15000L), keepsB.b);
        assertEquals(AbRepeatPolicy.MSG_RANGE_STARTED, keepsB.message);
        assertTrue(keepsB.seekToA);
        assertTrue(keepsB.autoPlay);
    }

    @Test public void setBValidatesStartAndRangeAndSupportsCancel() {
        AbRepeatPolicy.Decision needA = AbRepeatPolicy.setB(null, null, 15000L, 3);
        assertNull(needA.a);
        assertNull(needA.b);
        assertEquals(AbRepeatPolicy.MSG_B_NEED_A, needA.message);
        assertFalse(needA.seekToA);

        AbRepeatPolicy.Decision invalid = AbRepeatPolicy.setB(12000L, null, 12000L, 4);
        assertEquals(Long.valueOf(12000L), invalid.a);
        assertNull(invalid.b);
        assertEquals(AbRepeatPolicy.MSG_B_INVALID, invalid.message);
        assertFalse(invalid.seekToA);

        AbRepeatPolicy.Decision ok = AbRepeatPolicy.setB(12000L, null, 15500L, 4);
        assertEquals(Long.valueOf(12000L), ok.a);
        assertEquals(Long.valueOf(15500L), ok.b);
        assertEquals(AbRepeatPolicy.MSG_RANGE_STARTED, ok.message);
        assertTrue(ok.seekToA);
        assertTrue(ok.autoPlay);

        AbRepeatPolicy.Decision cancelB = AbRepeatPolicy.setB(12000L, 15500L, 15500L, 4);
        assertEquals(Long.valueOf(12000L), cancelB.a);
        assertNull(cancelB.b);
        assertEquals(AbRepeatPolicy.MSG_B_CANCELLED, cancelB.message);
        assertFalse(cancelB.seekToA);
    }

    @Test public void clearAndActionButtonFlow() {
        AbRepeatPolicy.Decision noop = AbRepeatPolicy.clear(null, null);
        assertEquals(AbRepeatPolicy.MSG_NONE, noop.message);
        assertNull(noop.a);

        AbRepeatPolicy.Decision cleared = AbRepeatPolicy.clear(1000L, 3000L);
        assertNull(cleared.a);
        assertNull(cleared.b);
        assertEquals(AbRepeatPolicy.MSG_AB_CLEARED, cleared.message);

        AbRepeatPolicy.Decision step1 = AbRepeatPolicy.onActionButton(null, null, 4200L);
        assertEquals(Long.valueOf(4200L), step1.a);
        assertNull(step1.b);

        AbRepeatPolicy.Decision tooClose = AbRepeatPolicy.onActionButton(4200L, null, 4250L);
        assertEquals(AbRepeatPolicy.MSG_B_INVALID, tooClose.message);
        assertNull(tooClose.b);

        AbRepeatPolicy.Decision step2 = AbRepeatPolicy.onActionButton(4200L, null, 9000L);
        assertEquals(Long.valueOf(4200L), step2.a);
        assertEquals(Long.valueOf(9000L), step2.b);
        assertTrue(step2.autoPlay);

        AbRepeatPolicy.Decision step3 = AbRepeatPolicy.onActionButton(4200L, 9000L, 6000L);
        assertNull(step3.a);
        assertNull(step3.b);
        assertEquals(AbRepeatPolicy.MSG_AB_CLEARED, step3.message);
    }

    @Test public void loopGuardAndRangeChecksMatchWebSemantics() {
        // seek 保护窗内即使位置 >= B 也不回跳
        assertFalse(AbRepeatPolicy.shouldSeekBack(1000L, 3000L, 3500L, 900L, 1000L));
        // 保护窗结束且当前位置 >= B 回跳
        assertTrue(AbRepeatPolicy.shouldSeekBack(1000L, 3000L, 3000L, 1000L, 1000L));
        assertTrue(AbRepeatPolicy.shouldSeekBack(1000L, 3000L, 3400L, 1500L, 1000L));
        // 区间前正常播放不回跳
        assertFalse(AbRepeatPolicy.shouldSeekBack(1000L, 3000L, 2999L, 2000L, 1000L));
        // 非法区间不回跳
        assertFalse(AbRepeatPolicy.shouldSeekBack(3000L, 3000L, 4000L, 2000L, 1000L));
        assertFalse(AbRepeatPolicy.shouldSeekBack(null, 3000L, 4000L, 2000L, 1000L));

        assertTrue(AbRepeatPolicy.inRange(1000L, 5000L, 1000L, 5000L));
        assertTrue(AbRepeatPolicy.inRange(1000L, 5000L, 2000L, 4000L));
        assertFalse(AbRepeatPolicy.inRange(1000L, 5000L, 999L, 4000L));
        assertFalse(AbRepeatPolicy.inRange(1000L, 5000L, 2000L, 5001L));
        assertFalse(AbRepeatPolicy.inRange(null, 5000L, 1000L, 4000L));

        assertTrue(AbRepeatPolicy.isAActive(1000L, 1000L));
        assertTrue(AbRepeatPolicy.isAActive(1000L, 1000L)); // 有 B 时 A 按钮依然保持高亮（由 store 传 a）
        assertFalse(AbRepeatPolicy.isAActive(1000L, 1500L));
        assertTrue(AbRepeatPolicy.isBActive(5000L, 5000L));
        assertFalse(AbRepeatPolicy.isBActive(null, 5000L));
    }

    @Test public void offsetConversionAndFormatting() {
        assertEquals(12500L, AbRepeatPolicy.seekPositionFor(12000L, 500L, 60000L));
        assertEquals(0L, AbRepeatPolicy.seekPositionFor(100L, -500L, 60000L));
        assertEquals(60000L, AbRepeatPolicy.seekPositionFor(120000L, 0L, 60000L));
        assertEquals(12500L, AbRepeatPolicy.seekPositionFor(12000L, 500L, -1L));
        assertEquals(11500L, AbRepeatPolicy.cuePosition(12000L, 500L));

        assertEquals("00:00:00", AbRepeatPolicy.formatTime(-100));
        assertEquals("00:02:15", AbRepeatPolicy.formatTime(135000L));
        assertEquals("01:02:03", AbRepeatPolicy.formatTime(3723999L));

        assertEquals(4200L, AbRepeatPolicy.rowEndMs(4200L, 4500L, true));
        assertEquals(4500L, AbRepeatPolicy.rowEndMs(0L, 4500L, false));
    }
}
