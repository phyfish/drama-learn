package com.fongmi.android.tv.study;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WordSetCardPolicyTest {

    @BeforeClass
    public static void loadRealStudyAssets() throws Exception {
        Path dir = Paths.get("app/src/main/assets/study");
        if (!Files.isDirectory(dir)) dir = Paths.get("src/main/assets/study");
        try (InputStream a = Files.newInputStream(dir.resolve("offline_dict.tsv"));
             InputStream b = Files.newInputStream(dir.resolve("level_tags.tsv"));
             InputStream c = Files.newInputStream(dir.resolve("lexicon.txt"));
             InputStream d = Files.newInputStream(dir.resolve("lemma_irregular.tsv"))) {
            StudyData.loadFrom(a, b, c, d);
        }
    }

    private static WordEntry setWord(String word, String ph, String pos, String meaning, List<String> tags) {
        return new WordEntry(word, ph, pos, meaning, tags, 0L, WordbookStore.STATUS_UNKNOWN);
    }

    @Test
    public void usableInfoMatchesWebRule() {
        assertFalse(WordSetCardPolicy.hasUsableInfo(null));
        assertFalse(WordSetCardPolicy.hasUsableInfo(setWord("abandon", "", "", "", null)));
        assertTrue(WordSetCardPolicy.hasUsableInfo(setWord("abandon", "/əˈbændən/", "", "", null)));
        assertTrue(WordSetCardPolicy.hasUsableInfo(setWord("abandon", "", "v.", "", null)));
        assertTrue(WordSetCardPolicy.hasUsableInfo(setWord("abandon", "", "", "放弃", null)));
    }

    @Test
    public void buildsLocalResultWithSeedAndSourceLabel() {
        WordEntry entry = setWord("Abandon", "/əˈbændən/", "v.", "放弃；抛弃", Collections.singletonList("CET4"));
        DictionaryRepository.Result res = WordSetCardPolicy.toLocalResult(" Abandon ", entry, "四级核心");
        assertEquals("abandon", res.word);
        assertEquals("/əˈbændən/", res.phonetic);
        assertEquals("v.", res.entries.get(0).pos);
        assertEquals("放弃；抛弃", res.entries.get(0).meaning);
        assertEquals("单词集「四级核心」词表 · 联网补全中…", res.source);
        assertTrue(res.needsOnline);
        assertFalse(res.online);
        assertNotNull(res.base);
        assertEquals("放弃；抛弃", res.base.meaning);
        assertEquals(Collections.singletonList("CET4"), res.base.tags);
        assertEquals("单词集词表 + 在线补全", WordSetCardPolicy.BASE_SOURCE_LABEL + " + 在线补全");
        assertEquals("单词集词表（离线可用）", WordSetCardPolicy.BASE_SOURCE_LABEL + "（离线可用）");

        WordEntry onlyPos = setWord("serendipity", "", "n.", "", null);
        DictionaryRepository.Result posRes = WordSetCardPolicy.toLocalResult("serendipity", onlyPos, null);
        assertEquals("", posRes.phonetic);
        assertEquals("单词集「」词表 · 联网补全中…", posRes.source);
        assertEquals("", posRes.entries.get(0).meaning);
        assertEquals("n.", posRes.entries.get(0).pos);
    }

    @Test
    public void seedEntryNormalizesPosAndProtectsTagList() {
        List<String> mutableTags = new ArrayList<>(Arrays.asList("GRE"));
        StudyData.Entry seed = WordSetCardPolicy.toSeedEntry(setWord("ephemeral", "", "adjective", "短暂的", mutableTags));
        assertNotNull(seed);
        assertEquals(StudyData.normalizePos("adjective"), seed.pos);
        mutableTags.add("CET6");
        assertEquals(Collections.singletonList("GRE"), seed.tags);
        assertNull(WordSetCardPolicy.toSeedEntry(null));
    }

    @Test
    public void dictTagsOverloadUsesSetTagsOnlyWhenUnrated() {
        String unrated = "blorpe";
        // 原 2 参行为完全不变
        assertEquals(Collections.singletonList("NONE"), LemmaEngine.dictTagsFor(unrated, null));
        assertEquals(Collections.singletonList("NONE"), LemmaEngine.dictTagsFor(unrated, null, null));
        assertEquals(Collections.singletonList("NONE"), LemmaEngine.dictTagsFor(unrated, null, Collections.emptyList()));
        // 词表标签兜底生效，且返回防御性拷贝
        List<String> setTags = new ArrayList<>(Collections.singletonList("IELTS"));
        List<String> merged = LemmaEngine.dictTagsFor(unrated, null, setTags);
        assertEquals(Collections.singletonList("IELTS"), merged);
        setTags.add("GRE");
        assertEquals(Collections.singletonList("IELTS"), merged);

        // 变式词本身未分级时，词表标签优先于后半段的原形标签推导（与网页 dictTagsFor 顺序一致）
        assertEquals(Collections.singletonList("CET4"), LemmaEngine.dictTagsFor("lives", null));
        assertEquals(Collections.singletonList("IELTS"), LemmaEngine.dictTagsFor("lives", null, Collections.singletonList("IELTS")));
        // 单词本身 tagsFor 已有分级时保持原分级，不被词表标签覆盖
        String ratedWord = "boat";
        assertEquals(Collections.singletonList("CET6"), StudyData.tagsFor(ratedWord));
        List<String> rated = StudyData.tagsFor(ratedWord);
        assertEquals(rated, LemmaEngine.dictTagsFor(ratedWord, null, Collections.singletonList("GRE")));
    }

    @Test
    public void mobileWordCardKeepsFallbackOrderAndExistingContracts() throws Exception {
        String card = read("app/src/mobile/java/com/fongmi/android/tv/ui/dialog/WordCardDialog.java");
        assertTrue(card.contains("DictionaryRepository.lookupLocal(word)"));
        assertTrue(card.contains("if (!current.online)"));
        assertTrue(card.contains("WordSetCardPolicy.hasUsableInfo(setEntry)"));
        assertTrue(card.contains("WordSetCardPolicy.toLocalResult(word, setEntry, setName)"));
        assertTrue(card.contains("LemmaEngine.dictTagsForPreferSet(word, store, setTags)"));
        assertTrue(card.contains("WordSetLevelPolicy.collectTags(sets.orderedSets(), word)"));
        assertTrue(card.contains("DictionaryRepository.fetchOnlineZhFirst(word, current.base, baseSourceLabel, res ->"));

        String lemma = read("app/src/main/java/com/fongmi/android/tv/study/LemmaEngine.java");
        assertTrue(lemma.contains("return dictTagsFor(word, store, null);"));
        String dict = read("app/src/main/java/com/fongmi/android/tv/study/DictionaryRepository.java");
        assertTrue(dict.contains("fetchOnline(rawWord, base, \"离线词库\", callback);"));
    }

    private static String read(String rel) throws Exception {
        Path p = Paths.get(rel);
        if (!Files.exists(p)) p = Paths.get(rel.replaceFirst("^app/", ""));
        if (!Files.exists(p)) p = Path.of("..").resolve(rel).normalize();
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
