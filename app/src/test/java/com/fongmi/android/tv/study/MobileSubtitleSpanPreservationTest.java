package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 源码级回归：手机端语言过滤/动态字幕不再把富文本压成纯文本；中文译文行不叠加整句状态。 */
public class MobileSubtitleSpanPreservationTest {

    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";

    @Test public void languageFilterKeepsOriginalSpans() throws Exception {
        String spans = source("app/src/mobile/java/com/fongmi/android/tv/study/SubLangSpans.java");
        assertTrue(spans.contains("source instanceof Spanned"));
        assertTrue(spans.contains("source.subSequence(segment.start, segment.end)"));
        assertTrue(spans.contains("SubLangPolicy.hasLanguage(segments, m)"));
        assertTrue(spans.contains("out.append(segment.line == previousLine ? \" \" : \"\\n\")"));

        String video = source(VIDEO);
        assertTrue(video.contains("SubLangSpans.filterGroup(texts, langMode)"));
        assertTrue(video.contains("mSecondarySubSession.setPreserveSecondarySpans(true);"));
        assertFalse(video.contains("styled.toString().contentEquals(cue.text)"));
        assertTrue(video.contains("styled == null || styled == cue.text ? cue : cue.buildUpon().setText(styled).build()"));
    }

    @Test public void secondaryTopCueCanPreserveSpansOnlyForMobile() throws Exception {
        String secondary = source("app/src/main/java/com/fongmi/android/tv/player/exo/subtitle/SecondarySubtitleCues.java");
        assertTrue(secondary.contains("static List<Cue> atTopPreservingSpans(List<Cue> input)"));
        assertTrue(secondary.contains("CharSequence value = preserveSpans ? text : text.toString();"));
        assertFalse(secondary.contains("text.append(cue.text.toString())"));

        String session = source("app/src/main/java/com/fongmi/android/tv/player/exo/subtitle/ExoSubtitleSession.java");
        assertTrue(session.contains("setPreserveSecondarySpans(boolean preserve)"));
        assertTrue(session.contains("rawSecondaryCues"));
        assertTrue(session.contains("atTopPreservingSpans(rawSecondaryCues)"));
    }

    @Test public void bilingualChineseLineStaysUnstyled() throws Exception {
        String video = source(VIDEO);
        assertTrue(video.contains("DynSubSpans.apply(base, index, listed, true, masterStyle)"));
        String spans = source("app/src/main/java/com/fongmi/android/tv/study/DynSubSpans.java");
        assertTrue(spans.contains("DynSubPolicy.findStyledTokens(text, statusByWord, listedWords, enabled, masterStyle)"));
        assertTrue(spans.contains("SubtitleEventPolicy.annotationRanges(text)"));
        assertFalse(spans.contains("applyTranslationAggregate"));
        assertFalse(spans.contains("aggregateStyle"));
        assertFalse(spans.contains("SubLangPolicy.LANG_ZH"));
        assertFalse(source("app/src/main/java/com/fongmi/android/tv/study/DynSubPolicy.java")
                .contains("aggregateStyle("));
    }

    private static String source(String path) throws Exception {
        return Files.readString(Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path));
    }
}
