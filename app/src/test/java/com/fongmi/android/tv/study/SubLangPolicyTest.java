package com.fongmi.android.tv.study;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class SubLangPolicyTest {

    @Test public void modeNormalizationAndCycle() {
        assertEquals(SubLangPolicy.MODE_BILINGUAL, SubLangPolicy.normalizeMode(null));
        assertEquals(SubLangPolicy.MODE_BILINGUAL, SubLangPolicy.normalizeMode("invalid"));
        assertEquals(SubLangPolicy.MODE_ZH, SubLangPolicy.normalizeMode("zh"));
        assertEquals(SubLangPolicy.MODE_EN, SubLangPolicy.normalizeMode("en"));
        assertTrue(SubLangPolicy.isBilingual("anything"));
        assertEquals(SubLangPolicy.MODE_ZH, SubLangPolicy.nextMode("bilingual"));
        assertEquals(SubLangPolicy.MODE_EN, SubLangPolicy.nextMode("zh"));
        assertEquals(SubLangPolicy.MODE_BILINGUAL, SubLangPolicy.nextMode("en"));
        assertEquals(SubLangPolicy.MODE_ZH, SubLangPolicy.nextMode("bogus"));
    }

    @Test public void bilingualLinesOrderIndependent() {
        String enTop = "Hello world\n你好世界";
        assertEquals("Hello world", SubLangPolicy.filterText(enTop, "en"));
        assertEquals("你好世界", SubLangPolicy.filterText(enTop, "zh"));
        assertEquals(enTop, SubLangPolicy.filterText(enTop, "bilingual"));

        String zhTop = "你好世界\nHello world";
        assertEquals("Hello world", SubLangPolicy.filterText(zhTop, "en"));
        assertEquals("你好世界", SubLangPolicy.filterText(zhTop, "zh"));

        // 多行交替只保留目标语言行
        String mixed = "Line one\n第一行\nLine two\n第二行";
        assertEquals("第一行\n第二行", SubLangPolicy.filterText(mixed, "zh"));
        assertEquals("Line one\nLine two", SubLangPolicy.filterText(mixed, "en"));
    }

    @Test public void sameLineMixedSplitsAtBoundaryAndKeepsApostropheAndDigits() {
        assertEquals("don't", SubLangPolicy.filterText("don't 说话", "en"));
        assertEquals("说话", SubLangPolicy.filterText("don't 说话", "zh"));
        assertEquals("Chapter 12", SubLangPolicy.filterText("Chapter 12 第十二章", "en"));
        assertEquals("第十二章", SubLangPolicy.filterText("Chapter 12 第十二章", "zh"));
    }

    @Test public void fullWidthPunctuationStaysWithChineseAndNeutralLineKept() {
        assertEquals("你好，", SubLangPolicy.filterText("你好，world", "zh"));
        assertEquals("world", SubLangPolicy.filterText("你好，world", "en"));
        // 纯符号/音符行属于 neutral：两种语言模式下都保留（跨行换行连接）
        assertEquals("♪♪\nHello", SubLangPolicy.filterText("♪♪\nHello", "en"));
        assertEquals("♪♪\n你好", SubLangPolicy.filterText("♪♪\n你好", "zh"));
    }

    @Test public void singleLanguageFallbackNeverProducesBlank() {
        String pureZh = "只有中文台词";
        String pureEn = "Only English line";
        assertEquals(pureZh, SubLangPolicy.filterText(pureZh, "en"));
        assertEquals(pureZh, SubLangPolicy.filterText(pureZh, "bilingual"));
        assertEquals(pureEn, SubLangPolicy.filterText(pureEn, "zh"));
        assertEquals(pureEn, SubLangPolicy.filterText(pureEn, "en"));
    }

    @Test public void filterTextsUsesGroupLevelFallbackForSeparateCues() {
        // 同一 CueGroup 有英文 Cue 和中文 Cue：「仅中文」隐藏英文 Cue（结果为空串）
        List<String> out = SubLangPolicy.filterTexts(Arrays.asList("Hello there", "你好呀"), "zh");
        assertEquals(Arrays.asList("", "你好呀"), out);
        List<String> outEn = SubLangPolicy.filterTexts(Arrays.asList("Hello there", "你好呀"), "en");
        assertEquals(Arrays.asList("Hello there", ""), outEn);
        // 整组都没有目标语言：整组原样保留
        assertEquals(Arrays.asList("Just English"), SubLangPolicy.filterTexts(Arrays.asList("Just English"), "zh"));
        assertSameOrEqualContent("bilingual unchanged", Arrays.asList("A", "中"),
                SubLangPolicy.filterTexts(Arrays.asList("A", "中"), "bilingual"));
    }

    private static void assertSameOrEqualContent(String label, List<String> expected, List<String> actual) {
        assertEquals(label, expected, actual);
    }

    @Test public void filterRowHandlesSeparatePrimarySecondaryAndMergedCue() {
        SubtitleTimeline.Cue p = new SubtitleTimeline.Cue(1000L, 2500L, "Hello there");
        SubtitleTimeline.Cue s = new SubtitleTimeline.Cue(1000L, 2500L, "你好世界");
        SubtitleTimeline.Row separate = new SubtitleTimeline.Row(p, s);

        SubtitleTimeline.Row zh = SubLangPolicy.filterRow(separate, "zh");
        assertNotSame(separate, zh);
        assertNull(zh.primary());
        assertEquals("你好世界", zh.secondary().text());
        assertEquals(1000L, zh.secondary().startMs());
        assertEquals(2500L, zh.secondary().endMs());
        assertEquals(1000L, zh.startMs());

        SubtitleTimeline.Row en = SubLangPolicy.filterRow(separate, "en");
        assertEquals("Hello there", en.primary().text());
        assertNull(en.secondary());

        // 单 Cue 内多行混排
        SubtitleTimeline.Row merged = new SubtitleTimeline.Row(
                new SubtitleTimeline.Cue(5000L, 6000L, "Watch out!\n小心！\n第二句 English"), null);
        // 第 3 行「第二句 English」属于同行中英混排，按片段拆：en 得 English，zh 得 第二句
        assertEquals("Watch out!\nEnglish", SubLangPolicy.filterRow(merged, "en").primary().text());
        assertEquals("小心！\n第二句", SubLangPolicy.filterRow(merged, "zh").primary().text());
        assertEquals(5000L, SubLangPolicy.filterRow(merged, "zh").primary().startMs());

        // 单语回退返回原对象
        SubtitleTimeline.Row pureEn = new SubtitleTimeline.Row(p, null);
        assertSame(pureEn, SubLangPolicy.filterRow(pureEn, "zh"));
    }

    @Test public void filterRowsSkipsBilingualAllocationAndFiltersOtherwise() {
        List<SubtitleTimeline.Row> rows = List.of(
                new SubtitleTimeline.Row(new SubtitleTimeline.Cue(0L, 1000L, "Hello"), null),
                new SubtitleTimeline.Row(new SubtitleTimeline.Cue(2000L, 3000L, "你好"), null));
        assertSame(rows, SubLangPolicy.filterRows(rows, "bilingual"));
        assertEquals(2, SubLangPolicy.filterRows(rows, "zh").size()); // 逐行单语回退都保留
        List<String> filtered = SubLangPolicy.filterRows(rows, "zh").stream()
                .map(r -> r.primary().text()).toList();
        assertEquals(Arrays.asList("Hello", "你好"), filtered);
    }
}
