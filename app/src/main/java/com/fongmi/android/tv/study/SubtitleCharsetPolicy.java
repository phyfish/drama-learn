package com.fongmi.android.tv.study;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 外挂字幕字节流编码识别与回退解码（纯 Java，无 Android 依赖）。
 * 仅在调用方显式开启 legacyCharsetFallback 时由 SubtitleReader 调用：
 * 解码顺序 UTF-8 BOM → UTF-16LE/BE BOM → 无 BOM UTF-16 NUL 分布启发 → 严格 UTF-8
 * → XML 声明编码 → GB18030（GBK/GB2312 超集）严格解码。全程 REPORT 不替换坏字节，
 * 避免把损坏二进制静默吞成乱码；解码后的行数/条数/TTML 安全校验仍由 SubtitleReader 统一执行。
 */
public final class SubtitleCharsetPolicy {

    private static final Charset GB18030 = Charset.forName("GB18030");
    private static final Pattern XML_ENCODING = Pattern.compile("encoding\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    private SubtitleCharsetPolicy() {
    }

    public static String decode(byte[] bytes) throws CharacterCodingException {
        if (bytes == null || bytes.length == 0) throw fail();
        int len = bytes.length;

        if (len >= 3 && (bytes[0] & 0xff) == 0xef && (bytes[1] & 0xff) == 0xbb && (bytes[2] & 0xff) == 0xbf) {
            try {
                return stripBom(decodeRange(bytes, 3, len - 3, StandardCharsets.UTF_8));
            } catch (CharacterCodingException ignored) {
            }
        }

        boolean bomBe = len >= 2 && (bytes[0] & 0xff) == 0xfe && (bytes[1] & 0xff) == 0xff;
        boolean bomLe = len >= 2 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xfe;
        if (bomBe || bomLe) {
            Charset cs = bomBe ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_16LE;
            try {
                return stripBom(decodeRange(bytes, 2, len - 2, cs));
            } catch (CharacterCodingException ignored) {
            }
        }

        Charset noBomUtf16 = detectNoBomUtf16(bytes);
        if (noBomUtf16 != null) {
            try {
                String text = stripBom(decodeRange(bytes, 0, len, noBomUtf16));
                if (text.indexOf(0) < 0) return text;
            } catch (CharacterCodingException ignored) {
            }
        }

        try {
            return stripBom(decodeRange(bytes, 0, len, StandardCharsets.UTF_8));
        } catch (CharacterCodingException ignored) {
        }

        Charset declared = declaredXmlCharset(bytes);
        if (declared != null) {
            try {
                String text = stripBom(decodeRange(bytes, 0, len, declared));
                if (text.indexOf(0) < 0) return text;
            } catch (CharacterCodingException ignored) {
            }
        }

        String fallback = decodeRange(bytes, 0, len, GB18030);
        if (fallback.indexOf(0) >= 0) throw fail();
        return stripBom(fallback);
    }

    /** 采样前 4000 字节（至少 40 字节）：NUL 占比 >= 25% 且明显集中在奇数位或偶数位时判定为无 BOM UTF-16。 */
    private static Charset detectNoBomUtf16(byte[] bytes) {
        int sample = Math.min(bytes.length, 4000);
        if (sample < 40) return null;
        int even = 0;
        int odd = 0;
        for (int i = 0; i < sample; i++) {
            if (bytes[i] == 0) {
                if ((i & 1) == 0) even++;
                else odd++;
            }
        }
        int total = even + odd;
        if (total * 4 < sample) return null;
        if (odd > even * 4) return StandardCharsets.UTF_16LE;
        if (even > odd * 4) return StandardCharsets.UTF_16BE;
        return null;
    }

    private static Charset declaredXmlCharset(byte[] bytes) {
        int headLen = Math.min(bytes.length, 256);
        StringBuilder head = new StringBuilder(headLen);
        for (int i = 0; i < headLen; i++) {
            int b = bytes[i] & 0xff;
            if (b == 0) return null;
            head.append((char) b);
        }
        int start = head.indexOf("<?xml");
        if (start < 0) return null;
        int end = head.indexOf("?>", start);
        if (end < 0) return null;
        Matcher m = XML_ENCODING.matcher(head.substring(start, end));
        if (!m.find()) return null;
        String name = m.group(1).trim();
        if (name.isEmpty()) return null;
        try {
            if (!Charset.isSupported(name)) return null;
            Charset cs = Charset.forName(name);
            if (cs.equals(StandardCharsets.UTF_8) || cs.equals(StandardCharsets.UTF_16)
                    || cs.equals(StandardCharsets.UTF_16LE) || cs.equals(StandardCharsets.UTF_16BE)) {
                return null;
            }
            return cs;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String decodeRange(byte[] bytes, int offset, int length, Charset charset) throws CharacterCodingException {
        return charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, length))
                .toString();
    }

    private static String stripBom(String text) {
        return text != null && text.startsWith("\ufeff") ? text.substring(1) : text;
    }

    private static CharacterCodingException fail() {
        return new CharacterCodingException();
    }
}
