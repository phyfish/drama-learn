package com.fongmi.android.tv.study;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 源码契约测试：手机端横屏常驻右侧字幕栏（分屏压缩视频）；leanback 源集零接入。 */
public class MobileLandStudyEntryTest {

    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String ACTION_XML = "app/src/mobile/res/layout/view_control_vod_action.xml";

    @Test public void leanbackSourceSetIsRemoved() {
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    @Test public void actionBarButtonIsHiddenByDefaultAndOnlyToggledInLandStudy() throws Exception {
        String xml = source(ACTION_XML);
        assertTrue(xml.contains("@+id/landStudy"));
        assertTrue(xml.contains("@string/player_study_land_split_open"));
        int idx = xml.indexOf("@+id/landStudy");
        assertTrue(xml.substring(idx, Math.min(xml.length(), idx + 320)).contains("android:visibility=\"gone\""));

        String video = source(VIDEO);
        assertTrue(video.contains("mBinding.control.action.landStudy.setOnClickListener(view -> toggleLandStudy());"));
        assertTrue(video.contains("mBinding.control.action.landStudy.setVisibility(available ? View.VISIBLE : View.GONE);"));
        assertTrue(video.contains("mBinding.control.action.landStudy.setSelected(landStudyOpen);"));
    }

    @Test public void landscapeSplitShrinksVideoAndKeepsPortraitStudyIndependent() throws Exception {
        String video = source(VIDEO);
        assertTrue(video.contains("StudyLayoutPolicy.landStudyVideoWidthPx(rootW, panelRatio)"));
        assertTrue(video.contains("StudyLayoutPolicy.landStudyPanelWidthPx(rootW, panelRatio)"));
        assertTrue(video.contains("if (studyModeActive) closeStudyMode();"));
        // 原竖屏 studyModeActive 开/关逻辑保留
        assertTrue(video.contains("if (!isStudyModeAvailable() || studyModeActive) return;"));
        assertTrue(video.contains("if (studyModeActive) {\n            closeStudyMode();\n            return;\n        }"));
        // 词卡「在字幕中查找」优先复用已打开的横屏常驻字幕栏
        assertTrue(video.contains("if (landStudyOpen && mLandStudyPanel != null) {\n            mLandStudyPanel.searchWord(word);"));
        // 既有动态字幕生命周期相邻断言不被破坏
        assertTrue(video.contains("setupSubLang();\n        setupDynSubtitles();"));
        assertTrue(video.contains("releaseSubLang();\n        releaseDynSubtitles();"));
        // 记忆开关偏好与默认 false
        assertTrue(video.contains(".getBoolean(\"land_study_open\", false)"));
        assertTrue(video.contains("releaseLandStudy();"));
    }

    @Test public void threeLocaleStringsComplete() throws Exception {
        Set<String> expected = Set.of(
                "player_study_land_split_open", "player_study_land_split_close",
                "player_study_land_split_title", "player_study_land_split_close_desc");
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
