package com.fongmi.android.tv.study;

/**
 * 「AB 片段单词」字幕行共享缓存的纯 Java 判定规则（无 Android 依赖，可直接跑 JVM 单测）。
 * 缓存 key 绑定当前播放标识与主/副外挂字幕 URI：切集或换字幕轨后旧缓存不被误用；
 * 内嵌字幕轨没有可离线读取的 SubtitleSource，此时 tag 为空串，不命中缓存。
 */
public final class AbCueCachePolicy {

    public static final String MIME_SRT = "application/x-subrip";
    public static final String MIME_SSA = "text/x-ssa";
    public static final String MIME_VTT = "text/vtt";
    public static final String MIME_TTML = "application/ttml+xml";

    private AbCueCachePolicy() {
    }

    public static boolean isSupportedMime(String mime) {
        if (mime == null) return false;
        return MIME_SRT.equals(mime) || MIME_SSA.equals(mime)
                || MIME_VTT.equals(mime) || MIME_TTML.equals(mime);
    }

    public static String sourceTag(String playbackId, String primaryUri, String secondaryUri) {
        String p = primaryUri == null ? "" : primaryUri.trim();
        String s = secondaryUri == null ? "" : secondaryUri.trim();
        if (p.isEmpty() && s.isEmpty()) return "";
        String id = playbackId == null ? "" : playbackId;
        return id + "|" + p + "|" + s;
    }

    public static boolean canUseCachedRows(boolean hasRows, String cachedTag, String currentTag) {
        if (!hasRows || currentTag == null || currentTag.isEmpty()) return false;
        return currentTag.equals(cachedTag);
    }
}
