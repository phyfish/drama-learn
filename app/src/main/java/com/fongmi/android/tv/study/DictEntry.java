package com.fongmi.android.tv.study;

/**
 * 词条的一条释义（与网页词条卡片的 entries 对应）。
 */
public final class DictEntry {

    public final String pos;
    public final String meaning;
    public final String en;

    public DictEntry(String pos, String meaning, String en) {
        this.pos = pos == null ? "" : pos;
        this.meaning = meaning == null ? "" : meaning;
        this.en = en == null ? "" : en;
    }
}
