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

/**
 * 源码与资源级回归：AB 复读在移动端动作栏、字幕行、字幕面板与三语字符串中的挂载与清理。
 */
public class MobileAbRepeatEntryTest {

    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String ACTION_XML = "app/src/mobile/res/layout/view_control_vod_action.xml";
    private static final String ROW_XML = "app/src/main/res/layout/adapter_subtitle_content.xml";
    private static final String PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";
    private static final String ADAPTER = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentAdapter.java";

    @Test public void mobileVideoActivityHostsActionButtonAndLifecycle() throws Exception {
        String video = source(VIDEO);
        assertTrue(video.contains("setupAbRepeat();"));
        assertTrue(video.contains("AbRepeatController.shared().onActionButton(player())"));
        assertTrue(video.contains("controller.attach(player(), mAbUiSync);"));
        assertTrue(video.contains("mBinding.control.action.abRepeat.setSelected(controller.store().hasA())"));
        assertTrue(video.contains("AbRepeatController.shared().detachUi(mAbUiSync);"));

        String xml = source(ACTION_XML);
        assertTrue(xml.contains("android:id=\"@+id/abRepeat\""));
        assertTrue(xml.contains("@string/player_study_ab_repeat"));
    }

    @Test public void subtitleRowsAndPanelWireAbPointsAndCleanup() throws Exception {
        String rowXml = source(ROW_XML);
        assertTrue(rowXml.contains("android:id=\"@+id/abA\""));
        assertTrue(rowXml.contains("android:id=\"@+id/abB\""));

        String adapter = source(ADAPTER);
        assertTrue(adapter.contains("OnAbPointListener"));
        assertTrue(adapter.contains("AbRepeatPolicy.inRange(abA, abB"));
        assertTrue(adapter.contains("AbRepeatPolicy.isAActive(abA, row.startMs())"));
        assertTrue(adapter.contains("AbRepeatPolicy.isBActive(abB, rowEndMs)"));

        String panel = source(PANEL);
        assertTrue(panel.contains("setupAbBar(context);"));
        assertTrue(panel.contains("AbRepeatController.shared().setLoopA(player, row.startMs(), rowNumber)"));
        assertTrue(panel.contains("AbRepeatController.shared().setLoopB(player, SubtitleContentAdapter.rowEndMs(row), rowNumber)"));
        assertTrue(panel.contains("abStore.addChangeListener(abStoreListener)"));
        assertTrue(panel.contains("abStore.removeChangeListener(abStoreListener)"));
        assertTrue(panel.contains("adapter.setOnAbPointListener(null)"));
        assertTrue(panel.contains("AbRepeatController.shared().clear(player)"));
    }

    @Test public void stringsExistAndXmlIsWellFormedInThreeLocales() throws Exception {
        String[] keys = {"player_study_ab_repeat", "player_study_ab_action_set_b", "player_study_ab_cancel",
                "player_study_ab_set_a_tip", "player_study_ab_set_b_tip", "player_study_ab_bar_hint_a",
                "player_study_ab_bar_hint_range", "player_study_ab_toast_a_cancelled", "player_study_ab_toast_a_set",
                "player_study_ab_toast_a_set_current", "player_study_ab_toast_range", "player_study_ab_toast_b_need_a",
                "player_study_ab_toast_b_cancelled", "player_study_ab_toast_b_invalid", "player_study_ab_toast_cleared",
                "player_study_ab_seek_unsupported"};
        for (String path : new String[]{"app/src/main/res/values/player_study.xml",
                "app/src/main/res/values-zh-rCN/player_study.xml",
                "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            File file = resolve(path).toFile();
            Set<String> names = new HashSet<>();
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            NodeList nodes = factory.newDocumentBuilder().parse(file)
                    .getElementsByTagName("string");
            for (int i = 0; i < nodes.getLength(); i++) {
                Element el = (Element) nodes.item(i);
                names.add(el.getAttribute("name"));
            }
            for (String key : keys) {
                assertTrue(path + " missing " + key, names.contains(key));
            }
        }
        // drawable 语法同样解析通过
        for (String d : new String[]{"bg_ab_point_normal", "bg_ab_point_a_active", "bg_ab_point_b_active",
                "bg_ab_row_range", "bg_ab_bar", "bg_ab_cancel_btn"}) {
            File f = resolve("app/src/main/res/drawable/" + d + ".xml").toFile();
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f);
            assertTrue(f.length() > 0);
        }
    }

    private static Path resolve(String path) {
        return Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path);
    }

    private static String source(String path) throws Exception {
        return Files.readString(resolve(path));
    }
}
