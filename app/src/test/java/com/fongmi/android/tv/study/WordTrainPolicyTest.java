package com.fongmi.android.tv.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class WordTrainPolicyTest {

    private static WordEntry entry(String word, String status) {
        return new WordEntry(word, "p_" + word, "v.", "释义_" + word, List.of("CET6"), 1000L, status);
    }

    private static List<WordEntry> range(int from, int to) {
        List<WordEntry> out = new ArrayList<>();
        for (int i = from; i < to; i++) out.add(entry("w" + i, WordbookStore.STATUS_UNKNOWN));
        return out;
    }

    @Test
    public void startFromBookOrdersUnknownThenFuzzyThenKnown() {
        List<WordEntry> book = new ArrayList<>();
        for (int i = 0; i < 3; i++) book.add(entry("k" + i, WordbookStore.STATUS_KNOWN));
        for (int i = 0; i < 4; i++) book.add(entry("f" + i, WordbookStore.STATUS_FUZZY));
        for (int i = 0; i < 5; i++) book.add(entry("u" + i, WordbookStore.STATUS_UNKNOWN));

        WordTrainPolicy p = new WordTrainPolicy(new Random(42));
        assertTrue(p.startFromBook(book));
        assertEquals(12, p.totalWords());
        List<String> order = new ArrayList<>();
        while (true) {
            while (p.current() != null) {
                order.add(p.current().word);
                p.answer(WordbookStore.STATUS_KNOWN, null);
            }
            if (!p.continueNextBatch()) break;
        }
        assertEquals(12, order.size());
        for (int i = 0; i < 5; i++) assertTrue(order.get(i).startsWith("u"));
        for (int i = 5; i < 9; i++) assertTrue(order.get(i).startsWith("f"));
        for (int i = 9; i < 12; i++) assertTrue(order.get(i).startsWith("k"));
        assertTrue(p.finished());
    }

    @Test
    public void startFromBookRejectsEmpty() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(1));
        assertFalse(p.startFromBook(List.of()));
        assertFalse(p.start(List.of(), null, true));
        assertFalse(p.active());
    }

    @Test
    public void abBatchTenGroupingProgressAndContinue() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(7));
        assertTrue(p.start(range(0, 25), new WordTrainPolicy.Scope(WordTrainPolicy.SCOPE_AB, "AB 片段", List.of()), true));
        assertEquals(10, p.queueSize());
        assertEquals(25, p.totalWords());
        assertEquals(3, p.totalGroups());
        assertEquals(1, p.groupNo());
        assertEquals(15, p.remaining());
        assertEquals(0, p.progressPercent());
        assertEquals("w0", p.current().word);

        for (int i = 0; i < 10; i++) {
            assertTrue(p.answer(WordbookStore.STATUS_KNOWN, null));
        }
        assertTrue(p.finished());
        assertEquals(0, p.current() == null ? 0 : 1);
        assertTrue(p.continueNextBatch());
        assertEquals(2, p.groupNo());
        assertEquals(10, p.queueSize());
        assertEquals(5, p.remaining());
        assertEquals("w10", p.current().word);
        assertEquals(0, p.answeredCount());
    }

    @Test
    public void answerStoresSnapshotAndUndoRestoresOrRemovesIncludingSummaryUndo() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(3));
        List<WordEntry> items = List.of(entry("apple", WordbookStore.STATUS_FUZZY), entry("banana", WordbookStore.STATUS_UNKNOWN));
        assertTrue(p.start(items, null, true));

        WordEntry beforeApple = entry("apple", WordbookStore.STATUS_FUZZY);
        assertTrue(p.answer(WordbookStore.STATUS_KNOWN, beforeApple));
        assertEquals("banana", p.current().word);
        assertFalse(p.revealed());
        assertTrue(p.reveal());
        assertTrue(p.revealed());

        // banana 作答前未收藏（liveEntry=null）
        assertTrue(p.answer(WordbookStore.STATUS_UNKNOWN, null));
        assertTrue(p.finished());
        assertEquals(List.of("banana"), p.hardNext());
        assertEquals(1, p.countOf(WordbookStore.STATUS_KNOWN));
        assertEquals(1, p.countOf(WordbookStore.STATUS_UNKNOWN));

        // 汇总页也可撤销：退回 banana 并清空 finished
        WordTrainPolicy.UndoResult u1 = p.undo();
        assertEquals("banana", u1.word);
        assertNull(u1.restoreEntry); // 调用方应移出生词本
        assertFalse(p.finished());
        assertEquals("banana", p.current().word);
        assertFalse(p.revealed());

        assertTrue(p.answer(WordbookStore.STATUS_FUZZY, null));
        WordTrainPolicy.UndoResult u2 = p.undo();
        assertEquals("banana", u2.word);
        assertNull(u2.restoreEntry);

        p.answer(WordbookStore.STATUS_FUZZY, null);
        WordTrainPolicy.UndoResult u3 = p.undo();
        assertEquals("banana", u3.word);
        WordTrainPolicy.UndoResult u4 = p.undo();
        assertEquals("apple", u4.word);
        assertNotNull(u4.restoreEntry);
        assertEquals(WordbookStore.STATUS_FUZZY, u4.restoreEntry.status);
        assertEquals("apple", p.current().word);
        assertNull(p.undo());
    }

    @Test
    public void hardAgainUsesOnlyUnknownAndFuzzyThenRestartRepeatsThatScope() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(5));
        List<WordEntry> items = List.of(
                entry("one", WordbookStore.STATUS_UNKNOWN),
                entry("two", WordbookStore.STATUS_FUZZY),
                entry("three", WordbookStore.STATUS_KNOWN),
                entry("four", WordbookStore.STATUS_UNKNOWN));
        assertTrue(p.start(items, new WordTrainPolicy.Scope(WordTrainPolicy.SCOPE_AB, "AB 片段测试", null), true));
        p.answer(WordbookStore.STATUS_UNKNOWN, null); // one
        p.answer(WordbookStore.STATUS_FUZZY, null);   // two
        p.answer(WordbookStore.STATUS_KNOWN, null);   // three
        p.answer(WordbookStore.STATUS_UNKNOWN, null); // four
        assertTrue(p.finished());
        assertEquals(List.of("one", "two", "four"), p.hardNext());

        assertTrue(p.restartHardNext());
        assertEquals(3, p.totalWords());
        assertEquals("one", p.current().word);
        assertEquals("保持传入顺序而非随机", "two", p.queueWordAt(1));

        p.answer(WordbookStore.STATUS_KNOWN, null);
        p.answer(WordbookStore.STATUS_KNOWN, null);
        p.answer(WordbookStore.STATUS_KNOWN, null);
        assertTrue(p.finished());
        assertTrue(p.hardNext().isEmpty());
        // 「再来一轮」沿用上一轮 lastItems（这 3 个未掌握词）而不是最初 4 个词
        assertTrue(p.restart(null));
        assertEquals(3, p.totalWords());
    }

    @Test
    public void restartFromBookRebuildsWithFreshStatuses() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(9));
        assertTrue(p.startFromBook(List.of(entry("alpha", WordbookStore.STATUS_UNKNOWN))));
        assertTrue(p.restart(List.of(entry("beta", WordbookStore.STATUS_KNOWN))));
        assertEquals("beta", p.current().word);
        // 与网页一致：生词本为空时不启动新轮，原进行中的训练保持不中断
        assertFalse(p.restart(List.of()));
        assertTrue(p.active());
        assertEquals("beta", p.current().word);
    }

    @Test
    public void groupedScopeStartsNewBatchPerLevelAndNeverMixesLevels() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(11));
        WordTrainPolicy.Scope scope = new WordTrainPolicy.Scope(
                WordTrainPolicy.SCOPE_AB, "AB 分组", List.of(), List.of(3, 8, 7),
                List.of("JUNIOR", "CET6", "TEM8"));
        assertTrue(p.start(range(0, 18), scope, true));
        assertEquals(18, p.totalWords());
        assertEquals(3, p.totalGroups());
        assertEquals(1, p.groupNo());
        assertEquals("JUNIOR", p.currentBatchLabel());
        assertTrue(p.hasBatchLabels());
        assertEquals(3, p.queueSize());
        assertEquals(15, p.remaining());
        assertEquals(8, p.nextBatchCount());

        // 第一组（3 词）作答完 → 换到下一级别组（8 词），不把不同级别塞进同一批
        for (int i = 0; i < 3; i++) assertTrue(p.answer(WordbookStore.STATUS_UNKNOWN, null));
        assertTrue(p.finished());
        assertTrue(p.continueNextBatch());
        assertEquals(2, p.groupNo());
        assertEquals("CET6", p.currentBatchLabel());
        assertEquals(8, p.queueSize());
        assertEquals("w3", p.current().word);
        assertEquals(7, p.remaining());
        assertEquals(7, p.nextBatchCount());

        for (int i = 0; i < 8; i++) assertTrue(p.answer(WordbookStore.STATUS_UNKNOWN, null));
        assertTrue(p.continueNextBatch());
        assertEquals(3, p.groupNo());
        assertEquals("TEM8", p.currentBatchLabel());
        assertEquals(7, p.queueSize());
        assertEquals("w11", p.current().word);
        assertEquals(0, p.remaining());
        assertEquals(0, p.nextBatchCount());
        for (int i = 0; i < 7; i++) assertTrue(p.answer(WordbookStore.STATUS_UNKNOWN, null));
        assertTrue(p.finished());
        assertFalse(p.continueNextBatch());
        assertEquals(100, p.progressPercent());

        // 「再来一轮」沿用上一轮分组边界
        assertTrue(p.restart(null));
        assertEquals(3, p.totalGroups());
        assertEquals("JUNIOR", p.currentBatchLabel());
        assertEquals(3, p.queueSize());

        WordTrainPolicy.Scope copy = scope.copy();
        assertEquals(List.of(3, 8, 7), copy.groupSizes);
        assertEquals(List.of("JUNIOR", "CET6", "TEM8"), copy.groupLabels);
    }

    @Test
    public void groupedScopeSplitsOversizeLevelByTenWithinItsOwnBoundary() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(12));
        WordTrainPolicy.Scope scope = new WordTrainPolicy.Scope(
                WordTrainPolicy.SCOPE_AB, "AB 大组", List.of(), List.of(12, 3));
        assertTrue(p.start(range(0, 15), scope, true));
        // 12 词级别组切成 10 + 2，再接下一级别 3 → 共 3 批
        assertEquals(3, p.totalGroups());
        assertEquals(10, p.queueSize());
        assertEquals(2, p.nextBatchCount());
        for (int i = 0; i < 10; i++) assertTrue(p.answer(WordbookStore.STATUS_KNOWN, null));
        assertTrue(p.continueNextBatch());
        assertEquals(2, p.queueSize());
        assertEquals("w10", p.current().word);
        for (int i = 0; i < 2; i++) assertTrue(p.answer(WordbookStore.STATUS_KNOWN, null));
        assertTrue(p.continueNextBatch());
        assertEquals(3, p.queueSize());
        assertEquals("w12", p.current().word);
        assertEquals(0, p.remaining());
    }

    @Test
    public void groupedScopeFallsBackToPlainBatchesWhenSizesInvalid() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(13));
        // 分组总和不等于词数 → 退化为每 10 词一批
        WordTrainPolicy.Scope badSum = new WordTrainPolicy.Scope(
                WordTrainPolicy.SCOPE_AB, "AB 无效分组", List.of(), List.of(5, 5));
        assertTrue(p.start(range(0, 25), badSum, true));
        assertEquals(3, p.totalGroups());
        assertEquals(10, p.queueSize());
        assertEquals(15, p.remaining());

        // 含 0 同样视为非法分组
        WordTrainPolicy.Scope badItem = new WordTrainPolicy.Scope(
                WordTrainPolicy.SCOPE_AB, "AB 含零", List.of(), List.of(0, 25));
        assertTrue(p.start(range(0, 25), badItem, true));
        assertEquals(3, p.totalGroups());
        assertEquals(10, p.queueSize());

        // 词数合法但标签数量不匹配 → 队列照常按组切批，只是不显示级别名
        WordTrainPolicy.Scope badLabels = new WordTrainPolicy.Scope(
                WordTrainPolicy.SCOPE_AB, "AB 标签缺失", List.of(), List.of(4, 6), List.of("CET6"));
        assertTrue(p.start(range(0, 10), badLabels, true));
        assertEquals(2, p.totalGroups());
        assertFalse(p.hasBatchLabels());
        assertEquals("", p.currentBatchLabel());
    }

    @Test
    public void batchLabelsRepeatWithinOversizeLevelAndChangeAtBoundary() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(14));
        WordTrainPolicy.Scope scope = new WordTrainPolicy.Scope(
                WordTrainPolicy.SCOPE_AB, "AB 级别标签", List.of(), List.of(12, 3),
                List.of("CET6", "TEM8"));
        assertTrue(p.start(range(0, 15), scope, true));
        assertEquals(3, p.totalGroups());
        assertEquals("CET6", p.currentBatchLabel());
        for (int i = 0; i < 10; i++) assertTrue(p.answer(WordbookStore.STATUS_KNOWN, null));
        assertTrue(p.continueNextBatch());
        assertEquals("CET6", p.currentBatchLabel());
        for (int i = 0; i < 2; i++) assertTrue(p.answer(WordbookStore.STATUS_KNOWN, null));
        assertTrue(p.continueNextBatch());
        assertEquals("TEM8", p.currentBatchLabel());
    }

    @Test
    public void exitClearsEverything() {
        WordTrainPolicy p = new WordTrainPolicy(new Random(2));
        assertTrue(p.start(range(0, 3), null, true));
        p.answer(WordbookStore.STATUS_KNOWN, null);
        p.exit();
        assertFalse(p.active());
        assertFalse(p.finished());
        assertEquals(0, p.totalWords());
        assertNull(p.current());
        assertNull(p.undo());
    }
}
