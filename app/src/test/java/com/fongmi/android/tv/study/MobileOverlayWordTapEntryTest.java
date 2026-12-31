package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 播放画面字幕直接点词查词：移动端接线、生命周期与混淆保活规则的源码回归。 */
public class MobileOverlayWordTapEntryTest {

    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";
    private static final String HELPER = "app/src/mobile/java/com/fongmi/android/tv/ui/custom/SubtitleWordTapHelper.java";
    private static final String POLICY = "app/src/main/java/com/fongmi/android/tv/study/OverlayWordPolicy.java";

    @Test public void helperReadsLiveLayoutAndGuardsStaleCues() throws Exception {
        String helper = source(HELPER);
        // 只在激活 cue 范围内检查 painter，避免 painters 缓存列表残留旧字幕
        assertTrue(helper.contains("Math.min(painters.size(), activeCues.size())"));
        assertTrue(helper.contains("activeCuesField"));
        assertTrue(helper.contains("cue.bitmap != null || TextUtils.isEmpty(cue.text)"));
        assertTrue(helper.contains("layout.getText().toString().contentEquals(cue.text)"));
        // 用真实 StaticLayout 的行坐标与主水平坐标做词命中
        assertTrue(helper.contains("layout.getLineForVertical((int) ry)"));
        assertTrue(helper.contains("layout.getPrimaryHorizontal(lineStart + offset)"));
        assertTrue(helper.contains("OverlayWordPolicy.findWordAtX("));
        // 只观察手势，区分短点与拖动 / 长按 / 多指
        assertTrue(helper.contains("ViewConfiguration.get(context)"));
        assertTrue(helper.contains("getScaledTouchSlop()"));
        assertTrue(helper.contains("getLongPressTimeout()"));
        assertTrue(helper.contains("MotionEvent.ACTION_POINTER_DOWN"));
        assertTrue(helper.contains("MotionEvent.ACTION_CANCEL"));
    }

    @Test public void videoActivityHooksBothTouchPathsAndPausesForCard() throws Exception {
        String video = source(VIDEO);
        assertTrue(video.contains("import com.fongmi.android.tv.ui.custom.SubtitleWordTapHelper;"));
        assertTrue(video.contains("mOverlayWordTap = new SubtitleWordTapHelper(this);"));
        // 点词只在画面容器 mBinding.video 触摸路径触发；控制栏根节点（含按钮间隙）完全不进入点词查词
        assertTrue(video.contains("if (handleOverlayWordTap(view, event, true)) return true;"));
        assertFalse(video.contains("if (handleOverlayWordTap(view, event, false)) return true;"));
        assertTrue(video.contains("return mKeyDown.onTouchEvent(event);\n    }"));
        // 与播放器按钮/控制栏不冲突：收集顶部栏/底部栏/中央播放控制/右侧 dock/动作栏/遮挡板栏与所有可点子控件排除矩形
        assertTrue(video.contains("List<float[]> exclusions = (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP)"));
        assertTrue(video.contains("? collectOverlayWordExclusions() : null;"));
        assertTrue(video.contains("isOverlayWordLookupEnabled(), exclusions, this::showOverlayWordCard)"));
        assertTrue(video.contains("addExclusionRect(mBinding.control.top, margin, zones);"));
        assertTrue(video.contains("addExclusionRect(mBinding.control.bottom, margin, zones);"));
        assertTrue(video.contains("addExclusionRect(mBinding.control.center, margin, zones);"));
        assertTrue(video.contains("collectClickableExclusions(mBinding.video, margin, zones);"));
        assertTrue(video.contains("view.isClickable() || view.isLongClickable()"));
        // Helper 支持排除区参数并在 DOWN/UP 双重拦截
        String helperSrc = source(HELPER);
        assertTrue(helperSrc.contains("OverlayWordPolicy.isInsideExclusion(downRawX, downRawY, exclusionZones)"));
        assertTrue(helperSrc.contains("!OverlayWordPolicy.isInsideExclusion(upX, upY, exclusionZones)"));
        // 命中时补发 CANCEL，避免稍后触发 onSingleTapConfirmed 切控制栏
        assertTrue(video.contains("cancel.setAction(MotionEvent.ACTION_CANCEL)"));
        assertTrue(video.contains("cancelSwitch.setAction(MotionEvent.ACTION_CANCEL)"));
        assertTrue(video.contains("mKeyDown.onTouchEvent(cancel)"));
        // 锁定、画中画、遮挡板编辑态与词卡已打开时不启用；光碟菜单激活时不弹词卡
        assertTrue(video.contains("if (isLock() || isInPictureInPictureMode() || mMaskEditing) return false;"));
        assertTrue(video.contains("mpv.isDiscMenuActive()"));
        // 弹词卡暂停、关闭后按原状态恢复，失败兜底恢复
        assertTrue(video.contains("private boolean showOverlayWordCard(@NonNull String word)"));
        assertTrue(video.contains("final boolean resume = p != null && p.isPlaying();"));
        assertTrue(video.contains("if (resume) p.pause();"));
        assertTrue(video.contains("WordLookupBridge.show(this, word, onDismiss, mLastOverlayTapX, mLastOverlayTapY)"));
        assertTrue(video.contains("if (resume && current != null && !isFinishing() && !isDestroyed()) current.play();"));
        // 生命周期清理
        assertTrue(video.contains("releaseOverlayWordTap();"));
        assertTrue(video.contains("if (mOverlayWordTap != null) mOverlayWordTap.reset();"));
    }

    @Test public void proguardKeepsReflectedMedia3FieldsAndTvUnchanged() throws Exception {
        String proguard = source("app/proguard-rules.pro");
        assertTrue(proguard.contains("-keepclassmembers class androidx.media3.ui.CanvasSubtitleOutput"));
        assertTrue(proguard.contains("-keepclassmembers class androidx.media3.ui.SubtitlePainter"));
        assertTrue(proguard.contains("android.text.StaticLayout textLayout;"));
        assertTrue(proguard.contains("int textLeft;"));
        assertTrue(proguard.contains("int textTop;"));

        // 数据层在 main 源集；leanback 源集已移除，点词 Helper 只在手机端接线
        String policy = source(POLICY);
        assertFalse(policy.contains("android.view."));
        assertFalse(policy.contains("androidx.media3"));
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    private static String source(String path) throws Exception {
        Path p = Path.of(path);
        if (!Files.exists(p)) p = Path.of(path.replaceFirst("^app/", ""));
        if (!Files.exists(p)) p = Path.of("..").resolve(path).normalize();
        return Files.readString(p);
    }
}
