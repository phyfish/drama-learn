package com.fongmi.android.tv.study;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 手机 / 平板适配策略的纯函数测试：生词本列数、左右留白、横屏紧凑判定、查词卡片宽度与高度上限。
 */
public class StudyLayoutPolicyTest {

    @Test public void wordbookColumnsFollowsWindowWidth() {
        assertEquals(1, StudyLayoutPolicy.wordbookColumns(320));
        assertEquals(1, StudyLayoutPolicy.wordbookColumns(411));
        assertEquals(1, StudyLayoutPolicy.wordbookColumns(599));
        assertEquals(2, StudyLayoutPolicy.wordbookColumns(600));
        assertEquals(2, StudyLayoutPolicy.wordbookColumns(800));
        assertEquals(2, StudyLayoutPolicy.wordbookColumns(999));
        assertEquals(3, StudyLayoutPolicy.wordbookColumns(1000));
        assertEquals(3, StudyLayoutPolicy.wordbookColumns(1280));
    }

    @Test public void wordbookPaddingGrowsWithWidth() {
        assertEquals(14, StudyLayoutPolicy.wordbookPaddingDp(360));
        assertEquals(14, StudyLayoutPolicy.wordbookPaddingDp(599));
        assertEquals(24, StudyLayoutPolicy.wordbookPaddingDp(600));
        assertEquals(24, StudyLayoutPolicy.wordbookPaddingDp(899));
        assertEquals(32, StudyLayoutPolicy.wordbookPaddingDp(900));
        assertEquals(32, StudyLayoutPolicy.wordbookPaddingDp(1280));
    }

    @Test public void compactHeightOnlyForShortWindows() {
        assertTrue(StudyLayoutPolicy.compactHeight(360));
        assertTrue(StudyLayoutPolicy.compactHeight(479));
        assertFalse(StudyLayoutPolicy.compactHeight(480));
        assertFalse(StudyLayoutPolicy.compactHeight(800));
    }

    @Test public void wordCardMaxWidthDiffersForPhoneAndPad() {
        assertEquals(420, StudyLayoutPolicy.wordCardMaxWidthDp(false));
        assertEquals(480, StudyLayoutPolicy.wordCardMaxWidthDp(true));
    }

    @Test public void wordCardWidthCappedByWindowAndMaxWidth() {
        // 手机 1080px / 2.75：92% 窗口宽 = 993px < 420dp(1155px) → 取 993px
        assertEquals(993, StudyLayoutPolicy.wordCardWidthPx(1080, false, 2.75f));
        // 平板 2400px / 2.0：480dp = 960px < 92% 窗口宽 → 取 960px
        assertEquals(960, StudyLayoutPolicy.wordCardWidthPx(2400, true, 2.0f));
        // 手机横屏 2200px / 2.75：420dp = 1155px < 2024px → 取 1155px
        assertEquals(1155, StudyLayoutPolicy.wordCardWidthPx(2200, false, 2.75f));
        // 极窄窗口也不小于 1px
        assertEquals(1, StudyLayoutPolicy.wordCardWidthPx(0, false, 2f));
    }

    @Test public void wordCardHeightCapUsesWindowHeight() {
        // 竖屏 2400px / 2.75：80% = 1920px，且小于窗口减边距
        assertEquals(1920, StudyLayoutPolicy.wordCardMaxHeightPx(2400, 2.75f));
        // 横屏矮窗口 700px / 2.0：80% = 560px，高于 160dp 下限
        assertEquals(560, StudyLayoutPolicy.wordCardMaxHeightPx(700, 2.0f));
        // 极矮窗口：下限 160dp 也不能超过窗口减边距
        assertEquals(134, StudyLayoutPolicy.wordCardMaxHeightPx(150, 1.0f));
        assertEquals(1, StudyLayoutPolicy.wordCardMaxHeightPx(0, 2f));
    }
}
