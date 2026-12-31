package com.fongmi.android.tv.player.subtitle;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 字幕列表/学习读取器的文本格式归一化与内容识别（纯 Java，无 Android/Media3 类加载依赖）。
 * 只覆盖播放器 Media3 解析器原生支持且自带动画时间轴的 4 类文本格式：SRT、ASS/SSA、WebVTT、TTML。
 * 冷门格式（MicroDVD/SAMI 等）、容器内样本格式（tx3g/mp4-vtt）和图形字幕（PGS/VobSub/DVB）不在此列。
 */
public final class SubtitleTextFormatPolicy {
    public static final String MIME_SRT = "application/x-subrip";
    public static final String MIME_SSA = "text/x-ssa";
    public static final String MIME_VTT = "text/vtt";
    public static final String MIME_TTML = "application/ttml+xml";

    private SubtitleTextFormatPolicy() {
    }

    public static boolean isCanonicalMime(String mime) {
        return MIME_SRT.equals(mime) || MIME_SSA.equals(mime)
                || MIME_VTT.equals(mime) || MIME_TTML.equals(mime);
    }

    /** 把常见别名/带参数 MIME（如 application/x-srt、text/webvtt、application/x-subrip; charset=utf-8）归一化为 Media3 规范 MIME。 */
    public static String canonicalMime(String rawMime, String uriString) {
        String norm = normalizeMimeToken(rawMime);
        if (norm == null) return extensionMime(uriString);
        switch (norm) {
            case MIME_SRT:
            case "application/x-srt":
            case "application/srt":
            case "text/srt":
            case "text/x-srt":
            case "text/x-subrip":
                return MIME_SRT;
            case MIME_SSA:
            case "text/x-ass":
            case "application/x-ssa":
            case "application/x-ass":
            case "application/ass":
            case "text/ass":
                return MIME_SSA;
            case MIME_VTT:
            case "text/webvtt":
            case "application/vtt":
            case "application/webvtt":
                return MIME_VTT;
            case MIME_TTML:
            case "application/ttml":
            case "application/x-ttml":
                return MIME_TTML;
            case "application/xml":
            case "text/xml":
                return MIME_TTML.equals(extensionMime(uriString)) ? MIME_TTML : null;
            case "application/octet-stream":
            case "binary/octet-stream":
            case "text/plain":
                return extensionMime(uriString);
            default:
                return null;
        }
    }

    public static String extensionMime(String uriString) {
        String ext = extensionOf(uriString);
        switch (ext) {
            case ".srt":
                return MIME_SRT;
            case ".ass":
            case ".ssa":
                return MIME_SSA;
            case ".vtt":
                return MIME_VTT;
            case ".ttml":
            case ".xml":
            case ".dfxp":
                return MIME_TTML;
            default:
                return null;
        }
    }

    /** 强内容特征识别：TTML 根标签、WEBVTT 文件头、ASS/SSA Dialogue 事件行；识别不出返回 null。 */
    public static String sniffMime(String text) {
        if (text == null || text.isEmpty()) return null;
        String head = stripProlog(text);
        if (head.startsWith("<tt")) {
            int n = head.length();
            if (n == 3) return MIME_TTML;
            char c = head.charAt(3);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '>' || c == ':') return MIME_TTML;
        }
        if (head.startsWith("WEBVTT")) {
            if (head.length() == 6) return MIME_VTT;
            char c = head.charAt(6);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') return MIME_VTT;
        }
        if (hasAssDialogue(text)) return MIME_SSA;
        return null;
    }

    /**
     * 候选规范 MIME 列表（按可信度排序、去重，最多 4 项）：
     * 内容强特征 > 归一化声明 MIME > URL 扩展名 MIME > 含 --> 时的 SRT > 其余规范格式兜底。
     */
    public static List<String> candidates(String declaredMime, String uriString, String text) {
        Set<String> ordered = new LinkedHashSet<>();
        String sniffed = sniffMime(text);
        if (sniffed != null) ordered.add(sniffed);
        String canonical = canonicalMime(declaredMime, uriString);
        if (canonical != null) ordered.add(canonical);
        String byExt = extensionMime(uriString);
        if (byExt != null) ordered.add(byExt);
        if (text != null && text.contains("-->")) ordered.add(MIME_SRT);
        ordered.add(MIME_SRT);
        ordered.add(MIME_SSA);
        ordered.add(MIME_VTT);
        ordered.add(MIME_TTML);
        return new ArrayList<>(ordered);
    }

    private static String normalizeMimeToken(String rawMime) {
        if (rawMime == null) return null;
        String value = rawMime.trim();
        if (value.isEmpty()) return null;
        int semi = value.indexOf(';');
        if (semi >= 0) value = value.substring(0, semi).trim();
        return value.isEmpty() ? null : value.toLowerCase(Locale.ROOT);
    }

    private static String extensionOf(String uriString) {
        if (uriString == null || uriString.isEmpty()) return "";
        String path = uriString.trim();
        int end = path.length();
        int q = path.indexOf('?');
        if (q >= 0 && q < end) end = q;
        int h = path.indexOf('#');
        if (h >= 0 && h < end) end = h;
        path = path.substring(0, end);
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        int dot = path.lastIndexOf('.');
        if (dot <= slash || dot < 0) return "";
        return path.substring(dot).toLowerCase(Locale.ROOT);
    }

    private static String stripProlog(String text) {
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '\ufeff' || Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '<' && i + 1 < n && text.charAt(i + 1) == '?') {
                int close = text.indexOf("?>", i + 2);
                if (close < 0) break;
                i = close + 2;
                continue;
            }
            if (c == '<' && text.startsWith("<!--", i)) {
                int close = text.indexOf("-->", i + 4);
                if (close < 0) break;
                i = close + 3;
                continue;
            }
            break;
        }
        return text.substring(Math.min(i, n));
    }

    /** 只认行首 `Dialogue:` 后紧跟空白+数字+逗号（或 SSA v4 的 `Marked=`），避免把台词文本里的普通对话误判成 ASS。 */
    private static boolean hasAssDialogue(String text) {
        int i = 0;
        int n = text.length();
        while (i < n) {
            while (i < n && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) i++;
            if (i + 9 <= n && text.startsWith("Dialogue:", i)) {
                int j = i + 9;
                while (j < n && (text.charAt(j) == ' ' || text.charAt(j) == '\t')) j++;
                if (text.startsWith("Marked=", j)) return true;
                int digits = 0;
                while (j < n && Character.isDigit(text.charAt(j)) && digits < 6) {
                    j++;
                    digits++;
                }
                if (digits > 0 && j < n && text.charAt(j) == ',') return true;
            }
            int nl = text.indexOf('\n', i);
            if (nl < 0) break;
            i = nl + 1;
        }
        return false;
    }
}
