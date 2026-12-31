package com.fongmi.android.tv.player.subtitle;

import android.net.Uri;

import androidx.media3.common.MimeTypes;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.subtitle.SubtitleTimeline.Cue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

/** Robolectric：手机端扩展模式读取 MIME 别名、泛化 MIME、错标 MIME 的外挂文本字幕；默认路径保持严格。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = SubtitleExtendedFormatsReaderTest.TestApp.class)
public class SubtitleExtendedFormatsReaderTest {
    private static final Cue EXPECTED = new Cue(1250, 2500, "Hello\n世界");
    private static final String SRT = "1\n00:00:01,250 --> 00:00:02,500\nHello\n世界\n";
    private static final String ASS = "[Script Info]\nScriptType: v4.00+\n[Events]\n"
            + "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"
            + "Dialogue: 0,0:00:01.25,0:00:02.50,Default,,0,0,0,,Hello\\N世界\n";
    private static final String SSA_V4 = ASS.replace("4.00+", "4.00").replace("Layer", "Marked")
            .replace("Dialogue: 0", "Dialogue: Marked=0");
    private static final String VTT = "WEBVTT\n\n00:00:01.250 --> 00:00:02.500\nHello\n世界\n";
    private static final String TTML = "<?xml version='1.0' encoding='UTF-8'?><tt xmlns='http://www.w3.org/ns/ttml'><body><div>"
            + "<p begin='1.25s' end='2.5s'>Hello<br/>世界</p></div></body></tt>";

    public static class TestApp extends App {
        @Override public void onCreate() {}
    }

    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private final SubtitleReader reader = new SubtitleReader();

    @Test
    public void loadsAliasAndParameterizedMimeTypesOnlyInExtendedMode() throws Exception {
        for (String mime : List.of("application/x-srt", "text/srt", "application/x-subrip; charset=utf-8", "text/plain", "application/octet-stream")) {
            SubtitleSource source = namedFile("alias.srt", SRT.getBytes(UTF_8), mime);
            assertThrows(IOException.class, () -> reader.load(source, true));
            assertEquals(List.of(EXPECTED), reader.load(source, true, true));
        }
        for (String mime : List.of("application/x-ass", "application/x-ssa", "text/x-ass")) {
            SubtitleSource source = namedFile("alias.ass", ASS.getBytes(UTF_8), mime);
            assertEquals(List.of(EXPECTED), reader.load(source, true, true));
        }
        assertEquals(List.of(EXPECTED), reader.load(namedFile("alias.vtt", VTT.getBytes(UTF_8), "text/webvtt"), true, true));
        assertEquals(List.of(EXPECTED), reader.load(namedFile("alias.ttml", TTML.getBytes(UTF_8), "application/xml"), true, true));
        assertEquals(List.of(EXPECTED), reader.load(namedFile("alias.ttml", TTML.getBytes(UTF_8), "application/ttml"), true, true));
    }

    @Test
    public void fixesMislabeledAssAsSrtOnExternalTrackAndCaseExtensions() throws Exception {
        // 模拟 Sub.from 把 .ASS 标成 SRT（MPV 仍能播画面但 config.mimeType 错了）
        SubtitleSource mislabeledAss = namedFile("Movie.ASS", ASS.getBytes(Charset.forName("GBK")), MimeTypes.APPLICATION_SUBRIP);
        assertThrows(IOException.class, () -> reader.load(mislabeledAss, true));
        assertEquals(List.of(EXPECTED), reader.load(mislabeledAss, true, true));

        SubtitleSource mislabeledSsa = namedFile("Movie.SSA", SSA_V4.getBytes(UTF_8), MimeTypes.APPLICATION_SUBRIP);
        assertEquals(List.of(EXPECTED), reader.load(mislabeledSsa, true, true));

        SubtitleSource mislabeledVtt = namedFile("Movie.VTT", VTT.getBytes(UTF_8), MimeTypes.APPLICATION_SUBRIP);
        assertEquals(List.of(EXPECTED), reader.load(mislabeledVtt, true, true));
    }

    @Test
    public void rejectsNonSubtitleAndObscureFormatsEvenInExtendedMode() throws Exception {
        assertThrows(IOException.class, () -> reader.load(namedFile("note.txt", "只是一段普通的课程说明文字，没有任何时间轴。".getBytes(UTF_8), "text/plain"), true, true));
        assertThrows(IOException.class, () -> reader.load(namedFile("microdvd.sub", "{1}{50}Hello\n{60}{120}World\n".getBytes(UTF_8), MimeTypes.APPLICATION_SUBRIP), true, true));
        assertThrows(IOException.class, () -> reader.load(namedFile("bad.ttml", ("<!DOCTYPE tt><tt><body><p>bad</p></body></tt>").getBytes(UTF_8), "application/xml"), true, true));
    }

    private SubtitleSource namedFile(String name, byte[] bytes, String mime) throws IOException {
        int dot = name.lastIndexOf('.');
        String prefix = name.substring(0, dot) + "-";
        String suffix = name.substring(dot);
        File file = File.createTempFile(prefix, suffix, folder.getRoot());
        Files.write(file.toPath(), bytes);
        return new SubtitleSource(Uri.fromFile(file), mime, name);
    }
}
