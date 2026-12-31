package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 源码契约测试：手机端词卡「朗读 / 在字幕中查找」与生词本行内朗读；确认 leanback 源集零接入、零改动行为。
 */
public class MobileWordSpeechFindEntryTest {

    private static final String CARD = "app/src/mobile/java/com/fongmi/android/tv/ui/dialog/WordCardDialog.java";
    private static final String ADAPTER = "app/src/mobile/java/com/fongmi/android/tv/ui/adapter/WordbookAdapter.java";
    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";
    private static final String DIALOG = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentDialog.java";
    private static final String CARD_XML = "app/src/mobile/res/layout/dialog_word_card.xml";
    private static final String ROW_XML = "app/src/mobile/res/layout/item_wordbook.xml";

    @Test public void purePolicyHasNoAndroidDependency() throws Exception {
        String policy = source("app/src/main/java/com/fongmi/android/tv/study/WordSpeechPolicy.java");
        assertFalse(policy.contains("import android."));
        assertTrue(Files.isRegularFile(resolve("app/src/mobile/java/com/fongmi/android/tv/study/WordSpeaker.java")));
    }

    @Test public void leanbackSourceSetIsRemoved() {
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    @Test public void cardAndRowLayoutsExposeButtonsWithoutBreakingWeights() throws Exception {
        String cardXml = source(CARD_XML);
        assertTrue(cardXml.contains("@+id/speakBtn"));
        assertTrue(cardXml.contains("@+id/findSubBtn"));
        assertEquals(5, countOccurrences(cardXml, "android:layout_weight=\"1\""));
        assertTrue(source(ROW_XML).contains("@+id/speakBtn"));

        String card = source(CARD);
        assertTrue(card.contains("interface OnSubSearchListener"));
        assertTrue(card.contains("void onFindWordInSubtitles(String word)"));
        assertTrue(card.contains("WordAudioPlayer.speak(activity, word, current != null ? current.audio : \"\")"));
        assertTrue(card.contains("b.findSubBtn.setVisibility(canFindSub ? View.VISIBLE : View.GONE)"));
        assertTrue(card.contains("dismiss();"));
        assertTrue(card.contains("onFindWordInSubtitles(target)"));
        assertTrue(source(ADAPTER).contains("WordSpeaker.speak(ctx, e.word)"));
    }

    @Test public void videoActivityRoutesToStudySplitOrSubtitleSheet() throws Exception {
        String video = source(VIDEO);
        assertTrue(video.contains("WordCardDialog.OnSubSearchListener"));
        assertTrue(video.contains("public void onFindWordInSubtitles(@NonNull String rawWord)"));
        assertTrue(video.contains("if (!studyModeActive) openStudyMode();"));
        assertTrue(video.contains("mStudyPanel.searchWord(word)"));
        assertTrue(video.contains("SubtitleContentDialog.create().player(owner).searchWord(word).show(this)"));

        String panel = source(PANEL);
        assertTrue(panel.contains("public void searchWordFromCard("));
        assertTrue(panel.contains("goToSearchMatch(0, true)"));
        assertTrue(panel.contains("player_study_card_find_hit_fmt"));
        assertTrue(panel.contains("setFilterNow(q)"));

        String dialog = source(DIALOG);
        assertTrue(dialog.contains("SubtitleContentDialog searchWord(@Nullable String query)"));
        assertTrue(dialog.contains("word_search"));
        assertTrue(dialog.contains("panel.searchWordFromCard(word)"));
    }

    @Test public void threeLocaleStringsCompleteAndAligned() throws Exception {
        Set<String> expected = Set.of(
                "player_study_word_speak_short", "player_study_card_find_sub",
                "player_study_card_find_hit_fmt", "player_study_card_find_no_sub",
                "player_study_tts_unavailable", "player_study_tts_failed");
        Set<String> baseKeys = allKeys("app/src/main/res/values/player_study.xml");
        for (String p : new String[]{
                "app/src/main/res/values/player_study.xml",
                "app/src/main/res/values-zh-rCN/player_study.xml",
                "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            Set<String> keys = allKeys(p);
            assertTrue(keys.containsAll(expected));
            assertEquals(baseKeys, keys);
        }
    }

    private static Set<String> allKeys(String path) throws Exception {
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(resolve(path).toFile());
        NodeList nodes = doc.getDocumentElement().getElementsByTagName("string");
        Set<String> out = new HashSet<>();
        for (int i = 0; i < nodes.getLength(); i++) out.add(((Element) nodes.item(i)).getAttribute("name"));
        return out;
    }

    private static int countOccurrences(String text, String needle) {
        int n = 0, idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) { n++; idx += needle.length(); }
        return n;
    }

    private static String source(String relative) throws Exception {
        return Files.readString(resolve(relative));
    }

    private static Path resolve(String relative) {
        Path p = Path.of(relative);
        if (Files.exists(p)) return p;
        Path stripped = Path.of(relative.replaceFirst("^app/", ""));
        if (Files.exists(stripped)) return stripped;
        return Path.of("..").resolve(relative).normalize();
    }
}
