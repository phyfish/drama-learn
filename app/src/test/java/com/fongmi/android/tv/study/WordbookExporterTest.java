package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 生词本导出格式（TXT / CSV / Anki TSV）回归，与网页预览导出格式一致。
 */
public class WordbookExporterTest {

    private static WordEntry entry(String word, String phonetic, String pos, String meaning, String... tags) {
        return new WordEntry(word, phonetic, pos, meaning, Arrays.asList(tags), 0, null);
    }

    @Test public void txtOneWordPerLine() {
        String out = WordbookExporter.build(Arrays.asList(
                entry("evidence", "ˈevɪdəns", "n.", "证据", "CET6"),
                entry("harbor", "ˈhɑːbə", "n.", "港口", "CET6")), WordbookExporter.FORMAT_TXT);
        assertEquals("evidence\nharbor", out);
    }

    @Test public void csvHasBomHeaderAndQuotedCells() {
        String out = WordbookExporter.build(Collections.singletonList(
                entry("say", "seɪ", "v.", "说 \"hi\"", "CET4", "CET6")), WordbookExporter.FORMAT_CSV);
        assertTrue(out.startsWith("\uFEFFword,phonetic,pos,meaning,tags\r\n"));
        assertTrue(out.contains("\"say\",\"seɪ\",\"v.\",\"说 \"\"hi\"\"\",\"四级 六级\"\r\n"));
        assertTrue(out.endsWith("\r\n"));
    }

    @Test public void ankiUsesTabBetweenWordAndPosMeaning() {
        String out = WordbookExporter.build(Arrays.asList(
                entry("evidence", "", "n.", "证据", "CET6"),
                entry("break", "", "", "打破")), WordbookExporter.FORMAT_ANKI);
        assertEquals("evidence\tn. 证据\nbreak\t打破", out);
    }

    @Test public void emptyListProducesEmptyText() {
        assertEquals("", WordbookExporter.build(Collections.emptyList(), WordbookExporter.FORMAT_TXT));
        assertEquals("", WordbookExporter.build(null, WordbookExporter.FORMAT_CSV));
    }

    @Test public void fileExtensionAndMime() {
        assertEquals("csv", WordbookExporter.extensionOf(WordbookExporter.FORMAT_CSV));
        assertEquals("txt", WordbookExporter.extensionOf(WordbookExporter.FORMAT_TXT));
        assertEquals("txt", WordbookExporter.extensionOf(WordbookExporter.FORMAT_ANKI));
        assertEquals("text/csv", WordbookExporter.mimeOf(WordbookExporter.FORMAT_CSV));
        assertEquals("text/plain", WordbookExporter.mimeOf(WordbookExporter.FORMAT_TXT));
    }

    @Test public void clipboardStripsBomAndNormalizesLineEndings() {
        String csv = WordbookExporter.build(Arrays.asList(
                entry("evidence", "ˈevɪdəns", "n.", "证据", "CET6"),
                entry("harbor", "ˈhɑːbə", "n.", "港口", "CET6")), WordbookExporter.FORMAT_CSV);
        String clip = WordbookExporter.forClipboard(csv);
        assertEquals(false, clip.startsWith("\uFEFF"));
        assertEquals(false, clip.contains("\r"));
        assertTrue(clip.startsWith("word,phonetic,pos,meaning,tags\n"));
        assertEquals("a\nb\nc", WordbookExporter.forClipboard("a\r\nb\rc"));
        assertEquals("", WordbookExporter.forClipboard(null));
        assertEquals("", WordbookExporter.forClipboard(""));
    }

    @Test public void previewCapsLinesWithoutExtraEllipsisWhenComplete() {
        String csv = WordbookExporter.build(Arrays.asList(
                entry("w1", "", "n.", "一", "CET6"),
                entry("w2", "", "n.", "二", "CET6"),
                entry("w3", "", "n.", "三", "CET6")), WordbookExporter.FORMAT_CSV);
        String preview = WordbookExporter.previewOf(csv, 2);
        assertEquals(WordbookExporter.forClipboard(csv).split("\n")[0] + "\n" + WordbookExporter.forClipboard(csv).split("\n")[1] + "\n…", preview);

        String txt = WordbookExporter.build(Arrays.asList(entry("a", "", "", ""), entry("b", "", "", "")), WordbookExporter.FORMAT_TXT);
        assertEquals("a\nb", WordbookExporter.previewOf(txt, 6));
        assertEquals("a", WordbookExporter.previewOf("a\n", 6));
        assertEquals("", WordbookExporter.previewOf("", 6));
        assertEquals("", WordbookExporter.previewOf("a\nb", 0));
    }
}
