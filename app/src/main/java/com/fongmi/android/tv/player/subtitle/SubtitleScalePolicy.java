package com.fongmi.android.tv.player.subtitle;

/**
 * 字幕缩放与位置调节统一策略（纯 Java，不依赖 Android 类，便于 JUnit 直测）。
 * <p>
 * 所有字幕形态共用同一组参数：
 * <ul>
 *   <li>主字幕 SubtitleView（SRT / VTT / TTML / WebVTT / mov_text 等文本轨，以及回退到
 *       SubtitleView 的文本字幕）：fractional text size + bottom position，同时同步
 *       位图字幕（PGS / VobSub / DVD-SUB / DVB）的 bitmapSizeScale；</li>
 *   <li>原生 libass 渲染的 ASS/SSA：fontScale = textSize / 0.0533（0.5~2.5）；</li>
 *   <li>MPV 自绘字幕：sub-scale + sub-pos；</li>
 *   <li>副字幕轨顶部 SubtitleView：跟随同一 textSize 缩放，位置保持顶部。</li>
 * </ul>
 * textSize 为 0 表示「未自定义，使用默认字号」，此时按 DEFAULT_TEXT_SIZE 生效，
 * 且原生缩放比例返回 1.0，便于「重置」同时复位所有字幕形态。
 */
public final class SubtitleScalePolicy {

    public static final float DEFAULT_TEXT_SIZE = 0.0533f;
    public static final float MIN_TEXT_SIZE = 0.02f;
    /** 约等于默认字号的 2.49 倍，与 ASS / MPV 原生 sub-scale 上限 2.5 对齐。 */
    public static final float MAX_TEXT_SIZE = 0.133f;
    public static final float TEXT_STEP = 0.002f;

    public static final float DEFAULT_POSITION = 0f;
    public static final float MIN_POSITION = -0.5f;
    public static final float MAX_POSITION = 1.0f;
    public static final float POSITION_STEP = 0.01f;

    public static final double MIN_SCALE = 0.5d;
    public static final double MAX_SCALE = 2.5d;

    private SubtitleScalePolicy() {
    }

    /** 实际生效的字号比例：0（或非法负数）回落默认字号。 */
    public static float effectiveTextSize(float stored) {
        if (!(stored > 0f) || Float.isInfinite(stored)) return DEFAULT_TEXT_SIZE;
        return clampTextSize(stored);
    }

    public static float clampTextSize(float value) {
        if (Float.isNaN(value)) return DEFAULT_TEXT_SIZE;
        return Math.max(MIN_TEXT_SIZE, Math.min(MAX_TEXT_SIZE, value));
    }

    /** 放大（direction &gt; 0）/ 缩小（direction &lt; 0）一档字号。 */
    public static float nextTextSize(float currentEffective, int direction) {
        if (direction == 0) return clampTextSize(currentEffective);
        float base = effectiveTextSize(currentEffective);
        return clampTextSize(base + (direction > 0 ? TEXT_STEP : -TEXT_STEP));
    }

    public static float clampPosition(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) return DEFAULT_POSITION;
        return Math.max(MIN_POSITION, Math.min(MAX_POSITION, value));
    }

    /** 上移（direction &gt; 0）/ 下移（direction &lt; 0）一档位置。 */
    public static float nextPosition(float current, int direction) {
        if (direction == 0) return clampPosition(current);
        return clampPosition(clampPosition(current) + (direction > 0 ? POSITION_STEP : -POSITION_STEP));
    }

    /** 原生渲染（libass fontScale / mpv sub-scale）对应的倍率，0 或未自定义时为 1.0。 */
    public static double scaleForTextSize(float textSize) {
        if (!(textSize > 0f) || Float.isInfinite(textSize)) return 1.0d;
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, textSize / (double) DEFAULT_TEXT_SIZE));
    }
}
