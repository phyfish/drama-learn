package com.fongmi.android.tv.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ECDICT 精简内置词库：资源加载、离线查词直出、考纲/词频元数据、标签优先级与 AB 选词兜底。
 */
public class EcdictBuiltinTest {

    private static final String EMPTY = "";

    private static Path assetsDir() {
        Path p = Path.of("app/src/main/assets/study");
        if (Files.isDirectory(p)) return p;
        p = Path.of("src/main/assets/study");
        if (Files.isDirectory(p)) return p;
        throw new IllegalStateException("study assets not found");
    }

    private static void loadRealAssets() throws Exception {
        Path dir = assetsDir();
        try (InputStream a = Files.newInputStream(dir.resolve("offline_dict.tsv"));
             InputStream b = Files.newInputStream(dir.resolve("level_tags.tsv"));
             InputStream c = Files.newInputStream(dir.resolve("lexicon.txt"));
             InputStream d = Files.newInputStream(dir.resolve("lemma_irregular.tsv"));
             InputStream e = Files.newInputStream(dir.resolve("ecdict_core.tsv"))) {
            StudyData.loadFrom(a, b, c, d, e);
        }
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> words(List<AbWordPolicy.Item> items) {
        List<String> out = new ArrayList<>();
        for (AbWordPolicy.Item it : items) out.add(it.word);
        return out;
    }

    @Test
    public void loadsBundledEcdictCoreWithMetadata() throws Exception {
        loadRealAssets();
        assertTrue("expected compact core subset, got " + StudyData.ecdictSize(), StudyData.ecdictSize() > 20000);
        assertEquals(229, StudyData.offlineSize());

        StudyData.Ecdict abandon = StudyData.ecdict("Abandon");
        assertNotNull(abandon);
        assertEquals("ə'bændən", abandon.phonetic);
        assertEquals("vt./n.", abandon.pos);
        assertEquals(3, abandon.collins);
        assertTrue(abandon.oxford);
        assertEquals(2182, abandon.frq);
        assertTrue(abandon.cleanMeaning().contains("放弃"));
        assertTrue(abandon.tags.containsAll(Arrays.asList("HIGH", "CET4", "CET6", "KAOYAN", "TOEFL", "GRE")));

        StudyData.Entry algorithm = StudyData.offline("algorithm");
        assertNotNull(algorithm);
        assertEquals("ecdict", algorithm.from);
        assertTrue(algorithm.meaning.contains("算法"));
        assertTrue(StudyData.tagsFor("abandon").contains("CET4"));
        assertTrue(StudyData.tagsFor("abandon").contains("KAOYAN"));
        assertEquals(2182, StudyData.freqRank("abandon"));
        assertEquals(0, StudyData.freqRank("blorpe"));
        assertEquals(Arrays.asList("NONE"), StudyData.tagsFor("blorpe"));
    }

    @Test
    public void lookupLocalServesBuiltinDictionaryWithoutNetwork() throws Exception {
        loadRealAssets();
        DictionaryRepository.clearCacheForTest();

        DictionaryRepository.Result res = DictionaryRepository.lookupLocal("abandon");
        assertFalse(res.needsOnline);
        assertFalse(res.online);
        assertTrue(res.source, res.source.startsWith("内置词典"));
        assertTrue(res.source.contains("牛津3000"));
        assertTrue(res.source.contains("柯林斯★★★"));
        assertTrue(res.source.contains("词频 2182"));
        assertEquals("ə'bændən", res.phonetic);
        assertNotNull(res.base);
        assertTrue(res.entries.size() >= 2);
        assertEquals("vt.", res.entries.get(0).pos);
        assertTrue(res.entries.get(0).meaning.contains("放弃"));
        assertEquals("n.", res.entries.get(1).pos);

        DictionaryRepository.Result phrasal = DictionaryRepository.lookupLocal("give birth");
        assertFalse(phrasal.needsOnline);
        assertTrue(phrasal.entries.get(0).meaning.contains("诞生"));

        DictionaryRepository.Result unknown = DictionaryRepository.lookupLocal("blorpe");
        assertTrue(unknown.needsOnline);
        assertNull(unknown.base);
        assertEquals("在线词典", unknown.source);
    }

    @Test
    public void legacyFourArgLoadKeepsOldBehavior() throws Exception {
        Path dir = assetsDir();
        try (InputStream a = Files.newInputStream(dir.resolve("offline_dict.tsv"));
             InputStream b = Files.newInputStream(dir.resolve("level_tags.tsv"));
             InputStream c = Files.newInputStream(dir.resolve("lexicon.txt"));
             InputStream d = Files.newInputStream(dir.resolve("lemma_irregular.tsv"))) {
            StudyData.loadFrom(a, b, c, d);
        }
        assertEquals(0, StudyData.ecdictSize());
        assertEquals(Arrays.asList("KAOYAN", "TOEFL", "IELTS"), StudyData.tagsFor("evidence"));
        assertEquals(Arrays.asList("CET4"), StudyData.tagsFor("a"));
        assertNull(StudyData.ecdict("abandon"));

        DictionaryRepository.clearCacheForTest();
        DictionaryRepository.Result legacy = DictionaryRepository.lookupLocal("broke");
        assertTrue(legacy.needsOnline);
        assertTrue(legacy.source.startsWith("离线词库"));
    }

    @Test
    public void ecdictTagsTakePrecedenceOverLegacyTagLists() {
        String tags = "zzboth\tTOEFL\nzzlegacy\tTOEFL\n";
        String ecdict = "zzboth\t'zztbɒθ\tn.\tn. 双标签\tCET6\t0\t1500\t2\t0\n"
                + "zzmid\t'zzmɪd\tn.\tn. 中档词\tTOEFL\t0\t3000\t0\t0\n"
                + "zzrare\t'zzreə\tn.\tn. 基础词\t\t0\t600\t0\t0\n"
                + "zzbasic\t'zzbæsɪk\tn.\tn. 基础考纲词\tCET6\t0\t700\t0\t0\n"
                + "zzuntagged\t'zzʌn\tn.\tn. 无标签词\t\t0\t1500\t0\t0\n";
        StudyData.loadFrom(stream(EMPTY), stream(tags), stream(EMPTY), stream(EMPTY), stream(ecdict));

        assertEquals(Arrays.asList("CET6"), StudyData.tagsFor("zzboth"));
        assertEquals(Arrays.asList("TOEFL"), StudyData.tagsFor("zzlegacy"));
        assertEquals(Arrays.asList("NONE"), StudyData.tagsFor("zzuntagged"));
        assertEquals(3000, StudyData.freqRank("zzmid"));

        DictionaryRepository.clearCacheForTest();
        DictionaryRepository.Result res = DictionaryRepository.lookupLocal("zzboth");
        assertFalse(res.needsOnline);
        assertEquals("内置词典 · 柯林斯★★ · 词频 1500", res.source);
        assertEquals("n.", res.entries.get(0).pos);
        assertEquals("双标签", res.entries.get(0).meaning);

        List<AbWordPolicy.Item> raw = Arrays.asList(
                new AbWordPolicy.Item("zzboth", 2),
                new AbWordPolicy.Item("zzmid", 1),
                new AbWordPolicy.Item("zzrare", 3),
                new AbWordPolicy.Item("zzbasic", 4));
        List<AbWordPolicy.Item> enriched = AbWordPolicy.enrich(raw, null, null, null, null);
        AbWordPolicy.Item mid = enriched.get(1);
        assertEquals(3000, mid.lexiconRank);
        assertEquals(Arrays.asList("TOEFL"), mid.tags);

        AbWordPolicy.Plan plan = AbWordPolicy.recommend(enriched, AbWordPolicy.LEVEL_ALL, 20);
        assertTrue(words(plan.syllabus).containsAll(Arrays.asList("zzboth", "zzmid")));
        assertFalse(words(plan.syllabus).contains("zzrare"));
        // 真实考纲标签（CET6）也盖不过基础高频折叠：rank ≤ 800 一律折叠
        assertFalse(words(plan.syllabus).contains("zzbasic"));
        assertTrue(words(plan.basic).containsAll(Arrays.asList("zzrare", "zzbasic")));
        assertFalse(words(plan.recommended).contains("zzrare"));
        assertFalse(words(plan.recommended).contains("zzbasic"));

        AbWordPolicy.Plan cet6 = AbWordPolicy.recommend(enriched, "CET6", 20);
        assertEquals(Arrays.asList("zzboth"), words(cet6.syllabus));
        assertEquals(Arrays.asList("zzboth"), words(cet6.recommended));

        // 片段里全是基础高频词时兜底从 basic 推荐，避免默认 0 勾选
        AbWordPolicy.Plan onlyBasic = AbWordPolicy.recommend(
                Arrays.asList(enriched.get(3), enriched.get(2)), AbWordPolicy.LEVEL_ALL, 20);
        assertTrue(onlyBasic.syllabus.isEmpty());
        assertEquals(Arrays.asList("zzbasic", "zzrare"), words(onlyBasic.recommended));
        assertEquals(0, onlyBasic.truncated);
    }

    @Test
    public void bundledCoreDropsNonChineseOnlyEntries() throws Exception {
        loadRealAssets();
        assertNull(StudyData.ecdict("wouldn't"));
        assertNull(StudyData.ecdict("hasn't"));
        DictionaryRepository.clearCacheForTest();
        DictionaryRepository.Result res = DictionaryRepository.lookupLocal("wouldn't");
        assertTrue(res.needsOnline);
        assertEquals("在线词典", res.source);

        Pattern cjk = Pattern.compile("[\\u3400-\\u9fff]");
        Path dir = assetsDir();
        for (String line : Files.readAllLines(dir.resolve("ecdict_core.tsv"), StandardCharsets.UTF_8)) {
            if (line.isEmpty()) continue;
            String[] p = line.split("\t", -1);
            assertEquals("bad columns: " + line, 9, p.length);
            assertTrue(p[0] + " 缺少中文释义: " + p[3], cjk.matcher(p[3]).find());
        }
    }

    @Test
    public void bookmarkedNoneTagsRefreshToBuiltinTags() throws Exception {
        loadRealAssets();
        WordEntry noneTags = new WordEntry("abandon", "", "", "", Arrays.asList("NONE"), 0L, WordbookStore.STATUS_UNKNOWN);
        AbWordPolicy.Item refreshed = AbWordPolicy.enrich(
                Arrays.asList(new AbWordPolicy.Item("abandon", 2)), w -> noneTags, null, null, null).get(0);
        assertTrue(refreshed.inBook);
        assertTrue(refreshed.tags.contains("CET4"));
        assertTrue(refreshed.tags.contains("KAOYAN"));
        assertFalse(refreshed.tags.contains("NONE"));

        WordEntry greTags = new WordEntry("abandon", "", "", "", Arrays.asList("GRE"), 0L, WordbookStore.STATUS_UNKNOWN);
        AbWordPolicy.Item kept = AbWordPolicy.enrich(
                Arrays.asList(new AbWordPolicy.Item("abandon", 2)), w -> greTags, null, null, null).get(0);
        assertEquals(Arrays.asList("GRE"), kept.tags);
    }
}
