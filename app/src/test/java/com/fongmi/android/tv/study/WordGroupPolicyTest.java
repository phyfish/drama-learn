package com.fongmi.android.tv.study;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WordGroupPolicyTest {

    private static final class MemKV implements WordSynonymStore.KeyValueStore {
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

    @BeforeClass
    public static void loadStudyData() throws Exception {
        Path dir = Path.of("app/src/main/assets/study");
        if (!Files.isDirectory(dir)) dir = Path.of("src/main/assets/study");
        try (InputStream a = Files.newInputStream(dir.resolve("offline_dict.tsv"));
             InputStream b = Files.newInputStream(dir.resolve("level_tags.tsv"));
             InputStream c = Files.newInputStream(dir.resolve("lexicon.txt"));
             InputStream d = Files.newInputStream(dir.resolve("lemma_irregular.tsv"))) {
            StudyData.loadFrom(a, b, c, d);
        }
    }

    private static WordEntry w(String word, String pos, String meaning) {
        return new WordEntry(word, "", pos, meaning, new ArrayList<>(), 1000L, WordbookStore.STATUS_UNKNOWN);
    }

    @Test public void sortListsMatchWebCounts() {
        assertEquals(6, WordbookStore.SORTS.length);
        assertEquals(7, WordSetPolicy.SET_SORTS.length);
        assertTrue(WordGroupPolicy.isValidBookSort("meaning"));
        assertTrue(WordGroupPolicy.isGroupSort("pos"));
        assertTrue(WordGroupPolicy.isGroupSort("family"));
        assertTrue(WordGroupPolicy.isGroupSort("meaning"));
        assertFalse(WordGroupPolicy.isGroupSort("alpha"));
    }

    @Test public void posGroupingOrdersMetaGroupsAndOtherFallback() {
        List<WordEntry> items = List.of(
                w("foo", "xxx.", "未知"),
                w("quickly", "adv.", "快地"),
                w("run", "v./n.", "跑"),
                w("apple", "n.", "苹果"));
        List<WordGroupPolicy.Group> groups = WordGroupPolicy.buildGroups(items, WordbookStore.SORT_POS, null);
        assertEquals(4, groups.size());
        assertEquals("名词（n.）", groups.get(0).label());
        assertEquals(0, groups.get(0).posIndex);
        assertEquals("动词（v.）", groups.get(1).label());
        assertEquals("副词（adv.）", groups.get(2).label());
        assertEquals("其他词性（xxx.）", groups.get(3).label());
        assertEquals(WordGroupPolicy.KIND_POS_OTHER, groups.get(3).kind);
    }

    @Test public void familyGroupingMergesIrregularAndDerivativesAndCollectsSingles() {
        List<WordGroupPolicy.Group> g1 = WordGroupPolicy.buildGroups(
                List.of(w("went", "v.", "去"), w("go", "v.", "去")), WordGroupPolicy.SORT_FAMILY, null);
        assertEquals(1, g1.size());
        assertEquals("派生词 · go", g1.get(0).label());
        assertEquals("go", g1.get(0).items.get(0).word);

        List<WordGroupPolicy.Group> g2 = WordGroupPolicy.buildGroups(
                List.of(w("careless", "adj.", "粗心的"), w("careful", "adj.", "小心的"),
                        w("care", "n.", "关心"), w("zzqwq", "", "无")), WordGroupPolicy.SORT_FAMILY, null);
        assertEquals(2, g2.size());
        assertEquals("care", g2.get(0).title);
        assertEquals(List.of("care", "careful", "careless"),
                g2.get(0).items.stream().map(e -> e.word).toList());
        assertEquals(WordGroupPolicy.KIND_FAMILY_OTHER, g2.get(1).kind);
        assertEquals("zzqwq", g2.get(1).items.get(0).word);
    }

    @Test public void meaningGroupingUsesCuratedTokensAndOnlineSynonymsWithGenericBridgeGuard() {
        List<WordGroupPolicy.Group> curated = WordGroupPolicy.buildGroups(
                List.of(w("dock", "n.", "码头"), w("harbor", "n.", "港口")), WordGroupPolicy.SORT_MEANING, null);
        assertEquals(1, curated.size());
        assertEquals("同意思 · 港口 / 码头", curated.get(0).label());

        List<WordGroupPolicy.Group> tokens = WordGroupPolicy.buildGroups(
                List.of(w("tranquil", "adj.", "宁静的；平和的"), w("serene", "adj.", "宁静的；安详的")),
                WordGroupPolicy.SORT_MEANING, null);
        assertEquals(1, tokens.size());
        assertEquals("同意思 · 宁静", tokens.get(0).label());

        MemKV kv = new MemKV();
        WordSynonymStore syn = new WordSynonymStore(kv);
        List<WordEntry> pair = List.of(w("zephyr", "", "自定义含义阿尔法"), w("quokka", "", "完全不同贝塔义"));
        List<WordGroupPolicy.Group> localOnly = WordGroupPolicy.buildGroups(pair, WordGroupPolicy.SORT_MEANING, syn);
        assertEquals(1, localOnly.size());
        assertEquals(WordGroupPolicy.KIND_MEANING_OTHER, localOnly.get(0).kind);

        syn.put("zephyr", List.of("quokka"));
        List<WordGroupPolicy.Group> onlineMerged = WordGroupPolicy.buildGroups(pair, WordGroupPolicy.SORT_MEANING, syn);
        assertEquals(1, onlineMerged.size());
        assertEquals(WordGroupPolicy.KIND_MEANING, onlineMerged.get(0).kind);
        assertEquals(2, onlineMerged.get(0).items.size());

        // 泛义词（get）不作为联网合并桥梁
        syn.clear();
        syn.put("zephyr", List.of("get"));
        syn.put("quokka", List.of("get"));
        List<WordGroupPolicy.Group> guarded = WordGroupPolicy.buildGroups(pair, WordGroupPolicy.SORT_MEANING, syn);
        assertEquals(WordGroupPolicy.KIND_MEANING_OTHER, guarded.get(0).kind);
    }

    @Test public void synonymCachePersistsAndParsesDatamuseStrictly() {
        List<String> parsed = WordSynonymStore.parseDatamuseResponse(
                "[{\"word\":\"Harbor\"},{\"word\":\"dock-yard\"},{\"word\":\"harbor\"},{\"word\":\"abc123\"}," +
                        "{\"word\":\"target\"},{\"word\":\"thiswordiswaytoolongformaximum24chars\"},\"junk\",{\"word\":\"calm\"}]", "target");
        assertEquals(List.of("harbor", "dock-yard", "calm"), parsed);

        MemKV kv = new MemKV();
        WordSynonymStore store = new WordSynonymStore(kv);
        store.put("Alpha", List.of("one", "two"));
        assertTrue(store.has("alpha"));
        assertEquals(List.of("one", "two"), store.get("ALPHA"));
        assertEquals(List.of("beta", "gamma"), store.missingWords(List.of("alpha", "beta", "beta", "gamma"), 0));
        assertEquals(1, store.missingWords(List.of("alpha", "beta", "gamma"), 1).size());
        assertEquals(1, store.stats(List.of("alpha", "beta"))[0]);

        store.save();
        WordSynonymStore reloaded = new WordSynonymStore(kv);
        assertTrue(reloaded.has("alpha"));
        assertEquals(List.of("one", "two"), reloaded.get("alpha"));

        for (int i = 0; i < WordSynonymStore.SYN_CACHE_MAX + 5; i++) {
            reloaded.put("cacheword" + i, List.of("syn"));
        }
        assertEquals(WordSynonymStore.SYN_CACHE_MAX, reloaded.size());
        assertFalse(reloaded.has("alpha"));
    }

    @Test public void groupOpenAndMoreRulesMatchWeb() {
        List<WordEntry> many = new ArrayList<>();
        for (int i = 0; i < 250; i++) many.add(w("nounword" + i, "n.", "名词"));
        WordGroupPolicy.Group g = WordGroupPolicy.posGroupOf(many.get(0));
        List<WordEntry> items = new ArrayList<>(many);
        g = g.withItems(items);
        String key = WordGroupPolicy.groupKey("book|pos", g);
        Set<String> open = new HashSet<>();
        Set<String> closed = new HashSet<>();
        assertFalse(WordGroupPolicy.isGroupOpen(key, false, open, closed));
        WordGroupPolicy.toggleGroup(key, false, open, closed);
        assertTrue(WordGroupPolicy.isGroupOpen(key, false, open, closed));
        assertTrue(WordGroupPolicy.isGroupOpen(key, true, open, closed));
        WordGroupPolicy.toggleGroup(key, true, open, closed);
        assertFalse(WordGroupPolicy.isGroupOpen(key, true, open, closed));

        Map<String, Integer> limits = new HashMap<>();
        int lim = WordGroupPolicy.groupLimit(limits, key);
        assertEquals(WordGroupPolicy.GROUP_PAGE, lim);
        assertEquals(500, WordGroupPolicy.nextGroupLimit(lim));
        assertEquals(200, WordGroupPolicy.sliceGroup(g.items, lim).size());
        assertTrue(key.startsWith("book|pos|名词（n.）|"));
    }
}
