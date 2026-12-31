package com.fongmi.android.tv.study;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * 遮挡板开关与位置存储（SharedPreferences；竖屏 / 横屏各自记住位置，与网页预览 maskRects 一致）。
 */
public final class MaskStore {

    public static final String PREFS = "webhtv_learn_mask_v1";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_PORTRAIT = "portrait";
    public static final String KEY_LANDSCAPE = "landscape";
    public static final String KEY_BLUR = "blur";
    public static final String KEY_OPACITY = "opacity";
    public static final String KEY_STYLE = "style";
    public static final String STYLE_BLUR = "blur";
    public static final String STYLE_FALLBACK = "fallback";
    public static final int DEFAULT_BLUR = 60;
    public static final int MAX_BLUR = 100;
    public static final int DEFAULT_OPACITY = 100;
    public static final int MAX_OPACITY = 100;

    /** 存储抽象：生产环境用 SharedPreferences，单测用内存实现。 */
    public interface KeyValueStore {
        String get(String key);
        void put(String key, String value);
    }

    private static volatile MaskStore shared;

    private final KeyValueStore store;

    public MaskStore(KeyValueStore store) {
        this.store = store;
    }

    public static MaskStore shared(Context context) {
        if (shared == null) {
            synchronized (MaskStore.class) {
                if (shared == null) {
                    Context app = context.getApplicationContext();
                    SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    shared = new MaskStore(new KeyValueStore() {
                        @Override
                        public String get(String key) {
                            return sp.getString(key, null);
                        }

                        @Override
                        public void put(String key, String value) {
                            sp.edit().putString(key, value).apply();
                        }
                    });
                }
            }
        }
        return shared;
    }

    public boolean isEnabled() {
        return "1".equals(store.get(KEY_ENABLED));
    }

    public void setEnabled(boolean enabled) {
        store.put(KEY_ENABLED, enabled ? "1" : "0");
    }

    /** 当前方向的比例矩形；无存储或格式损坏时回退默认值。 */
    public float[] rect(boolean landscape) {
        float[] parsed = parse(store.get(landscape ? KEY_LANDSCAPE : KEY_PORTRAIT));
        if (parsed != null && !isLegacyDefault(parsed, landscape)) return parsed;
        return MaskPolicy.defaults(landscape);
    }

    /** 旧版默认位置保存过时（例如点过重置），升级后自动迁移为底部横条，不影响用户自定义位置。 */
    private static boolean isLegacyDefault(float[] rect, boolean landscape) {
        float[] legacy = MaskPolicy.legacyDefaults(landscape);
        for (int i = 0; i < legacy.length; i++) {
            if (Math.abs(rect[i] - legacy[i]) > 0.0005f) return false;
        }
        return true;
    }

    public void saveRect(boolean landscape, float[] rect) {
        store.put(landscape ? KEY_LANDSCAPE : KEY_PORTRAIT, format(rect));
    }

    public void resetRect(boolean landscape) {
        store.put(landscape ? KEY_LANDSCAPE : KEY_PORTRAIT, format(MaskPolicy.defaults(landscape)));
    }

    /** 遮挡板背景模糊强度：0 关闭，100 最强。损坏或越界值回退默认值。 */
    public int blurLevel() {
        String raw = store.get(KEY_BLUR);
        if (raw == null) return DEFAULT_BLUR;
        try {
            int value = Integer.parseInt(raw.trim());
            return value < 0 || value > MAX_BLUR ? DEFAULT_BLUR : value;
        } catch (NumberFormatException ignored) {
            return DEFAULT_BLUR;
        }
    }

    public void setBlurLevel(int level) {
        store.put(KEY_BLUR, String.valueOf(Math.max(0, Math.min(MAX_BLUR, level))));
    }

    /** 遮挡带整体不透明度：0 完全透明，100 为当前默认的完整遮挡。损坏或越界值回退默认值。 */
    public int opacityLevel() {
        String raw = store.get(KEY_OPACITY);
        if (raw == null) return DEFAULT_OPACITY;
        try {
            int value = Integer.parseInt(raw.trim());
            return value < 0 || value > MAX_OPACITY ? DEFAULT_OPACITY : value;
        } catch (NumberFormatException ignored) {
            return DEFAULT_OPACITY;
        }
    }

    public void setOpacityLevel(int level) {
        store.put(KEY_OPACITY, String.valueOf(Math.max(0, Math.min(MAX_OPACITY, level))));
    }

    /** 遮挡方式：默认背景模糊（取帧失败自动兜底）；true 为强制使用不透明深灰实底兜底。 */
    public boolean useFallbackStyle() {
        return STYLE_FALLBACK.equals(store.get(KEY_STYLE));
    }

    public void setFallbackStyle(boolean fallback) {
        store.put(KEY_STYLE, fallback ? STYLE_FALLBACK : STYLE_BLUR);
    }

    public static String format(float[] r) {
        return String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", r[0], r[1], r[2], r[3]);
    }

    public static float[] parse(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String[] parts = raw.split(",");
        if (parts.length != 4) return null;
        try {
            float[] r = new float[4];
            for (int i = 0; i < 4; i++) {
                r[i] = Float.parseFloat(parts[i].trim());
                if (!Float.isFinite(r[i])) return null;
            }
            if (r[2] <= 0f || r[3] <= 0f || r[2] > 1f || r[3] > 1f) return null;
            return r;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
