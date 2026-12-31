package com.fongmi.android.tv.study;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class WordSetLevelPolicyTest {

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

    private static WordSetStore.WordSet set(String name, WordEntry... entries) {
        WordSetStore.WordSet s = new WordSetStore.WordSet();
        s.name = name;
        s.words = new java.util.ArrayList<>(Arrays.asList(entries));
        return s;
    }

    @Test public void collectsOrderedUniqueSetTags() {
        WordEntry e1 = new WordEntry("run", "", "v.", "跑", Arrays.asList("CET4", "CET6"), 0, "unknown");
        WordEntry e2 = new WordEntry("RUN", "", "", "", Collections.singletonList("KAOYAN"), 0, "unknown");
        WordEntry e3 = new WordEntry("other", "", "", "", Collections.singletonList("TOEFL"), 0, "unknown");
        List<WordSetStore.WordSet> sets = Arrays.asList(
                set("A", e1, e3), set("B", e2, new WordEntry("run", "", "", "", Arrays.asList("CET6", "NONE"), 0, "unknown")));
        assertEquals(Arrays.asList("CET4", "CET6", "KAOYAN"), WordSetLevelPolicy.collectTags(sets, "run"));
        assertTrue(WordSetLevelPolicy.collectTags(sets, "missing").isEmpty());
    }

    @Test public void preferSetBeatsBuiltinCet4Fallback() {
        WordbookStore store = null;
        assertEquals(Arrays.asList("CET4", "KAOYAN"),
                LemmaEngine.dictTagsForPreferSet("run", store, Arrays.asList("CET4", "KAOYAN", "CET4")));
        assertEquals(StudyData.tagsFor("run"), LemmaEngine.dictTagsForPreferSet("run", store, Collections.singletonList("NONE")));
        assertEquals(StudyData.tagsFor("run"), LemmaEngine.dictTagsForPreferSet("run", store, null));
    }

    @Test public void infersExtendedLevelTags() {
        assertEquals("TEM4", WordListImportPolicy.inferLevelTag("TEM4_专四词汇.txt"));
        assertEquals("TEM8", WordListImportPolicy.inferLevelTag("专八真题.txt"));
        assertEquals("HIGH", WordListImportPolicy.inferLevelTag("高中3500词.txt"));
        assertEquals("JUNIOR", WordListImportPolicy.inferLevelTag("初中中考.txt"));
        assertEquals("专四", StudyData.levelLabel("TEM4"));
        assertEquals("专八", StudyData.levelLabel("TEM8"));
        assertEquals("高中", StudyData.levelLabel("HIGH"));
        assertEquals("初中", StudyData.levelLabel("JUNIOR"));
    }

    @Test public void clampsMobileLandStudyRatio() {
        assertEquals(0.38f, StudyLayoutPolicy.DEFAULT_MOBILE_LAND_PANEL_RATIO, 0.0001f);
        assertEquals(0.30f, StudyLayoutPolicy.clampLandStudyPanelRatio(0.1f), 0.0001f);
        assertEquals(0.50f, StudyLayoutPolicy.clampLandStudyPanelRatio(0.9f), 0.0001f);
        assertEquals(0.38f, StudyLayoutPolicy.clampLandStudyPanelRatio(Float.NaN), 0.0001f);
        assertEquals(304, StudyLayoutPolicy.landStudyPanelWidthPx(800, 0.38f));
        assertEquals(496, StudyLayoutPolicy.landStudyVideoWidthPx(800, 0.38f));
        // 原有无参行为保持 29.3% / 70.7%
        assertEquals(StudyLayoutPolicy.landStudyPanelWidthPx(800), 800 - StudyLayoutPolicy.landStudyVideoWidthPx(800));
    }
}
