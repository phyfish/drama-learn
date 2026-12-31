package com.fongmi.android.tv.study;

/**
 * 遮挡板几何策略（纯函数，便于 JVM 单测）。
 * 矩形统一用相对宿主视图的比例数组 {x, y, w, h}（0..1）表示，与网页预览的 maskRects 结构一致。
 */
public final class MaskPolicy {

    /** 默认遮挡区：贴视频底边、横向铺满视频画面、约占画面高度 22% 的羽化模糊带。 */
    public static final float DEFAULT_X = 0f;
    public static final float DEFAULT_Y = 0.78f;
    public static final float DEFAULT_W = 1f;
    public static final float DEFAULT_H = 0.22f;

    public static final float LANDSCAPE_X = DEFAULT_X;
    public static final float LANDSCAPE_Y = DEFAULT_Y;
    public static final float LANDSCAPE_W = DEFAULT_W;
    public static final float LANDSCAPE_H = DEFAULT_H;

    /** 最小尺寸（dp）：与网页 MASK_MIN_PX 44x26 对齐。 */
    public static final float MIN_W_DP = 44f;
    public static final float MIN_H_DP = 26f;

    public static final int HIT_NONE = -1;
    public static final int HIT_NW = 0;
    public static final int HIT_NE = 1;
    public static final int HIT_SW = 2;
    public static final int HIT_SE = 3;
    public static final int HIT_BODY = 4;

    private MaskPolicy() {
    }

    public static boolean isLandscape(int width, int height) {
        return width > height;
    }

    public static float[] defaults(boolean landscape) {
        if (landscape) return new float[]{LANDSCAPE_X, LANDSCAPE_Y, LANDSCAPE_W, LANDSCAPE_H};
        return new float[]{DEFAULT_X, DEFAULT_Y, DEFAULT_W, DEFAULT_H};
    }

    /** 旧版圆角卡片默认位置；仅用于把升级前保存的默认值迁移到新横条默认值。 */
    public static float[] legacyDefaults(boolean landscape) {
        if (landscape) return new float[]{0.12f, 0.72f, 0.76f, 0.16f};
        return new float[]{0.08f, 0.62f, 0.84f, 0.16f};
    }

    /** 限制矩形在宿主内并保证最小尺寸。返回新数组。 */
    public static float[] clamp(float[] r, int hostW, int hostH, float density) {
        float minW = minRatio(MIN_W_DP, hostW, density);
        float minH = minRatio(MIN_H_DP, hostH, density);
        float w = Math.max(minW, Math.min(1f, safe(r[2], minW)));
        float h = Math.max(minH, Math.min(1f, safe(r[3], minH)));
        float x = Math.max(0f, Math.min(1f - w, safe(r[0], 0f)));
        float y = Math.max(0f, Math.min(1f - h, safe(r[1], 0f)));
        return new float[]{x, y, w, h};
    }

    /** 拖动移动：按像素位移换算比例并限制在宿主内。 */
    public static float[] move(float[] start, float dxPx, float dyPx, int hostW, int hostH, float density) {
        float dx = dxPx / Math.max(1, hostW);
        float dy = dyPx / Math.max(1, hostH);
        return clamp(new float[]{start[0] + dx, start[1] + dy, start[2], start[3]}, hostW, hostH, density);
    }

    /** 拖四角缩放：corner 为 HIT_NW / HIT_NE / HIT_SW / HIT_SE。 */
    public static float[] resize(float[] start, int corner, float dxPx, float dyPx, int hostW, int hostH, float density) {
        float dx = dxPx / Math.max(1, hostW);
        float dy = dyPx / Math.max(1, hostH);
        float x = start[0];
        float y = start[1];
        float w = start[2];
        float h = start[3];
        boolean east = corner == HIT_NE || corner == HIT_SE;
        boolean south = corner == HIT_SW || corner == HIT_SE;
        if (east) w += dx;
        else {
            w -= dx;
            x += dx;
        }
        if (south) h += dy;
        else {
            h -= dy;
            y += dy;
        }
        float minW = minRatio(MIN_W_DP, hostW, density);
        float minH = minRatio(MIN_H_DP, hostH, density);
        if (w < minW) {
            if (!east) x = start[0] + start[2] - minW;
            w = minW;
        }
        if (h < minH) {
            if (!south) y = start[1] + start[3] - minH;
            h = minH;
        }
        if (x < 0f) {
            w += x;
            x = 0f;
        }
        if (y < 0f) {
            h += y;
            y = 0f;
        }
        if (x + w > 1f) {
            if (!east) x = 1f - w;
            else w = 1f - x;
        }
        if (y + h > 1f) {
            if (!south) y = 1f - h;
            else h = 1f - y;
        }
        return clamp(new float[]{x, y, w, h}, hostW, hostH, density);
    }

    /**
     * 命中测试：先四角把手（热区为 cornerPx 半径的方形），再矩形主体，其余返回 HIT_NONE。
     */
    public static int hit(float[] r, float px, float py, int hostW, int hostH, float density, float cornerPx) {
        float x = r[0] * hostW;
        float y = r[1] * hostH;
        float w = r[2] * hostW;
        float h = r[3] * hostH;
        float t = Math.max(cornerPx, 16f * Math.max(0.1f, density));
        if (near(px, py, x, y, t)) return HIT_NW;
        if (near(px, py, x + w, y, t)) return HIT_NE;
        if (near(px, py, x, y + h, t)) return HIT_SW;
        if (near(px, py, x + w, y + h, t)) return HIT_SE;
        if (px >= x && px <= x + w && py >= y && py <= y + h) return HIT_BODY;
        return HIT_NONE;
    }

    private static boolean near(float px, float py, float cx, float cy, float t) {
        return Math.abs(px - cx) <= t && Math.abs(py - cy) <= t;
    }

    private static float minRatio(float minDp, int hostPx, float density) {
        return Math.min(1f, minDp * Math.max(0.1f, density) / Math.max(1, hostPx));
    }

    private static float safe(float v, float fallback) {
        return Float.isFinite(v) ? v : fallback;
    }
}
