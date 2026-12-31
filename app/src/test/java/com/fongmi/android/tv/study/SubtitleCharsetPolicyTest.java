package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class SubtitleCharsetPolicyTest {

    private static final String SRT = "1\n00:00:01,250 --> 00:00:02,500\nHello 世界\n";
    private static final String SRT_BODY = "00:00:01,250 --> 00:00:02,500\nHello 世界\n";

    @Test
    public void decodesGbkAndGb2312AndGb18030ToChinese() throws Exception {
        for (String csName : new String[]{"GBK", "GB2312", "GB18030"}) {
            byte[] bytes = SRT.getBytes(Charset.forName(csName));
            assertEquals(SRT, SubtitleCharsetPolicy.decode(bytes));
        }
    }

    @Test
    public void keepsUtf8AndUtf16BomPathsExact() throws Exception {
        assertEquals(SRT, SubtitleCharsetPolicy.decode(SRT.getBytes(StandardCharsets.UTF_8)));
        byte[] utf8Body = SRT.getBytes(StandardCharsets.UTF_8);
        byte[] utf8Bom = new byte[3 + utf8Body.length];
        utf8Bom[0] = (byte) 0xef;
        utf8Bom[1] = (byte) 0xbb;
        utf8Bom[2] = (byte) 0xbf;
        System.arraycopy(utf8Body, 0, utf8Bom, 3, utf8Body.length);
        assertEquals(SRT, SubtitleCharsetPolicy.decode(utf8Bom));

        byte[] le = withBom(SRT.getBytes(StandardCharsets.UTF_16LE), 0xff, 0xfe);
        byte[] be = withBom(SRT.getBytes(StandardCharsets.UTF_16BE), 0xfe, 0xff);
        assertEquals(SRT, SubtitleCharsetPolicy.decode(le));
        assertEquals(SRT, SubtitleCharsetPolicy.decode(be));
    }

    @Test
    public void detectsNoBomUtf16LeAndBeByNulDistribution() throws Exception {
        assertEquals(SRT_BODY, SubtitleCharsetPolicy.decode(SRT_BODY.getBytes(StandardCharsets.UTF_16LE)));
        assertEquals(SRT_BODY, SubtitleCharsetPolicy.decode(SRT_BODY.getBytes(StandardCharsets.UTF_16BE)));
    }

    @Test
    public void usesXmlDeclaredCharsetBeforeGb18030Fallback() throws Exception {
        String ttml = "<?xml version=\"1.0\" encoding=\"GB2312\"?><tt><body><div>"
                + "<p begin=\"1.25s\" end=\"2.5s\">你好世界</p></div></body></tt>";
        assertEquals(ttml, SubtitleCharsetPolicy.decode(ttml.getBytes(Charset.forName("GB2312"))));
    }

    @Test
    public void rejectsTruncatedGb18030AndNulBinaryInsteadOfReplacement() {
        assertThrows(CharacterCodingException.class, () -> SubtitleCharsetPolicy.decode(null));
        assertThrows(CharacterCodingException.class, () -> SubtitleCharsetPolicy.decode(new byte[0]));
        // 0x81 0x30 是 GB18030 四字节序列的前两字节，缺后两字节严格解码必须失败
        assertThrows(CharacterCodingException.class,
                () -> SubtitleCharsetPolicy.decode(new byte[]{(byte) 0x81, 0x30}));
        assertThrows(CharacterCodingException.class,
                () -> SubtitleCharsetPolicy.decode(new byte[]{'a', 0x00, 'b', (byte) 0xc3}));
    }

    private static byte[] withBom(byte[] body, int b0, int b1) {
        byte[] out = new byte[body.length + 2];
        out[0] = (byte) b0;
        out[1] = (byte) b1;
        System.arraycopy(body, 0, out, 2, body.length);
        return out;
    }
}
