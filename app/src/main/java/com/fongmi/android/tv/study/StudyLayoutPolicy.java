package com.fongmi.android.tv.study;

/**
 * 学习功能（生词本页面 / 查词卡片）在手机、平板与横竖屏下的尺寸策略。
 *
 * <p>只放纯函数，不依赖 Android 类，便于在 JVM 单测里直接覆盖：
 * 手机竖屏单列、手机横屏与平板竖屏双列、大平板横屏三列；横屏矮窗口收紧纵向间距；
 * 查词卡片在手机上最宽 420dp、平板上放宽到 480dp，高度上限按当前窗口高度计算。
 */
public final class StudyLayoutPolicy {

    private StudyLayoutPolicy() {
    }

    /** 网页 ls-study-open 横屏字幕布局的视频区宽度比例（70.7%），右侧字幕栏占剩余约 29.3%。 */
    public static final float LAND_STUDY_VIDEO_RATIO = 0.707f;

    /** 手机版横屏字幕栏默认宽度比例（38%），可拖动在 30%～50% 之间调整并记忆。 */
    public static final float DEFAULT_MOBILE_LAND_PANEL_RATIO = 0.38f;
    public static final float MIN_LAND_PANEL_RATIO = 0.30f;
    public static final float MAX_LAND_PANEL_RATIO = 0.50f;

    /** 把外部传入（含持久化值）的字幕栏比例夹到合法范围；非法值回退默认 38%。 */
    public static float clampLandStudyPanelRatio(float ratio) {
        if (Float.isNaN(ratio) || Float.isInfinite(ratio)) return DEFAULT_MOBILE_LAND_PANEL_RATIO;
        return Math.max(MIN_LAND_PANEL_RATIO, Math.min(MAX_LAND_PANEL_RATIO, ratio));
    }

    public static int landStudyVideoWidthPx(int totalWidthPx) {
        if (totalWidthPx <= 1) return Math.max(0, totalWidthPx);
        int w = Math.round(totalWidthPx * LAND_STUDY_VIDEO_RATIO);
        return Math.max(1, Math.min(totalWidthPx - 1, w));
    }

    /** 被动重载：按指定字幕栏比例（0～1）计算视频区宽度；原无参行为不变。 */
    public static int landStudyVideoWidthPx(int totalWidthPx, float panelRatio) {
        if (panelRatio <= 0f || panelRatio >= 1f) return landStudyVideoWidthPx(totalWidthPx);
        if (totalWidthPx <= 1) return Math.max(0, totalWidthPx);
        int w = Math.round(totalWidthPx * (1f - panelRatio));
        return Math.max(1, Math.min(totalWidthPx - 1, w));
    }

    public static int landStudyPanelWidthPx(int totalWidthPx) {
        if (totalWidthPx <= 1) return 0;
        return totalWidthPx - landStudyVideoWidthPx(totalWidthPx);
    }

    /** 被动重载：按指定字幕栏比例（0～1）计算字幕栏宽度；原无参行为不变。 */
    public static int landStudyPanelWidthPx(int totalWidthPx, float panelRatio) {
        if (totalWidthPx <= 1) return 0;
        return totalWidthPx - landStudyVideoWidthPx(totalWidthPx, panelRatio);
    }

    /** 横屏常驻字幕栏只在横屏全屏非短剧、非 PiP、未锁屏、非音频迷你模式下启用；默认关闭由调用方控制。 */
    public static boolean shouldUseLandStudySplit(boolean fullscreen, boolean landscape,
                                                 boolean shortDrama, boolean pip,
                                                 boolean locked, boolean audioMini) {
        return fullscreen && landscape && !shortDrama && !pip && !locked && !audioMini;
    }

    /** 生词本列表列数：按当前窗口宽度（dp）决定，手机竖屏 1 列，宽屏 2 列，大平板 3 列。 */
    public static int wordbookColumns(int widthDp) {
        if (widthDp >= 1000) return 3;
        if (widthDp >= 600) return 2;
        return 1;
    }

    /** 生词本页面左右内边距（dp）：随窗口宽度分档，平板不再贴着屏幕边。 */
    public static int wordbookPaddingDp(int widthDp) {
        if (widthDp >= 900) return 32;
        if (widthDp >= 600) return 24;
        return 14;
    }

    /** 矮窗口（手机横屏 / 分屏）下收紧顶部与列表的纵向间距，给列表留出可视高度。 */
    public static boolean compactHeight(int heightDp) {
        return heightDp < 480;
    }

    /** 查词卡片最大宽度（dp）：手机 420dp，平板 480dp。 */
    public static int wordCardMaxWidthDp(boolean pad) {
        return pad ? 480 : 420;
    }

    /** 查词卡片宽度（px）：窗口宽度的 92%，再受最大宽度限制。 */
    public static int wordCardWidthPx(int windowWidthPx, boolean pad, float density) {
        if (windowWidthPx <= 0) return 1;
        int cap = (int) (windowWidthPx * 0.92f);
        int max = (int) (wordCardMaxWidthDp(pad) * density + 0.5f);
        return Math.max(1, Math.min(cap, max));
    }

    /** 查词卡片高度上限（px）：窗口高度的 80%，同时留出上下边距且不低于 160dp。 */
    public static int wordCardMaxHeightPx(int windowHeightPx, float density) {
        if (windowHeightPx <= 0) return 1;
        int min = (int) (160 * density + 0.5f);
        int margin = (int) (16 * density + 0.5f);
        int limit = Math.max(1, windowHeightPx - margin);
        int target = Math.max(min, (int) (windowHeightPx * 0.8f));
        return Math.max(1, Math.min(target, limit));
    }
}
