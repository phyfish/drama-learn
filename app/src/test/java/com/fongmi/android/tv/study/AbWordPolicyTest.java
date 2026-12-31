package com.fongmi.android.tv.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AbWordPolicyTest {

    private static SubtitleTimeline.Row row(long start, long end, String primary, String secondary) {
        return new SubtitleTimeline.Row(
                primary != null ? new SubtitleTimeline.Cue(start, end, primary) : null,
                secondary != null ? new SubtitleTimeline.Cue(start, end, secondary) : null);
    }

    @Test
    public void collectsOnlyCuesFullyInsideAbInAppearanceOrder() {
        List<SubtitleTimeline.Row> rows = new ArrayList<>();
        rows.add(row(1000, 2000, "Early harbor word before A", null));       // 早于 A，排除
        rows.add(row(2000, 4000, "The harbor harbor is quiet, Mara.", "Harbor 夜班"));
        rows.add(row(4000, 6000, "Don't let his friend's badge vanish", null));
        rows.add(row(5800, 8000, "straddling boundary cue must drop", null)); // endMs > B，排除

        List<AbWordPolicy.Item> items = AbWordPolicy.collect(rows, 2000L, 6000L);
        List<String> words = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        for (AbWordPolicy.Item it : items) {
            words.add(it.word);
            counts.put(it.word, it.count);
        }
        // the / is / don / let(不在虚词表，保留) / don't 过滤；harbor 跨主副轨累计 3 次
        assertTrue(words.contains("harbor"));
        assertTrue(words.contains("quiet"));
        assertTrue(words.contains("mara"));
        assertTrue(words.contains("friend's"));
        assertTrue(words.contains("badge"));
        assertTrue(words.contains("vanish"));
        assertFalse(words.contains("the"));
        assertFalse(words.contains("is"));
        assertFalse(words.contains("don't"));
        assertFalse(words.contains("don"));
        assertFalse(words.contains("early"));
        assertFalse(words.contains("boundary"));
        assertFalse(words.contains("straddling"));
        assertEquals(Integer.valueOf(3), counts.get("harbor"));
        assertEquals(0, words.indexOf("harbor"));
        assertTrue(words.indexOf("harbor") < words.indexOf("quiet"));
        assertTrue(words.indexOf("quiet") < words.indexOf("mara"));
    }

    @Test
    public void filtersLengthUnderTwoAndApostropheStopwords() {
        List<SubtitleTimeline.Row> rows = List.of(row(0, 1000, "A I s t I'm we're you're", null));
        List<AbWordPolicy.Item> items = AbWordPolicy.collect(rows, 0L, 1000L);
        // 单字母 + 缩写虚词全部过滤，本行无任何词
        assertTrue(items.isEmpty());

        List<SubtitleTimeline.Row> rows2 = List.of(row(0, 1000, "ab's a-b okay", null));
        List<AbWordPolicy.Item> items2 = AbWordPolicy.collect(rows2, 0L, 1000L);
        assertEquals(3, items2.size());
        assertEquals("ab's", items2.get(0).word);
        assertEquals("a-b", items2.get(1).word);
        assertEquals("okay", items2.get(2).word);
    }

    @Test
    public void skipsAnnotationsAndFanSubNotices() {
        List<SubtitleTimeline.Row> rows = List.of(
                row(0, 1000, "[Music]", "A record here"),
                row(0, 1000, "字幕组声明：仅供学习交流", "翻译：someone record"));
        List<AbWordPolicy.Item> items = AbWordPolicy.collect(rows, 0L, 1000L);
        int record = 0;
        for (AbWordPolicy.Item item : items) if ("record".equals(item.word)) record++;
        assertEquals(1, record);
        assertEquals(1, items.size());
        assertEquals("record", items.get(0).word);
    }

    @Test
    public void keepsDialogueWhenCueAlsoHasAnnotationLine() {
        List<SubtitleTimeline.Row> rows = List.of(
                row(0, 1000, "A record here\n字幕组声明：仅供学习", "[Music]\nA harbor here"));
        List<AbWordPolicy.Item> items = AbWordPolicy.collect(rows, 0L, 1000L);
        List<String> words = new ArrayList<>();
        for (AbWordPolicy.Item item : items) words.add(item.word);
        assertTrue(words.contains("record"));
        assertTrue(words.contains("harbor"));
    }

    @Test
    public void defaultSelectionSkipsMasteredButFallsBackToAllWhenAllKnown() {
        AbWordPolicy.Item a = new AbWordPolicy.Item("alpha", 1);
        a.inBook = true;
        a.status = WordbookStore.STATUS_KNOWN;
        AbWordPolicy.Item b = new AbWordPolicy.Item("beta", 1);
        b.inBook = false;
        AbWordPolicy.Item c = new AbWordPolicy.Item("gamma", 1);
        c.inBook = true;
        c.status = WordbookStore.STATUS_FUZZY;
        List<AbWordPolicy.Item> mixed = List.of(a, b, c);

        Set<String> sel = AbWordPolicy.defaultSelection(mixed);
        assertEquals(Set.of("beta", "gamma"), sel);
        assertTrue(AbWordPolicy.selectMode(AbWordPolicy.MODE_UNMASTERED, mixed).size() == 2);
        assertEquals(3, AbWordPolicy.selectMode(AbWordPolicy.MODE_ALL, mixed).size());
        assertTrue(AbWordPolicy.selectMode(AbWordPolicy.MODE_NONE, mixed).isEmpty());

        List<AbWordPolicy.Item> allKnown = List.of(a);
        assertEquals(Set.of("alpha"), AbWordPolicy.defaultSelection(allKnown));
        assertTrue("按钮只选未掌握不做全选兜底（与网页一致）",
                AbWordPolicy.selectMode(AbWordPolicy.MODE_UNMASTERED, allKnown).isEmpty());
    }

    @Test
    public void enrichUsesBookInfoFirstAndBuildsTrainEntry() {
        AbWordPolicy.Item raw = new AbWordPolicy.Item("harbor", 2);
        Map<String, WordEntry> book = new HashMap<>();
        book.put("harbor", new WordEntry("harbor", "ˈhɑːbə", "n.", "港口", List.of("CET6"), 12345L, WordbookStore.STATUS_FUZZY));

        List<AbWordPolicy.Item> enriched = AbWordPolicy.enrich(List.of(raw), book::get);
        assertEquals(1, enriched.size());
        AbWordPolicy.Item it = enriched.get(0);
        assertTrue(it.inBook);
        assertEquals(WordbookStore.STATUS_FUZZY, it.status);
        assertEquals("ˈhɑːbə", it.phonetic);
        assertEquals("n.", it.pos);
        assertEquals("港口", it.meaning);
        assertEquals(2, it.count);
        assertFalse(it.isMastered());

        WordEntry te = AbWordPolicy.toTrainEntry(it);
        assertEquals("harbor", te.word);
        assertEquals("港口", te.meaning);
        assertEquals(WordbookStore.STATUS_UNKNOWN, te.status);

        List<AbWordPolicy.Item> newOnly = AbWordPolicy.enrich(List.of(new AbWordPolicy.Item("unlistedxyz", 1)), book::get);
        assertFalse(newOnly.get(0).inBook);
        assertEquals("", newOnly.get(0).status);
    }

    @Test
    public void handlesNullAndInvalidRangeGracefully() {
        assertTrue(AbWordPolicy.collect(null, 0L, 10L).isEmpty());
        assertTrue(AbWordPolicy.collect(Arrays.asList((SubtitleTimeline.Row) null), 0L, 10L).isEmpty());
        assertTrue(AbWordPolicy.collect(List.of(row(0, 100, "alpha beta", null)), 500L, 200L).isEmpty());
    }
}
