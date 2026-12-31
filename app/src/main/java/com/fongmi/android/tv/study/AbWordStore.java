package com.fongmi.android.tv.study;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 字幕列表已加载行的进程内共享快照（与 AbRepeatStore 同为内存态），
 * 使生词本页的「AB 片段单词」按钮在未开着字幕面板时也能读取同一批字幕时间轴计算 AB 区间单词。
 */
public final class AbWordStore {

    private static final AbWordStore INSTANCE = new AbWordStore();

    private List<SubtitleTimeline.Row> rows = Collections.emptyList();
    private long textOffsetMs;
    private String sourceTag = "";

    public AbWordStore() {
    }

    public static AbWordStore shared() {
        return INSTANCE;
    }

    public synchronized void updateRows(List<SubtitleTimeline.Row> next) {
        rows = next == null ? Collections.emptyList() : new ArrayList<>(next);
    }

    public synchronized void updateRows(List<SubtitleTimeline.Row> next, long offsetMs) {
        updateRows(next, offsetMs, "");
    }

    public synchronized void updateRows(List<SubtitleTimeline.Row> next, long offsetMs, String tag) {
        updateRows(next);
        textOffsetMs = offsetMs;
        sourceTag = tag == null ? "" : tag;
    }

    public synchronized void setSourceTag(String tag) {
        sourceTag = tag == null ? "" : tag;
    }

    public synchronized String sourceTag() {
        return sourceTag;
    }

    public synchronized void setTextOffsetMs(long offsetMs) {
        textOffsetMs = offsetMs;
    }

    public synchronized long textOffsetMs() {
        return textOffsetMs;
    }

    public synchronized List<SubtitleTimeline.Row> rows() {
        return new ArrayList<>(rows);
    }

    public synchronized boolean hasRows() {
        return !rows.isEmpty();
    }
}
