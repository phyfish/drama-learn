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

/** 第三批源码契约测试：副字幕轨同步、AB 免预开面板、横屏窄宽与回到当前字幕胶囊；leanback 零接入。 */
public class MobileBatch3PolishEntryTest {

    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String WORDBOOK = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/WordbookActivity.java";
    private static final String SESSION = "app/src/main/java/com/fongmi/android/tv/player/exo/subtitle/ExoSubtitleSession.java";
    private static final String PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";
    private static final String DIALOG = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentDialog.java";

    @Test public void leanbackSourceSetIsRemoved() {
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    @Test public void exoSecondarySessionExposesPassiveTransformerAndView() throws Exception {
        String s = source(SESSION);
        assertTrue(s.contains("setCueTransformer("));
        assertTrue(s.contains("public SubtitleView getSubtitleView()"));
        assertTrue(s.contains("public void reapplyCues()"));
        assertTrue(s.contains("SubtitleViewStyle.applySize(view, PlayerSetting.getSubtitleTextSize())"));
        assertTrue(s.contains("view.setCues(rendered);"));
        assertTrue(s.contains("cueTransformer = null;"));

        String video = source(VIDEO);
        assertTrue(video.contains("mSecondarySubSession.setCueTransformer(this::transformSecondaryCues);"));
        assertTrue(video.contains("syncSubtitleSessions();"));
        assertTrue(video.contains("SubLangSpans.filterGroup(texts, langMode)"));
        assertTrue(video.contains("mSecondarySubSession.setPreserveSecondarySpans(true);"));
        assertTrue(video.contains("DynSubSpans.apply(base, index, listed, true, masterStyle)"));
        assertTrue(video.contains("mSecondarySubSession.setCueTransformer(null);"));
        // 副字幕画面点词：复用排除区与手势取消，不动控制栏触摸路径
        assertTrue(video.contains("mSecondaryWordTap.onTouchEvent(event, secondaryView,"));
        assertTrue(video.contains("isOverlayWordLookupEnabled(), exclusions, this::showOverlayWordCard)"));
        assertTrue(video.contains("getSecondarySubtitleView()"));
        assertTrue(video.contains("if (mSecondaryWordTap != null) mSecondaryWordTap.reset();"));
        assertTrue(video.contains("if (handleOverlayWordTap(view, event, true)) return true;"));
        assertFalse(video.contains("if (handleOverlayWordTap(view, event, false)) return true;"));
        assertTrue(video.contains("setupSubLang();\n        setupDynSubtitles();"));
        assertTrue(video.contains("releaseSubLang();\n        releaseDynSubtitles();"));
    }

    @Test public void abWordsLoadFromPlayerWithoutOpeningPanel() throws Exception {
        String video = source(VIDEO);
        assertTrue(video.contains("setupAbSubtitleBridge();"));
        assertTrue(video.contains("AbSubtitleBridge.setProvider(mAbSubtitleProvider);"));
        assertTrue(video.contains("AbSubtitleBridge.clearIfCurrent(mAbSubtitleProvider);"));
        assertTrue(video.contains("AbSubtitleSync.requestRows(activity.safePlayerForAb(), onDone);"));

        String wb = source(WORDBOOK);
        assertTrue(wb.contains("AbCueCachePolicy.canUseCachedRows(store.hasRows(), store.sourceTag(), st.tag)"));
        assertTrue(wb.contains("AbSubtitleBridge.requestRows("));
        assertTrue(wb.contains("showAbWordPickerFromStore()"));
        assertTrue(wb.contains("mBinding.abWordStartBtn.setOnClickListener(v -> openAbWordPickerFromPage());"));

        String panel = source(PANEL);
        assertTrue(panel.contains("AbWordStore.shared().updateRows(allRows, renderedOffsetMs)"));
        assertTrue(panel.contains("AbWordStore.shared().setSourceTag("));
        assertTrue(source("app/src/mobile/java/com/fongmi/android/tv/study/AbSubtitleSync.java")
                .contains("SubtitleReader"));
    }

    @Test public void landscapeNarrowAndFollowPillWired() throws Exception {
        String panel = source(PANEL);
        assertTrue(panel.contains("void setCompactMode(boolean compact)"));
        assertTrue(panel.contains("void setOnFollowChangeListener("));
        assertTrue(panel.contains("followChangeListener.run();"));
        assertTrue(panel.contains("subLangLabel.setVisibility(compactMode ? View.GONE : View.VISIBLE)"));
        assertTrue(panel.contains("new LinearLayout.LayoutParams(0, ResUtil.dp2px(land ? 28 : 32), 1f)"));

        String dialog = source(DIALOG);
        assertTrue(dialog.contains("public void setCompactMode(boolean compact)"));
        assertTrue(dialog.contains("public boolean isFollowing()"));
        assertTrue(dialog.contains("public void followCurrent()"));
        assertTrue(dialog.contains("public void setOnFollowChangeListener(@Nullable Runnable listener)"));

        String video = source(VIDEO);
        assertTrue(video.contains("mLandStudyPanel.setCompactMode(true);"));
        assertTrue(video.contains("R.string.player_study_back_to_current"));
        assertTrue(video.contains("mLandStudyPanel.followCurrent();"));
        assertTrue(video.contains("mLandStudyPanel.setOnFollowChangeListener(mLandStudyFollowSync);"));
        assertTrue(video.contains("mLandStudyPanel.setOnFollowChangeListener(null);"));
        assertTrue(video.contains("!mLandStudyPanel.isFollowing()"));
        assertTrue(video.contains("Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL"));
    }

    @Test public void stringsAndXmlValidAcrossThreeLocales() throws Exception {
        Set<String> baseKeys = allKeys("app/src/main/res/values/player_study.xml");
        for (String p : new String[]{
                "app/src/main/res/values/player_study.xml",
                "app/src/main/res/values-zh-rCN/player_study.xml",
                "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            Set<String> keys = allKeys(p);
            assertTrue(keys.contains("player_study_back_to_current"));
            assertTrue(keys.contains("player_study_ab_cues_loading"));
            assertTrue(keys.contains("player_study_ab_pick_no_cues"));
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
