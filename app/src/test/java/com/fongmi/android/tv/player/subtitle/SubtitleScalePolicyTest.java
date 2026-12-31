package com.fongmi.android.tv.player.subtitle;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** 字幕通用缩放策略纯逻辑测试：文本/位图/ASS/MPV 共用同一倍率与边界。 */
public class SubtitleScalePolicyTest {

    private static final float EPS = 1e-5f;

    @Test public void zeroOrInvalidTextSizeFallsBackToDefaultAndScaleOne() {
        assertEquals(SubtitleScalePolicy.DEFAULT_TEXT_SIZE, SubtitleScalePolicy.effectiveTextSize(0f), EPS);
        assertEquals(SubtitleScalePolicy.DEFAULT_TEXT_SIZE, SubtitleScalePolicy.effectiveTextSize(-0.05f), EPS);
        assertEquals(SubtitleScalePolicy.DEFAULT_TEXT_SIZE, SubtitleScalePolicy.effectiveTextSize(Float.NaN), EPS);
        assertEquals(1.0d, SubtitleScalePolicy.scaleForTextSize(0f), 1e-9);
        assertEquals(1.0d, SubtitleScalePolicy.scaleForTextSize(-1f), 1e-9);
        assertEquals(1.0d, SubtitleScalePolicy.scaleForTextSize(Float.NaN), 1e-9);
    }

    @Test public void defaultSizeProducesUnitScaleForNativeAndBitmapPaths() {
        assertEquals(1.0d, SubtitleScalePolicy.scaleForTextSize(SubtitleScalePolicy.DEFAULT_TEXT_SIZE), 1e-4);
    }

    @Test public void nextTextSizeClampsWithinSupportedRangeForAllFormats() {
        float small = SubtitleScalePolicy.nextTextSize(SubtitleScalePolicy.MIN_TEXT_SIZE, -1);
        assertEquals(SubtitleScalePolicy.MIN_TEXT_SIZE, small, EPS);
        assertEquals(0.5d, SubtitleScalePolicy.scaleForTextSize(small), 0.03);

        float big = SubtitleScalePolicy.nextTextSize(SubtitleScalePolicy.MAX_TEXT_SIZE, 1);
        assertEquals(SubtitleScalePolicy.MAX_TEXT_SIZE, big, EPS);
        assertEquals(2.5d, SubtitleScalePolicy.scaleForTextSize(big), 0.03);

        // 正常放大两步后与 scaleForTextSize 同比例增长
        float up1 = SubtitleScalePolicy.nextTextSize(SubtitleScalePolicy.DEFAULT_TEXT_SIZE, 1);
        float up2 = SubtitleScalePolicy.nextTextSize(up1, 1);
        assertEquals(SubtitleScalePolicy.DEFAULT_TEXT_SIZE + 0.004f, up2, EPS);
        assertEquals(up2 / SubtitleScalePolicy.DEFAULT_TEXT_SIZE, SubtitleScalePolicy.scaleForTextSize(up2), 0.01);
    }

    @Test public void positionStepsAndClampsConsistently() {
        assertEquals(0.01f, SubtitleScalePolicy.nextPosition(0f, 1), EPS);
        assertEquals(-0.01f, SubtitleScalePolicy.nextPosition(0f, -1), EPS);
        assertEquals(SubtitleScalePolicy.MAX_POSITION, SubtitleScalePolicy.nextPosition(SubtitleScalePolicy.MAX_POSITION, 1), EPS);
        assertEquals(SubtitleScalePolicy.MIN_POSITION, SubtitleScalePolicy.nextPosition(SubtitleScalePolicy.MIN_POSITION, -1), EPS);
        assertEquals(0f, SubtitleScalePolicy.clampPosition(Float.NaN), EPS);
    }
}
