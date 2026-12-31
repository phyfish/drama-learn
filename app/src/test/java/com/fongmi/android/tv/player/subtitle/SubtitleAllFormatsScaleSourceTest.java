package com.fongmi.android.tv.player.subtitle;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 字幕「任何格式都可以放大」各渲染路径统一接线源码回归。 */
public class SubtitleAllFormatsScaleSourceTest {

    private static final String DIR = "app/src/main/java/com/fongmi/android/tv/";

    @Test public void subtitleDialogAppliesToEnginePrimaryAndSecondaryTogether() throws Exception {
        String src = source(DIR + "ui/dialog/SubtitleDialog.java");
        assertTrue(src.contains("player.setSubtitleStyle(textSize, position);"));
        assertTrue(src.contains("SubtitleViewStyle.apply(subtitleView, textSize, position, true);"));
        assertTrue(src.contains("secondary.applyStyle();"));
        assertTrue(src.contains("PlayerSetting.putSubtitleTextSize(textSize);"));
        assertTrue(src.contains("PlayerSetting.putSubtitlePosition(position);"));
        // 不再使用 native/非 native 分裂分支，也不再单独用不更新位图缩放的 setFractionalTextSize
        assertFalse(src.contains("isNativeSubtitleStyle()"));
        assertFalse(src.contains("setFractionalTextSize"));
    }

    @Test public void subtitleViewStyleSyncsBitmapSizeScaleViaAddTextSizeAndStripsEmbeddedFontSize() throws Exception {
        String helper = source(DIR + "player/subtitle/SubtitleViewStyle.java");
        // 位图缩放 bitmapSizeScale 只在 addTextSize/subTextSize 中更新，这里用差值同步
        assertTrue(helper.contains("view.setApplyEmbeddedFontSizes(false);"));
        assertTrue(helper.contains("float delta = target - current;"));
        assertTrue(helper.contains("view.addTextSize(delta);"));
        assertTrue(helper.contains("view.setBottomPosition(SubtitleScalePolicy.clampPosition(bottomPosition));"));
    }

    @Test public void assExoMpvSecondaryAndLivePathsAllHonourSharedScale() throws Exception {
        String exo = source(DIR + "player/engine/ExoPlayerEngine.java");
        assertTrue(exo.contains("SubtitleScalePolicy.scaleForTextSize(textSize)"));

        String secondary = source(DIR + "player/exo/subtitle/ExoSubtitleSession.java");
        assertTrue(secondary.contains("SubtitleViewStyle.applySize(view, PlayerSetting.getSubtitleTextSize())"));
        assertTrue(secondary.contains("public void applyStyle()"));

        String util = source(DIR + "player/exo/ExoUtil.java");
        assertTrue(util.contains("SubtitleViewStyle.apply(view.getSubtitleView()"));

        String manager = source(DIR + "player/PlayerManager.java");
        assertTrue(manager.contains("if (subtitles != null) subtitles.applyStyle();"));

        String live = source(DIR + "ui/custom/LiveSubtitleOverlay.java");
        assertTrue(live.contains("SubtitleViewStyle.applySize(target, PlayerSetting.getSubtitleTextSize())"));
    }

    private static String source(String path) throws Exception {
        Path p = Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path);
        return Files.readString(p);
    }
}
