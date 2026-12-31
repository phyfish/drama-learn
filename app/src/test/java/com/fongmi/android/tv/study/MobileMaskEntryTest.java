package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

/**
 * 源码级回归：遮挡板移植（动作栏入口、PlayerView 内部挂载、编辑态退出、三语字符串、编辑条布局）。
 */
public class MobileMaskEntryTest {
    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String ACTION = "app/src/mobile/res/layout/view_control_vod_action.xml";
    private static final String[] LAYOUT_DIRS = {"layout", "layout-land", "layout-sw600dp", "layout-sw600dp-land"};

    @Test public void actionBarAddsMaskBeforeWordbook() throws Exception {
        String xml = source(ACTION);
        int episodes = xml.indexOf("@+id/episodes");
        int mask = xml.indexOf("@+id/mask");
        int wordbook = xml.indexOf("@+id/wordbook");
        assertTrue("mask button exists in action bar", mask > 0);
        assertTrue("mask between episodes and wordbook", episodes > 0 && episodes < mask && mask < wordbook);
        String block = xml.substring(mask, xml.indexOf("/>", mask));
        assertTrue("mask uses study mask string", block.contains("@string/player_study_mask"));
        assertTrue("mask keeps original Control style", block.contains("@style/Control"));
    }

    @Test public void videoActivityWiresMaskOverlay() throws Exception {
        String s = source(VIDEO);
        assertTrue(s.contains("setupMaskOverlay();"));
        assertTrue(s.contains("mBinding.control.action.mask.setOnClickListener"));
        assertTrue(s.contains("onMaskToggle()"));
        assertTrue(s.contains("MaskOverlayView"));
        assertTrue(s.contains("MaskStore"));
        // 挂载在 PlayerView 内部、主字幕 SubtitleView 之前，避免遮住 SRT/VTT 外挂字幕
        assertTrue(s.contains("getSubtitleView()"));
        assertTrue(s.contains("host.indexOfChild(subtitle)"));
        // 遮挡板只覆盖实际视频画面并随视频表面尺寸/位置重排（不含黑边）
        assertTrue(s.contains("syncMaskVideoBounds"));
        assertTrue(s.contains("getVideoSurfaceView()"));
        assertTrue(s.contains("addOnLayoutChangeListener(mMaskVideoLayout)"));
        // 编辑态禁止控制栏自动显示，返回键先退出编辑
        assertTrue(s.contains("if (mMaskEditing) return;"));
        assertTrue(s.contains("event.getKeyCode() == KeyEvent.KEYCODE_BACK"));
        assertTrue(s.contains("endMaskEdit(false);"));
        // 横竖屏切换 / 全屏切换退出编辑并同步方向，销毁时清理
        assertTrue(s.contains("syncMaskOrientation();"));
        assertTrue(s.contains("releaseMaskOverlay();"));
        // 编辑条按钮
        assertTrue(s.contains("R.id.maskEditDone"));
        assertTrue(s.contains("R.id.maskEditReset"));
    }

    @Test public void maskOverlayViewHandlesEditingGestures() throws Exception {
        String s = source("app/src/mobile/java/com/fongmi/android/tv/ui/custom/MaskOverlayView.java");
        assertTrue(s.contains("onTouchEvent"));
        assertTrue(s.contains("MaskPolicy.hit("));
        assertTrue(s.contains("MaskPolicy.move("));
        assertTrue(s.contains("MaskPolicy.resize("));
        assertTrue(s.contains("setEditing(boolean"));
        assertTrue(s.contains("onMaskOutside"));
        assertTrue(s.contains("store.saveRect("));
    }

    @Test public void maskOverlayUsesFeatheredPureBlurInsteadOfFrostedCard() throws Exception {
        String s = source("app/src/mobile/java/com/fongmi/android/tv/ui/custom/MaskOverlayView.java");
        assertTrue(s.contains("new LinearGradient"));
        assertTrue(s.contains("PorterDuff.Mode.DST_IN"));
        assertTrue(s.contains("saveLayer"));
        assertTrue(s.contains("drawFeatheredBand("));
        assertTrue(s.contains("featherWidth("));
        assertTrue(s.contains("if (editing)"));
        assertTrue(s.contains("layerPaint.setAlpha"));
        assertTrue("bottom edge must stay opaque", s.contains("new float[]{0f, fy, 1f}"));
        assertTrue(s.contains("0xFF4F5155"));
        assertTrue(s.contains("0xFF34363A"));
        assertFalse(s.contains("highlightPaint"));
        assertFalse(s.contains("drawRoundRect"));
        assertTrue(s.contains("PixelCopy.request"));
        assertTrue(s.contains("boxBlur("));
        assertTrue(s.contains("setBlurLevel(int level)"));
        assertTrue(s.contains("setOpacityLevel(int level)"));
        assertTrue(s.contains("setSolidFallback(boolean fallback)"));
        assertTrue(s.contains("useFallbackStyle()"));
        assertFalse(s.contains("stripeShader"));
        assertFalse(s.contains("buildStripeShader"));
    }

    @Test public void settingsAddsLiveMaskPreviewWithOpacityAndSamples() throws Exception {
        String frag = source("app/src/mobile/java/com/fongmi/android/tv/ui/fragment/SettingSubtitleFragment.java");
        assertTrue(frag.contains("MaskPreviewView.SAMPLE_COUNT"));
        assertTrue(frag.contains("mBinding.maskPreview.setBlurLevel(progress)"));
        assertTrue(frag.contains("mBinding.maskPreview.setOpacityLevel(progress)"));
        assertTrue(frag.contains("mBinding.maskSettingOpacity.setOnSeekBarChangeListener"));
        assertTrue(frag.contains("mBinding.maskPreviewCycle.setOnClickListener"));
        assertTrue(frag.contains("mBinding.maskStyleBlur.setOnClickListener"));
        assertTrue(frag.contains("mBinding.maskStyleFallback.setOnClickListener"));
        assertTrue(frag.contains("setStudyMaskStyle(boolean fallback)"));
        String xml = source("app/src/mobile/res/layout/fragment_setting_subtitle.xml");
        assertTrue(xml.contains("com.fongmi.android.tv.ui.custom.MaskPreviewView"));
        assertTrue(xml.contains("@+id/maskPreview"));
        assertTrue(xml.contains("@+id/maskPreviewCycle"));
        assertTrue(xml.contains("@+id/maskSettingOpacity"));
        assertTrue(xml.contains("@+id/maskStyleBlur"));
        assertTrue(xml.contains("@+id/maskStyleFallback"));
        assertTrue(xml.contains("@string/player_study_mask_setting_opacity"));
        assertTrue(Files.exists(path("app/src/mobile/java/com/fongmi/android/tv/ui/custom/MaskPreviewView.java")));
        assertTrue(Files.exists(path("app/src/mobile/res/drawable/bg_mask_preview.xml")));
        String preview = source("app/src/mobile/java/com/fongmi/android/tv/ui/custom/MaskPreviewView.java");
        assertTrue(preview.contains("MaskOverlayView.drawFeatheredBand"));
        assertTrue(preview.contains("setSampleIndex(int index)"));
        assertTrue(preview.contains("R.string.player_study_mask_preview_sub_small"));
        assertTrue(preview.contains("R.string.player_study_mask_preview_sub_two"));
        assertTrue(preview.contains("R.string.player_study_mask_preview_sub_en"));
        String video = source(VIDEO);
        assertTrue(video.contains("mMaskView.setOpacityLevel(mMaskStore.opacityLevel())"));
        assertTrue(video.contains("mMaskView.setSolidFallback(mMaskStore.useFallbackStyle())"));
    }

    @Test public void landscapeSubtitleBarResyncsMaskToVideoBounds() throws Exception {
        String s = source(VIDEO);
        int open = s.indexOf("private void openLandStudy");
        int close = s.indexOf("private void closeLandStudy");
        int apply = s.indexOf("private void applyLandStudyVideoFrame(float panelRatio)");
        int release = s.indexOf("private void releaseLandStudy()");
        assertTrue(open > 0 && close > open && apply > close && release > apply);
        String closeBlock = s.substring(close, apply);
        String applyBlock = s.substring(apply, release);
        assertTrue("opening/closing the landscape subtitle bar must resync mask bounds",
                closeBlock.contains("mBinding.exo.post(this::syncMaskVideoBounds)"));
        assertTrue("resizing the landscape video frame must resync mask bounds",
                applyBlock.contains("mBinding.exo.post(this::syncMaskVideoBounds)"));
        int sync = s.indexOf("private void syncMaskVideoBounds()");
        int syncEnd = s.indexOf("private void releaseMaskOverlay()", sync);
        assertTrue(sync > 0 && syncEnd > sync);
        String syncBlock = s.substring(sync, syncEnd);
        assertTrue("new mask host size must reload saved geometry", syncBlock.contains("mMaskView.post("));
        assertTrue(syncBlock.contains("syncOrientation()"));
    }

    @Test public void editBarLayoutAndDrawablesExist() throws Exception {
        String xml = source("app/src/mobile/res/layout/view_mask_edit_bar.xml");
        assertTrue(xml.contains("@+id/maskEditTip"));
        assertTrue(xml.contains("@+id/maskEditReset"));
        assertTrue(xml.contains("@+id/maskEditDone"));
        assertTrue(xml.contains("@string/player_study_mask_edit_tip"));
        assertTrue(xml.contains("@drawable/bg_mask_edit_bar"));
        assertTrue(Files.exists(path("app/src/mobile/res/drawable/bg_mask_edit_btn.xml")));
        assertTrue(Files.exists(path("app/src/mobile/res/drawable/bg_mask_edit_btn_primary.xml")));
    }

    @Test public void stringsAvailableInThreeLocales() throws Exception {
        for (String path : new String[]{"app/src/main/res/values/player_study.xml", "app/src/main/res/values-zh-rCN/player_study.xml", "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            String s = source(path);
            for (String key : new String[]{"player_study_mask", "player_study_mask_edit_tip", "player_study_mask_reset", "player_study_mask_done", "player_study_mask_toast_on", "player_study_mask_toast_off", "player_study_mask_toast_saved", "player_study_mask_toast_reset"}) {
                assertTrue(path + " missing " + key, s.contains("name=\"" + key + "\""));
            }
        }
    }

    @Test public void everyVideoLayoutVariantHasExoHost() throws Exception {
        for (String dir : LAYOUT_DIRS) {
            String xml = source("app/src/mobile/res/" + dir + "/activity_video.xml");
            assertTrue(dir + " missing @+id/exo", xml.contains("@+id/exo"));
            assertTrue(dir + " missing @+id/video", xml.contains("@+id/video\""));
        }
    }

    private static String source(String path) throws Exception {
        return Files.readString(path(path));
    }

    private static Path path(String path) {
        return Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path);
    }
}
