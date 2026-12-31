package com.fongmi.android.tv.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * LEARN-03 方案 A：AB 片段智能选词（无标注 txt 也能算）。
 * 覆盖：基础词折叠、考纲优先、重点分排序、预算截断、目标级别过滤、兜底与词汇 rank 读取。
 */
public class AbWordRecommendTest {

    private static AbWordPolicy.Item item(String word, int count, int rank, int setHits,
                                          String[] setTags, boolean inBook, String status) {
        AbWordPolicy.Item it = new AbWordPolicy.Item(word, count);
        it.lexiconRank = rank;
        it.setHits = setHits;
        it.setTags = setTags == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(setTags));
        it.tags = new ArrayList<>(it.setTags);
        it.inBook = inBook;
        it.status = status == null ? "" : status;
        return it;
    }

    private static List<String> words(List<AbWordPolicy.Item> items) {
        List<String> out = new ArrayList<>();
        for (AbWordPolicy.Item it : items) out.add(it.word);
        return out;
    }

    @Test
    public void foldsBasicHighFrequencyAndPicksSyllabusWordsFirst() {
        List<AbWordPolicy.Item> items = new ArrayList<>();
        // 基础高频词（rank ≤ 800 且无考纲标签）→ 折叠
        items.add(item("about", 9, 18, 0, null, false, ""));
        items.add(item("thing", 5, 173, 0, null, false, ""));
        // 进阶非考纲词 → others，不默认推荐
        items.add(item("cargo", 3, 5400, 0, null, false, ""));
        // 考纲词（导入词表带标签）
        items.add(item("manifest", 4, 9800, 1, new String[]{"CET6"}, false, ""));
        items.add(item("scrutiny", 3, 12700, 1, new String[]{"TEM8"}, false, ""));
        items.add(item("corroborate", 2, 17600, 1, new String[]{"TEM8"}, false, ""));
        // 已掌握考纲词不进推荐
        items.add(item("inevitable", 9, 9100, 1, new String[]{"CET6"}, true, WordbookStore.STATUS_KNOWN));

        AbWordPolicy.Plan plan = AbWordPolicy.recommend(items, AbWordPolicy.LEVEL_ALL, 20);
        assertEquals(7, plan.all.size());
        assertEquals(3, plan.syllabus.size());
        assertEquals(2, plan.basic.size());
        assertEquals(Arrays.asList("manifest", "scrutiny", "corroborate"), words(plan.recommended));
        assertFalse(words(plan.recommended).contains("cargo"));
        assertFalse(words(plan.recommended).contains("about"));
        assertFalse(words(plan.recommended).contains("inevitable"));
        assertEquals(0, plan.truncated);
        assertTrue(plan.others.contains(items.get(2)));
        assertTrue(plan.basic.contains(items.get(0)));
    }

    @Test
    public void basicFoldIgnoresSyllabusTagsAndFallsBackToBasicWhenOnlyBasicCandidates() {
        List<AbWordPolicy.Item> items = new ArrayList<>();
        // 真实考纲标签（ECDICT CET6）也属于基础高频词：rank ≤ 800 一律折叠
        items.add(item("about", 9, 18, 0, new String[]{"CET6"}, false, ""));
        items.add(item("record", 5, 704, 0, new String[]{"CET4", "CET6", "KAOYAN"}, false, ""));
        items.add(item("manifest", 4, 9800, 1, new String[]{"CET6"}, false, ""));

        AbWordPolicy.Plan mixed = AbWordPolicy.recommend(items, AbWordPolicy.LEVEL_ALL, 20);
        assertEquals(Arrays.asList("manifest"), words(mixed.syllabus));
        assertEquals(Arrays.asList("about", "record"), words(mixed.basic));
        assertEquals(Arrays.asList("manifest"), words(mixed.recommended));

        // 无考纲/其他词时从 basic 兜底，仍按重点分/片段频次排序
        AbWordPolicy.Plan onlyBasic = AbWordPolicy.recommend(items.subList(0, 2), AbWordPolicy.LEVEL_ALL, 20);
        assertTrue(onlyBasic.syllabus.isEmpty());
        assertTrue(onlyBasic.others.isEmpty());
        assertEquals(Arrays.asList("about", "record"), words(onlyBasic.recommended));
        assertEquals(0, onlyBasic.truncated);
    }

    @Test
    public void budgetCapsRecommendationAndReportsTruncatedSyllabusCount() {
        List<AbWordPolicy.Item> items = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            items.add(item("word" + i, 1, 12000 + i, 1, new String[]{"CET6"}, false, ""));
        }
        AbWordPolicy.Plan capped = AbWordPolicy.recommend(items, AbWordPolicy.LEVEL_ALL, 20);
        assertEquals(20, capped.recommended.size());
        assertEquals(5, capped.truncated);
        assertEquals("word0", capped.recommended.get(0).word);
        assertEquals("word19", capped.recommended.get(19).word);

        AbWordPolicy.Plan unlimited = AbWordPolicy.recommend(items, AbWordPolicy.LEVEL_ALL, 0);
        assertEquals(25, unlimited.recommended.size());
        assertEquals(0, unlimited.truncated);
    }

    @Test
    public void targetLevelFiltersSyllabusAndFallsBackWhenNoneMatch() {
        List<AbWordPolicy.Item> items = new ArrayList<>();
        items.add(item("manifest", 2, 9800, 1, new String[]{"CET6"}, false, ""));
        items.add(item("scrutiny", 3, 12700, 1, new String[]{"TEM8"}, false, ""));
        items.add(item("cargo", 1, 5400, 0, null, false, ""));

        AbWordPolicy.Plan cet6 = AbWordPolicy.recommend(items, "CET6", 20);
        assertEquals(Arrays.asList("manifest"), words(cet6.syllabus));
        assertEquals(Arrays.asList("manifest"), words(cet6.recommended));

        AbWordPolicy.Plan cet4 = AbWordPolicy.recommend(items, "CET4", 20);
        assertTrue(cet4.syllabus.isEmpty());
        // 无考纲词命中时从其余未掌握非基础词兜底（含其他级别考纲词），不返回空
        assertEquals(3, cet4.recommended.size());
        assertTrue(words(cet4.recommended).contains("cargo"));
        assertEquals("manifest", AbWordPolicy.recommend(List.of(
                items.get(0)), "CET4", 20).recommended.get(0).word);
    }

    @Test
    public void priorityScorePrefersCrossSetFuzzyDifficultyThenCountAndOrder() {
        List<AbWordPolicy.Item> items = new ArrayList<>();
        // 同分对照：交叉命中 2 份词表 > 1 份
        items.add(item("single", 5, 12000, 1, new String[]{"CET6"}, false, ""));
        items.add(item("cross", 1, 12000, 2, new String[]{"CET6", "KAOYAN"}, false, ""));
        // 同为 1 份词表：模糊（错）优先于未收藏
        items.add(item("fuzzy", 1, 12000, 1, new String[]{"CET6"}, true, WordbookStore.STATUS_FUZZY));
        // 模糊同分：难度带高的优先（排序在其它同分项后按 count/顺序）
        AbWordPolicy.Plan plan = AbWordPolicy.recommend(items, AbWordPolicy.LEVEL_ALL, 0);
        assertEquals("cross", plan.recommended.get(0).word);
        assertEquals("fuzzy", plan.recommended.get(1).word);
        assertEquals("single", plan.recommended.get(2).word);

        // 难度带边界
        assertEquals(0, AbWordPolicy.tierOfRank(800));
        assertEquals(1, AbWordPolicy.tierOfRank(801));
        assertEquals(2, AbWordPolicy.tierOfRank(5500));
        assertEquals(3, AbWordPolicy.tierOfRank(5501));
        assertEquals(3, AbWordPolicy.tierOfRank(0));
    }

    @Test
    public void enrichPopulatesRankSetMetaAndUsesMetaTags() {
        List<AbWordPolicy.Item> raw = List.of(new AbWordPolicy.Item("manifest", 2));
        AbWordPolicy.SetMetaLookup meta = new AbWordPolicy.SetMetaLookup() {
            @Override
            public List<String> setTags(String word) {
                return Arrays.asList("CET6", "KAOYAN");
            }

            @Override
            public int setCount(String word) {
                return 2;
            }
        };
        List<AbWordPolicy.Item> out = AbWordPolicy.enrich(raw, w -> null, w -> null, w -> null, meta);
        AbWordPolicy.Item it = out.get(0);
        assertEquals(2, it.setHits);
        assertEquals(Arrays.asList("CET6", "KAOYAN"), it.setTags);
        assertEquals(it.setTags, it.tags);
        assertTrue(AbWordPolicy.syllabusTags(it).contains("KAOYAN"));
        // 4/3/2 参旧重载不依赖 meta，保持兼容
        AbWordPolicy.Item plain = AbWordPolicy.enrich(raw, w -> null).get(0);
        assertTrue(plain.setTags.isEmpty());
        assertEquals(0, plain.setHits);
    }

    @Test
    public void studyDataLexiconRankFollowsFileOrderAndReturnsZeroWhenMissing() {
        InputStream offline = new ByteArrayInputStream("".getBytes(StandardCharsets.UTF_8));
        InputStream tags = new ByteArrayInputStream("".getBytes(StandardCharsets.UTF_8));
        InputStream lexicon = new ByteArrayInputStream("the\nabout\ntime\n".getBytes(StandardCharsets.UTF_8));
        InputStream irregular = new ByteArrayInputStream("".getBytes(StandardCharsets.UTF_8));
        StudyData.loadFrom(offline, tags, lexicon, irregular);
        assertEquals(1, StudyData.lexiconRank("the"));
        assertEquals(2, StudyData.lexiconRank("About"));
        assertEquals(3, StudyData.lexiconRank("time"));
        assertEquals(0, StudyData.lexiconRank("zzunknownword"));
        assertEquals(0, AbWordPolicy.tierOfRank(StudyData.lexiconRank("the")));
        assertEquals(3, AbWordPolicy.tierOfRank(StudyData.lexiconRank("zzunknownword")));
    }
}
