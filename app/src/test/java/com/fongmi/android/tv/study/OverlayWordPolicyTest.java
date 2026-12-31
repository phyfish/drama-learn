package com.fongmi.android.tv.study;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** 播放画面字幕点词查词：水平字形区间命中与单词边界纯逻辑测试。 */
public class OverlayWordPolicyTest {

    /** 模拟等宽布局：每个字符 10px，offset 对应的左边界坐标为 offset * 10。 */
    private static final OverlayWordPolicy.HorizontalResolver MONOSPACE = offset -> offset * 10f;

    private static OverlayWordPolicy.WordHit hit(String text, float x) {
        return OverlayWordPolicy.findWordAtX(text, x, MONOSPACE, 0f);
    }

    @Test public void hitsFirstAndSecondWordByExactHorizontalSpan() {
        OverlayWordPolicy.WordHit first = hit("hello world", 23f);
        assertNotNull(first);
        assertEquals("hello", first.word);
        assertEquals(0, first.start);
        assertEquals(5, first.end);

        OverlayWordPolicy.WordHit second = hit("hello world", 85f);
        assertNotNull(second);
        assertEquals("world", second.word);
        assertEquals(6, second.start);
        assertEquals(11, second.end);
    }

    @Test public void doesNotHitSpaceOrPunctuationBetweenWords() {
        // 空格字符占据 x 50..60，两个单词的字形区间分别是 [0,50] 与 [60,110]
        assertNull(hit("hello world", 55f));
        // 逗号在 x 50..60，感叹号在末尾
        assertNull(hit("Hello, world!", 55f));
        assertNull(hit("Hello, world!", 132f));
    }

    @Test public void keepsContractionPossessiveAndHyphenatedAsSingleWord() {
        assertEquals("don't", hit("don't stop", 25f).word);
        assertEquals("friend's", hit("friend's book", 40f).word);
        assertEquals("well-known", hit("a well-known fact", 70f).word);
        assertEquals("don’t", hit("don’t go", 20f).word);
    }

    @Test public void trimsSurroundingQuotesAndSkipsQuoteItself() {
        // ' 在 0..10，hello 的字符区间在 10..60，末尾 ' 在 60..70
        OverlayWordPolicy.WordHit inside = hit("'hello'", 25f);
        assertNotNull(inside);
        assertEquals("hello", inside.word);
        assertEquals(1, inside.start);
        assertEquals(6, inside.end);
        assertNull(hit("'hello'", 5f));
        assertNull(hit("'hello'", 65f));
    }

    @Test public void chineseAndMixedLineOnlyMatchesEnglishWord() {
        // "你好 hello 世界"：空格在 index 2 (20..30) 与 index 8 (80..90)
        OverlayWordPolicy.WordHit en = hit("你好 hello 世界", 55f);
        assertNotNull(en);
        assertEquals("hello", en.word);
        assertEquals(3, en.start);
        assertEquals(8, en.end);
        assertNull(hit("你好 hello 世界", 15f));
        assertNull(hit("你好 hello 世界", 95f));
        assertNull(hit("纯中文行没有英文", 45f));
    }

    @Test public void outOfRangeNullAndBlankInputsReturnNull() {
        assertNull(hit("hello", -1f));
        assertNull(hit("hello", 51f)); // 超过最后一个字符右边界（字形区间为 [0,50]）
        assertNull(hit("hello", 999f));
        assertNull(hit("", 10f));
        assertNull(hit(null, 10f));
        assertNull(OverlayWordPolicy.findWordAtX("hello", Float.NaN, MONOSPACE, 0f));
        assertNull(OverlayWordPolicy.findWordAtX("hello", 10f, null, 0f));
    }

    @Test public void supportsRightToLeftHorizontalCoordinates() {
        OverlayWordPolicy.HorizontalResolver rtl = offset -> -offset * 10f;
        OverlayWordPolicy.WordHit word = OverlayWordPolicy.findWordAtX("hello world", -85f, rtl, 0f);
        assertNotNull(word);
        assertEquals("world", word.word);
    }

    @Test public void slopOverlapPicksNearestWordCenter() {
        // "a b"：a 中心 5，b 中心 25；slop=10 时 x=21 同时落在两词容差范围内，应选 b
        OverlayWordPolicy.WordHit chosen = OverlayWordPolicy.findWordAtX("a b", 21f, MONOSPACE, 10f);
        assertNotNull(chosen);
        assertEquals("b", chosen.word);
        // 负 slop 不应当缩小字形区间之外去制造负宽度
        assertNotNull(OverlayWordPolicy.findWordAtX("a b", 5f, MONOSPACE, -10f));
    }

    @Test public void exclusionZonesBlockPointsInsideButtonsAndAllowElsewhere() {
        java.util.List<float[]> zones = java.util.Arrays.asList(
                new float[]{0, 0, 400, 120},       // 顶部控制栏
                new float[]{500, 900, 560, 960}    // 右侧悬浮按钮
        );
        org.junit.Assert.assertTrue(OverlayWordPolicy.isInsideExclusion(200f, 60f, zones));
        org.junit.Assert.assertTrue(OverlayWordPolicy.isInsideExclusion(530f, 930f, zones));
        org.junit.Assert.assertTrue(OverlayWordPolicy.isInsideExclusion(400f, 120f, zones)); // 边界含等号
        org.junit.Assert.assertFalse(OverlayWordPolicy.isInsideExclusion(200f, 500f, zones));
        org.junit.Assert.assertFalse(OverlayWordPolicy.isInsideExclusion(100f, 121f, zones));
        org.junit.Assert.assertTrue(OverlayWordPolicy.isInsideExclusion(Float.NaN, 10f, zones));
        org.junit.Assert.assertFalse(OverlayWordPolicy.isInsideExclusion(10f, 10f, null));
        org.junit.Assert.assertFalse(OverlayWordPolicy.isInsideExclusion(10f, 10f, java.util.Collections.emptyList()));
    }
}
