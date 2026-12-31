package com.fongmi.android.tv.study;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 单词集纯逻辑：集内排序（默认原始顺序 order）、收藏/训练词条转换、字幕匹配词表集合与 100 词分页。
 */
public final class WordSetPolicy {

    public static final String SORT_ORDER = "order";
    public static final String[] SET_SORTS = {
            SORT_ORDER, WordbookStore.SORT_ALPHA, WordbookStore.SORT_TIME_DESC,
            WordbookStore.SORT_TIME_ASC, WordbookStore.SORT_POS,
            WordbookStore.SORT_FAMILY, WordbookStore.SORT_MEANING
    };

    public static final int PAGE_SIZE = 100;

    /** 分页状态；pages=0 表示无需分页条（总数不超过 PAGE_SIZE）。 */
    public static final class Page {
        public final int start;
        public final int end;
        public final int pages;
        public final int page;

        Page(int start, int end, int pages, int page) {
            this.start = start;
            this.end = end;
            this.pages = pages;
            this.page = page;
        }
    }

    private WordSetPolicy() {
    }

    /** 与网页 wbPageState 一致：总数 <=100 不分页；页码越界自动夹取。 */
    public static Page pageState(int total, int requestedPage) {
        int n = Math.max(0, total);
        if (n <= PAGE_SIZE) return new Page(0, n, 0, 0);
        int pages = (n + PAGE_SIZE - 1) / PAGE_SIZE;
        int page = Math.max(0, Math.min(pages - 1, requestedPage));
        int start = page * PAGE_SIZE;
        int end = Math.min(n, start + PAGE_SIZE);
        return new Page(start, end, pages, page);
    }

    public static <T> List<T> slice(List<T> source, Page page) {
        if (source == null || source.isEmpty() || page == null) return new ArrayList<>();
        int from = Math.max(0, Math.min(page.start, source.size()));
        int to = Math.max(from, Math.min(page.end, source.size()));
        return new ArrayList<>(source.subList(from, to));
    }

    public static boolean isValidSetSort(String sort) {
        if (sort == null) return false;
        for (String s : SET_SORTS) {
            if (s.equals(sort)) return true;
        }
        return false;
    }

    /**
     * 集内排序（与网页 sortSetEntries + pos 比较一致）：
     * order 原顺序；alpha 字母；time-desc/asc 已收藏按收藏时间在前、未收藏保持原顺序附后；pos 按词性字母序。
     */
    public static List<WordEntry> sortSetEntries(List<WordEntry> entries, String sort, WordbookStore book) {
        List<WordEntry> out = new ArrayList<>();
        if (entries != null) {
            for (WordEntry e : entries) {
                if (e != null) out.add(WordTrainPolicy.copyEntry(e));
            }
        }
        if (SORT_ORDER.equals(sort) || sort == null) return out;
        if (WordGroupPolicy.isGroupSort(sort)) {
            return WordGroupPolicy.flattenGroups(WordGroupPolicy.buildGroups(out, sort, null));
        }

        if (WordbookStore.SORT_TIME_DESC.equals(sort) || WordbookStore.SORT_TIME_ASC.equals(sort)) {
            final boolean newest = WordbookStore.SORT_TIME_DESC.equals(sort);
            List<WordEntry> collected = new ArrayList<>();
            List<WordEntry> rest = new ArrayList<>();
            for (WordEntry e : out) {
                if (book != null && book.isFavorite(e.word)) collected.add(e);
                else rest.add(e);
            }
            collected.sort((a, b) -> {
                WordEntry fa = book.get(a.word);
                WordEntry fb = book.get(b.word);
                long ta = fa != null ? fa.addedAt : 0L;
                long tb = fb != null ? fb.addedAt : 0L;
                int d = Long.compare(ta, tb);
                if (newest) d = -d;
                return d != 0 ? d : a.word.compareToIgnoreCase(b.word);
            });
            collected.addAll(rest);
            return collected;
        }

        if (WordbookStore.SORT_ALPHA.equals(sort)) {
            out.sort(Comparator.comparing(e -> e.word.toLowerCase(Locale.ROOT)));
            return out;
        }
        if (WordbookStore.SORT_POS.equals(sort)) {
            out.sort((a, b) -> {
                String pa = a.pos == null ? "" : a.pos;
                String pb = b.pos == null ? "" : b.pos;
                if (pa.isEmpty() != pb.isEmpty()) return pa.isEmpty() ? 1 : -1;
                int c = pa.compareToIgnoreCase(pb);
                return c != 0 ? c : a.word.compareToIgnoreCase(b.word);
            });
            return out;
        }
        return out;
    }

    /** 词表词条转生词本收藏（默认学习状态「不会」；词性/分级缺省用离线数据补齐）。 */
    public static WordEntry toFavorite(WordEntry en) {
        if (en == null) return null;
        String w = StudyData.normalizeSearchText(en.word);
        if (w.isEmpty()) return null;
        StudyData.Entry base = StudyData.offline(w);
        String ph = en.phonetic == null ? "" : en.phonetic;
        if (ph.isEmpty() && base != null) ph = base.phonetic;
        String pos = en.pos != null && !en.pos.isEmpty() ? en.pos : (base != null ? StudyData.normalizePos(base.pos) : StudyData.posForWord(w));
        String meaning = en.meaning == null ? "" : en.meaning;
        if (meaning.isEmpty() && base != null) meaning = base.meaning;
        List<String> tags = en.tags != null && !en.tags.isEmpty() ? new ArrayList<>(en.tags) : new ArrayList<>(StudyData.tagsFor(w));
        return new WordEntry(w, ph, pos, meaning, tags, System.currentTimeMillis(), WordbookStore.STATUS_UNKNOWN);
    }

    /** 与网页 trainItemFromSetEntry 一致：已收藏优先用生词本实时字段与状态，未收藏用词表信息构造「不会」。 */
    public static WordEntry trainItemFromSetEntry(WordEntry en, WordbookStore book) {
        if (en == null) return null;
        WordEntry fav = book != null ? book.get(en.word) : null;
        if (fav != null) {
            WordEntry copy = WordTrainPolicy.copyEntry(fav);
            if (copy.tags == null || copy.tags.isEmpty()) {
                copy.tags = en.tags != null && !en.tags.isEmpty() ? new ArrayList<>(en.tags) : new ArrayList<>(StudyData.tagsFor(en.word));
            }
            if ((copy.meaning == null || copy.meaning.isEmpty()) && en.meaning != null) copy.meaning = en.meaning;
            if ((copy.phonetic == null || copy.phonetic.isEmpty()) && en.phonetic != null) copy.phonetic = en.phonetic;
            return copy;
        }
        return toFavorite(en);
    }

    public static List<WordEntry> trainItemsForSet(List<WordEntry> words, WordbookStore book) {
        List<WordEntry> out = new ArrayList<>();
        if (words == null) return out;
        for (WordEntry e : words) {
            WordEntry item = trainItemFromSetEntry(e, book);
            if (item != null) out.add(item);
        }
        return out;
    }

    /** 按字幕匹配范围（book / all / set:<id>）汇总命中的规范化单词集词表集合（未排除已收藏，样式判断时收藏状态优先）。 */
    public static Set<String> listedWords(Collection<WordSetStore.WordSet> allSets, String matchMode) {
        Set<String> out = new LinkedHashSet<>();
        if (allSets == null || matchMode == null) return out;
        String mode = matchMode;
        if (DynSubPolicy.MATCH_BOOK.equals(mode)) return out;
        for (WordSetStore.WordSet s : allSets) {
            if (s == null || s.words == null) continue;
            if (DynSubPolicy.MATCH_ALL.equals(mode)) {
                addWordsOfSet(out, s);
            } else if ((DynSubPolicy.MATCH_SET_PREFIX + s.id).equals(mode)) {
                addWordsOfSet(out, s);
                break;
            }
        }
        return out;
    }

    private static void addWordsOfSet(Set<String> out, WordSetStore.WordSet s) {
        for (WordEntry e : s.words) {
            if (e == null || e.word == null) continue;
            String w = StudyData.normalizeSearchText(e.word);
            if (!w.isEmpty()) out.add(w);
        }
    }

    /** 当前匹配范围内「在单词集词表里但尚未收藏到生词本」的单词数（用于设置面板统计）。 */
    public static int unfavoritedListedCount(Set<String> listedWords, List<WordEntry> favorites) {
        if (listedWords == null || listedWords.isEmpty()) return 0;
        Set<String> favWords = new LinkedHashSet<>();
        if (favorites != null) {
            for (WordEntry e : favorites) {
                if (e != null) favWords.add(StudyData.normalizeSearchText(e.word));
            }
        }
        int n = 0;
        for (String w : listedWords) {
            if (!favWords.contains(w)) n++;
        }
        return n;
    }

    /** 供下拉文案使用：词表去重后的总词数。 */
    public static int distinctWordCount(Collection<WordSetStore.WordSet> allSets) {
        if (allSets == null) return 0;
        Set<String> all = new LinkedHashSet<>();
        for (WordSetStore.WordSet s : allSets) {
            if (s != null && s.words != null) addWordsOfSet(all, s);
        }
        return all.size();
    }

    public static List<WordEntry> unmodifiableCopy(List<WordEntry> list) {
        return Collections.unmodifiableList(new ArrayList<>(list));
    }
}
