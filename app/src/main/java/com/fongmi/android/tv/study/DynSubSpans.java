package com.fongmi.android.tv.study;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 把 {@link DynSubPolicy} 计算出的英文学习状态 / 词表词区间转成 Android 文本 Span。
 * 中文译文行和其他非英文文本保持原样，不叠加整句状态；始终复制新的 SpannableStringBuilder，
 * 不修改传入的原字幕文本（避免污染 Cue 缓存）。
 */
public final class DynSubSpans {

    private DynSubSpans() {
    }

    public static CharSequence apply(CharSequence text, Map<String, String> statusByWord, boolean enabled, String masterStyle) {
        return apply(text, statusByWord, null, enabled, masterStyle);
    }

    public static CharSequence apply(CharSequence text, Map<String, String> statusByWord, Set<String> listedWords,
                                     boolean enabled, String masterStyle) {
        if (TextUtils.isEmpty(text)) return text;
        List<int[]> annotationRanges = SubtitleEventPolicy.annotationRanges(text);
        List<DynSubPolicy.TokenSpan> ranges = DynSubPolicy.findStyledTokens(text, statusByWord, listedWords, enabled, masterStyle);
        if (!annotationRanges.isEmpty()) {
            ranges.removeIf(range -> inside(range.start, annotationRanges));
        }
        if (ranges.isEmpty()) return text;
        SpannableStringBuilder builder = new SpannableStringBuilder(text);
        for (DynSubPolicy.TokenSpan r : ranges) {
            switch (r.style) {
                case UNKNOWN:
                    builder.setSpan(new ForegroundColorSpan(DynSubPolicy.UNKNOWN_FG), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    builder.setSpan(new UnderlineSpan(), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    builder.setSpan(new BackgroundColorSpan(DynSubPolicy.UNKNOWN_BG), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case FUZZY:
                    builder.setSpan(new ForegroundColorSpan(DynSubPolicy.FUZZY_FG), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    builder.setSpan(new UnderlineSpan(), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    builder.setSpan(new BackgroundColorSpan(DynSubPolicy.FUZZY_BG), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case LISTED:
                    builder.setSpan(new ForegroundColorSpan(DynSubPolicy.LISTED_FG), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    builder.setSpan(new DottedUnderlineSpan(), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    builder.setSpan(new BackgroundColorSpan(DynSubPolicy.LISTED_BG), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case KNOWN_FADE:
                    builder.setSpan(new ForegroundColorSpan(DynSubPolicy.KNOWN_FADE_FG), r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    break;
                case KNOWN_NORMAL:
                case NONE:
                default:
                    break;
            }
        }
        return builder;
    }

    private static boolean inside(int index, List<int[]> ranges) {
        for (int[] range : ranges) {
            if (index >= range[0] && index < range[1]) return true;
        }
        return false;
    }
}
