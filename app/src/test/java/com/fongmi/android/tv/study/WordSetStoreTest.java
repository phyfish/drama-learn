package com.fongmi.android.tv.study;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class WordSetStoreTest {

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

        @Override public String get(String key) { return map.get(key); }
        @Override public void put(String key, String value) { map.put(key, value); }
    }

    private static WordEntry entry(String word, String meaning) {
        return new WordEntry(word, "fəʊn", "n.", meaning, new ArrayList<>(List.of("CET6")), 0L, WordbookStore.STATUS_KNOWN);
    }

    private static WordbookStore book(MemoryStore ms) {
        return new WordbookStore(new WordbookStore.KeyValueStore() {
            @Override public String get(String key) { return ms.map.get("book:" + key); }
            @Override public void put(String key, String value) { ms.map.put("book:" + key, value); }
        });
    }

    @Test public void createRenameAndDeleteWithNameRules() {
        MemoryStore ms = new MemoryStore();
        WordSetStore store = new WordSetStore(ms, "生词本");
        assertTrue(store.orderedSets().isEmpty());
        assertEquals("生词本", store.bookLabel());

        assertNull(store.createSet("  "));
        assertNull(store.createSet("生词本"));
        WordSetStore.WordSet a = store.createSet(" 六级核心词 ");
        assertNotNull(a);
        assertEquals("六级核心词", a.name);
        assertEquals(WordSetStore.SOURCE_MANUAL, a.source);
        assertNull(store.createSet("六级核心词"));

        WordSetStore.WordSet b = store.createSet("考研");
        assertNotNull(b);
        assertFalse(store.renameSet(b.id, "生词本"));
        assertFalse(store.renameSet(b.id, "六级核心词"));
        assertFalse(store.renameSet(b.id, ""));
        assertTrue(store.renameSet(b.id, "托福词"));
        assertEquals("托福词", store.get(b.id).name);

        assertFalse(store.setBookName("托福词"));
        assertTrue(store.setBookName(" 我的收藏 "));
        assertEquals("我的收藏", store.bookLabel());
        assertTrue(store.isNameTaken("我的收藏"));
        assertTrue(store.isNameTaken("六级核心词"));
        assertFalse(store.isNameTaken("不存在的集名"));
        store.resetBookName();
        assertEquals("生词本", store.bookLabel());

        assertEquals(24, WordSetStore.cleanName("123456789012345678901234567890").length());

        assertTrue(store.deleteSet(a.id));
        assertFalse(store.containsSet(a.id));
        assertEquals(1, store.setCount());
    }

    @Test public void membershipPickerFavoriteAndDeleteSemantics() {
        MemoryStore ms = new MemoryStore();
        WordbookStore book = book(ms);
        WordSetStore store = new WordSetStore(ms, "生词本");
        WordSetStore.WordSet set = store.createSet("CET6 词表");

        WordEntry info = entry("Abandon", "放弃");
        assertTrue(store.joinSetFromPicker(set.id, info, book));
        assertTrue(book.isFavorite("abandon"));
        assertEquals(WordbookStore.STATUS_UNKNOWN, book.get("abandon").status);
        assertEquals("放弃", book.get("abandon").meaning);
        assertEquals(1, store.get(set.id).words.size());

        // 改状态后再次从词卡勾选其它集：保留生词本原状态
        book.setStatus("abandon", WordbookStore.STATUS_FUZZY);
        WordSetStore.WordSet other = store.createSet("第二组");
        store.joinSetFromPicker(other.id, info, book);
        assertEquals(WordbookStore.STATUS_FUZZY, book.get("abandon").status);

        // 重复加入同一集幂等；取消勾选只移出该集，生词本与其它集保留
        assertFalse(store.addWord(set.id, entry("ABANDON", "重复")));
        assertEquals(1, store.get(set.id).words.size());
        assertTrue(store.removeWord(set.id, "abandon"));
        assertFalse(store.hasWord(set.id, "abandon"));
        assertTrue(book.isFavorite("abandon"));
        assertTrue(store.hasWord(other.id, "abandon"));

        // 全部收藏只补未收藏的词
        assertTrue(store.addWord(other.id, entry("serendipity", "意外之喜")));
        assertTrue(store.hasWord(other.id, "abandon"));
        int added = store.favoriteAllInSet(other.id, book);
        assertEquals(1, added);
        assertEquals(WordbookStore.STATUS_FUZZY, book.get("abandon").status);
        assertEquals("意外之喜", book.get("serendipity").meaning);
        assertEquals(0, store.favoriteAllInSet(other.id, book));

        // 删除集不影响生词本
        assertTrue(store.deleteSet(other.id));
        assertTrue(book.isFavorite("serendipity"));
        assertEquals(1, store.setCount());
    }

    @Test public void mergeImportAndPersistenceRoundTrip() {
        MemoryStore ms = new MemoryStore();
        WordbookStore book = book(ms);
        WordSetStore store = new WordSetStore(ms, "生词本");
        WordSetStore.WordSet set = store.createSet("原有集");

        List<WordEntry> batch = new ArrayList<>();
        batch.add(entry("Alpha", "甲"));
        batch.add(entry("Beta", "乙"));
        WordSetStore.MergeResult r1 = store.mergeEntries(set.id, batch, true);
        assertEquals(2, r1.added);
        assertEquals(0, r1.existed);
        assertEquals(WordSetStore.SOURCE_IMPORT, store.get(set.id).source);

        WordSetStore.MergeResult r2 = store.mergeEntries(set.id, List.of(entry("beta", "重复"), entry("Gamma", "丙")), true);
        assertEquals(1, r2.added);
        assertEquals(1, r2.existed);
        assertEquals("甲", store.get(set.id).words.get(0).meaning);
        assertEquals(List.of("alpha", "beta", "gamma"),
                store.get(set.id).words.stream().map(w -> w.word).collect(java.util.stream.Collectors.toList()));

        // 新实例从同一存储恢复，保持名称、集名与成员顺序
        WordbookStore book2 = book(ms);
        store.setBookName("自定义收藏夹");
        WordSetStore restored = new WordSetStore(ms, "生词本");
        assertEquals("自定义收藏夹", restored.bookLabel());
        assertEquals(1, restored.setCount());
        assertEquals("原有集", restored.orderedSets().get(0).name);
        assertEquals(3, restored.get(set.id).words.size());

        // 清空收藏不影响单词集
        int before = book2.count();
        int cleared = book2.clearAll();
        assertEquals(before, cleared);
        assertEquals(0, book2.count());
        assertEquals(3, restored.get(set.id).words.size());
        restored.deleteSet(set.id);
        assertEquals(0, restored.setCount());
    }

    @Test public void setNamesOfAndSetEntryLookup() {
        MemoryStore ms = new MemoryStore();
        WordSetStore store = new WordSetStore(ms, "生词本");
        WordSetStore.WordSet s1 = store.createSet("甲集");
        store.addWord(s1.id, entry("Evidence", "证据一"));
        WordSetStore.WordSet s2 = store.createSet("乙集");
        store.addWord(s2.id, entry("evidence", "证据二"));
        assertEquals(List.of("甲集", "乙集"), store.setNamesOf("Evidence"));
        assertNotNull(store.findSetEntryForWord("EVIDENCE"));
        assertEquals("证据一", store.findSetEntryForWord("evidence").meaning);
    }
}
