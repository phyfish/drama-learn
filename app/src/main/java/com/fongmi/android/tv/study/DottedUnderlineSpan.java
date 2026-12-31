package com.fongmi.android.tv.study;

import android.graphics.DashPathEffect;
import android.os.Build;
import android.text.TextPaint;
import android.text.style.CharacterStyle;

/**
 * 词表词（在单词集里、尚未收藏到生词本）的蓝色点状下划线 Span（对应网页 .lw-listed 的 dotted underline）。
 *
 * <p>不继承 ReplacementSpan，因此不改变 {@code StaticLayout} 字符坐标（画面点词命中与列表点击词位置保持精确）。
 * Android 10+ 的 TextLine 通过 TextPaint 公共字段 {@code underlineColor/underlineThickness} 走 drawStroke 画线，
 * 该方法绘制矩形时使用同一个带 {@link DashPathEffect} 的 TextPaint，因此能得到真正的点状线；低版本回退细下划线。
 */
public final class DottedUnderlineSpan extends CharacterStyle {

    @Override
    public void updateDrawState(TextPaint tp) {
        if (tp == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            float textSize = tp.getTextSize();
            float thickness = Math.max(1.5f, textSize * 0.075f);
            float on = Math.max(2.5f, textSize * 0.17f);
            float off = Math.max(2.5f, textSize * 0.14f);
            tp.setColor(DynSubPolicy.LISTED_FG);
            tp.underlineColor = DynSubPolicy.LISTED_LINE;
            tp.underlineThickness = thickness;
            tp.setPathEffect(new DashPathEffect(new float[]{on, off}, 0f));
        } else {
            tp.setUnderlineText(true);
            tp.setColor(DynSubPolicy.LISTED_LINE);
        }
    }
}
