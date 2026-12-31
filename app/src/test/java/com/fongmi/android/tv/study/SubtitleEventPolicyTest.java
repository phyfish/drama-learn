package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SubtitleEventPolicyTest {

    @Test public void detectsNoticesNotesAndSoundDescriptions() {
        assertTrue(SubtitleEventPolicy.isAnnotation("[Music]"));
        assertTrue(SubtitleEventPolicy.isAnnotation("(laughs)"));
        assertTrue(SubtitleEventPolicy.isAnnotation("【音乐】"));
        assertTrue(SubtitleEventPolicy.isAnnotation("字幕组声明：仅供学习交流"));
        assertTrue(SubtitleEventPolicy.isAnnotation("翻译：Someone"));
        assertTrue(SubtitleEventPolicy.isAnnotation("TL Note: record means 记录"));
        assertTrue(SubtitleEventPolicy.isAnnotation("https://example.com/subtitle"));
    }

    @Test public void leavesOrdinaryDialogueAndEmbeddedParenthesesAlone() {
        assertFalse(SubtitleEventPolicy.isAnnotation("The evidence was clear, but the review needs a record."));
        assertFalse(SubtitleEventPolicy.isAnnotation("(whispering) I love you (laughs)"));
        assertFalse(SubtitleEventPolicy.isAnnotation("I need a record of this."));
        assertFalse(SubtitleEventPolicy.isAnnotation("The translation was hard."));
        assertFalse(SubtitleEventPolicy.isAnnotation(null));
        assertFalse(SubtitleEventPolicy.isAnnotation("   "));
    }

    @Test public void annotationRangesAreLineLevelAndMaskPreservesDialogue() {
        String text = "The evidence is here\n字幕组声明：仅供学习\n证据";
        List<int[]> ranges = SubtitleEventPolicy.annotationRanges(text);
        assertEquals(1, ranges.size());
        String masked = SubtitleEventPolicy.maskAnnotations(text);
        assertTrue(masked.startsWith("The evidence is here\n"));
        assertTrue(masked.endsWith("\n证据"));
        int start = text.indexOf("字幕组");
        assertEquals("", masked.substring(start, start + 3).trim());
    }
}
