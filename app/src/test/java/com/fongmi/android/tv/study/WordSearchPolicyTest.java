package com.fongmi.android.tv.study;

import org.junit.Test;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WordSearchPolicyTest {

    private static SubtitleTimeline.Row row(long start, long end, String primary, String secondary) {
        return new SubtitleTimeline.Row(
                primary != null ? new SubtitleTimeline.Cue(start, end, primary) : null,
                secondary != null ? new SubtitleTimeline.Cue(start, end, secondary) : null);
    }

    @Test public void normalizationAndWordModeMatchWebRules() {
        assertEquals("don't", WordSearchPolicy.normalizeQuery("  Don’T "));
        assertTrue(WordSearchPolicy.isWordMode("don't"));
        assertTrue(WordSearchPolicy.isWordMode("mother-in-law"));
        assertTrue(WordSearchPolicy.isWordMode("friend"));
        assertFalse(WordSearchPolicy.isWordMode("look at"));
        assertFalse(WordSearchPolicy.isWordMode("中文"));
        assertFalse(WordSearchPolicy.isWordMode("abc123"));
    }

    @Test public void wordModeMatchesTokenStartPrefixNotMiddleAndOnlyHighlightsPrefix() {
        List<SubtitleTimeline.Row> rows = List.of(
                row(1000, 2000, "A friend and friends and boyfriend and friend's book", null));
        WordSearchPolicy.Result r = WordSearchPolicy.compute(rows, "FRIEND", SubLangPolicy.MODE_BILINGUAL);
        assertTrue(r.wordMode);
        // friend(2..8), friends(13..19), friend's；boyfriend 不命中
        assertEquals(3, r.total);
        assertEquals(1, r.rows.size());
        List<WordSearchPolicy.Span> spans = r.primarySpans.get(0);
        assertEquals(3, spans.size());
        assertEquals(2, spans.get(0).start);
        assertEquals(8, spans.get(0).end);
        assertEquals(13, spans.get(1).start);
        assertEquals(19, spans.get(1).end);
        int lastStart = r.rows.get(0).primary().text().lastIndexOf("friend's");
        assertEquals(lastStart, spans.get(2).start);
        assertEquals(lastStart + 6, spans.get(2).end);
        assertEquals(0, spans.get(0).ordinal);
        assertEquals(1, spans.get(1).ordinal);
        assertEquals(2, spans.get(2).ordinal);
        assertEquals("friend", r.query); // normalizeQuery 小写化后保存
    }

    @Test public void apostropheTokenKeepsIndexAlignmentWithCurlyQuote() {
        WordSearchPolicy.Result r = WordSearchPolicy.compute(
                List.of(row(0, 1000, "I don’t know", null)), "don't", SubLangPolicy.MODE_BILINGUAL);
        assertEquals(1, r.total);
        WordSearchPolicy.Span sp = r.primarySpans.get(0).get(0);
        assertEquals(2, sp.start);
        assertEquals(7, sp.end); // 覆盖 "don’t" 五个字符
    }

    @Test public void phraseAndCjkUseSubstringMatchingWithoutOverlap() {
        WordSearchPolicy.Result phrase = WordSearchPolicy.compute(
                List.of(row(0, 1000, "Look at him, look at me", null)), "LOOK AT", SubLangPolicy.MODE_BILINGUAL);
        assertFalse(phrase.wordMode);
        assertEquals(2, phrase.total);

        // 非词模式（中文）按不重叠子串匹配：「人人人」搜「人人」只命中前 2 字 1 处（重叠才可能有第 2 处）
        WordSearchPolicy.Result overlap = WordSearchPolicy.compute(
                List.of(row(0, 1000, "人人人", null)), "人人", SubLangPolicy.MODE_BILINGUAL);
        assertFalse(overlap.wordMode);
        assertEquals(1, overlap.total);
        assertEquals(0, overlap.primarySpans.get(0).get(0).start);
        assertEquals(2, overlap.primarySpans.get(0).get(0).end);

        WordSearchPolicy.Result cjk = WordSearchPolicy.compute(
                List.of(row(0, 1000, "关键词在哪里？", null)), "关键词", SubLangPolicy.MODE_BILINGUAL);
        assertEquals(1, cjk.total);
        assertEquals(1, cjk.rows.size());

        // 无命中行被剔除
        WordSearchPolicy.Result mixed = WordSearchPolicy.compute(Arrays.asList(
                row(0, 1000, "nothing here", null),
                row(1000, 2000, "friendship", null),
                row(2000, 3000, "other", null)), "friend", SubLangPolicy.MODE_BILINGUAL);
        assertEquals(1, mixed.rows.size());
        assertEquals(1000L, mixed.matches.get(0).rowStartMs);
        assertEquals(0, mixed.matches.get(0).rowIndex);
    }

    @Test public void languageModeSearchesOnlyVisibleTargetSegmentsAndOrdinalOrderPrimaryThenSecondary() {
        // 该行主轨含中英混排，副轨含英文；切「仅英文」后经 SubLangPolicy 过滤再搜索
        SubtitleTimeline.Row mixed = row(500, 1500, "中文标记 Hello friend", "A friend friend");
        List<SubtitleTimeline.Row> enRows = SubLangPolicy.filterRows(List.of(mixed), SubLangPolicy.MODE_EN);
        assertEquals(1, enRows.size());

        // 搜中文词：英文模式只保留英文段，无匹配
        WordSearchPolicy.Result zhQuery = WordSearchPolicy.compute(enRows, "中文标记", SubLangPolicy.MODE_EN);
        assertEquals(0, zhQuery.total);
        assertTrue(zhQuery.rows.isEmpty());

        // 搜 friend：可见英文中的主轨 1 处 + 副轨 2 处 = 3 处，ordinal 主轨先于副轨
        WordSearchPolicy.Result enFriend = WordSearchPolicy.compute(enRows, "friend", SubLangPolicy.MODE_EN);
        assertEquals(3, enFriend.total);
        assertEquals(1, enFriend.primarySpans.get(0).size());
        assertEquals(2, enFriend.secondarySpans.get(0).size());
        assertEquals(0, enFriend.primarySpans.get(0).get(0).ordinal);
        assertEquals(1, enFriend.secondarySpans.get(0).get(0).ordinal);
        assertEquals(2, enFriend.secondarySpans.get(0).get(1).ordinal);
        // 全部 ordinal 落在该行同一 rowIndex=0
        assertEquals(0, enFriend.matches.get(2).rowIndex);

        // 非目标语言段在 zh 模式下：只搜中文段（例如中文段后括号英文内容被隐藏，不应命中其中的 friend）
        SubtitleTimeline.Row cnFirst = row(0, 1000, "朋友 friend", null);
        List<SubtitleTimeline.Row> zhRows = SubLangPolicy.filterRows(List.of(cnFirst), SubLangPolicy.MODE_ZH);
        WordSearchPolicy.Result zhOnly = WordSearchPolicy.compute(zhRows, "friend", SubLangPolicy.MODE_ZH);
        assertEquals(0, zhOnly.total);
    }

    @Test public void emptyQueryReturnsAllRowsAndEmptySpans() {
        List<SubtitleTimeline.Row> rows = List.of(row(0, 1000, "Hello", null), row(2000, 3000, "World", null));
        WordSearchPolicy.Result r = WordSearchPolicy.compute(rows, "   ", SubLangPolicy.MODE_BILINGUAL);
        assertEquals(0, r.total);
        assertEquals(2, r.rows.size());
        assertTrue(r.primarySpans.get(0).isEmpty());
        assertNull(r.matchAt(0));
    }

    @Test public void annotationRowsDoNotParticipateInWordSearch() {
        List<SubtitleTimeline.Row> rows = List.of(
                row(0, 1000, "[Music]", null),
                row(1000, 2000, "字幕组声明：record", "翻译：record"),
                row(2000, 3000, "A record here", null));
        WordSearchPolicy.Result r = WordSearchPolicy.compute(rows, "record", SubLangPolicy.MODE_BILINGUAL);
        assertEquals(1, r.total);
        assertEquals(1, r.rows.size());
        assertEquals(2000L, r.matches.get(0).rowStartMs);
    }

    @Test public void mixedAnnotationCueStillSearchesItsDialogueLine() {
        SubtitleTimeline.Row row = row(0, 1000, "A record here\n字幕组声明：record", null);
        WordSearchPolicy.Result r = WordSearchPolicy.compute(List.of(row), "record", SubLangPolicy.MODE_BILINGUAL);
        assertEquals(1, r.total);
        assertEquals(1, r.rows.size());
    }

    @Test public void wrapAndClampIndexBehaveLikeWebStateMachine() {
        assertEquals(2, WordSearchPolicy.wrapIndex(-1, 3));
        assertEquals(0, WordSearchPolicy.wrapIndex(3, 3));
        assertEquals(1, WordSearchPolicy.wrapIndex(4, 3));
        assertEquals(-1, WordSearchPolicy.wrapIndex(0, 0));

        assertEquals(0, WordSearchPolicy.clampIndexAfterRebuild(5, true, 3));
        assertEquals(0, WordSearchPolicy.clampIndexAfterRebuild(5, false, 3));
        assertEquals(0, WordSearchPolicy.clampIndexAfterRebuild(-1, false, 3));
        assertEquals(2, WordSearchPolicy.clampIndexAfterRebuild(2, false, 3));
        assertEquals(-1, WordSearchPolicy.clampIndexAfterRebuild(2, true, 0));
    }
}
