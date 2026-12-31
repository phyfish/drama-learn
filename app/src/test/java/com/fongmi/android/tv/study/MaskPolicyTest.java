package com.fongmi.android.tv.study;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 遮挡板几何策略纯函数测试：默认位置、方向判定、拖动、四角缩放、边界限制、命中测试。
 */
public class MaskPolicyTest {

    private static final float EPS = 0.0001f;

    @Test public void defaultsAreFullWidthBottomBandInBothOrientations() {
        for (boolean landscape : new boolean[]{false, true}) {
            float[] r = MaskPolicy.defaults(landscape);
            assertEquals(0f, r[0], EPS);
            assertEquals(0.78f, r[1], EPS);
            assertEquals(1f, r[2], EPS);
            assertEquals(0.22f, r[3], EPS);
            assertEquals(1f, r[1] + r[3], EPS);
        }
    }

    @Test public void legacyDefaultsKeepOldCardGeometryForMigration() {
        float[] p = MaskPolicy.legacyDefaults(false);
        assertEquals(0.08f, p[0], EPS);
        assertEquals(0.62f, p[1], EPS);
        assertEquals(0.84f, p[2], EPS);
        assertEquals(0.16f, p[3], EPS);
        float[] l = MaskPolicy.legacyDefaults(true);
        assertEquals(0.12f, l[0], EPS);
        assertEquals(0.72f, l[1], EPS);
        assertEquals(0.76f, l[2], EPS);
        assertEquals(0.16f, l[3], EPS);
    }

    @Test public void orientationFollowsViewAspect() {
        assertFalse(MaskPolicy.isLandscape(220, 360));
        assertFalse(MaskPolicy.isLandscape(400, 400));
        assertTrue(MaskPolicy.isLandscape(360, 220));
        assertTrue(MaskPolicy.isLandscape(1280, 720));
    }

    @Test public void clampKeepsRectInsideHostAndMinSize() {
        float[] r = MaskPolicy.clamp(new float[]{-0.5f, 2f, 0.001f, -1f}, 360, 220, 2f);
        assertTrue(r[0] >= 0f && r[0] + r[2] <= 1f + EPS);
        assertTrue(r[1] >= 0f && r[1] + r[3] <= 1f + EPS);
        // 最小尺寸：44dp / 26dp 在 density=2、host 360x220 下的比例
        assertEquals(88f / 360f, r[2], EPS);
        assertEquals(52f / 220f, r[3], EPS);
        float[] tooBig = MaskPolicy.clamp(new float[]{0.9f, 0.9f, 2f, 2f}, 360, 220, 2f);
        assertEquals(0f, tooBig[0], EPS);
        assertEquals(0f, tooBig[1], EPS);
        assertEquals(1f, tooBig[2], EPS);
        assertEquals(1f, tooBig[3], EPS);
        float[] tiny = MaskPolicy.clamp(new float[]{0.5f, 0.5f, 0.001f, 0.001f}, 360, 220, 2f);
        assertEquals(88f / 360f, tiny[2], EPS);
        assertEquals(52f / 220f, tiny[3], EPS);
    }

    @Test public void moveConvertsPixelsToRatioAndClamps() {
        float[] start = {0.2f, 0.2f, 0.4f, 0.3f};
        float[] moved = MaskPolicy.move(start, 36f, 22f, 360, 220, 2f);
        assertEquals(0.3f, moved[0], EPS);
        assertEquals(0.3f, moved[1], EPS);
        assertEquals(0.4f, moved[2], EPS);
        assertEquals(0.3f, moved[3], EPS);
        float[] topLeft = MaskPolicy.move(start, -500f, -500f, 360, 220, 2f);
        assertEquals(0f, topLeft[0], EPS);
        assertEquals(0f, topLeft[1], EPS);
        float[] bottomRight = MaskPolicy.move(start, 500f, 500f, 360, 220, 2f);
        assertEquals(0.6f, bottomRight[0], EPS);
        assertEquals(0.7f, bottomRight[1], EPS);
    }

    @Test public void resizeFromBottomRightGrowsSizeOnly() {
        float[] start = {0.2f, 0.2f, 0.4f, 0.3f};
        float[] r = MaskPolicy.resize(start, MaskPolicy.HIT_SE, 36f, 22f, 360, 220, 2f);
        assertEquals(0.2f, r[0], EPS);
        assertEquals(0.2f, r[1], EPS);
        assertEquals(0.5f, r[2], EPS);
        assertEquals(0.4f, r[3], EPS);
    }

    @Test public void resizeFromTopLeftMovesOriginAndGrows() {
        float[] start = {0.3f, 0.3f, 0.4f, 0.3f};
        float[] r = MaskPolicy.resize(start, MaskPolicy.HIT_NW, -36f, -22f, 360, 220, 2f);
        assertEquals(0.2f, r[0], EPS);
        assertEquals(0.2f, r[1], EPS);
        assertEquals(0.5f, r[2], EPS);
        assertEquals(0.4f, r[3], EPS);
    }

    @Test public void resizeRespectsMinSizeAndBounds() {
        float[] start = {0.2f, 0.2f, 0.4f, 0.3f};
        float[] shrunk = MaskPolicy.resize(start, MaskPolicy.HIT_NW, 500f, 500f, 360, 220, 2f);
        assertEquals(88f / 360f, shrunk[2], EPS);
        assertEquals(52f / 220f, shrunk[3], EPS);
        assertEquals(0.2f + 0.4f - 88f / 360f, shrunk[0], EPS);
        assertEquals(0.2f + 0.3f - 52f / 220f, shrunk[1], EPS);
        float[] over = MaskPolicy.resize(start, MaskPolicy.HIT_SE, 500f, 500f, 360, 220, 2f);
        assertEquals(1f, over[0] + over[2], EPS);
        assertEquals(1f, over[1] + over[3], EPS);
    }

    @Test public void hitDetectsCornersBodyAndOutside() {
        float[] r = {0.2f, 0.2f, 0.4f, 0.3f};
        int w = 360, h = 220;
        float d = 2f;
        // 矩形像素范围 x:72..216, y:44..110
        assertEquals(MaskPolicy.HIT_NW, MaskPolicy.hit(r, 74f, 46f, w, h, d, 44f));
        assertEquals(MaskPolicy.HIT_NE, MaskPolicy.hit(r, 214f, 46f, w, h, d, 44f));
        assertEquals(MaskPolicy.HIT_SW, MaskPolicy.hit(r, 74f, 108f, w, h, d, 44f));
        assertEquals(MaskPolicy.HIT_SE, MaskPolicy.hit(r, 214f, 108f, w, h, d, 44f));
        assertEquals(MaskPolicy.HIT_BODY, MaskPolicy.hit(r, 144f, 77f, w, h, d, 44f));
        assertEquals(MaskPolicy.HIT_NONE, MaskPolicy.hit(r, 10f, 10f, w, h, d, 44f));
        // 默认热区至少 16dp（density=1 → 16px）
        assertEquals(MaskPolicy.HIT_NW, MaskPolicy.hit(r, 72f + 15f, 44f + 15f, w, h, 1f, 0f));
    }
}
