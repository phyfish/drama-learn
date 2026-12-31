package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DynSubPolicyTest {

    private static Map<String, String> sampleIndex() {
        Map<String, String> map = new HashMap<>();
        map.put("evidence", WordbookStore.STATUS_UNKNOWN);
        map.put("manifest", WordbookStore.STATUS_FUZZY);
        map.put("harbor", WordbookStore.STATUS_KNOWN);
        map.put("don't", WordbookStore.STATUS_UNKNOWN);
        return map;
    }

    @Test public void masterStyleFallsBackToFade() {
        assertEquals(DynSubPolicy.MASTER_FADE, DynSubPolicy.normalizeMasterStyle(null));
        assertEquals(DynSubPolicy.MASTER_FADE, DynSubPolicy.normalizeMasterStyle("invalid"));
        assertEquals(DynSubPolicy.MASTER_FADE, DynSubPolicy.normalizeMasterStyle("fade"));
        assertEquals(DynSubPolicy.MASTER_NORMAL, DynSubPolicy.normalizeMasterStyle("normal"));
    }

    @Test public void normalizeWordHandlesCurlyApostropheAndCase() {
        assertEquals("don't", DynSubPolicy.normalizeWord(" Don’t "));
        assertEquals("", DynSubPolicy.normalizeWord(null));
    }

    @Test public void buildStatusIndexNormalizesKeysAndStatuses() {
        List<WordEntry> list = Arrays.asList(
                new WordEntry("Evidence", "", "", "", null, 1L, "unknown"),
                new WordEntry(" MANIFEST ", "", "", "", null, 2L, "fuzzy"),
                new WordEntry("Harbor", "", "", "", null, 3L, "weird"),
                new WordEntry("  ", "", "", "", null, 4L, "known"),
                null);
        Map<String, String> idx = DynSubPolicy.buildStatusIndex(list);
        assertEquals(3, idx.size());
        assertEquals("unknown", idx.get("evidence"));
        assertEquals("fuzzy", idx.get("manifest"));
        assertEquals("unknown", idx.get("harbor"));
        assertEquals(0, DynSubPolicy.buildStatusIndex(null).size());
    }

    @Test public void styleForTokenRespectsSwitchAndMasterStyle() {
        Map<String, String> idx = sampleIndex();
        assertEquals(DynSubPolicy.Style.NONE, DynSubPolicy.styleForToken("evidence", idx, false, "fade"));
        assertEquals(DynSubPolicy.Style.UNKNOWN, DynSubPolicy.styleForToken("Evidence", idx, true, "fade"));
        assertEquals(DynSubPolicy.Style.FUZZY, DynSubPolicy.styleForToken("manifest", idx, true, "fade"));
        assertEquals(DynSubPolicy.Style.KNOWN_FADE, DynSubPolicy.styleForToken("harbor", idx, true, "fade"));
        assertEquals(DynSubPolicy.Style.KNOWN_NORMAL, DynSubPolicy.styleForToken("harbor", idx, true, "normal"));
        assertEquals(DynSubPolicy.Style.NONE, DynSubPolicy.styleForToken("stranger", idx, true, "fade"));
        assertEquals(DynSubPolicy.Style.NONE, DynSubPolicy.styleForToken("evidence", null, true, "fade"));
    }

    @Test public void findStyledTokensLocatesExactRangesAndPunctuation() {
        String text = "The Evidence and manifest at harbor, don't stop.";
        List<DynSubPolicy.TokenSpan> spans = DynSubPolicy.findStyledTokens(text, sampleIndex(), true, "fade");
        assertEquals(4, spans.size());
        String[] expected = {"Evidence", "manifest", "harbor", "don't"};
        DynSubPolicy.Style[] styles = {DynSubPolicy.Style.UNKNOWN, DynSubPolicy.Style.FUZZY, DynSubPolicy.Style.KNOWN_FADE, DynSubPolicy.Style.UNKNOWN};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], text.substring(spans.get(i).start, spans.get(i).end));
            assertEquals(styles[i], spans.get(i).style);
        }
        assertTrue("ranges must not overlap", spans.get(0).end <= spans.get(1).start);
        assertTrue(DynSubPolicy.findStyledTokens(text, sampleIndex(), false, "fade").isEmpty());
        assertTrue(DynSubPolicy.findStyledTokens(null, sampleIndex(), true, "fade").isEmpty());
        assertTrue(DynSubPolicy.findStyledTokens("", sampleIndex(), true, "fade").isEmpty());
    }

    @Test public void hyphenatedAndMixedChineseText() {
        String text = "这是 mother-in-law 的台词";
        Map<String, String> idx = new HashMap<>();
        idx.put("mother-in-law", WordbookStore.STATUS_FUZZY);
        List<DynSubPolicy.TokenSpan> spans = DynSubPolicy.findStyledTokens(text, idx, true, "normal");
        assertEquals(1, spans.size());
        assertEquals("mother-in-law", text.substring(spans.get(0).start, spans.get(0).end));
        assertEquals(DynSubPolicy.Style.FUZZY, spans.get(0).style);
    }

    @Test public void listedStyleUsesMatchModeAndFavoriteStatusPriority() {
        java.util.Set<String> sets = new java.util.HashSet<>();
        sets.add("s1");
        assertEquals(DynSubPolicy.MATCH_ALL, DynSubPolicy.normalizeMatchMode(null, sets));
        assertEquals(DynSubPolicy.MATCH_ALL, DynSubPolicy.normalizeMatchMode("all", sets));
        assertEquals(DynSubPolicy.MATCH_BOOK, DynSubPolicy.normalizeMatchMode("book", sets));
        assertEquals("set:s1", DynSubPolicy.normalizeMatchMode("set:s1", sets));
        assertEquals(DynSubPolicy.MATCH_BOOK, DynSubPolicy.normalizeMatchMode("set:deleted", sets));
        assertEquals(DynSubPolicy.MATCH_BOOK, DynSubPolicy.normalizeMatchMode("garbage", sets));

        Map<String, String> status = sampleIndex();
        java.util.Set<String> listed = new java.util.HashSet<>(java.util.Arrays.asList("evidence", "listedonly", "don't"));
        assertEquals(DynSubPolicy.Style.UNKNOWN, DynSubPolicy.styleForToken("evidence", status, listed, true, "fade"));
        assertEquals(DynSubPolicy.Style.UNKNOWN, DynSubPolicy.styleForToken("don't", status, listed, true, "fade"));
        assertEquals(DynSubPolicy.Style.LISTED, DynSubPolicy.styleForToken("ListedOnly", status, listed, true, "fade"));
        assertEquals(DynSubPolicy.Style.NONE, DynSubPolicy.styleForToken("ListedOnly", status, listed, false, "fade"));
        assertEquals(DynSubPolicy.Style.NONE, DynSubPolicy.styleForToken("other", status, listed, true, "fade"));

        List<DynSubPolicy.TokenSpan> spans = DynSubPolicy.findStyledTokens("ListedOnly and evidence and other", status, listed, true, "fade");
        assertEquals(2, spans.size());
        assertEquals(DynSubPolicy.Style.LISTED, spans.get(0).style);
        assertEquals(DynSubPolicy.Style.UNKNOWN, spans.get(1).style);
        assertTrue(DynSubPolicy.findStyledTokens("listedonly", null, listed, false, "fade").isEmpty());
    }

    @Test public void masteryPercentClampsAndRounds() {
        assertEquals(0, DynSubPolicy.masteryPercent(0, 0));
        assertEquals(0, DynSubPolicy.masteryPercent(0, 10));
        assertEquals(50, DynSubPolicy.masteryPercent(1, 2));
        assertEquals(100, DynSubPolicy.masteryPercent(10, 10));
        assertEquals(100, DynSubPolicy.masteryPercent(20, 10));
    }

    @Test public void wordbookStoreNotifiesListenersAndSupportsDynamicIndex() {
        Map<String, String> mem = new HashMap<>();
        WordbookStore store = new WordbookStore(new WordbookStore.KeyValueStore() {
            @Override public String get(String key) { return mem.get(key); }
            @Override public void put(String key, String value) { mem.put(key, value); }
        });
        List<String> events = new ArrayList<>();
        Runnable listener = () -> events.add("hit");
        store.addChangeListener(listener);
        int before = events.size();
        store.setStatus("unfamiliar", WordbookStore.STATUS_FUZZY);
        assertTrue(events.size() > before);
        // 未收藏的词被 setStatus 自动加入，并立即出现在动态字幕索引中
        Map<String, String> idx = DynSubPolicy.buildStatusIndex(store.all());
        assertEquals("fuzzy", idx.get("unfamiliar"));

        // 异常监听器不影响其它监听器与存储写入
        store.addChangeListener(() -> { throw new IllegalStateException("boom"); });
        int before2 = events.size();
        store.setStatus("unfamiliar", WordbookStore.STATUS_KNOWN);
        assertEquals(before2 + 1, events.size());
        assertEquals(DynSubPolicy.Style.KNOWN_FADE, DynSubPolicy.styleForToken("unfamiliar", DynSubPolicy.buildStatusIndex(store.all()), true, "fade"));

        store.removeChangeListener(listener);
        int before3 = events.size();
        store.remove("unfamiliar");
        assertEquals(before3, events.size());
        store.remove("never-existed");
        assertEquals(before3, events.size());
    }
}
