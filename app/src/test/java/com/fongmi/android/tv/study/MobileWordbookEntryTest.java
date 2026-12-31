package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 源码级回归：生词本入口位置（不占原版槽位、追加在右侧、横向滑动可见、独立新图标），
 * 原版齿轮设置 @id/setting 保持原版语义，设置页新增行位于「字幕设置」之后。
 */
public class MobileWordbookEntryTest {
    private static final String[] LAYOUT_DIRS = {"layout", "layout-land", "layout-sw600dp", "layout-sw600dp-land"};
    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String SETTING_FRAGMENT = "app/src/mobile/java/com/fongmi/android/tv/ui/fragment/SettingFragment.java";

    @Test public void detailActionRowScrollsHorizontallyAndAppendsWordbookAfterOriginalButtons() throws Exception {
        for (String dir : LAYOUT_DIRS) {
            String xml = source("app/src/mobile/res/" + dir + "/activity_video.xml");
            assertTrue(dir + " has horizontal action row host", xml.contains("android:id=\"@+id/actionRowScroll\""));
            int scroll = xml.indexOf("@+id/actionRowScroll");
            int row = xml.indexOf("@+id/actionRow\"");
            assertTrue(dir + " actionRow inside HorizontalScrollView", scroll > 0 && row > scroll && xml.lastIndexOf("HorizontalScrollView", scroll) > xml.lastIndexOf("LinearLayoutCompat", scroll));
            int shortDisplay = xml.indexOf("@+id/shortDisplay");
            int following = xml.indexOf("@+id/following");
            int search = xml.indexOf("@+id/search");
            int cast = xml.indexOf("@+id/castAction");
            int setting = xml.indexOf("@+id/settingAction");
            int wordbook = xml.indexOf("@+id/wordbookAction");
            assertTrue(dir + " keeps original order", shortDisplay > 0 && shortDisplay < following && following < search && search < cast && cast < setting && setting < wordbook);
            String rowBlock = xml.substring(row, xml.indexOf("</androidx.appcompat.widget.LinearLayoutCompat>", row));
            assertTrue(dir + " row is wrap_content for horizontal scroll", rowBlock.contains("android:layout_width=\"wrap_content\""));
            assertFalse(dir + " no weighted buttons left in scroll row", rowBlock.contains("android:layout_weight=\"1\""));
            String wordbookBlock = xml.substring(wordbook, xml.indexOf("/>", wordbook));
            assertTrue(dir + " wordbook uses new book icon", wordbookBlock.contains("@drawable/ic_action_wordbook_shadow"));
            assertTrue(dir + " wordbook uses wordbook string", wordbookBlock.contains("@string/player_study_wordbook"));
            assertTrue(dir + " wordbook fixed width", wordbookBlock.contains("android:layout_width=\"54dp\""));
            assertFalse(dir + " setting keeps original gear icon", xml.substring(setting, xml.indexOf("/>", setting)).contains("wordbook"));
        }
    }

    @Test public void actionBarAppendsWordbookWithNewIconAndKeepsOriginalGear() throws Exception {
        String action = source("app/src/mobile/res/layout/view_control_vod_action.xml");
        int episodes = action.indexOf("@+id/episodes");
        int wordbook = action.indexOf("@+id/wordbook\"");
        assertTrue("wordbook appended after original actions", episodes > 0 && wordbook > episodes);
        String block = action.substring(wordbook, action.indexOf("/>", wordbook));
        assertTrue(block.contains("app:drawableStartCompat=\"@drawable/ic_action_wordbook_shadow\""));
        assertTrue(block.contains("@string/player_study_wordbook"));
        assertTrue(action.contains("xmlns:app="));
        String top = source("app/src/mobile/res/layout/view_control_vod.xml");
        assertTrue("top bar keeps original setting icon", top.contains("android:src=\"@drawable/ic_control_setting\""));
        assertFalse("top bar has no wordbook icon", top.contains("wordbook"));
        String icon = source("app/src/mobile/res/drawable/ic_action_wordbook_shadow.xml");
        assertTrue(icon.contains("fillType=\"evenOdd\""));
        assertTrue(icon.contains("@color/white"));
        assertTrue(icon.contains("translateX"));
    }

    @Test public void studyPanelHeaderWordbookHiddenByDefaultAfterCurrentButton() throws Exception {
        String xml = source("app/src/mobile/res/layout/dialog_danmaku_content.xml");
        int current = xml.indexOf("@+id/current\"");
        int wordbook = xml.indexOf("@+id/wordbook\"");
        assertTrue(wordbook > current && current > 0);
        String block = xml.substring(wordbook, xml.indexOf("/>", wordbook));
        assertTrue("hidden in normal subtitle dialog", block.contains("android:visibility=\"gone\""));
        assertTrue(block.contains("@string/player_study_wordbook"));
        assertTrue(block.contains("@drawable/selector_danmaku_content_row"));
    }

    @Test public void settingRowInsertedBetweenSubtitleAndAppearance() throws Exception {
        String xml = source("app/src/mobile/res/layout/fragment_setting.xml");
        int subtitle = xml.indexOf("@+id/subtitle\"");
        int wordbook = xml.indexOf("@+id/wordbook\"");
        int appearance = xml.indexOf("@+id/appearance\"");
        assertTrue(subtitle > 0 && subtitle < wordbook && wordbook < appearance);
        String block = xml.substring(wordbook, xml.indexOf("</androidx.appcompat.widget.LinearLayoutCompat>", wordbook));
        assertTrue(block.contains("@string/player_study_wordbook"));
        assertTrue(block.contains("@drawable/shape_item"));
    }

    @Test public void entriesRouteToWordbookPageWithoutChangingOriginalSetting() throws Exception {
        String source = source(VIDEO);
        assertTrue("original gear keeps original setting", source.contains("mBinding.settingAction.setOnClickListener(view -> onSetting());"));
        assertTrue(source.contains("mBinding.control.action.wordbook.setOnClickListener(view -> onWordbook());"));
        assertTrue(source.contains("mBinding.wordbookAction.setOnClickListener(view -> onWordbook());"));
        assertTrue(source.contains("mStudyBinding.wordbook.setVisibility(View.VISIBLE);"));
        assertTrue(source.contains("mStudyBinding.wordbook.setOnClickListener(view -> onWordbook());"));
        String handler = block(source, "private void onWordbook()");
        assertTrue(handler.contains("WordbookActivity.start(this)"));
        assertFalse(handler.contains("onSetting("));
        assertFalse(handler.contains("ControlDialog"));
        String setting = source(SETTING_FRAGMENT);
        assertTrue(setting.contains("mBinding.subtitle.setOnClickListener(this::onSubtitle);"));
        assertTrue(setting.contains("mBinding.wordbook.setOnClickListener(this::onWordbook);"));
        assertTrue(block(setting, "private void onWordbook(View view)").contains("WordbookActivity.start(requireActivity())"));
        for (String path : new String[]{"app/src/main/res/values/player_study.xml", "app/src/main/res/values-zh-rCN/player_study.xml", "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            String strings = source(path);
            assertTrue(path, strings.contains("name=\"player_study_wordbook\""));
            assertTrue(path, strings.contains("name=\"player_study_wordbook_soon\""));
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
