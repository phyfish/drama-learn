package com.fongmi.android.tv.study;

import android.text.SpannableStringBuilder;
import android.text.Spanned;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 手机端字幕语言过滤的 Span 版本：
 * 与 {@link SubLangPolicy#filterTexts} 使用同一套分组回退规则，但不把富文本转成纯 String，
 * 保留 SRT / VTT / TTML 等文本字幕的样式 Span。只由手机播放页调用，不影响 TV 路径。
 */
public final class SubLangSpans {

    private SubLangSpans() {
    }

    public static List<CharSequence> filterGroup(List<CharSequence> sources, String mode) {
        List<CharSequence> source = sources == null ? Collections.emptyList() : sources;
        String m = SubLangPolicy.normalizeMode(mode);
        List<CharSequence> out = new ArrayList<>(source.size());
        if (SubLangPolicy.isBilingual(m)) {
            out.addAll(source);
            return out;
        }

        List<List<SubLangPolicy.Segment>> allSegments = new ArrayList<>(source.size());
        boolean groupHasTarget = false;
        for (CharSequence item : source) {
            String raw = item == null ? "" : item.toString();
            List<SubLangPolicy.Segment> segments = SubLangPolicy.splitLangSegments(raw);
            allSegments.add(segments);
            if (!groupHasTarget && SubLangPolicy.hasLanguage(segments, m)) groupHasTarget = true;
        }
        if (!groupHasTarget) {
            out.addAll(source);
            return out;
        }

        for (int i = 0; i < source.size(); i++) {
            CharSequence item = source.get(i);
            out.add(item == null ? "" : visibleText(item, allSegments.get(i), m));
        }
        return out;
    }

    private static CharSequence visibleText(CharSequence source, List<SubLangPolicy.Segment> segments, String mode) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        int previousLine = -1;
        boolean first = true;
        boolean sourceSpanned = source instanceof Spanned;
        for (SubLangPolicy.Segment segment : segments) {
            if (!mode.equals(segment.lang) && !SubLangPolicy.LANG_NEUTRAL.equals(segment.lang)) continue;
            if (!first) out.append(segment.line == previousLine ? " " : "\n");
            if (sourceSpanned) {
                SpannableStringBuilder piece = new SpannableStringBuilder(source.subSequence(segment.start, segment.end));
                out.append(piece);
            } else {
                out.append(source, segment.start, segment.end);
            }
            previousLine = segment.line;
            first = false;
        }
        return out;
    }
}
