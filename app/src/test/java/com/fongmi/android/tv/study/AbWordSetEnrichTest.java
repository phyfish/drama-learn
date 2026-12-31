package com.fongmi.android.tv.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AbWordSetEnrichTest {

    private static String offlineWord;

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
        List<String> lines = Files.readAllLines(dir.resolve("offline_dict.tsv"));
        for (String line : lines) {
            String[] parts = line.split("\t");
            if (parts.length >= 3 && !parts[0].trim().isEmpty()) {
                offlineWord = parts[0].trim();
                break;
            }
        }
        assertTrue(offlineWord != null && StudyData.offline(offlineWord) != null);
    }

    @Test
    public void listedWordUsesSetGlossBeforeOfflineBaseAndShowsListedBadgeFlag() {
        WordEntry setEntry = new WordEntry(offlineWord, "ˈset-ph", "vt.", "词表专属释义",
                List.of("IELTS"), 1000L, WordbookStore.STATUS_KNOWN);
        Map<String, WordEntry> setMap = new HashMap<>();
        setMap.put(offlineWord, setEntry);

        List<AbWordPolicy.Item> out = AbWordPolicy.enrich(
                List.of(new AbWordPolicy.Item(offlineWord, 3)), w -> null, setMap::get);

        assertEquals(1, out.size());
        AbWordPolicy.Item it = out.get(0);
        assertFalse(it.inBook);
        assertTrue(it.listed);
        assertEquals("", it.status);
        assertEquals("ˈset-ph", it.phonetic);
        assertEquals(StudyData.normalizePos("vt."), it.pos);
        assertEquals("词表专属释义", it.meaning);
        assertEquals(List.of("IELTS"), it.tags);
        assertEquals(3, it.count);
        // 未收藏词表词仍属于「未掌握」，默认勾选选中
        assertTrue(AbWordPolicy.defaultSelection(out).contains(offlineWord));
    }

    @Test
    public void partialSetEntryFallsBackToOfflineBaseAndOnlineCacheFillsRemainingGaps() {
        WordEntry partialSet = new WordEntry("zzunlistedq", "/set/", "", "", List.of(), 1L, WordbookStore.STATUS_UNKNOWN);
        List<AbWordPolicy.Item> partial = AbWordPolicy.enrich(
                List.of(new AbWordPolicy.Item("zzunlistedq", 1)), w -> null, w -> partialSet,
                w -> new AbWordPolicy.Gloss("online-ph", "adj.", "在线补全释义"));
        AbWordPolicy.Item it = partial.get(0);
        assertTrue(it.listed);
        assertEquals("/set/", it.phonetic); // 词表非空字段优先
        assertEquals("adj.", it.pos);       // 词表空则继续向后找在线缓存
        assertEquals("在线补全释义", it.meaning);

        // 收藏后转为生词本徽标；取消收藏后回到词表词，且保留已显示释义不回退为空
        WordEntry bookEntry = new WordEntry("zzunlistedq", "", "", "", null, 2L, WordbookStore.STATUS_FUZZY);
        List<AbWordPolicy.Item> favorited = AbWordPolicy.enrich(partial, w -> bookEntry, w -> partialSet,
                w -> new AbWordPolicy.Gloss("", "", ""));
        assertTrue(favorited.get(0).inBook);
        assertFalse(favorited.get(0).listed);
        assertEquals(WordbookStore.STATUS_FUZZY, favorited.get(0).status);
        assertEquals("在线补全释义", favorited.get(0).meaning);

        List<AbWordPolicy.Item> unfavorited = AbWordPolicy.enrich(favorited, w -> null, w -> partialSet, null);
        assertFalse(unfavorited.get(0).inBook);
        assertTrue(unfavorited.get(0).listed);
        assertEquals("在线补全释义", unfavorited.get(0).meaning);

        // 词集中删除该词后 listed 归零
        List<AbWordPolicy.Item> removedFromSet = AbWordPolicy.enrich(unfavorited, w -> null, w -> null, null);
        assertFalse(removedFromSet.get(0).listed);
    }

    @Test
    public void originalTwoArgEnrichKeepsListedFalseAndBookPriorityUnchanged() {
        WordEntry setEntry = new WordEntry(offlineWord, "setph", "n.", "词表义", List.of("CET6"), 1L, WordbookStore.STATUS_UNKNOWN);
        WordEntry bookEntry = new WordEntry(offlineWord, "bookph", "v.", "生词本义", List.of("GRE"), 2L, WordbookStore.STATUS_KNOWN);
        List<AbWordPolicy.Item> legacy = AbWordPolicy.enrich(
                List.of(new AbWordPolicy.Item(offlineWord, 1)), w -> bookEntry, w -> setEntry);
        assertTrue(legacy.get(0).inBook);
        assertFalse(legacy.get(0).listed);
        assertEquals("bookph", legacy.get(0).phonetic);
        assertEquals("生词本义", legacy.get(0).meaning);
        assertEquals(List.of("GRE"), legacy.get(0).tags);
        assertTrue(legacy.get(0).isMastered());

        List<AbWordPolicy.Item> twoArg = AbWordPolicy.enrich(List.of(new AbWordPolicy.Item(offlineWord, 1)), w -> null);
        assertFalse(twoArg.get(0).inBook);
        assertFalse(twoArg.get(0).listed);
    }

    @Test
    public void dialogWiringAndThreeLocaleStringsPresent() throws Exception {
        String dlg = new String(Files.readAllBytes(repoPath(
                "app/src/mobile/java/com/fongmi/android/tv/ui/dialog/AbWordPickDialog.java")), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(dlg.contains("setStore::findSetEntryForWord"));
        assertTrue(dlg.contains("DictionaryRepository.cachedOnline(word)"));
        assertTrue(dlg.contains("setStore.addChangeListener(setChangeListener);"));
        assertTrue(dlg.contains("setStore.removeChangeListener(setChangeListener);"));
        assertTrue(dlg.contains("R.string.player_study_ab_pick_status_listed"));
        assertTrue(dlg.contains("row.abwStatusTag.setContentDescription(null);"));

        for (String rel : List.of("app/src/main/res/values/player_study.xml",
                "app/src/main/res/values-zh-rCN/player_study.xml",
                "app/src/main/res/values-zh-rTW/player_study.xml")) {
            String xml = new String(Files.readAllBytes(repoPath(rel)), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(xml.contains("name=\"player_study_ab_pick_status_listed\""));
            assertTrue(xml.contains("name=\"player_study_ab_pick_status_listed_hint\""));
        }
    }
    private static Path repoPath(String rel) {
        Path p = Paths.get(rel);
        if (Files.exists(p)) return p;
        Path stripped = Paths.get(rel.replaceFirst("^app/", ""));
        if (Files.exists(stripped)) return stripped;
        return Paths.get("..").resolve(rel);
    }
}
