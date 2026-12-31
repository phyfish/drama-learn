package com.fongmi.android.tv.study;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 单词训练纯状态机（与网页 startTraining / trainContinue / trainAnswer / trainUndo / trainFinish 一致）。
 * 纯 Java 实现，不直接写存储：作答与撤销后由调用方把返回的快照应用到 WordbookStore。
 */
public final class WordTrainPolicy {

    public static final int BATCH_SIZE = 10;
    public static final String SCOPE_AB = "ab";
    public static final String SCOPE_SET = "set";

    public static final class Scope {
        public final String kind;
        public final String label;
        public final List<String> words;
        /**
         * 可选：按级别分组后的各组词数（与 words 顺序对应、总和须等于 words.size()）。
         * 非空且合法时，同一组内按 {@link #BATCH_SIZE} 切片、组界强制换批（不跨级别混批）；
         * null/不合法时退化为整体按 {@link #BATCH_SIZE} 切片。
         */
        public final List<Integer> groupSizes;
        /** 可选：与 groupSizes 一一对应的级别显示名，用于训练页显示当前批次的级别。 */
        public final List<String> groupLabels;

        public Scope(String kind, String label, List<String> words) {
            this(kind, label, words, null, null);
        }

        public Scope(String kind, String label, List<String> words, List<Integer> groupSizes) {
            this(kind, label, words, groupSizes, null);
        }

        public Scope(String kind, String label, List<String> words, List<Integer> groupSizes,
                     List<String> groupLabels) {
            this.kind = kind == null ? "" : kind;
            this.label = label == null ? "" : label;
            this.words = words == null ? null : new ArrayList<>(words);
            this.groupSizes = groupSizes == null ? null : new ArrayList<>(groupSizes);
            this.groupLabels = groupLabels == null ? null : new ArrayList<>(groupLabels);
        }

        public Scope copy() {
            return new Scope(kind, label, words, groupSizes, groupLabels);
        }
    }

    private static final class Record {
        final String word;
        final String status;
        /** 作答前的收藏快照；null 表示作答前未收藏。 */
        final WordEntry before;

        Record(String word, String status, WordEntry before) {
            this.word = word;
            this.status = status;
            this.before = before;
        }
    }

    /** 撤销结果：restoreEntry 非空则恢复该快照，为 null 则把 word 移出生词本（撤销刚自动加入的词）。 */
    public static final class UndoResult {
        public final String word;
        public final WordEntry restoreEntry;

        UndoResult(String word, WordEntry restoreEntry) {
            this.word = word;
            this.restoreEntry = restoreEntry;
        }
    }

    private final Random random;

    private List<WordEntry> allQueue = new ArrayList<>();
    private List<WordEntry> queue = new ArrayList<>();
    private List<int[]> batchRanges = new ArrayList<>();
    private List<String> batchLabels = new ArrayList<>();
    private int batchIdx;
    private int batchStart;
    private int idx;
    private final List<Record> results = new ArrayList<>();
    private boolean active;
    private boolean revealed;
    private boolean finished;
    private Scope scope;
    private List<String> hardNext = new ArrayList<>();

    private boolean lastFromBook;
    private List<WordEntry> lastItems;
    private Scope lastScope;
    private boolean lastPreserveOrder;

    public WordTrainPolicy() {
        this(new Random());
    }

    public WordTrainPolicy(Random random) {
        this.random = random != null ? random : new Random();
    }

    /** 生词本默认顺序：不会 → 模糊 → 认识，各组内分别乱序。生词本为空返回 false。 */
    public boolean startFromBook(List<WordEntry> favorites) {
        List<WordEntry> unknown = new ArrayList<>();
        List<WordEntry> fuzzy = new ArrayList<>();
        List<WordEntry> known = new ArrayList<>();
        if (favorites != null) {
            for (WordEntry e : favorites) {
                if (e == null || e.word == null || e.word.isEmpty()) continue;
                switch (WordbookStore.normalizeStatus(e.status)) {
                    case WordbookStore.STATUS_FUZZY -> fuzzy.add(copyEntry(e));
                    case WordbookStore.STATUS_KNOWN -> known.add(copyEntry(e));
                    default -> unknown.add(copyEntry(e));
                }
            }
        }
        List<WordEntry> merged = new ArrayList<>();
        merged.addAll(shuffle(unknown));
        merged.addAll(shuffle(fuzzy));
        merged.addAll(shuffle(known));
        if (merged.isEmpty()) return false;

        lastFromBook = true;
        lastItems = null;
        lastScope = null;
        lastPreserveOrder = false;
        beginSession(merged, null);
        return true;
    }

    /** 指定范围训练（AB 选词等）：preserveOrder=true 保持传入顺序，否则随机打乱。 */
    public boolean start(List<WordEntry> items, Scope scope, boolean preserveOrder) {
        if (items == null || items.isEmpty()) return false;
        List<WordEntry> clean = new ArrayList<>();
        for (WordEntry e : items) {
            if (e != null && e.word != null && !e.word.isEmpty()) clean.add(copyEntry(e));
        }
        if (clean.isEmpty()) return false;

        lastFromBook = false;
        lastItems = copyList(clean);
        lastScope = scope != null ? scope.copy() : null;
        lastPreserveOrder = preserveOrder;

        List<WordEntry> queueAll = preserveOrder ? copyList(clean) : shuffle(clean);
        beginSession(queueAll, scope != null ? scope.copy() : null);
        return true;
    }

    private void beginSession(List<WordEntry> merged, Scope sessionScope) {
        allQueue = merged;
        closeSessionState();
        batchIdx = 0;
        List<Integer> groupSizes = sessionScope != null ? sessionScope.groupSizes : null;
        List<String> groupLabels = sessionScope != null ? sessionScope.groupLabels : null;
        batchRanges = buildRanges(merged.size(), groupSizes);
        batchLabels = buildBatchLabels(merged.size(), groupSizes, groupLabels, batchRanges.size());
        int[] first = batchRanges.get(0);
        batchStart = first[0];
        queue = slice(allQueue, first[0], first[1]);
        idx = 0;
        results.clear();
        active = true;
        revealed = false;
        finished = false;
        scope = sessionScope;
        hardNext = new ArrayList<>();
    }

    /** 退出/重启时清空批次状态。 */
    private void closeSessionState() {
        batchRanges = new ArrayList<>();
        batchLabels = new ArrayList<>();
        batchIdx = 0;
        batchStart = 0;
        queue = new ArrayList<>();
        idx = 0;
        results.clear();
        finished = false;
        revealed = false;
        hardNext = new ArrayList<>();
    }

    /**
     * 计算批次区间 [start,end)。groupSizes 合法（非空、每项 > 0、总和等于 total）时按级别组切段，
     * 每段内按 BATCH_SIZE 切片（组界强制换批）；否则整体按 BATCH_SIZE 切片。
     */
    private static List<int[]> buildRanges(int total, List<Integer> groupSizes) {
        List<int[]> ranges = new ArrayList<>();
        if (total <= 0) return ranges;
        if (!validGroupSizes(total, groupSizes)) {
            for (int from = 0; from < total; from += BATCH_SIZE) {
                ranges.add(new int[]{from, Math.min(total, from + BATCH_SIZE)});
            }
            return ranges;
        }
        int cursor = 0;
        for (Integer n : groupSizes) {
            int end = cursor + n;
            for (int from = cursor; from < end; from += BATCH_SIZE) {
                ranges.add(new int[]{from, Math.min(end, from + BATCH_SIZE)});
            }
            cursor = end;
        }
        return ranges;
    }

    private static boolean validGroupSizes(int total, List<Integer> groupSizes) {
        if (total <= 0 || groupSizes == null || groupSizes.isEmpty()) return false;
        int sum = 0;
        for (Integer n : groupSizes) {
            if (n == null || n <= 0) return false;
            sum += n;
        }
        return sum == total;
    }

    /**
     * 生成与 batchRanges 一一对应的批次级别名。只有分组词数与标签数量都合法时才生效，
     * 否则返回空列表，训练页不显示级别（保持旧行为）。
     */
    private static List<String> buildBatchLabels(int total, List<Integer> groupSizes,
                                                 List<String> groupLabels, int expectedBatches) {
        List<String> labels = new ArrayList<>();
        if (groupLabels == null || groupSizes == null || groupLabels.size() != groupSizes.size()
                || !validGroupSizes(total, groupSizes)) return labels;
        for (int i = 0; i < groupSizes.size(); i++) {
            String name = groupLabels.get(i);
            String safe = name == null ? "" : name.trim();
            int n = groupSizes.get(i);
            int batches = (n + BATCH_SIZE - 1) / BATCH_SIZE;
            for (int j = 0; j < batches; j++) labels.add(safe);
        }
        if (labels.size() != expectedBatches) return new ArrayList<>();
        return labels;
    }

    /** 汇总页「继续训练」：进入下一批（默认每 10 个；按级别分组时组界换批），本批 results 重置（与网页一致）。 */
    public boolean continueNextBatch() {
        if (!active || remaining() <= 0 || batchIdx + 1 >= batchRanges.size()) return false;
        batchIdx++;
        int[] next = batchRanges.get(batchIdx);
        batchStart = next[0];
        queue = slice(allQueue, next[0], next[1]);
        idx = 0;
        results.clear();
        revealed = false;
        finished = false;
        hardNext = new ArrayList<>();
        return true;
    }

    /** 汇总页「再来一轮」：重复上一次范围；若本次为默认生词本训练则用最新生词本重新生成队列。 */
    public boolean restart(List<WordEntry> freshBookEntries) {
        if (lastFromBook) return startFromBook(freshBookEntries);
        if (lastItems != null && !lastItems.isEmpty()) return start(lastItems, lastScope, lastPreserveOrder);
        return false;
    }

    /** 汇总页「只练未掌握」：把本组标为不会 / 模糊的词按当前出现顺序再练一轮，范围标签沿用原 scope。 */
    public boolean restartHardNext() {
        if (hardNext.isEmpty()) return false;
        List<WordEntry> items = new ArrayList<>();
        for (String word : hardNext) {
            for (WordEntry e : allQueue) {
                if (e.word.equals(word)) {
                    items.add(copyEntry(e));
                    break;
                }
            }
        }
        if (items.isEmpty()) return false;
        Scope nextScope = scope != null ? new Scope(scope.kind, scope.label, hardNext) : null;
        return start(items, nextScope, true);
    }

    public boolean reveal() {
        if (!active || finished) return false;
        revealed = true;
        return true;
    }

    /**
     * 标记当前单词并自动进入下一题。liveEntry 传调用方在改状态前从 WordbookStore.get(word) 取到的值，
     * 用于记录撤销快照（原本未收藏时记为 null）。
     */
    public boolean answer(String status, WordEntry liveEntry) {
        if (!active || finished || idx >= queue.size()) return false;
        WordEntry item = queue.get(idx);
        String st = WordbookStore.normalizeStatus(status);
        results.add(new Record(item.word, st, liveEntry != null ? copyEntry(liveEntry) : null));
        idx++;
        if (idx >= queue.size()) {
            finished = true;
            hardNext = new ArrayList<>();
            for (Record r : results) {
                if (!WordbookStore.STATUS_KNOWN.equals(r.status)) hardNext.add(r.word);
            }
        } else {
            revealed = false;
        }
        return true;
    }

    /**
     * 撤销上一题：恢复作答前状态；若作答前未收藏则返回 restoreEntry=null 由调用方移出生词本。
     * 汇总页也可调用，撤销后回到卡片继续作答。
     */
    public UndoResult undo() {
        if (!active || results.isEmpty()) return null;
        Record last = results.remove(results.size() - 1);
        idx = Math.max(0, results.size());
        finished = false;
        revealed = false;
        return new UndoResult(last.word, last.before != null ? copyEntry(last.before) : null);
    }

    public void exit() {
        active = false;
        scope = null;
        lastFromBook = false;
        lastItems = null;
        lastScope = null;
        lastPreserveOrder = false;
        allQueue = new ArrayList<>();
        closeSessionState();
    }

    public boolean active() {
        return active;
    }

    public boolean finished() {
        return finished;
    }

    public boolean revealed() {
        return revealed;
    }

    public Scope scope() {
        return scope != null ? scope.copy() : null;
    }

    public List<String> hardNext() {
        return new ArrayList<>(hardNext);
    }

    /** 剩余未练单词数（不含本组已开始的词，与网页 trainRemaining 一致）。 */
    public int remaining() {
        return Math.max(0, allQueue.size() - (batchStart + queue.size()));
    }

    public int nextBatchCount() {
        if (!active || batchIdx + 1 >= batchRanges.size()) return 0;
        int[] next = batchRanges.get(batchIdx + 1);
        return Math.max(0, next[1] - next[0]);
    }

    public int totalGroups() {
        return Math.max(1, batchRanges.size());
    }

    public int groupNo() {
        return batchIdx + 1;
    }

    /** 当前批次的级别显示名；旧训练或分组标签缺失时返回空串。 */
    public String currentBatchLabel() {
        if (batchIdx < 0 || batchIdx >= batchLabels.size()) return "";
        String label = batchLabels.get(batchIdx);
        return label == null ? "" : label;
    }

    /** 本轮是否携带了有效的批次级别名（用于训练页替换旧的「每 10 个一组」提示）。 */
    public boolean hasBatchLabels() {
        for (String label : batchLabels) {
            if (label != null && !label.trim().isEmpty()) return true;
        }
        return false;
    }

    public int totalWords() {
        return allQueue.size();
    }

    public int queueSize() {
        return queue.size();
    }

    /** 当前题在组内的下标（0 起）；finished 时等于 queueSize。 */
    public int index() {
        return idx;
    }

    public int answeredCount() {
        return results.size();
    }

    public WordEntry current() {
        return idx < queue.size() ? queue.get(idx) : null;
    }

    /** 组内第 index 个单词（越界返回 null），用于顺序断言与测试。 */
    public String queueWordAt(int index) {
        return index >= 0 && index < queue.size() ? queue.get(index).word : null;
    }

    public int progressPercent() {
        if (allQueue.isEmpty()) return 0;
        int done = finished ? (batchStart + queue.size()) : (batchStart + idx);
        return Math.round(done * 100f / allQueue.size());
    }

    public int countOf(String status) {
        int n = 0;
        for (Record r : results) {
            if (r.status.equals(status)) n++;
        }
        return n;
    }

    public List<String> wordsOfStatus(String status) {
        List<String> list = new ArrayList<>();
        for (Record r : results) {
            if (r.status.equals(status)) list.add(r.word);
        }
        return list;
    }

    public static WordEntry copyEntry(WordEntry e) {
        if (e == null) return null;
        return new WordEntry(e.word, e.phonetic, e.pos, e.meaning, e.tags, e.addedAt, e.status);
    }

    private static List<WordEntry> copyList(List<WordEntry> src) {
        List<WordEntry> out = new ArrayList<>(src.size());
        for (WordEntry e : src) out.add(copyEntry(e));
        return out;
    }

    private List<WordEntry> shuffle(List<WordEntry> src) {
        List<WordEntry> a = new ArrayList<>(src);
        for (int i = a.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            WordEntry t = a.get(i);
            a.set(i, a.get(j));
            a.set(j, t);
        }
        return a;
    }

    private static List<WordEntry> slice(List<WordEntry> src, int from, int toExclusive) {
        int fromSafe = Math.max(0, Math.min(from, src.size()));
        int toSafe = Math.max(fromSafe, Math.min(toExclusive, src.size()));
        return new ArrayList<>(src.subList(fromSafe, toSafe));
    }
}
