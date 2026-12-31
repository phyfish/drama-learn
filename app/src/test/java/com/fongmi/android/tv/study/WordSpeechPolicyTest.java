package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WordSpeechPolicyTest {

    @Test public void sanitizesWordForSpeech() {
        assertEquals("it’s".replace('\u2019', '\''), WordSpeechPolicy.sanitizeForSpeech("it’s"));
        assertEquals("don't", WordSpeechPolicy.sanitizeForSpeech("  don’t\u00A0 "));
        assertEquals("mother in law", WordSpeechPolicy.sanitizeForSpeech("mother  in\n law"));
        assertEquals("", WordSpeechPolicy.sanitizeForSpeech("   "));
        assertEquals("", WordSpeechPolicy.sanitizeForSpeech(null));
    }

    @Test public void prefersUsEnglishThenFallsBack() {
        Locale[] locales = WordSpeechPolicy.localeCandidates();
        assertEquals(3, locales.length);
        assertEquals("en-US", locales[0].toLanguageTag());
        assertEquals("en-GB", locales[1].toLanguageTag());
        assertEquals("en", locales[2].toLanguageTag());
    }

    @Test public void languageUsabilityMatchesTtsConstants() {
        assertFalse(WordSpeechPolicy.isLanguageUsable(-2)); // LANG_NOT_SUPPORTED
        assertFalse(WordSpeechPolicy.isLanguageUsable(-1)); // LANG_MISSING_DATA
        assertTrue(WordSpeechPolicy.isLanguageUsable(0));   // LANG_AVAILABLE
        assertTrue(WordSpeechPolicy.isLanguageUsable(2));   // LANG_COUNTRY_AVAILABLE
        assertTrue(WordSpeechPolicy.isLanguageUsable(3));   // LANG_COUNTRY_VAR_AVAILABLE
    }

    @Test public void normalizesOnlineAudioUrls() {
        assertEquals("https://example.com/a.mp3", WordSpeechPolicy.normalizeAudioUrl(" https://example.com/a.mp3 "));
        assertEquals("https://ssl.gstatic.com/dict/a.mp3", WordSpeechPolicy.normalizeAudioUrl("//ssl.gstatic.com/dict/a.mp3"));
        assertEquals("https://example.com/a.mp3", WordSpeechPolicy.normalizeAudioUrl("http://example.com/a.mp3"));
        assertEquals("", WordSpeechPolicy.normalizeAudioUrl("file:///sdcard/a.mp3"));
        assertEquals("", WordSpeechPolicy.normalizeAudioUrl("intent://example/a"));
        assertEquals("", WordSpeechPolicy.normalizeAudioUrl("https:///missing-host.mp3"));
        assertEquals("", WordSpeechPolicy.normalizeAudioUrl(""));
        assertEquals("", WordSpeechPolicy.normalizeAudioUrl(null));
    }
}
