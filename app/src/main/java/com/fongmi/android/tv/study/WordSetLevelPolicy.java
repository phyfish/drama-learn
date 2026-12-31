package com.fongmi.android.tv.study;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 汇总一个单词在所有自定义单词集里明确标注过的分级标签（纯 Java，可 JVM 单测）。
 * 仅用于手机版词卡查询路径；leanback 不调用，行为不变。
 */
public final class WordSetLevelPolicy {

    private WordSetLevelPolicy() {
    }

    /** 按集合顺序汇总该词在全部单词集里的非 NONE 分级，保序去重。 */
    public static List<String> collectTags(Iterable<WordSetStore.WordSet> sets, String word) {
        String w = StudyData.normalizeSearchText(word);
        if (sets == null || w.isEmpty()) return new ArrayList<>();
        Set<String> out = new LinkedHashSet<>();
        for (WordSetStore.WordSet set : sets) {
            if (set == null || set.words == null) continue;
            for (WordEntry entry : set.words) {
                if (entry == null || entry.tags == null) continue;
                if (!StudyData.normalizeSearchText(entry.word).equals(w)) continue;
                for (String tag : entry.tags) {
                    if (tag == null) continue;
                    String t = tag.trim();
                    if (!t.isEmpty() && !StudyData.LEVEL_NONE.equals(t)) out.add(t);
                }
            }
        }
        return new ArrayList<>(out);
    }
}
