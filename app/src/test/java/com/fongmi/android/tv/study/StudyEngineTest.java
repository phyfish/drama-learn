package com.fongmi.android.tv.study;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 离线词库 / 分级词表 / 单词原型（词形还原）引擎回归，数据与网页预览同步。
 */
public class StudyEngineTest {

    @BeforeClass
    public static void load() throws Exception {
        Path dir = assetsDir();
        try (InputStream a = Files.newInputStream(dir.resolve("offline_dict.tsv"));
             InputStream b = Files.newInputStream(dir.resolve("level_tags.tsv"));
             InputStream c = Files.newInputStream(dir.resolve("lexicon.txt"));
             InputStream d = Files.newInputStream(dir.resolve("lemma_irregular.tsv"))) {
            StudyData.loadFrom(a, b, c, d);
        }
    }

    private static Path assetsDir() {
        Path p = Path.of("app/src/main/assets/study");
        if (Files.isDirectory(p)) return p;
        p = Path.of("src/main/assets/study");
        if (Files.isDirectory(p)) return p;
        throw new IllegalStateException("study assets not found");
    }

    private static List<LemmaItem> detect(String word) {
        return LemmaEngine.detect(word, null, null);
    }

    private static List<String> bases(String word) {
        List<String> out = new ArrayList<>();
        for (LemmaItem it : detect(word)) out.add(it.base);
        return out;
    }

    @Test public void offlineDictionaryLoaded() {
        assertEquals(229, StudyData.offlineSize());
        StudyData.Entry evidence = StudyData.offline("evidence");
        assertNotNull(evidence);
        assertEquals("n.", evidence.pos);
        assertTrue(evidence.meaning.contains("证据"));
        assertNull(StudyData.offline("definitely-not-a-word"));
    }

    @Test public void levelTagsAndFallback() {
        assertEquals(Arrays.asList("KAOYAN", "TOEFL", "IELTS"), StudyData.tagsFor("evidence"));
        assertEquals(Arrays.asList("CET6"), StudyData.tagsFor("boat"));
        assertEquals(Arrays.asList("CET4"), StudyData.tagsFor("a"));
        assertEquals(Arrays.asList("NONE"), StudyData.tagsFor("blorpe"));
        assertEquals("六级", StudyData.levelLabel("CET6"));
        assertEquals("未分级", StudyData.levelLabel("NONE"));
    }

    @Test public void irregularForms() {
        List<LemmaItem> broke = detect("broke");
        assertEquals(1, broke.size());
        assertEquals("break", broke.get(0).base);
        assertEquals("过去式", broke.get(0).label);
        assertFalse(broke.get(0).guess);
        assertTrue(broke.get(0).meaning.contains("打破"));

        List<LemmaItem> broken = detect("broken");
        assertEquals("break", broken.get(0).base);
        assertEquals("过去分词", broken.get(0).label);

        assertEquals(Arrays.asList("good", "well"), bases("better"));
        assertEquals("比较级", detect("better").get(0).label);
        assertEquals(Arrays.asList("child"), bases("children"));
        assertTrue(bases("analyses").contains("analysis"));
        assertEquals("analysis", bases("analyses").get(0));
        assertEquals(Arrays.asList("rewrite"), bases("rewrote"));
    }

    @Test public void ruleFormsWithLexiconCheck() {
        assertEquals(Arrays.asList("city"), bases("cities"));
        assertEquals(Arrays.asList("falsify"), bases("falsified"));
        assertEquals("过去式 / 过去分词", detect("falsified").get(0).label);
        assertEquals(Arrays.asList("make"), bases("making"));
        assertEquals(Arrays.asList("hide"), bases("hiding"));
        assertEquals(Arrays.asList("face"), bases("facing"));
        assertEquals(Arrays.asList("rise"), bases("rising"));
        assertEquals(Arrays.asList("ride"), bases("riding"));
        assertEquals(Arrays.asList("stare"), bases("stared"));
        assertEquals(Arrays.asList("emerge"), bases("emerged"));
        assertEquals(Arrays.asList("inspire"), bases("inspired"));
        assertEquals(Arrays.asList("put"), bases("putting"));
        assertEquals(Arrays.asList("carry"), bases("carried"));
        assertEquals(Arrays.asList("case"), bases("cases"));
        assertEquals(Arrays.asList("use"), bases("uses"));
        assertEquals(Arrays.asList("pass"), bases("passes"));
        assertEquals(Arrays.asList("call"), bases("called"));
        assertEquals(Arrays.asList("plan"), bases("planned"));
    }

    @Test public void vesFormsAndMultipleBases() {
        assertEquals(Arrays.asList("live", "life"), bases("lives"));
        assertEquals(Arrays.asList("leave", "leaf"), bases("leaves"));
        assertEquals(Arrays.asList("loaf"), bases("loaves"));
        assertEquals(Arrays.asList("calf"), bases("calves"));
    }

    @Test public void comparativeAndSuperlative() {
        assertEquals(Arrays.asList("tall"), bases("taller"));
        assertEquals("比较级", detect("taller").get(0).label);
        assertEquals(Arrays.asList("big"), bases("bigger"));
        assertEquals(Arrays.asList("happy"), bases("happier"));
        assertEquals(Arrays.asList("early"), bases("earliest"));
        assertEquals("最高级", detect("earliest").get(0).label);
        assertEquals(Arrays.asList("fine"), bases("finest"));
        assertEquals(Arrays.asList("pretty"), bases("prettier"));
    }

    @Test public void nonInflectionsAreNotMisdetected() {
        for (String w : new String[]{"teacher", "forest", "news", "evening", "customer", "series", "always", "cling", "thing", "spring", "emerge", "inspire"}) {
            assertTrue(w + " should not be treated as an inflected form", detect(w).isEmpty());
        }
    }

    @Test public void guessIsSingleAndFlagged() {
        List<LemmaItem> guess = detect("blorped");
        assertEquals(1, guess.size());
        assertEquals("blorpe", guess.get(0).base);
        assertTrue(guess.get(0).guess);
        assertTrue(guess.get(0).formText().contains("推测"));
    }

    @Test public void offlineBaseHintDerivedFromMeaning() {
        StudyData.Entry hint = StudyData.offlineBase("break");
        assertNotNull(hint);
        assertTrue(hint.meaning.contains("打破"));
        StudyData.Entry life = StudyData.offline("life");
        assertNotNull(life);
        assertTrue(life.meaning.contains("生命"));
    }

    @Test public void dictTagsInheritFromBase() {
        assertEquals(Arrays.asList("CET4"), LemmaEngine.dictTagsFor("lives", null));
        assertEquals(Arrays.asList("NONE"), LemmaEngine.dictTagsFor("blorpe", null));
    }

    @Test public void localLookupOfflineFirst() {
        DictionaryRepository.clearCacheForTest();
        DictionaryRepository.Result res = DictionaryRepository.lookupLocal("broke");
        assertTrue(res.needsOnline);
        assertNotNull(res.base);
        assertEquals("broke", res.base.from);
        assertTrue(res.base.meaning.contains("打破"));
        assertTrue(res.source.startsWith("离线词库"));

        DictionaryRepository.Result unknown = DictionaryRepository.lookupLocal("blorpe");
        assertTrue(unknown.needsOnline);
        assertNull(unknown.base);
        assertEquals("在线词典", unknown.source);
    }
}
