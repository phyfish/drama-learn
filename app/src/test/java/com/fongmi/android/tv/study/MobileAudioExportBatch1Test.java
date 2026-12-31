package com.fongmi.android.tv.study;

import com.google.gson.JsonParser;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 第一批差异移植契约：词卡在线音源优先 + TTS 回退、生词本导出复制与预览；leanback 零接入。
 */
public class MobileAudioExportBatch1Test {

    private static final String CARD = "app/src/mobile/java/com/fongmi/android/tv/ui/dialog/WordCardDialog.java";
    private static final String AUDIO_PLAYER = "app/src/mobile/java/com/fongmi/android/tv/study/WordAudioPlayer.java";
    private static final String DICT_REPO = "app/src/main/java/com/fongmi/android/tv/study/DictionaryRepository.java";
    private static final String WORDBOOK = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/WordbookActivity.java";
    private static final String WORDBOOK_XML = "app/src/mobile/res/layout/activity_wordbook.xml";

    @Test public void picksFirstValidHttpsAudioFromPhoneticsJson() {
        var obj = JsonParser.parseString("{\"phonetic\":\"/ə/\",\"phonetics\":[" +
                "{\"text\":\"/ə/\",\"audio\":\"\"}," +
                "{\"text\":\"/a/\",\"audio\":\"//ssl.gstatic.com/dict/a.mp3\"}," +
                "{\"audio\":\"https://example.com/b.mp3\"}]}").getAsJsonObject();
        assertEquals("https://ssl.gstatic.com/dict/a.mp3", DictionaryRepository.pickAudioUrl(obj));

        var onlyHttp = JsonParser.parseString("{\"phonetics\":[{\"audio\":\"http://example.com/a.mp3\"}]}").getAsJsonObject();
        assertEquals("https://example.com/a.mp3", DictionaryRepository.pickAudioUrl(onlyHttp));

        var unsafe = JsonParser.parseString("{\"phonetics\":[{\"audio\":\"file:///a.mp3\"},{\"audio\":\"https:///bad\"}]}").getAsJsonObject();
        assertEquals("", DictionaryRepository.pickAudioUrl(unsafe));
        assertEquals("", DictionaryRepository.pickAudioUrl(JsonParser.parseString("{}").getAsJsonObject()));
        assertEquals("", DictionaryRepository.pickAudioUrl(null));
    }

    @Test public void wordCardPlaysOnlineAudioAndFallsBackToTts() throws Exception {
        String repo = source(DICT_REPO);
        assertTrue(repo.contains("public String audio = \"\";"));
        assertTrue(repo.contains("res.audio = audio;"));
        assertTrue(repo.contains("pickAudioUrl(e0)"));

        String player = source(AUDIO_PLAYER);
        assertTrue(Files.isRegularFile(resolve(AUDIO_PLAYER)));
        assertTrue(player.contains("prepareAsync()"));
        assertTrue(player.contains("setOnErrorListener"));
        assertTrue(player.contains("WordSpeechPolicy.normalizeAudioUrl(audioUrl)"));
        assertTrue(player.contains("WordSpeaker.speak(appContext, word)"));
        assertTrue(player.contains("WordSpeaker.stop()"));

        String card = source(CARD);
        assertTrue(card.contains("WordAudioPlayer.speak(activity, word, current != null ? current.audio : \"\")"));
        int dismissIdx = card.indexOf("dialog.setOnDismissListener");
        assertTrue(dismissIdx >= 0);
        assertTrue(card.indexOf("WordAudioPlayer.stop();", dismissIdx) > dismissIdx);
    }

    @Test public void wordbookHasCopyAndPreviewWiredToFilteredSortedList() throws Exception {
        String xml = source(WORDBOOK_XML);
        for (String id : new String[]{"exportBox", "exportFormatBtn", "exportPreviewBtn", "exportCopyBtn", "exportPreviewText"}) {
            assertTrue("missing @" + id, xml.contains("@+id/" + id));
        }
        assertTrue(xml.contains("android:textIsSelectable=\"true\""));
        assertTrue(xml.contains("android:maxLines=\"6\""));
        assertFalse("no bare hex color in wordbook layout", xml.contains("#"));
        int boxIdx = xml.indexOf("@+id/exportBox");
        int dynIdx = xml.indexOf("@+id/dynCard");
        assertTrue(boxIdx > 0 && dynIdx > boxIdx);

        String act = source(WORDBOOK);
        assertTrue(act.contains("mBinding.exportCopyBtn.setOnClickListener(v -> copyExportToClipboard())"));
        assertTrue(act.contains("mBinding.exportBox.setVisibility(bookView ? View.VISIBLE : View.GONE)"));
        assertTrue(act.contains("ClipboardManager"));
        assertTrue(act.contains("ClipData.newPlainText(\"wordbook\", text)"));
        assertTrue(act.contains("WordbookExporter.build(new ArrayList<>(mShown), mExportFormat)"));
        assertTrue(act.contains("WordbookExporter.forClipboard("));
        assertTrue(act.contains("WordbookExporter.previewOf("));
        assertTrue(act.contains("player_study_export_copied_fmt"));
        assertTrue(act.contains("player_study_export_copy_manual"));
    }

    @Test public void leanbackSourceSetIsRemoved() {
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    @Test public void threeLocaleStringsCompleteAndAligned() throws Exception {
        Set<String> expected = Set.of(
                "player_study_export_hint", "player_study_export_format", "player_study_export_preview",
                "player_study_export_copy", "player_study_export_copied_fmt", "player_study_export_copy_manual");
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
