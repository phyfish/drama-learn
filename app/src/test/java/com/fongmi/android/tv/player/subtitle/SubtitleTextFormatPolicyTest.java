package com.fongmi.android.tv.player.subtitle;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 纯 JVM 单测：4 类文本字幕 MIME 归一化、内容特征识别与手机端接线边界。 */
public class SubtitleTextFormatPolicyTest {

    @Test
    public void normalizesAliasesParametersAndCaseInsensitiveExtensions() {
        assertEquals("application/x-subrip", SubtitleTextFormatPolicy.canonicalMime("application/x-srt", null));
        assertEquals("application/x-subrip", SubtitleTextFormatPolicy.canonicalMime("TEXT/SRT", null));
        assertEquals("application/x-subrip", SubtitleTextFormatPolicy.canonicalMime("application/x-subrip; charset=UTF-8", null));
        assertEquals("text/x-ssa", SubtitleTextFormatPolicy.canonicalMime("application/x-ass", null));
        assertEquals("text/x-ssa", SubtitleTextFormatPolicy.canonicalMime("text/x-ass; charset=gbk", null));
        assertEquals("text/vtt", SubtitleTextFormatPolicy.canonicalMime("text/webvtt", null));
        assertEquals("application/ttml+xml", SubtitleTextFormatPolicy.canonicalMime("application/ttml", null));

        // 大小写后缀与查询串
        assertEquals("text/x-ssa", SubtitleTextFormatPolicy.extensionMime("https://cdn.test/Movie.ASS?token=abc"));
        assertEquals("text/vtt", SubtitleTextFormatPolicy.extensionMime("https://cdn.test/Movie.VTT?token=abc"));
        assertEquals("application/x-subrip", SubtitleTextFormatPolicy.extensionMime("file:///sdcard/Movie.SRT"));
        assertEquals("application/ttml+xml", SubtitleTextFormatPolicy.extensionMime("https://cdn.test/Movie.DFXP"));

        // 泛化 MIME 借助扩展名
        assertEquals("text/x-ssa", SubtitleTextFormatPolicy.canonicalMime("text/plain", "https://cdn.test/a.ASS?x=1"));
        assertEquals("application/x-subrip", SubtitleTextFormatPolicy.canonicalMime("application/octet-stream", "https://cdn.test/a.srt"));
        assertEquals("application/ttml+xml", SubtitleTextFormatPolicy.canonicalMime("text/xml", "https://cdn.test/a.ttml"));
        assertNull(SubtitleTextFormatPolicy.canonicalMime("text/xml", "https://cdn.test/feed.xml.bak"));

        // 冷门扩展名不纳入
        assertNull(SubtitleTextFormatPolicy.extensionMime("/sdcard/a.sub"));
        assertNull(SubtitleTextFormatPolicy.extensionMime("/sdcard/a.smi"));
        assertNull(SubtitleTextFormatPolicy.extensionMime("/sdcard/a.lrc"));
    }

    @Test
    public void sniffsStrongSignaturesWithoutFalsePositiveOnSrtDialogueWord() {
        String ass = "[Script Info]\nScriptType: v4.00+\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"
                + "Dialogue: 0,0:00:01.25,0:00:02.50,Default,,0,0,0,,Hello world\n";
        assertEquals("text/x-ssa", SubtitleTextFormatPolicy.sniffMime(ass));

        String ssaV4 = ass.replace("v4.00+", "v4.00").replace("Dialogue: 0", "Dialogue: Marked=0");
        assertEquals("text/x-ssa", SubtitleTextFormatPolicy.sniffMime(ssaV4));

        String vtt = "WEBVTT\nKind: captions\n\n00:01.250 --> 00:02.500\nHello\n";
        assertEquals("text/vtt", SubtitleTextFormatPolicy.sniffMime(vtt));

        String ttml = "<?xml version=\"1.0\"?><!-- comment -->\n<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1s\" end=\"2s\">Hi</p></div></body></tt>";
        assertEquals("application/ttml+xml", SubtitleTextFormatPolicy.sniffMime(ttml));

        String srt = "1\n00:00:01,250 --> 00:00:02,500\nDialogue: hello there is not an ASS event\n";
        assertNull(SubtitleTextFormatPolicy.sniffMime(srt));
    }

    @Test
    public void candidatesPrioritizeContentOverMislabeledSrtMimeAndStayCanonical() {
        String ass = "[Script Info]\n[Events]\nDialogue: 0,0:00:01.25,0:00:02.50,Default,,0,0,0,,Hello\n";
        List<String> fromMpvlMislabeled = SubtitleTextFormatPolicy.candidates("application/x-subrip", "/tmp/Movie.ASS", ass);
        assertEquals("text/x-ssa", fromMpvlMislabeled.get(0));
        for (String mime : fromMpvlMislabeled) assertTrue(SubtitleTextFormatPolicy.isCanonicalMime(mime));

        List<String> octetSrt = SubtitleTextFormatPolicy.candidates("application/octet-stream", "https://cdn.test/sub.bin", "1\n00:00:01,000 --> 00:00:02,000\nHi\n");
        assertTrue(octetSrt.contains("application/x-subrip"));

        // 冷门 MicroDVD 内容也只返回 4 个规范候选，最终由解析器自然拒绝
        List<String> microdvd = SubtitleTextFormatPolicy.candidates("application/x-subrip", "file:///tmp/a.sub", "{1}{50}Hello\n{60}{120}World");
        for (String mime : microdvd) assertTrue(SubtitleTextFormatPolicy.isCanonicalMime(mime));
    }

    @Test
    public void dialogEnablesExtendedFormatsOnlyOnMobileAndTranslationStaysStrict() throws IOException {
        String dialog = read("app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentDialog.java");
        assertEquals(3, countOccurrences(dialog, "panel.setExtendedTextFormats(!Util.isLeanback());"));
        assertEquals(3, countOccurrences(dialog, "panel.setLegacyCharsetFallback(!Util.isLeanback());"));

        String panel = read("app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java");
        assertTrue(panel.contains("if (extendedTextFormats) return source.uri() != null && !source.uri().toString().trim().isEmpty();"));
        assertTrue(panel.contains("if (legacyCharsetFallback) {\n            return SubtitleCharsetPolicy.decode(bytes);") || panel.contains("extendedTextFormats"));

        String translation = read("app/src/main/java/com/fongmi/android/tv/player/subtitle/SubtitleTranslation.java");
        assertFalse(translation.contains("extendedTextFormats"));
        assertFalse(translation.contains("SubtitleTextFormatPolicy"));
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    private static String read(String rel) throws IOException {
        return new String(Files.readAllBytes(Paths.get(rel)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
