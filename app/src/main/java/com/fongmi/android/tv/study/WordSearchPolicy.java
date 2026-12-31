package com.fongmi.android.tv.study;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 字幕单词搜索与高亮跳转纯策略（对应网页 buildSearchModel / findQuerySpans / isWordSearchQuery / goToSearchMatch）。
 * <p>
 * 规则与网页一致：
 * 1. 规范化只做弯引号 ’ → 直引号 ' 与小写化（坐标长度不变），再 trim。
 * 2. 纯英文（含撇号/连字符连接，如 don't、mother-in-law）走「词首前缀」匹配：
 *    friend 命中 friend / friends / friend's 的前 6 个字符，不命中 boyfriend。
 * 3. 其余查询（中文、带空格短语、数字等）走子串包含匹配（不重叠）。
 * 4. 字幕语言为非双语时，只统计目标语言片段（被隐藏的语言与 neutral 纯符号段均不参与匹配与计数）。
 */
public final class WordSearchPolicy {

    private static final Pattern WORD_TOKEN = Pattern.compile("[A-Za-z]+(?:['’\\-][A-Za-z]+)*");
    private static final Pattern WORD_QUERY = Pattern.compile("^[a-z]+(?:['\\-][a-z]+)*$");

    private WordSearchPolicy() {
    }

    /** 单处匹配区间（start/end 为当前显示文本的字符下标，ordinal 为全部命中中的全局序号，0 起）。 */
    public static final class Span {
        public final int start;
        public final int end;
        public final int ordinal;

        public Span(int start, int end, int ordinal) {
            this.start = start;
            this.end = end;
            this.ordinal = ordinal;
        }
    }

    /** 一次可跳转的命中位置（rowIndex 为过滤后列表下标）。 */
    public static final class Match {
        public final int rowIndex;
        public final long rowStartMs;
        public final int ordinal;

        Match(int rowIndex, long rowStartMs, int ordinal) {
            this.rowIndex = rowIndex;
            this.rowStartMs = rowStartMs;
            this.ordinal = ordinal;
        }
    }

    /** 搜索计算结果：过滤后的行、每行主/副字段的高亮区间、扁平化的全部命中（按文档顺序排列）。 */
    public static final class Result {
        public final String query;
        public final boolean wordMode;
        public final List<SubtitleTimeline.Row> rows;
        public final List<List<Span>> primarySpans;
        public final List<List<Span>> secondarySpans;
        public final List<Match> matches;
        public final int total;

        Result(String query, boolean wordMode, List<SubtitleTimeline.Row> rows,
               List<List<Span>> primarySpans, List<List<Span>> secondarySpans, List<Match> matches) {
            this.query = query;
            this.wordMode = wordMode;
            this.rows = rows;
            this.primarySpans = primarySpans;
            this.secondarySpans = secondarySpans;
            this.matches = matches;
            this.total = matches.size();
        }

        public Match matchAt(int index) {
            return index >= 0 && index < matches.size() ? matches.get(index) : null;
        }
    }

    public static String normalizeQuery(String raw) {
        return normalizeToken(raw).trim();
    }

    public static String normalizeToken(String text) {
        if (text == null) return "";
        return text.replace('’', '\'').toLowerCase(Locale.ROOT);
    }

    public static boolean isWordMode(String normalizedQuery) {
        return normalizedQuery != null && WORD_QUERY.matcher(normalizedQuery).matches();
    }

    /**
     * 在「已经过字幕语言显示过滤的可见行」上计算搜索过滤与全部命中区间。
     * 入参 visibleRows 的行文本即界面实际显示的文本，因此区间下标可直接用于高亮绘制。
     */
    public static Result compute(List<SubtitleTimeline.Row> visibleRows, String rawQuery, String langMode) {
        List<SubtitleTimeline.Row> source = visibleRows == null ? Collections.emptyList() : visibleRows;
        String q = normalizeQuery(rawQuery);
        if (q.isEmpty()) {
            return new Result(q, false, source, emptySpanLists(source.size()), emptySpanLists(source.size()), Collections.emptyList());
        }
        String mode = SubLangPolicy.normalizeMode(langMode);
        boolean bilingual = SubLangPolicy.isBilingual(mode);
        boolean wordMode = isWordMode(q);

        List<SubtitleTimeline.Row> filteredRows = new ArrayList<>();
        List<List<Span>> primarySpans = new ArrayList<>();
        List<List<Span>> secondarySpans = new ArrayList<>();
        List<Match> matches = new ArrayList<>();

        for (SubtitleTimeline.Row row : source) {
            if (row == null) continue;
            String pText = row.primary() != null ? row.primary().text() : null;
            String sText = row.secondary() != null ? row.secondary().text() : null;
            pText = SubtitleEventPolicy.maskAnnotations(pText);
            sText = SubtitleEventPolicy.maskAnnotations(sText);
            List<int[]> pRaw = spansForField(pText, q, wordMode, bilingual, mode);
            List<int[]> sRaw = spansForField(sText, q, wordMode, bilingual, mode);
            if (pRaw.isEmpty() && sRaw.isEmpty()) continue;

            int rowIndex = filteredRows.size();
            filteredRows.add(row);
            List<Span> pList = new ArrayList<>(pRaw.size());
            List<Span> sList = new ArrayList<>(sRaw.size());
            for (int[] r : pRaw) {
                int ord = matches.size();
                pList.add(new Span(r[0], r[1], ord));
                matches.add(new Match(rowIndex, row.startMs(), ord));
            }
            for (int[] r : sRaw) {
                int ord = matches.size();
                sList.add(new Span(r[0], r[1], ord));
                matches.add(new Match(rowIndex, row.startMs(), ord));
            }
            primarySpans.add(pList);
            secondarySpans.add(sList);
        }
        return new Result(q, wordMode, filteredRows, primarySpans, secondarySpans, matches);
    }

    /** 返回字段内所有 [start, end) 区间（相对 text 下标），按位置升序。 */
    private static List<int[]> spansForField(String text, String q, boolean wordMode, boolean bilingual, String mode) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        if (bilingual) return findSpansInSlice(text, 0, text.length(), q, wordMode);
        List<SubLangPolicy.Segment> segments = SubLangPolicy.splitLangSegments(text);
        List<int[]> out = new ArrayList<>();
        for (SubLangPolicy.Segment seg : segments) {
            // 与网页 buildSearchModel 一致：只搜目标语言片段，跳过 neutral 与隐藏语言
            if (!mode.equals(seg.lang)) continue;
            out.addAll(findSpansInSlice(text, seg.start, seg.end, q, wordMode));
        }
        return out;
    }

    private static List<int[]> findSpansInSlice(String text, int fromIdx, int toIdx, String q, boolean wordMode) {
        if (fromIdx >= toIdx || q.isEmpty()) return Collections.emptyList();
        String sub = text.substring(fromIdx, toIdx);
        List<int[]> out = new ArrayList<>();
        if (wordMode) {
            Matcher matcher = WORD_TOKEN.matcher(sub);
            while (matcher.find()) {
                String token = normalizeToken(matcher.group());
                if (token.startsWith(q)) {
                    int start = fromIdx + matcher.start();
                    out.add(new int[]{start, start + q.length()});
                }
            }
        } else {
            String norm = normalizeToken(sub);
            int from = 0;
            int pos;
            while ((pos = norm.indexOf(q, from)) != -1) {
                out.add(new int[]{fromIdx + pos, fromIdx + pos + q.length()});
                from = pos + q.length();
            }
        }
        return out;
    }

    /** 循环跳转下标（与网页 ((index % total) + total) % total 一致）；无命中返回 -1。 */
    public static int wrapIndex(int requested, int total) {
        if (total <= 0) return -1;
        return ((requested % total) + total) % total;
    }

    /** 重建匹配模型后校准当前下标（与网页 wsIndex 重置规则一致）。 */
    public static int clampIndexAfterRebuild(int currentIndex, boolean queryChanged, int total) {
        if (total <= 0) return -1;
        if (queryChanged || currentIndex < 0 || currentIndex >= total) return 0;
        return currentIndex;
    }

    private static List<List<Span>> emptySpanLists(int size) {
        List<List<Span>> lists = new ArrayList<>(size);
        for (int i = 0; i < size; i++) lists.add(Collections.emptyList());
        return lists;
    }
}
