package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class WordSetPolicyTest {

    private static final class MemKV implements WordbookStore.KeyValueStore {
        final java.util.Map<String, String> m = new java.util.HashMap<>();
        public String get(String k) { return m.get(k); }
        public void put(String k, String v) { m.put(k, v); }
    }

    private static WordEntry item(String w, String pos) {
        return new WordEntry(w, "", pos, "释义-" + w, new ArrayList<>(), 0L, WordbookStore.STATUS_UNKNOWN);
    }

    @Test public void sortsOriginalAlphaTimeAndPos() {
        WordbookStore book = new WordbookStore(new MemKV());
        // 清掉种子词再构造可控收藏时间
        book.clearAll();
        WordEntry bFav = new WordEntry("bravo", "", "v.", "b", null, 200L, WordbookStore.STATUS_UNKNOWN);
        WordEntry aFav = new WordEntry("alpha", "", "n.", "a", null, 100L, WordbookStore.STATUS_UNKNOWN);
        book.put(bFav);
        book.put(aFav);

        List<WordEntry> setWords = List.of(item("charlie", "adj."), item("bravo", "v."), item("alpha", "n."));
        assertEquals(List.of("charlie", "bravo", "alpha"),
                WordSetPolicy.sortSetEntries(setWords, WordSetPolicy.SORT_ORDER, book).stream().map(e -> e.word).toList());
        assertEquals(List.of("alpha", "bravo", "charlie"),
                WordSetPolicy.sortSetEntries(setWords, WordbookStore.SORT_ALPHA, book).stream().map(e -> e.word).toList());
        // time-desc：收藏的先按最新在前（bravo 200 > alpha 100），未收藏 charlie 保持原序附后
        assertEquals(List.of("bravo", "alpha", "charlie"),
                WordSetPolicy.sortSetEntries(setWords, WordbookStore.SORT_TIME_DESC, book).stream().map(e -> e.word).toList());
        assertEquals(List.of("alpha", "bravo", "charlie"),
                WordSetPolicy.sortSetEntries(setWords, WordbookStore.SORT_TIME_ASC, book).stream().map(e -> e.word).toList());
        assertEquals(List.of("charlie", "alpha", "bravo").size(),
                WordSetPolicy.sortSetEntries(setWords, WordbookStore.SORT_POS, book).size());
        assertTrue(WordSetPolicy.isValidSetSort("order"));
        assertTrue(WordSetPolicy.isValidSetSort("family"));
        assertTrue(WordSetPolicy.isValidSetSort("meaning"));
        assertFalse(WordSetPolicy.isValidSetSort("bogus"));
    }

    @Test public void paginationBoundaries() {
        assertEquals(0, WordSetPolicy.pageState(0, 3).pages);
        assertEquals(100, WordSetPolicy.pageState(100, 0).end);
        assertEquals(0, WordSetPolicy.pageState(100, 5).pages);
        WordSetPolicy.Page p = WordSetPolicy.pageState(250, 1);
        assertEquals(3, p.pages);
        assertEquals(100, p.start);
        assertEquals(200, p.end);
    }

    @Test public void paginationClampsPageIndex() {
        WordSetPolicy.Page p = WordSetPolicy.pageState(250, 99);
        assertEquals(2, p.page);
        assertEquals(200, p.start);
        assertEquals(250, p.end);
        List<String> src = new ArrayList<>();
        for (int i = 0; i < 250; i++) src.add("w" + i);
        assertEquals(50, WordSetPolicy.slice(src, p).size());
        assertEquals("w200", WordSetPolicy.slice(src, p).get(0));
    }

    @Test public void trainAndListedHelpers() {
        WordbookStore book = new WordbookStore(new MemKV());
        book.setStatus("charlie", WordbookStore.STATUS_KNOWN);
        List<WordEntry> setWords = List.of(item("alpha", "n."), item("charlie", "v."));

        List<WordEntry> train = WordSetPolicy.trainItemsForSet(setWords, book);
        assertEquals(2, train.size());
        assertEquals(WordbookStore.STATUS_UNKNOWN, train.get(0).status);
        assertEquals("释义-alpha", train.get(0).meaning);
        assertEquals(WordbookStore.STATUS_KNOWN, train.get(1).status);

        WordSetStore.WordSet s1 = new WordSetStore.WordSet();
        s1.id = "id1";
        s1.name = "一";
        s1.words = setWords;
        WordSetStore.WordSet s2 = new WordSetStore.WordSet();
        s2.id = "id2";
        s2.name = "二";
        s2.words = List.of(item("extra", "n."));

        assertTrue(WordSetPolicy.listedWords(List.of(s1, s2), DynSubPolicy.MATCH_BOOK).isEmpty());
        assertEquals(Set.of("alpha", "charlie", "extra"), WordSetPolicy.listedWords(List.of(s1, s2), DynSubPolicy.MATCH_ALL));
        assertEquals(Set.of("extra"), WordSetPolicy.listedWords(List.of(s1, s2), "set:id2"));
        assertTrue(WordSetPolicy.listedWords(List.of(s1, s2), "set:gone").isEmpty());
        assertEquals(3, WordSetPolicy.distinctWordCount(List.of(s1, s2)));
        assertEquals(1, WordSetPolicy.unfavoritedListedCount(Set.of("alpha", "charlie"), book.all()));
    }
}
