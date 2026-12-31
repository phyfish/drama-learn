package com.fongmi.android.tv.study;

/**
 * 单词原型（词形还原）结果项。
 */
public final class LemmaItem {

    public final String base;
    public final String label;
    public final boolean guess;
    public final String pos;
    public final String meaning;

    public LemmaItem(String base, String label, boolean guess, String pos, String meaning) {
        this.base = base == null ? "" : base;
        this.label = label == null ? "" : label;
        this.guess = guess;
        this.pos = pos == null ? "" : pos;
        this.meaning = meaning == null ? "" : meaning;
    }

    /** 卡片上的词形说明，如「过去式 / 过去分词」「比较级 · 推测」。 */
    public String formText() {
        if (label.isEmpty() && !guess) return "";
        if (label.isEmpty()) return "推测";
        return guess ? label + " · 推测" : label;
    }

    /** 卡片上的释义摘要，如「v. 打破；破产的」。 */
    public String glossText() {
        String p = pos == null ? "" : pos.trim();
        String m = meaning == null ? "" : meaning.trim();
        if (p.isEmpty()) return m;
        if (m.isEmpty()) return p;
        return p + " " + m;
    }
}
