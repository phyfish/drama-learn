package com.fongmi.android.tv.study;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 生词本收藏 / 学习状态 / 排序 / 持久化回归。
 */
public class WordbookStoreTest {

    @BeforeClass
    public static void load() throws Exception {
        Path dir = Path.of("app/src/main/assets/study");
        if (!Files.isDirectory(dir)) dir = Path.of("src/main/assets/study");
        try (InputStream a = Files.newInputStream(dir.resolve("offline_dict.tsv"));
             InputStream b = Files.newInputStream(dir.resolve("level_tags.tsv"));
             InputStream c = Files.newInputStream(dir.resolve("lexicon.txt"));
             InputStream d = Files.newInputStream(dir.resolve("lemma_irregular.tsv"))) {
            StudyData.loadFrom(a, b, c, d);
        }
    }

    private static final class MemoryStore implements WordbookStore.KeyValueStore {
        final Map<String, String> map = new HashMap<>();

        @Override
        public String get(String key) {
            return map.get(key);
        }

        @Override
        public void put(String key, String value) {
            map.put(key, value);
        }
    }

    @Test public void seedsThreeExampleWordsOnFirstOpen() {
        WordbookStore store = new WordbookStore(new MemoryStore());
        List<WordEntry> all = store.all();
        assertEquals(3, all.size());
        WordEntry evidence = store.get("evidence");
        assertNotNull(evidence);
        assertEquals("n.", evidence.pos);
        assertTrue(evidence.meaning.contains("证据"));
        assertEquals(WordbookStore.STATUS_UNKNOWN, evidence.status);
        assertTrue(evidence.tags.contains("KAOYAN"));
        assertNotNull(store.get("manifest"));
        assertNotNull(store.get("harbor"));
    }

    @Test public void toggleAddsAndRemoves() {
        WordbookStore store = new WordbookStore(new MemoryStore());
        WordEntry entry = new WordEntry("break", "breɪk", "v.", "打破", StudyData.tagsFor("break"), 0, null);
        assertTrue(store.toggle(entry));
        assertTrue(store.isFavorite("break"));
        assertEquals(4, store.count());
        WordEntry saved = store.get("break");
        assertEquals(WordbookStore.STATUS_UNKNOWN, saved.status);
        assertTrue(saved.addedAt > 0);
        assertFalse(store.toggle(entry));
        assertFalse(store.isFavorite("break"));
        assertEquals(3, store.count());
    }

    @Test public void setStatusAutoFavoritesUnlistedWord() {
        WordbookStore store = new WordbookStore(new MemoryStore());
        WordEntry entry = store.setStatus("emerge", WordbookStore.STATUS_FUZZY);
        assertNotNull(entry);
        assertTrue(store.isFavorite("emerge"));
        assertEquals(WordbookStore.STATUS_FUZZY, store.get("emerge").status);
        assertEquals(1, store.countByStatus(WordbookStore.STATUS_FUZZY));
        store.setStatus("emerge", WordbookStore.STATUS_KNOWN);
        assertEquals(0, store.countByStatus(WordbookStore.STATUS_FUZZY));
        assertEquals(1, store.countByStatus(WordbookStore.STATUS_KNOWN));
    }

    @Test public void persistsAcrossStoreInstances() {
        MemoryStore kv = new MemoryStore();
        WordbookStore first = new WordbookStore(kv);
        first.setStatus("harbor", WordbookStore.STATUS_KNOWN);
        first.put(new WordEntry("emerge", "ɪˈmɜːdʒ", "v.", "出现", StudyData.tagsFor("emerge"), 0, null));
        WordbookStore second = new WordbookStore(kv);
        assertEquals(4, second.count());
        assertEquals(WordbookStore.STATUS_KNOWN, second.get("harbor").status);
        assertNotNull(second.get("emerge"));
        assertEquals("v.", second.get("emerge").pos);
    }

    @Test public void removeAndNormalizeStatus() {
        WordbookStore store = new WordbookStore(new MemoryStore());
        assertTrue(store.remove("harbor"));
        assertNull(store.get("harbor"));
        assertFalse(store.remove("harbor"));
        store.setStatus("evidence", "bogus");
        assertEquals(WordbookStore.STATUS_UNKNOWN, store.get("evidence").status);
        assertEquals("不会", WordbookStore.statusLabel("bogus"));
        assertEquals("模糊", WordbookStore.statusLabel(WordbookStore.STATUS_FUZZY));
        assertEquals("认识", WordbookStore.statusLabel(WordbookStore.STATUS_KNOWN));
    }

    @Test public void updateInfoRefreshesFavoriteOnly() {
        WordbookStore store = new WordbookStore(new MemoryStore());
        store.updateInfo("evidence", "ˈevɪdəns", "n.", "证据；证明", Arrays.asList("CET6", "KAOYAN"));
        assertEquals("证据；证明", store.get("evidence").meaning);
        assertEquals(2, store.get("evidence").tags.size());
        store.updateInfo("not-favorite", "x", "v.", "y", null);
        assertNull(store.get("not-favorite"));
    }

    @Test public void sorting() {
        WordbookStore store = new WordbookStore(new MemoryStore());
        long now = System.currentTimeMillis();
        store.put(new WordEntry("alpha", "", "adj.", "a", null, now + 1000L, null));
        store.put(new WordEntry("zeta", "", "n.", "z", null, now + 3000L, null));
        store.put(new WordEntry("beta", "", "v.", "b", null, now + 2000L, null));
        List<WordEntry> alpha = store.sorted(WordbookStore.SORT_ALPHA);
        assertEquals("alpha", alpha.get(0).word);
        assertEquals("beta", alpha.get(1).word);
        assertEquals("zeta", alpha.get(alpha.size() - 1).word);
        List<WordEntry> newest = store.sorted(WordbookStore.SORT_TIME_DESC);
        assertEquals("zeta", newest.get(0).word);
        List<WordEntry> oldest = store.sorted(WordbookStore.SORT_TIME_ASC);
        int ai = -1, bi = -1, zi = -1;
        for (int i = 0; i < oldest.size(); i++) {
            String w = oldest.get(i).word;
            if ("alpha".equals(w)) ai = i;
            if ("beta".equals(w)) bi = i;
            if ("zeta".equals(w)) zi = i;
        }
        assertTrue(ai >= 0 && bi > ai && zi > bi);
        List<WordEntry> byPos = store.sorted(WordbookStore.SORT_POS);
        assertEquals("adj.", byPos.get(0).pos);
        assertEquals("v.", byPos.get(byPos.size() - 1).pos);
    }
}
