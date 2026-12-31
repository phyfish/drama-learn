package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;
import androidx.media3.ui.SubtitleView;

/**
 * 把统一的字幕缩放参数应用到 Media3 {@link SubtitleView}（含位图字幕）。
 * <p>
 * 关键实现细节：Media3 本分支的 {@code SubtitleView} 内部用 {@code bitmapSizeScale}
 * 控制位图字幕（PGS / VobSub / DVD-SUB 等 {@code Cue.bitmap != null}）的宽高，
 * 而 {@code bitmapSizeScale} 只在 {@link SubtitleView#addTextSize(float)} /
 * {@code subTextSize(float)} 中按 {@code defaultTextSize / 0.0533} 更新，
 * 直接调用 {@code setFractionalTextSize} 不会更新位图缩放。
 * 因此这里用「目标字号 - 当前字号」的差值调用 {@code addTextSize(delta)}，
 * 一次同时精确设置文字字号与位图缩放，全程只用公开 API，不反射内部字段。
 */
public final class SubtitleViewStyle {

    private SubtitleViewStyle() {
    }

    public static void applySize(@Nullable SubtitleView view, float storedTextSize) {
        if (view == null) return;
        // 强制剥离内嵌 AbsoluteSizeSpan 字号（ASS/HTML/TTML 内嵌 font size），否则部分格式字词不随全局缩放
        view.setApplyEmbeddedFontSizes(false);
        float target = SubtitleScalePolicy.effectiveTextSize(storedTextSize);
        float current = view.getTextSize();
        float delta = target - current;
        if (Math.abs(delta) > 1e-6f) view.addTextSize(delta);
    }

    public static void apply(@Nullable SubtitleView view, float storedTextSize, float bottomPosition,
                             boolean applyPosition) {
        applySize(view, storedTextSize);
        if (view == null || !applyPosition) return;
        view.setBottomPosition(SubtitleScalePolicy.clampPosition(bottomPosition));
    }
}
