package com.fongmi.android.tv.study;

import java.util.ArrayList;
import java.util.List;

/**
 * 生词本收藏项（与网页 localStorage 中的收藏结构字段一致）。
 */
public final class WordEntry {

    public String word;
    public String phonetic;
    public String pos;
    public String meaning;
    public List<String> tags;
    public long addedAt;
    public String status;

    public WordEntry() {
    }

    public WordEntry(String word, String phonetic, String pos, String meaning, List<String> tags, long addedAt, String status) {
        this.word = word;
        this.phonetic = phonetic == null ? "" : phonetic;
        this.pos = pos == null ? "" : pos;
        this.meaning = meaning == null ? "" : meaning;
        this.tags = tags == null ? new ArrayList<>() : new ArrayList<>(tags);
        this.addedAt = addedAt;
        this.status = status == null ? WordbookStore.STATUS_UNKNOWN : status;
    }

    public String tagText() {
        if (tags == null || tags.isEmpty()) return StudyData.levelLabel(StudyData.LEVEL_NONE);
        StringBuilder sb = new StringBuilder();
        for (String t : tags) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(StudyData.levelLabel(t));
        }
        return sb.toString();
    }
}
