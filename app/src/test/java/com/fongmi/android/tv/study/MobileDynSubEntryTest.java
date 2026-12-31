package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;

/**
 * 源码级回归：动态字幕移植到 Android 的各挂载点、生命周期清理与三语字符串。
 */
public class MobileDynSubEntryTest {

    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String WORDBOOK = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/WordbookActivity.java";
    private static final String ADAPTER = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentAdapter.java";
    private static final String PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";

    @Test public void videoActivityAppliesAndRestoresPlayerSubtitleCues() throws Exception {
        String s = source(VIDEO);
        assertTrue(s.contains("setupDynSubtitles();"));
        assertTrue(s.contains("mBinding.exo.getSubtitleView()"));
        assertTrue(s.contains("SubtitleView subtitleView"));
        assertTrue(s.contains("void onCues(@NonNull CueGroup cueGroup)"));
        assertTrue(s.contains("cue.buildUpon().setText(styled).build()"));
        assertTrue(s.contains("DynSubSpans.apply(base, index, listed, true, masterStyle)"));
        // 关闭时把原始 cues 写回，避免留下已加样式的缓存
        assertTrue(s.contains("subtitleView.setCues(mDynLastCues);"));
        // 监听器生命周期：注册在 setupDynSubtitles，onResume 同步，onDestroy 清理
        assertTrue(s.contains("mDynStore.addChangeListener(mDynStoreListener);"));
        assertTrue(s.contains("mDynWordbook.addChangeListener(mDynStoreListener);"));
        assertTrue(s.contains("mDynPlayer.removeListener(mDynPlayerListener);"));
        assertTrue(s.contains("mDynStore.removeChangeListener(mDynStoreListener);"));
        assertTrue(s.contains("releaseDynSubtitles();"));
        assertTrue(s.contains("ensureDynPlayerListener();\n        applyDynSubCues();"));
    }

    @Test public void videoReappliesDynamicCuesWhenTracksSubtitlesOrMediaChange() throws Exception {
        String s = source(VIDEO);
        assertTrue(block(s, "protected void onTracksChanged()").contains("applyDynSubCues();"));
        assertTrue(block(s, "protected void onSubtitleSelected(Sub sub)").contains("applyDynSubCues();"));
        assertTrue(block(s, "public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason)")
                .contains("applyDynSubCues();"));
    }

    @Test public void subtitleListAppliesDynSpansAndReleasesListeners() throws Exception {
        String adapter = source(ADAPTER);
        assertTrue(adapter.contains("void setDynamicSubtitles("));
        assertTrue(adapter.contains("DynSubSpans.apply("));
        // 主字幕与双语副字幕都应用
        int first = adapter.indexOf("DynSubSpans.apply(");
        int second = adapter.indexOf("DynSubSpans.apply(", first + 1);
        assertTrue(first > 0 && second > first);
        // 点击 span 与动态样式同时存在，且 ClickableSpan 不改色不覆盖动态下划线
        assertTrue(adapter.contains("new ClickableSpan()"));

        String panel = source(PANEL);
        assertTrue(panel.contains("DynSubStore.shared(context)"));
        assertTrue(panel.contains("WordbookStore.shared(context)"));
        assertTrue(panel.contains("applyDynamicSubtitles();"));
        assertTrue(panel.contains("dynWordbookStore.removeChangeListener(dynSubRefreshRunnable)"));
        assertTrue(panel.contains("dynSubStore.removeChangeListener(dynSubRefreshRunnable)"));
    }

    @Test public void wordbookPageHasDynCardAndWiresStore() throws Exception {
        String xml = source("app/src/mobile/res/layout/activity_wordbook.xml");
        for (String id : new String[]{"dynCard", "dynSwitch", "dynStats", "dynBar", "dynMasterFade", "dynMasterNormal"}) {
            assertTrue("missing @" + id, xml.contains("@+id/" + id));
        }
        assertTrue(xml.contains("@string/player_study_dyn_title"));
        assertTrue(xml.contains("@string/player_study_dyn_master_fade"));
        assertTrue(xml.contains("@string/player_study_dyn_master_normal"));

        String act = source(WORDBOOK);
        assertTrue(act.contains("mDynStore = DynSubStore.shared(this);"));
        assertTrue(act.contains("mDynStore.setEnabled(isChecked);"));
        assertTrue(act.contains("mDynStore.setMasterStyle(DynSubPolicy.MASTER_FADE);"));
        assertTrue(act.contains("mDynStore.setMasterStyle(DynSubPolicy.MASTER_NORMAL);"));
        assertTrue(act.contains("DynSubPolicy.masteryPercent("));
        assertTrue(act.contains("mDynStore.removeChangeListener(mDynConfigListener);"));
        assertTrue(act.contains("mStore.removeChangeListener(mWordbookChangeListener);"));
    }

    @Test public void wordbookStoreNotifiesMutationsForLiveRefresh() throws Exception {
        String store = source("app/src/main/java/com/fongmi/android/tv/study/WordbookStore.java");
        assertTrue(store.contains("public void addChangeListener(Runnable listener)"));
        assertTrue(store.contains("public void removeChangeListener(Runnable listener)"));
        assertTrue(store.contains("notifyChanged();"));
    }

    @Test public void stringsAvailableInThreeLocales() throws Exception {
        String[] keys = {"player_study_dyn_title", "player_study_dyn_toggle", "player_study_dyn_state_on", "player_study_dyn_state_off",
                "player_study_dyn_stats", "player_study_dyn_master_label", "player_study_dyn_master_fade", "player_study_dyn_master_normal",
                "player_study_dyn_legend", "player_study_dyn_toast_on", "player_study_dyn_toast_off"};
        for (String path : new String[]{"app/src/main/res/values/player_study.xml", "app/src/main/res/values-zh-rCN/player_study.xml", "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            String s = source(path);
            for (String key : keys) {
                assertTrue(path + " missing " + key, s.contains("name=\"" + key + "\""));
            }
        }
    }

    private static String source(String path) throws Exception {
        return Files.readString(Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path));
    }

    private static String block(String source, String marker) {
        int start = source.indexOf(marker);
        assertTrue("missing " + marker, start >= 0);
        int open = source.indexOf('{', start), depth = 1, end = open + 1;
        for (; depth > 0 && end < source.length(); end++) {
            if (source.charAt(end) == '{') depth++;
            if (source.charAt(end) == '}') depth--;
        }
        return source.substring(start, end);
    }
}
