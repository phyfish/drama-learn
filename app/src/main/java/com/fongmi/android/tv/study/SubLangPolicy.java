package com.fongmi.android.tv.study;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 字幕语言显示（对应网页预览「双语 / 仅中文（隐藏英文） / 仅英文（隐藏中文）」）。
 * 纯 Java 实现，不依赖 Android 类，可直接跑 JVM 单测。
 *
 * 规则与网页 splitLangSegments / cueLangView 保持一致：
 * 1. 先按 \n 拆行：纯中文行判 zh，纯拉丁字母行判 en，无 CJK 也无拉丁字母的行判 neutral（两种模式都保留）。
 * 2. 同一行中英混排时，在 CJK 字符（含中文/全角标点区间）与 ASCII 字母数字边界拆分，空格/撇号等中间字符并入当前片段。
 * 3. 同一段连续片段属于同一原始行时用空格拼接，跨行用 \n 拼接。
 * 4. 单语兜底：整组文本（CueGroup 或一条主+副字幕行）里没有目标语言时原样保留，不会变成空白。
 */
public final class SubLangPolicy {

    public static final String MODE_BILINGUAL = "bilingual";
    public static final String MODE_ZH = "zh";
    public static final String MODE_EN = "en";

    public static final String LANG_ZH = "zh";
    public static final String LANG_EN = "en";
    public static final String LANG_NEUTRAL = "neutral";

    private SubLangPolicy() {
    }

    public static final class Segment {
        public final int start;
        public final int end;
        public final String lang;
        public final int line;

        Segment(int start, int end, String lang, int line) {
            this.start = start;
            this.end = end;
            this.lang = lang;
            this.line = line;
        }
    }

    public static String normalizeMode(String mode) {
        if (MODE_ZH.equals(mode)) return MODE_ZH;
        if (MODE_EN.equals(mode)) return MODE_EN;
        return MODE_BILINGUAL;
    }

    public static boolean isBilingual(String mode) {
        return MODE_BILINGUAL.equals(normalizeMode(mode));
    }

    /** 三档循环：bilingual → zh → en → bilingual（供动作栏单击循环切换）。 */
    public static String nextMode(String mode) {
        String current = normalizeMode(mode);
        if (MODE_BILINGUAL.equals(current)) return MODE_ZH;
        if (MODE_ZH.equals(current)) return MODE_EN;
        return MODE_BILINGUAL;
    }

    private static boolean isCjkCore(char c) {
        return (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0x4E00 && c <= 0x9FFF)
                || (c >= 0xF900 && c <= 0xFAFF)
                || (c >= 0x3040 && c <= 0x30FF)
                || (c >= 0xAC00 && c <= 0xD7AF);
    }

    private static boolean isCjkAny(char c) {
        return isCjkCore(c) || (c >= 0x3000 && c <= 0x303F) || (c >= 0xFF00 && c <= 0xFFEF);
    }

    private static boolean isLatinLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static boolean isLatinLetterOrDigit(char c) {
        return isLatinLetter(c) || (c >= '0' && c <= '9');
    }

    private static void push(List<Segment> out, String src, int s, int e, String lang, int line) {
        while (s < e && Character.isWhitespace(src.charAt(s))) s++;
        while (e > s && Character.isWhitespace(src.charAt(e - 1))) e--;
        if (e > s) out.add(new Segment(s, e, lang, line));
    }

    /** 与网页 splitLangSegments 一致的语言分段。 */
    public static List<Segment> splitLangSegments(String text) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        List<Segment> out = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        int offset = 0;
        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            String raw = lines[lineIndex];
            int lineStart = offset;
            offset += raw.length() + 1;
            boolean hasCjk = false;
            boolean hasLatin = false;
            for (int i = 0; i < raw.length(); i++) {
                char ch = raw.charAt(i);
                if (isCjkCore(ch)) hasCjk = true;
                else if (isLatinLetter(ch)) hasLatin = true;
            }
            if (!hasCjk && !hasLatin) {
                push(out, text, lineStart, lineStart + raw.length(), LANG_NEUTRAL, lineIndex);
                continue;
            }
            if (!hasLatin) {
                push(out, text, lineStart, lineStart + raw.length(), LANG_ZH, lineIndex);
                continue;
            }
            if (!hasCjk) {
                push(out, text, lineStart, lineStart + raw.length(), LANG_EN, lineIndex);
                continue;
            }
            int segStart = 0;
            char kind = 0; // 'z' = zh, 'e' = en, 0 = 尚未出现
            for (int i = 0; i < raw.length(); i++) {
                char ch = raw.charAt(i);
                char k = 0;
                if (isCjkAny(ch)) k = 'z';
                else if (isLatinLetterOrDigit(ch)) k = 'e';
                if (k != 0 && kind != 0 && k != kind) {
                    push(out, text, lineStart + segStart, lineStart + i, kind == 'z' ? LANG_ZH : LANG_EN, lineIndex);
                    segStart = i;
                }
                if (k != 0) kind = k;
            }
            if (kind != 0) {
                push(out, text, lineStart + segStart, lineStart + raw.length(), kind == 'z' ? LANG_ZH : LANG_EN, lineIndex);
            }
        }
        return out;
    }

    private static boolean hasLang(List<Segment> segments, String lang) {
        for (Segment s : segments) {
            if (lang.equals(s.lang)) return true;
        }
        return false;
    }

    /** 供 Span 级语言过滤判断整组是否包含目标语言。 */
    public static boolean hasLanguage(List<Segment> segments, String lang) {
        return hasLang(segments, lang);
    }

    /** 拼接指定语言片段 + neutral 片段（不做单语回退，调用方负责判断目标语言是否存在）。 */
    private static String joinVisibleSegments(String src, List<Segment> segments, String mode) {
        StringBuilder sb = new StringBuilder();
        int prevLine = -1;
        for (Segment seg : segments) {
            if (!mode.equals(seg.lang) && !LANG_NEUTRAL.equals(seg.lang)) continue;
            if (prevLine != -1) sb.append(seg.line == prevLine ? ' ' : '\n');
            sb.append(src, seg.start, seg.end);
            prevLine = seg.line;
        }
        return sb.toString();
    }

    /**
     * 过滤单段字幕文本（内置单段回退）：没有目标语言或模式为双语时原样返回。
     */
    public static String filterText(String text, String mode) {
        if (text == null) return "";
        String m = normalizeMode(mode);
        if (MODE_BILINGUAL.equals(m)) return text;
        List<Segment> segments = splitLangSegments(text);
        if (!hasLang(segments, m)) return text;
        return joinVisibleSegments(text, segments, m);
    }

    /**
     * 对同一组同时出现的文本（如 CueGroup 的多条 Cue）按整组判断回退：
     * 整组存在目标语言时逐条过滤（纯英文 Cue 在「仅中文」下会得到空串由上层隐藏）；
     * 整组没有目标语言时整组原样保留。
     * 返回列表与入参等长同序。
     */
    public static List<String> filterTexts(List<String> texts, String mode) {
        List<String> source = texts == null ? Collections.emptyList() : texts;
        String m = normalizeMode(mode);
        if (MODE_BILINGUAL.equals(m)) return new ArrayList<>(source);
        List<List<Segment>> allSegments = new ArrayList<>(source.size());
        boolean groupHasTarget = false;
        for (String item : source) {
            List<Segment> segs = splitLangSegments(item);
            allSegments.add(segs);
            if (!groupHasTarget && hasLang(segs, m)) groupHasTarget = true;
        }
        List<String> out = new ArrayList<>(source.size());
        if (!groupHasTarget) {
            out.addAll(source);
            return out;
        }
        for (int i = 0; i < source.size(); i++) {
            String item = source.get(i);
            out.add(item == null ? "" : joinVisibleSegments(item, allSegments.get(i), m));
        }
        return out;
    }

    /** 过滤字幕内容面板的一行（主、副字幕联合判断回退），保留原 Cue 的 startMs/endMs。 */
    public static SubtitleTimeline.Row filterRow(SubtitleTimeline.Row row, String mode) {
        if (row == null) return null;
        String m = normalizeMode(mode);
        if (MODE_BILINGUAL.equals(m)) return row;
        String p = row.primary() != null ? row.primary().text() : "";
        String s = row.secondary() != null ? row.secondary().text() : "";
        List<String> pair = new ArrayList<>(2);
        pair.add(p);
        pair.add(s);
        List<String> filtered = filterTexts(pair, m);
        String np = row.primary() != null ? filtered.get(0) : null;
        String ns = row.secondary() != null ? filtered.get(1) : null;
        if (np != null && np.isEmpty()) np = null;
        if (ns != null && ns.isEmpty()) ns = null;
        if (np == null && ns == null) return row;
        SubtitleTimeline.Cue newPrimary = np == null ? null
                : (np.equals(p) ? row.primary() : new SubtitleTimeline.Cue(row.primary().startMs(), row.primary().endMs(), np));
        SubtitleTimeline.Cue newSecondary = ns == null ? null
                : (ns.equals(s) ? row.secondary() : new SubtitleTimeline.Cue(row.secondary().startMs(), row.secondary().endMs(), ns));
        if (Objects.equals(newPrimary, row.primary()) && Objects.equals(newSecondary, row.secondary())) return row;
        return new SubtitleTimeline.Row(newPrimary, newSecondary);
    }

    /** 过滤字幕列表（双语时原列表直接返回，避免多余对象分配）。 */
    public static List<SubtitleTimeline.Row> filterRows(List<SubtitleTimeline.Row> rows, String mode) {
        if (rows == null || rows.isEmpty() || isBilingual(mode)) return rows;
        List<SubtitleTimeline.Row> out = new ArrayList<>(rows.size());
        for (SubtitleTimeline.Row row : rows) {
            SubtitleTimeline.Row filtered = filterRow(row, mode);
            if (filtered != null) out.add(filtered);
        }
        return out;
    }
}
