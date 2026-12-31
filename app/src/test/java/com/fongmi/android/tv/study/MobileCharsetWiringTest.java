package com.fongmi.android.tv.study;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 源码接线核对：手机端开启 GBK 回退，leanback 与整轨翻译保持默认严格解码。 */
public class MobileCharsetWiringTest {

    @Test
    public void readerDefaultOverloadRemainsStrict() throws IOException {
        String reader = read("app/src/main/java/com/fongmi/android/tv/player/subtitle/SubtitleReader.java");
        assertTrue(reader.contains("return load(source, false);"));
        assertTrue(reader.contains("public List<Cue> load(SubtitleSource source, boolean legacyCharsetFallback)"));
        assertTrue(reader.contains("if (legacyCharsetFallback) {"));

        String translation = read("app/src/main/java/com/fongmi/android/tv/player/subtitle/SubtitleTranslation.java");
        assertTrue(translation.contains("return reader.load(local);"));
        assertFalse(translation.contains("legacyCharsetFallback"));
    }

    @Test
    public void mobilePanelAndAbSyncEnableFallbackWhileDialogGatesLeanback() throws IOException {
        String dialog = read("app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentDialog.java");
        int gated = countOccurrences(dialog, "panel.setLegacyCharsetFallback(!Util.isLeanback());");
        assertEquals(3, gated);

        String panel = read("app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java");
        assertTrue(panel.contains("private boolean legacyCharsetFallback;"));
        assertTrue(panel.contains("legacyCharsetFallback ? createLegacyCharsetReader() : readerFactory.create()"));
        assertTrue(panel.contains("return reader.load(source, true, extendedTextFormats);"));
        assertTrue(panel.contains("return reader.load(source, false, extendedTextFormats);"));

        String sync = read("app/src/mobile/java/com/fongmi/android/tv/study/AbSubtitleSync.java");
        assertTrue(sync.contains("reader.load(primary, true, true)"));
        assertTrue(sync.contains("reader.load(secondary, true, true)"));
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
        Path p = Paths.get(rel);
        if (!Files.exists(p)) p = Paths.get(rel.replaceFirst("^app/", ""));
        if (!Files.exists(p)) p = Path.of("..").resolve(rel).normalize();
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
