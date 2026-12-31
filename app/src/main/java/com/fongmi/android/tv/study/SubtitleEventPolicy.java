package com.fongmi.android.tv.study;

import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.List;

/**
 * 字幕事件分层策略（纯 Java）：识别字幕组声明、TL Note、音效说明等非对白事件。
 * 只使用文本规则；识别不了的普通文本继续按对白处理，避免误杀。
 */
public final class SubtitleEventPolicy {

    private static final Pattern BRACKET_ONLY = Pattern.compile(
            "^\\s*[\\[【(（][^\\[\\]【】()（）]*[\\]】)）]\\s*$", Pattern.DOTALL);
    private static final Pattern SYMBOL_ONLY = Pattern.compile(
            "^[\\s\\p{Punct}♪♫♬♩~～·—–\\-+=_*#@%&|/\\\\]+$");
    private static final Pattern URL = Pattern.compile("(?i)(https?://|www\\.|www．)");
    private static final Pattern STRONG_CREDIT = Pattern.compile(
            "(?iu)(字幕组|字幕組|本字幕|字幕由|字幕制作|字幕製作|仅供学习|僅供學習|请支持正版|請支持正版|支持正版|招募翻译|招募翻譯"
                    + "|TL\\s*Note|Translator'?s?\\s+[Nn]ote|Fansub|Subtitles?\\s+by|Subbed\\s+by|Timing\\s+by"
                    + "|Typeset(?:ting)?\\s+by|Proofread(?:ing)?\\s+by|Translated\\s+by|All rights reserved"
                    + "|support the official release)");
    private static final Pattern CREDIT_PREFIX = Pattern.compile(
            "(?m)^\\s*(?:翻译|翻譯|校对|校對|时间轴|時間軸|压制|壓制|片源|润色|潤色|后期|後期|监制|監製|出品|字幕)\\s*[:：]");

    private SubtitleEventPolicy() {
    }

    /** 是否属于注释 / 制作声明 / 音效说明等非对白事件。 */
    public static boolean isAnnotation(CharSequence raw) {
        if (raw == null) return false;
        String text = raw.toString().replace('\u00A0', ' ').trim();
        if (text.isEmpty()) return false;
        if (SYMBOL_ONLY.matcher(text).matches()) return true;
        if (BRACKET_ONLY.matcher(text).matches()) return true;
        if (URL.matcher(text).find()) return true;
        if (STRONG_CREDIT.matcher(text).find()) return true;
        return CREDIT_PREFIX.matcher(text).find();
    }

    public static boolean isDialogue(CharSequence raw) {
        return !isAnnotation(raw);
    }

    /** 逐行找出注释 / 制作声明区间，避免一行注释误伤同一 Cue 里的对白行。 */
    public static List<int[]> annotationRanges(CharSequence raw) {
        List<int[]> out = new ArrayList<>();
        if (raw == null) return out;
        String text = raw.toString();
        int lineStart = 0;
        while (lineStart <= text.length()) {
            int newline = text.indexOf('\n', lineStart);
            int lineEnd = newline < 0 ? text.length() : newline;
            if (isAnnotation(text.substring(lineStart, lineEnd))) out.add(new int[]{lineStart, lineEnd});
            if (newline < 0) break;
            lineStart = newline + 1;
        }
        return out;
    }

    /** 把注释行替换成等长空格，保持偏移不变；用于搜索 / AB 选词。 */
    public static String maskAnnotations(CharSequence raw) {
        if (raw == null) return null;
        String text = raw.toString();
        List<int[]> ranges = annotationRanges(text);
        if (ranges.isEmpty()) return text;
        char[] chars = text.toCharArray();
        for (int[] range : ranges) {
            for (int i = range[0]; i < range[1]; i++) chars[i] = ' ';
        }
        return new String(chars);
    }
}
