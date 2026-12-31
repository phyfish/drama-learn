package com.fongmi.android.tv.study;

import java.util.Locale;

/**
 * 单词朗读纯策略：朗读文本清洗、英语 Locale 回退顺序与系统 TTS 语言可用性判定（不依赖 Android View，便于 JVM 单测）。
 */
public final class WordSpeechPolicy {

    private WordSpeechPolicy() {
    }

    /** 与网页 speakWord 一致：弯引号转直引号、去首尾空白并压缩连续空白。 */
    public static String sanitizeForSpeech(String raw) {
        if (raw == null) return "";
        String s = raw.replace('\u2019', '\'').replace('\u00A0', ' ').trim();
        return s.replaceAll("\\s+", " ");
    }

    /** 优先美式 en-US（对齐网页 u.lang = 'en-US'），再回退英式 en-GB 与通用英语 en。 */
    public static Locale[] localeCandidates() {
        return new Locale[]{
                Locale.forLanguageTag("en-US"),
                Locale.forLanguageTag("en-GB"),
                Locale.forLanguageTag("en"),
        };
    }

    /** Android TextToSpeech.LANG_AVAILABLE=0 / COUNTRY=2 / COUNTRY_VAR=3 均可用；MISSING_DATA=-1 与 NOT_SUPPORTED=-2 不可用。 */
    public static boolean isLanguageUsable(int ttsSetLanguageResult) {
        return ttsSetLanguageResult >= 0;
    }

    /**
     * 清洗在线词典返回的 phonetics[].audio 发音地址：支持 //cdn 形式补 https:，http 升级为 https 避免明文流量拦截；
     * 最终仅接受合法 https:// 地址，其他协议（file: / intent: 等）一律返回空串以便回退系统 TTS。
     */
    public static String normalizeAudioUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("//")) s = "https:" + s;
        else if (s.startsWith("http://")) s = "https://" + s.substring("http://".length());
        if (!s.startsWith("https://")) return "";
        String host = s.substring("https://".length());
        int slash = host.indexOf('/');
        String authority = slash >= 0 ? host.substring(0, slash) : host;
        return authority.trim().isEmpty() ? "" : s;
    }
}
