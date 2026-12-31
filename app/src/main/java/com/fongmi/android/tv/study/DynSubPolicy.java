package com.fongmi.android.tv.study;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 动态字幕（生词本学习状态 + 单词集词表联动字幕）纯策略：与网页预览 learnClassForWord / tokenizeHtml 一致。
 * 纯 Java 实现（不依赖 Android 类），便于 JVM 单测；具体 Span 创建由 {@link DynSubSpans} 负责。
 */
public final class DynSubPolicy {

    public static final String MASTER_FADE = "fade";
    public static final String MASTER_NORMAL = "normal";

    /** 字幕匹配词表范围：仅生词本 / 生词本+全部单词集 / 生词本+指定单词集 */
    public static final String MATCH_BOOK = "book";
    public static final String MATCH_ALL = "all";
    public static final String MATCH_SET_PREFIX = "set:";

    /** 不会：暖红文字 + 红色下划线 + 淡红底色（对应网页 .lw-unknown） */
    public static final int UNKNOWN_FG = 0xFFFF8A7A;
    public static final int UNKNOWN_BG = 0x1AFF6B5E;
    /** 模糊：暖黄文字 + 黄色下划线 + 淡黄底色（对应网页 .lw-fuzzy，Android 下划线随文字色故用暖黄） */
    public static final int FUZZY_FG = 0xFFFFE08A;
    public static final int FUZZY_BG = 0x1AFBBF24;
    /** 词表词：浅蓝文字 + 蓝色点状下划线 + 淡蓝底色（对应网页 .lw-listed） */
    public static final int LISTED_FG = 0xFFB7D4FF;
    public static final int LISTED_LINE = 0xFF6FA8FF;
    public static final int LISTED_BG = 0x144C8DFF;
    /** 认识·变淡：56% 不透明白色（对应网页 opacity .56） */
    public static final int KNOWN_FADE_FG = 0x8FFFFFFF;

    /** 与网页 WORD_TOKEN_RE 一致：支持缩写撇号与连字符单词 */
    private static final Pattern WORD_RE = Pattern.compile("[A-Za-z]+(?:['’\\-][A-Za-z]+)*");

    public enum Style {
        NONE,
        UNKNOWN,
        FUZZY,
        LISTED,
        KNOWN_FADE,
        KNOWN_NORMAL
    }

    public static final class TokenSpan {
        public final int start;
        public final int end;
        public final String word;
        public final Style style;

        TokenSpan(int start, int end, String word, Style style) {
            this.start = start;
            this.end = end;
            this.word = word;
            this.style = style;
        }
    }

    private DynSubPolicy() {
    }

    /** 与网页 / StudyData.normalizeSearchText 一致：弯撇号转直撇号、小写并去首尾空白。 */
    public static String normalizeWord(String word) {
        return word == null ? "" : word.replace('’', '\'').toLowerCase(Locale.ROOT).trim();
    }

    public static String normalizeMasterStyle(String style) {
        return MASTER_NORMAL.equals(style) ? MASTER_NORMAL : MASTER_FADE;
    }

    /** 与网页 normalizedDynMatch 一致：未设置默认 all；book/all 合法；set:<id> 必须仍存在，否则回退 book。 */
    public static String normalizeMatchMode(String mode, Set<String> validSetIds) {
        String m = (mode == null || mode.isEmpty()) ? MATCH_ALL : mode;
        if (MATCH_BOOK.equals(m) || MATCH_ALL.equals(m)) return m;
        if (m.startsWith(MATCH_SET_PREFIX)) {
            String id = m.substring(MATCH_SET_PREFIX.length());
            if (validSetIds != null && validSetIds.contains(id)) return m;
        }
        return MATCH_BOOK;
    }

    /** 由生词本收藏列表构建「规范化单词 → 规范化学习状态」索引。 */
    public static Map<String, String> buildStatusIndex(List<WordEntry> entries) {
        Map<String, String> map = new java.util.LinkedHashMap<>();
        if (entries == null) return map;
        for (WordEntry e : entries) {
            if (e == null) continue;
            String w = normalizeWord(e.word);
            if (w.isEmpty()) continue;
            map.put(w, WordbookStore.normalizeStatus(e.status));
        }
        return map;
    }

    public static Style styleForToken(String token, Map<String, String> statusByWord, boolean enabled, String masterStyle) {
        return styleForToken(token, statusByWord, null, enabled, masterStyle);
    }

    /** 学习状态优先；未收藏但在匹配范围内的单词集词表中的词显示 LISTED（与网页 learnClassForWord 一致）。 */
    public static Style styleForToken(String token, Map<String, String> statusByWord, Set<String> listedWords,
                                      boolean enabled, String masterStyle) {
        if (!enabled) return Style.NONE;
        String key = normalizeWord(token);
        if (key.isEmpty()) return Style.NONE;
        String st = statusByWord != null ? statusByWord.get(key) : null;
        if (st != null) {
            switch (WordbookStore.normalizeStatus(st)) {
                case WordbookStore.STATUS_KNOWN:
                    return MASTER_NORMAL.equals(normalizeMasterStyle(masterStyle)) ? Style.KNOWN_NORMAL : Style.KNOWN_FADE;
                case WordbookStore.STATUS_FUZZY:
                    return Style.FUZZY;
                case WordbookStore.STATUS_UNKNOWN:
                default:
                    return Style.UNKNOWN;
            }
        }
        if (listedWords != null && listedWords.contains(key)) return Style.LISTED;
        return Style.NONE;
    }

    public static List<TokenSpan> findStyledTokens(CharSequence text, Map<String, String> statusByWord, boolean enabled, String masterStyle) {
        return findStyledTokens(text, statusByWord, null, enabled, masterStyle);
    }

    /** 找出字幕文本里所有需要加动态样式的英文单词区间（不重叠、按位置升序）。 */
    public static List<TokenSpan> findStyledTokens(CharSequence text, Map<String, String> statusByWord, Set<String> listedWords,
                                                  boolean enabled, String masterStyle) {
        List<TokenSpan> out = new ArrayList<>();
        if (!enabled || text == null || text.length() == 0) return out;
        boolean hasStatus = statusByWord != null && !statusByWord.isEmpty();
        boolean hasListed = listedWords != null && !listedWords.isEmpty();
        if (!hasStatus && !hasListed) return out;
        Matcher m = WORD_RE.matcher(text);
        while (m.find()) {
            String token = m.group();
            Style style = styleForToken(token, statusByWord, listedWords, true, masterStyle);
            if (style != Style.NONE) out.add(new TokenSpan(m.start(), m.end(), token, style));
        }
        return out;
    }

    /** 掌握进度百分比（0–100）。 */
    public static int masteryPercent(int known, int total) {
        if (total <= 0 || known <= 0) return 0;
        if (known >= total) return 100;
        return Math.round(known * 100f / total);
    }
}
