package com.fongmi.android.tv.study;

/**
 * 词卡使用「单词集词表」词条作离线首屏的纯 Java 规则（无 Android 依赖，可直接 JVM 单测）。
 * 顺序与网页 lookupWord 一致：精确离线词库优先；未命中精确离线词库时优先词表词条，其次才是词形反推释义。
 */
public final class WordSetCardPolicy {

    /** 词表词作为 base 传入在线补全时的来源前缀（生成「单词集词表 + 在线补全」「单词集词表（离线可用）」）。 */
    public static final String BASE_SOURCE_LABEL = "单词集词表";

    private WordSetCardPolicy() {
    }

    /** 与网页 en && (en.meaning || en.pos || en.phonetic) 一致：任一字段非空即可先展示。 */
    public static boolean hasUsableInfo(WordEntry e) {
        if (e == null) return false;
        return notEmpty(e.phonetic) || notEmpty(e.pos) || notEmpty(e.meaning);
    }

    public static StudyData.Entry toSeedEntry(WordEntry e) {
        if (e == null) return null;
        return new StudyData.Entry(trim(e.phonetic), StudyData.normalizePos(e.pos), trim(e.meaning), e.tags, "wordset");
    }

    public static String sourceLabel(String setName) {
        return "单词集「" + (setName == null ? "" : setName) + "」词表 · 联网补全中…";
    }

    public static DictionaryRepository.Result toLocalResult(String rawWord, WordEntry setEntry, String setName) {
        StudyData.Entry seed = toSeedEntry(setEntry);
        DictionaryRepository.Result res = new DictionaryRepository.Result();
        res.word = StudyData.normalizeSearchText(rawWord);
        res.base = seed;
        if (seed != null) {
            res.phonetic = seed.phonetic;
            res.entries.add(new DictEntry(seed.pos, seed.meaning, ""));
        }
        res.source = sourceLabel(setName);
        res.needsOnline = true;
        res.online = false;
        return res;
    }

    private static boolean notEmpty(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
