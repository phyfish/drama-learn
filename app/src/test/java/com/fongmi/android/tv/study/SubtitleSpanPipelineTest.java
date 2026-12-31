package com.fongmi.android.tv.study;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

import com.fongmi.android.tv.App;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = SubtitleSpanPipelineTest.TestApp.class)
public class SubtitleSpanPipelineTest {

    public static class TestApp extends App {
        @Override public void onCreate() {}
    }

    @Test public void languageFilterKeepsSpansAndGroupFallback() {
        SpannableStringBuilder source = new SpannableStringBuilder();
        source.append("Hello world\n你好世界");
        source.setSpan(new StyleSpan(Typeface.BOLD), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        List<CharSequence> en = SubLangSpans.filterGroup(Arrays.asList(source), "en");
        assertEquals("Hello world", en.get(0).toString());
        assertTrue(en.get(0) instanceof Spanned);
        Spanned spanned = (Spanned) en.get(0);
        StyleSpan[] styles = spanned.getSpans(0, spanned.length(), StyleSpan.class);
        assertEquals(1, styles.length);
        assertEquals(0, spanned.getSpanStart(styles[0]));
        assertEquals(5, spanned.getSpanEnd(styles[0]));

        List<CharSequence> zhPair = SubLangSpans.filterGroup(Arrays.asList("Hello there", "你好呀"), "zh");
        assertEquals("", zhPair.get(0).toString());
        assertEquals("你好呀", zhPair.get(1).toString());
        List<CharSequence> fallback = SubLangSpans.filterGroup(Arrays.asList("Just English"), "zh");
        assertEquals("Just English", fallback.get(0).toString());
    }

    @Test public void bilingualChineseTranslationLineStaysUnstyled() {
        String english = "The evidence was clear, but the review needs a record.";
        String chinese = "证据很清楚，但审查还需要记录。";
        String text = english + "\n" + chinese;
        Map<String, String> status = new HashMap<>();
        status.put("evidence", WordbookStore.STATUS_UNKNOWN);
        status.put("review", WordbookStore.STATUS_FUZZY);
        Set<String> listed = new HashSet<>();
        listed.add("record");

        CharSequence styled = DynSubSpans.apply(text, status, listed, true, "fade");
        assertTrue(styled instanceof Spanned);
        Spanned spanned = (Spanned) styled;
        assertEquals(text, spanned.toString());
        int englishStart = text.indexOf("evidence");
        boolean englishUnknown = false;
        for (BackgroundColorSpan span : spanned.getSpans(englishStart, englishStart + "evidence".length(), BackgroundColorSpan.class)) {
            if (spanned.getSpanStart(span) == englishStart
                    && spanned.getSpanEnd(span) == englishStart + "evidence".length()
                    && span.getBackgroundColor() == DynSubPolicy.UNKNOWN_BG) englishUnknown = true;
        }
        assertTrue("English words keep their per-word status", englishUnknown);
        int chineseStart = text.indexOf('\n') + 1;
        assertEquals(0, spanned.getSpans(chineseStart, text.length(), BackgroundColorSpan.class).length);
        assertEquals(0, spanned.getSpans(chineseStart, text.length(), ForegroundColorSpan.class).length);
    }

    @Test public void knownEnglishDoesNotDimChineseTranslationLine() {
        String english = "The evidence was clear, but the review needs a record.";
        String chinese = "证据很清楚，但审查还需要记录。";
        String text = english + "\n" + chinese;
        Map<String, String> status = new HashMap<>();
        status.put("evidence", WordbookStore.STATUS_KNOWN);
        status.put("clear", WordbookStore.STATUS_KNOWN);
        status.put("review", WordbookStore.STATUS_KNOWN);
        status.put("record", WordbookStore.STATUS_KNOWN);

        CharSequence styled = DynSubSpans.apply(text, status, null, true, "fade");
        assertTrue(styled instanceof Spanned);
        Spanned spanned = (Spanned) styled;
        assertEquals(text, spanned.toString());
        int englishStart = text.indexOf("evidence");
        boolean englishFade = false;
        for (ForegroundColorSpan span : spanned.getSpans(englishStart, englishStart + "evidence".length(), ForegroundColorSpan.class)) {
            if (spanned.getSpanStart(span) == englishStart
                    && spanned.getSpanEnd(span) == englishStart + "evidence".length()
                    && span.getForegroundColor() == DynSubPolicy.KNOWN_FADE_FG) englishFade = true;
        }
        assertTrue("Known English words keep their fade style", englishFade);
        int chineseStart = text.indexOf('\n') + 1;
        assertEquals(0, spanned.getSpans(chineseStart, text.length(), BackgroundColorSpan.class).length);
        assertEquals(0, spanned.getSpans(chineseStart, text.length(), ForegroundColorSpan.class).length);
    }

    @Test public void annotationLineDoesNotKillEnglishStylingInTheSameCue() {
        String text = "The evidence is clear.\n字幕组声明：仅供学习";
        Map<String, String> status = new HashMap<>();
        status.put("evidence", WordbookStore.STATUS_UNKNOWN);
        CharSequence styled = DynSubSpans.apply(text, status, null, true, "normal");
        assertTrue(styled != text);
        Spanned spanned = (Spanned) styled;
        int start = text.indexOf("evidence");
        boolean foundUnknown = false;
        for (ForegroundColorSpan span : spanned.getSpans(start, start + "evidence".length(), ForegroundColorSpan.class)) {
            if (spanned.getSpanStart(span) == start
                    && spanned.getSpanEnd(span) == start + "evidence".length()
                    && span.getForegroundColor() == DynSubPolicy.UNKNOWN_FG) foundUnknown = true;
        }
        assertTrue(foundUnknown);
    }
}
