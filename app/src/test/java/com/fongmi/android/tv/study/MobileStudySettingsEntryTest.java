package com.fongmi.android.tv.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MobileStudySettingsEntryTest {

    private static String read(String rel) throws Exception {
        Path p = Paths.get(rel);
        if (!Files.isRegularFile(p)) p = Paths.get(rel.replace("app/", ""));
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static Set<String> stringKeys(String xml) {
        Set<String> out = new HashSet<>();
        Matcher m = Pattern.compile("<string\\s+name=\"([^\"]+)\"").matcher(xml);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    public void mobileSubtitleSettingsAppendStudyCardsWithoutTouchingOriginalRows() throws Exception {
        String xml = read("app/src/mobile/res/layout/fragment_setting_subtitle.xml");
        for (String id : new String[]{"subtitleAutoMatch", "subtitleAutoMatchText",
                "subtitleLanguage", "subtitleLanguageText", "subtitleServices", "subtitleServicesText"}) {
            assertTrue("missing original id " + id, xml.contains("@+id/" + id));
        }
        for (String id : new String[]{"subLangSettingBox", "subLangBilingualBtn", "subLangZhBtn", "subLangEnBtn",
                "maskSettingBox", "maskSettingToggleBtn", "maskSettingResetBtn"}) {
            assertTrue("missing new id " + id, xml.contains("@+id/" + id));
        }
        for (String id : new String[]{"maskPreview", "maskPreviewCycle", "maskPreviewCounter",
                "maskStyleBlur", "maskStyleFallback",
                "maskSettingBlur", "maskSettingBlurValue", "maskSettingOpacity", "maskSettingOpacityValue"}) {
            assertTrue("missing preview id " + id, xml.contains("@+id/" + id));
        }
        assertTrue(xml.indexOf("subLangSettingBox") > xml.indexOf("@+id/subtitleServicesText"));
        assertTrue(xml.indexOf("maskSettingBox") > xml.indexOf("subLangSettingBox"));
        assertFalse(xml.contains("#"));

        String frag = read("app/src/mobile/java/com/fongmi/android/tv/ui/fragment/SettingSubtitleFragment.java");
        assertTrue(frag.contains("SubLangStore.shared(requireContext()).setMode(mode)"));
        assertTrue(frag.contains("SubLangPolicy.MODE_BILINGUAL"));
        assertTrue(frag.contains("SubLangPolicy.MODE_ZH"));
        assertTrue(frag.contains("SubLangPolicy.MODE_EN"));
        assertTrue(frag.contains("MaskStore.shared(requireContext())"));
        assertTrue(frag.contains("mBinding.maskPreview.setBlurLevel(progress)"));
        assertTrue(frag.contains("mBinding.maskPreview.setOpacityLevel(progress)"));
        assertTrue(frag.contains("mBinding.maskPreviewCycle.setOnClickListener"));
        assertTrue(frag.contains("mBinding.maskStyleBlur.setOnClickListener"));
        assertTrue(frag.contains("mBinding.maskStyleFallback.setOnClickListener"));
        assertTrue(frag.contains("mBinding.maskPreview.setFallbackStyle(fallback)"));
        assertTrue(frag.contains(".resetRect(ResUtil.isLand(requireContext()))"));
        assertTrue(frag.contains("super.onResume();\n        renderStudySettings();"));

        String video = read("app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
        assertTrue(video.contains("syncSubLangActionButton();\n        syncMaskFromStore();"));
        assertTrue(video.contains("mMaskView.setMaskEnabled(enabled);"));
        assertTrue(video.contains("mMaskView.syncOrientation();"));
    }

    @Test
    public void mobileControlDialogUsesFixedHeightNativeBottomSheetWithoutOffsetSnapping() throws Exception {
        String dlg = read("app/src/mobile/java/com/fongmi/android/tv/ui/dialog/ControlDialog.java");
        assertFalse("ControlDialog must not use PlayerSheetLayout's post-offset placement",
                dlg.contains("PlayerSheetLayout.expandWithinParent"));
        assertFalse("direct setExpandedOffset bypasses measured parent and CI rule",
                dlg.contains("setExpandedOffset("));
        assertFalse("no manual offsetTopAndBottom snapping", dlg.contains("offsetTopAndBottom"));
        assertTrue(dlg.contains("raw.height = height;"));
        assertTrue(dlg.contains("behavior.setFitToContents(true);"));
        assertTrue(dlg.contains("behavior.setPeekHeight(height);"));
        assertTrue(dlg.contains("behavior.setState(BottomSheetBehavior.STATE_EXPANDED);"));
        assertTrue(dlg.contains("parent.getHeight() - marginV"));

        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    @Test
    public void studySettingsStringsExistInAllThreeLocalesWithIdenticalKeySets() throws Exception {
        String base = read("app/src/main/res/values/player_study.xml");
        Set<String> baseKeys = stringKeys(base);
        assertEquals(348, baseKeys.size());
        String[] keys = {
                "player_study_sub_lang_setting_title", "player_study_sub_lang_setting_desc",
                "player_study_mask_setting_title", "player_study_mask_setting_desc",
                "player_study_mask_setting_enable", "player_study_mask_setting_disable",
                "player_study_mask_setting_reset_pos", "player_study_mask_setting_on_hint",
                "player_study_mask_setting_blur", "player_study_mask_setting_opacity",
                "player_study_mask_preview_title", "player_study_mask_preview_cycle",
                "player_study_mask_preview_counter_fmt", "player_study_mask_preview_sub_small",
                "player_study_mask_preview_sub_two", "player_study_mask_preview_sub_en",
                "player_study_mask_style_title", "player_study_mask_style_blur",
                "player_study_mask_style_fallback"
        };
        for (String k : keys) assertTrue(baseKeys.contains(k));
        for (String path : new String[]{"app/src/main/res/values-zh-rCN/player_study.xml",
                "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            assertEquals(baseKeys, stringKeys(read(path)));
        }
    }
}
