package com.fongmi.android.tv.study;

/**
 * 非模态词卡定位（对齐网页预览 placeDictCard）：
 * 水平方向以点击词中心 X 居中，纵向放在点击词底部下方 gapPx，四边留 padPx 夹在宿主屏幕范围内。
 * 纯 Java 计算，不依赖 Android 框架，便于单测。
 */
public final class WordCardPlacement {

    private WordCardPlacement() {
    }

    /**
     * @param anchorX 点击词中心在屏幕上的 X（px）
     * @param anchorY 点击词底部在屏幕上的 Y（px）
     * @return int[]{left, top}，屏幕坐标（px）
     */
    public static int[] place(float anchorX, float anchorY, int cardW, int cardH, int hostW, int hostH, int padPx, int gapPx) {
        int safeHostW = Math.max(1, hostW);
        int safeHostH = Math.max(1, hostH);
        int maxLeft = Math.max(padPx, safeHostW - cardW - padPx);
        int minLeft = Math.min(padPx, maxLeft);
        int left = clamp(Math.round(anchorX - cardW / 2f), minLeft, maxLeft);

        int maxTop = Math.max(padPx, safeHostH - cardH - padPx);
        int minTop = Math.min(padPx, maxTop);
        int top = clamp(Math.round(anchorY + gapPx), minTop, maxTop);
        return new int[]{left, top};
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}
