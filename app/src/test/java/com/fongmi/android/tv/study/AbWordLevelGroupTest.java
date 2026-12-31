package com.fongmi.android.tv.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * AB 选词的级别归组纯策略测试：主级别归属、分组顺序、基础高频末尾分组与边界输入。
 */
public class AbWordLevelGroupTest {

    private static AbWordPolicy.Item item(String word, int rank, String[] ... tagsGroups) {
        AbWordPolicy.Item it = new AbWordPolicy.Item(word, 1);
        it.lexiconRank = rank;
        if (tagsGroups.length > 0) it.tags = new ArrayList<>(Arrays.asList(tagsGroups[0]));
        if (tagsGroups.length > 1) it.setTags = new ArrayList<>(Arrays.asList(tagsGroups[1]));
        return it;
    }

    private static List<String> groupKeys(List<AbWordPolicy.LevelGroup> groups) {
        List<String> out = new ArrayList<>();
        for (AbWordPolicy.LevelGroup g : groups) out.add(g.level);
        return out;
    }

    private static List<String> words(List<AbWordPolicy.Item> items) {
        List<String> out = new ArrayList<>();
        for (AbWordPolicy.Item it : items) out.add(it.word);
        return out;
    }

    @Test
    public void groupOfPrefersImportedSetTagsThenEarliestKnownLevelThenNone() {
        // 多标签取顺序最靠前（最基础）的一级：CET6 先于 KAOYAN/IELTS/GRE
        assertEquals("CET6", AbWordPolicy.groupOf(
                item("manifest", 9800, new String[]{"CET6", "KAOYAN", "IELTS", "GRE"})));
        // 导入词表标签（setTags）优先于内置 ECDICT 标签
        assertEquals("TEM8", AbWordPolicy.groupOf(
                item("scrutiny", 12700, new String[]{"CET6", "KAOYAN", "TOEFL"}, new String[]{"TEM8"})));
        // 无任何标签归未分级
        assertEquals(StudyData.LEVEL_NONE, AbWordPolicy.groupOf(item("mystery", 3000)));
        // 未知标签保留原值，不丢词
        assertEquals("CUSTOM", AbWordPolicy.groupOf(item("odd", 3000, new String[]{"CUSTOM"})));
        // 空条目安全
        assertEquals(StudyData.LEVEL_NONE, AbWordPolicy.groupOf(null));
    }

    @Test
    public void groupOfPutsUnmasteredBasicHighFreqIntoBasicGroupButMasteredKeepsLevel() {
        AbWordPolicy.Item basicUnknown = item("about", 18, new String[]{"JUNIOR", "HIGH"});
        assertEquals(AbWordPolicy.GROUP_BASIC, AbWordPolicy.groupOf(basicUnknown));

        AbWordPolicy.Item basicFuzzy = item("record", 700, new String[]{"CET4", "CET6"});
        basicFuzzy.inBook = true;
        basicFuzzy.status = WordbookStore.STATUS_FUZZY;
        assertEquals(AbWordPolicy.GROUP_BASIC, AbWordPolicy.groupOf(basicFuzzy));

        AbWordPolicy.Item basicKnown = item("time", 24, new String[]{"JUNIOR", "HIGH"});
        basicKnown.inBook = true;
        basicKnown.status = WordbookStore.STATUS_KNOWN;
        assertEquals("JUNIOR", AbWordPolicy.groupOf(basicKnown));

        AbWordPolicy.Item nonBasic = item("manifest", 9800, new String[]{"CET6", "KAOYAN"});
        assertEquals("CET6", AbWordPolicy.groupOf(nonBasic));
    }

    @Test
    public void groupByLevelOrdersLevelsJuniorToGmatThenNoneThenBasic() {
        List<AbWordPolicy.Item> items = new ArrayList<>(java.util.Arrays.asList(
                item("basicWord", 400, new String[]{"CET6"}),
                item("gmatWord", 16000, new String[]{"GMAT"}),
                item("noneWord", 3000),
                item("kaoyanWord", 12000, new String[]{"KAOYAN", "GRE"}),
                item("juniorWord", 900, new String[]{"JUNIOR", "HIGH"}),
                item("cet6Word", 6000, new String[]{"CET6", "KAOYAN"}),
                item("cet4Word", 4000, new String[]{"CET4", "CET6"}),
                item("highWord", 900, new String[]{"HIGH"}),
                item("greWord", 15000, new String[]{"GRE"}),
                item("toeflWord", 9000, new String[]{"TOEFL", "GRE"}),
                item("ieltsWord", 8000, new String[]{"IELTS", "GRE"}),
                item("tem4Word", 8000, new String[]{}, new String[]{"TEM4"})));
        // 故意打乱输入顺序，输出应按级别固定顺序；未分级在考纲之后、基础高频在最后
        List<AbWordPolicy.LevelGroup> groups = AbWordPolicy.groupByLevel(items);
        assertEquals(Arrays.asList("JUNIOR", "HIGH", "CET4", "CET6", "KAOYAN", "TOEFL", "IELTS",
                "TEM4", "GRE", "GMAT", StudyData.LEVEL_NONE, AbWordPolicy.GROUP_BASIC), groupKeys(groups));
        assertTrue(groups.get(0).items.get(0) == items.get(4));
        assertEquals(Collections.singletonList("basicWord"), words(groups.get(groups.size() - 1).items));
        assertTrue(groups.get(groups.size() - 1).isBasicGroup());
        assertFalse(groups.get(0).isBasicGroup());
    }

    @Test
    public void groupByLevelKeepsOrderInsideGroupAndHandlesEmptyInput() {
        AbWordPolicy.Item first = item("alpha", 12000, new String[]{"KAOYAN"});
        AbWordPolicy.Item second = item("beta", 11000, new String[]{"KAOYAN"});
        AbWordPolicy.Item third = item("gamma", 9000, new String[]{"TOEFL"});
        List<AbWordPolicy.LevelGroup> groups = AbWordPolicy.groupByLevel(Arrays.asList(first, second, third));
        assertEquals(Arrays.asList("KAOYAN", "TOEFL"), groupKeys(groups));
        assertEquals(Arrays.asList("alpha", "beta"), words(groups.get(0).items));
        assertEquals(Collections.singletonList("gamma"), words(groups.get(1).items));

        assertTrue(AbWordPolicy.groupByLevel(Collections.emptyList()).isEmpty());
        assertTrue(AbWordPolicy.groupByLevel(null).isEmpty());
    }

    @Test
    public void trainingOrderKeepsRecommendationPriorityInsideSameLevel() {
        // 片段里 beta 先出现，但 alpha 出现次数更高，推荐排序应把 alpha 放在前面
        AbWordPolicy.Item beta = item("beta", 12000, new String[]{"KAOYAN"});
        AbWordPolicy.Item alpha = item("alpha", 12000, new String[]{"KAOYAN"});
        alpha.count = 3;
        List<AbWordPolicy.Item> raw = Arrays.asList(beta, alpha);
        AbWordPolicy.Plan plan = AbWordPolicy.recommend(raw, AbWordPolicy.LEVEL_ALL, 20);
        assertEquals(Arrays.asList("alpha", "beta"), words(AbWordPolicy.trainingOrder(plan, raw)));

        List<AbWordPolicy.LevelGroup> groups = AbWordPolicy.groupByLevel(AbWordPolicy.trainingOrder(plan, raw));
        assertEquals(Collections.singletonList("KAOYAN"),
                java.util.Arrays.asList(groups.get(0).level));
        assertEquals(Arrays.asList("alpha", "beta"), words(groups.get(0).items));
    }
}
