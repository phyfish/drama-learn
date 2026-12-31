package com.fongmi.android.tv.study;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertTrue;

/** 字幕单词搜索与高亮跳转：面板导航条、Adapter 高亮、Enter 导航与三语资源的源码/资源回归。 */
public class MobileWordSearchEntryTest {

    private static final String PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";
    private static final String ADAPTER = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentAdapter.java";

    @Test public void panelBuildsNavigationBarAndEnterShortcuts() throws Exception {
        String panel = source(PANEL);
        assertTrue(panel.contains("setupWordSearchBar(context);"));
        assertTrue(panel.contains("WordSearchPolicy.compute(langRows, keyword, langMode)"));
        assertTrue(panel.contains("WordSearchPolicy.wrapIndex(requested, total)"));
        assertTrue(panel.contains("adapter.updateWordSearchCurrent(match.ordinal, match.rowIndex)"));
        assertTrue(panel.contains("if (keyCode == KeyEvent.KEYCODE_ENTER)"));
        assertTrue(panel.contains("event.isShiftPressed() ? -1 : 1"));
        assertTrue(panel.contains("goToSearchMatch(wsIndex - 1)"));
        assertTrue(panel.contains("goToSearchMatch(wsIndex + 1)"));
        // 释放清理：移除动态搜索导航条并置空引用
        assertTrue(panel.contains("parent.removeView(wsBarRow)"));
        assertTrue(panel.contains("wsResult = null;"));
        // 与动态字幕、点词查词共存：搜索 Span 在 DynSubSpans 之后叠加，再走 linkWords
        String adapter = source(ADAPTER);
        assertTrue(adapter.indexOf("DynSubSpans.apply(") < adapter.indexOf("applyFieldHighlight("));
        assertTrue(adapter.contains("applyFieldHighlight(") && adapter.contains("linkWords(styled, holder.binding.primary)"));
    }

    @Test public void adapterRendersWebStyleYellowMarksAndCurrentRow() throws Exception {
        String adapter = source(ADAPTER);
        assertTrue(adapter.contains("setWordSearchHighlights("));
        assertTrue(adapter.contains("updateWordSearchCurrent("));
        assertTrue(adapter.contains("new BackgroundColorSpan(current ? 0xFFFACC15 : 0x3DFACC15)"));
        assertTrue(adapter.contains("new ForegroundColorSpan(current ? 0xFF20242C : 0xFFFFE58A)"));
        assertTrue(adapter.contains("new StyleSpan(Typeface.BOLD)"));
        assertTrue(adapter.contains("R.drawable.bg_ws_current_row"));
    }

    @Test public void drawablesAndStringsAreWellFormedInAllLocales() throws Exception {
        for (String d : new String[]{"bg_ws_bar", "bg_ws_nav_btn", "bg_ws_current_row"}) {
            File f = resolve("app/src/main/res/drawable/" + d + ".xml").toFile();
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f);
            assertTrue(f.length() > 0);
        }
        String[] keys = {"player_study_ws_summary", "player_study_ws_not_found", "player_study_ws_prev_desc",
                "player_study_ws_next_desc", "player_study_ws_toast_none", "player_study_ws_toast_pos"};
        for (String path : new String[]{"app/src/main/res/values/player_study.xml",
                "app/src/main/res/values-zh-rCN/player_study.xml",
                "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            Set<String> names = new HashSet<>();
            NodeList nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(resolve(path).toFile()).getElementsByTagName("string");
            for (int i = 0; i < nodes.getLength(); i++) {
                names.add(((Element) nodes.item(i)).getAttribute("name"));
            }
            for (String key : keys) {
                assertTrue(path + " missing " + key, names.contains(key));
            }
        }
    }

    private static Path resolve(String path) {
        return Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path);
    }

    private static String source(String path) throws Exception {
        return Files.readString(resolve(path));
    }
}
