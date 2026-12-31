package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 源码级回归：字幕语言显示（双语 / 仅中文 / 仅英文）在移动端动作栏、播放画面与学习/字幕列表面板的挂载。
 */
public class MobileSubLangEntryTest {

    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";
    private static final String ACTION_XML = "app/src/mobile/res/layout/view_control_vod_action.xml";

    @Test public void actionBarHasSubLangButtonAndCyclesMode() throws Exception {
        String xml = source(ACTION_XML);
        assertTrue(xml.contains("@+id/subLang"));
        assertTrue(xml.contains("@string/player_study_sub_lang_action_bilingual"));

        String video = source(VIDEO);
        assertTrue(video.contains("mBinding.control.action.subLang.setOnClickListener(view -> onSubLangAction());"));
        assertTrue(video.contains("SubLangPolicy.nextMode(mSubLangStore.mode())"));
        assertTrue(video.contains("mSubLangStore.setMode(next);"));
        assertTrue(video.contains("syncSubLangActionButton();"));
    }

    @Test public void playbackCuesFilterWorksWithOrWithoutDynSubAndRestoresOnBilingual() throws Exception {
        String video = source(VIDEO);
        assertTrue(video.contains("setupSubLang();\n        setupDynSubtitles();"));
        assertTrue(video.contains("if (!dynOn && SubLangPolicy.isBilingual(langMode))"));
        assertTrue(video.contains("subtitleView.setCues(mDynLastCues);"));
        assertTrue(video.contains("List<CharSequence> filteredTexts = SubLangSpans.filterGroup(texts, langMode);"));
        assertTrue(video.contains("mSecondarySubSession.setPreserveSecondarySpans(true);"));
        assertTrue(video.contains("cue.buildUpon().setText(styled).build()"));
        assertTrue(video.contains("mSubLangStore.addChangeListener(mSubLangListener);"));
        assertTrue(video.contains("mSubLangStore.removeChangeListener(mSubLangListener);"));
        assertTrue(video.contains("releaseSubLang();\n        releaseDynSubtitles();"));
    }

    @Test public void subtitleContentPanelHasThreeModeRowAndSharedFilter() throws Exception {
        String panel = source(PANEL);
        assertTrue(panel.contains("setupSubLangRow(context);"));
        assertTrue(panel.contains("subLangStore.setMode(mode);"));
        assertTrue(panel.contains("R.drawable.selector_danmaku_content_row"));
        assertTrue(panel.contains("subLangStore.addChangeListener(subLangRefreshRunnable);"));
        assertTrue(panel.contains("subLangStore.removeChangeListener(subLangRefreshRunnable);"));
        assertTrue(panel.contains("parent.removeView(subLangRow);"));
        // 隐藏语言不参与搜索：先语言过滤再关键词过滤
        assertTrue(panel.contains("List<SubtitleTimeline.Row> langRows = SubLangPolicy.filterRows(allRows, langMode);"));
        assertTrue(panel.contains("WordSearchPolicy.compute(langRows, keyword, langMode)"));

        // 不污染共用布局的弹幕面板：弹幕面板本身不接 SubLangStore
        String danmakuPanel = source("app/src/main/java/com/fongmi/android/tv/ui/dialog/DanmakuContentPanel.java");
        assertFalse(danmakuPanel.contains("SubLangStore"));
    }

    @Test public void stringsAvailableInThreeLocales() throws Exception {
        String[] keys = {"player_study_sub_lang_label", "player_study_sub_lang_bilingual", "player_study_sub_lang_zh",
                "player_study_sub_lang_en", "player_study_sub_lang_action_bilingual", "player_study_sub_lang_action_zh",
                "player_study_sub_lang_action_en", "player_study_sub_lang_hint_bilingual", "player_study_sub_lang_hint_zh",
                "player_study_sub_lang_hint_en"};
        for (String path : new String[]{"app/src/main/res/values/player_study.xml",
                "app/src/main/res/values-zh-rCN/player_study.xml", "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            String s = source(path);
            for (String key : keys) assertTrue(path + " missing " + key, s.contains("name=\"" + key + "\""));
        }
    }

    private static String source(String path) throws Exception {
        return Files.readString(Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path));
    }
}
