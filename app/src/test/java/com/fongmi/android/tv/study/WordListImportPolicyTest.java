package com.fongmi.android.tv.study;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class WordListImportPolicyTest {

    @BeforeClass
    public static void load() throws Exception {
        Path dir = Path.of("app/src/main/assets/study");
        if (!Files.isDirectory(dir)) dir = Path.of("src/main/assets/study");
        try (var a = Files.newInputStream(dir.resolve("offline_dict.tsv"));
             var b = Files.newInputStream(dir.resolve("level_tags.tsv"));
             var c = Files.newInputStream(dir.resolve("lexicon.txt"));
             var d = Files.newInputStream(dir.resolve("lemma_irregular.tsv"))) {
            StudyData.loadFrom(a, b, c, d);
        }
    }

    @Test public void parsesCet6BracketFormatAndMergesDuplicates() {
        String text = "\uFEFF# comment skipped\n"
                + "word phonetic meaning header skipped\n"
                + "1. abandon [əˈbændən] v. 1. 抛弃，放弃 2. 离弃\n"
                + "abnormal [æbˈnɔːməl] adj. 不正常的\n"
                + "abandon [əˈbændən] n. 放弃，抛弃（名词义）\n"
                + "co-operate [kəʊˈɒpəreɪt] vt.&vi. 合作\n";
        WordListImportPolicy.Parsed p = WordListImportPolicy.parse(text, "CET6");
        assertEquals(3, p.entries.size());
        assertEquals(1, p.merged);
        assertEquals(2, p.skipped); // # 注释与表头行
        assertEquals("abandon", p.entries.get(0).word);
        assertEquals("əˈbændən", p.entries.get(0).phonetic);
        assertEquals("v.", p.entries.get(0).pos);
        assertTrue(p.entries.get(0).meaning.contains("抛弃") && p.entries.get(0).meaning.contains("（名词义）"));
        assertEquals("CET6", p.entries.get(0).tags.get(0));
        assertEquals("v.", p.entries.get(2).pos);
    }

    @Test public void parsesTabFormatUnbracketedPhoneticAndCombos() {
        String tab = "1. hypocrisy\t n. 伪善\n"
                + "adapt\tvt. 使适应 vi. 适应\n"
                + "n/v 样例\t v. 测试\n";
        // 最后一行不属于 tab，单独测
        WordListImportPolicy.Parsed p = WordListImportPolicy.parse(tab, "");
        assertEquals(2, p.entries.size());
        assertEquals(1, p.skipped);
        assertEquals("hypocrisy", p.entries.get(0).word);
        assertEquals("n.", p.entries.get(0).pos);
        assertEquals("伪善", p.entries.get(0).meaning);

        WordListImportPolicy.Parsed un = WordListImportPolicy.parse("serendipity ˌserənˈdɪpəti /n. 意外之喜", "TOEFL");
        assertEquals(1, un.entries.size());
        assertEquals("serendipity", un.entries.get(0).word);
        assertEquals("ˌserənˈdɪpəti", un.entries.get(0).phonetic);
        assertEquals("n.", un.entries.get(0).pos);
        assertEquals("意外之喜", un.entries.get(0).meaning);
        assertEquals("TOEFL", un.entries.get(0).tags.get(0));

        WordListImportPolicy.Parsed combo = WordListImportPolicy.parse("sample [ˈsɑːmpl] n/v. 样本", null);
        assertEquals("n./v.", combo.entries.get(0).pos);
    }

    @Test public void enforcesCapAndSkipsNonWords() {
        StringBuilder sb = new StringBuilder();
        sb.append("123\n???\n");
        for (int i = 0; i < 20010; i++) {
            StringBuilder w = new StringBuilder();
            int n = i + 1;
            while (n > 0) { w.append((char) ('a' + (n % 26))); n /= 26; }
            sb.append(w.reverse()).append(" [ə] n. 释义").append(i).append('\n');
        }
        WordListImportPolicy.Parsed p = WordListImportPolicy.parse(sb.toString(), null);
        assertEquals(WordListImportPolicy.SET_IMPORT_MAX, p.entries.size());
        assertTrue(p.skipped >= 2);
    }

    @Test public void decodesUtf8BomUtf16AndGbk() throws Exception {
        String raw = "abandon [ə] n. 放弃\napple [æ] n. 苹果\n";
        WordListImportPolicy.Decoded utf8 = WordListImportPolicy.decode(raw.getBytes(StandardCharsets.UTF_8));
        assertEquals("UTF-8", utf8.encoding);
        assertEquals(raw, utf8.text);

        byte[] bom = new byte[raw.getBytes(StandardCharsets.UTF_8).length + 3];
        bom[0] = (byte) 0xEF; bom[1] = (byte) 0xBB; bom[2] = (byte) 0xBF;
        System.arraycopy(raw.getBytes(StandardCharsets.UTF_8), 0, bom, 3, raw.getBytes(StandardCharsets.UTF_8).length);
        WordListImportPolicy.Decoded withBom = WordListImportPolicy.decode(bom);
        assertEquals("UTF-8 (BOM)", withBom.encoding);
        assertEquals(raw, withBom.text);

        byte[] utf16 = raw.getBytes(StandardCharsets.UTF_16LE);
        byte[] bom16 = new byte[utf16.length + 2];
        bom16[0] = (byte) 0xFF; bom16[1] = (byte) 0xFE;
        System.arraycopy(utf16, 0, bom16, 2, utf16.length);
        assertEquals("UTF-16 LE", WordListImportPolicy.decode(bom16).encoding);
        assertEquals("UTF-16 LE", WordListImportPolicy.decode(utf16).encoding);

        byte[] gbk = "abandon\tv. 放弃\napple\tn. 苹果\n".getBytes(CharsetForTest.GB18030);
        WordListImportPolicy.Decoded dec = WordListImportPolicy.decode(gbk);
        assertEquals("GB18030", dec.encoding);
        WordListImportPolicy.Parsed parsed = WordListImportPolicy.parse(dec.text, WordListImportPolicy.inferLevelTag("CET6_edited.txt"));
        assertEquals(2, parsed.entries.size());
        assertTrue(parsed.entries.get(0).meaning.contains("放弃"));

        assertEquals("CET6", WordListImportPolicy.inferLevelTag("CET6_edited.txt"));
        assertEquals("CET4", WordListImportPolicy.inferLevelTag("cet-4 词表.txt"));
        assertEquals("KAOYAN", WordListImportPolicy.inferLevelTag("考研乱序.txt"));
        assertEquals("GRE", WordListImportPolicy.inferLevelTag("gre_core.txt"));
        assertEquals("", WordListImportPolicy.inferLevelTag("agreement.txt"));
        assertEquals("六级 乱序", WordListImportPolicy.baseNameFromFileName("六级_乱序.txt", "导入词表"));

        // readCapped 超限保护
        byte[] big = new byte[WordListImportPolicy.MAX_FILE_BYTES + 500];
        assertEquals(WordListImportPolicy.MAX_FILE_BYTES + 1,
                WordListImportPolicy.readCapped(new ByteArrayInputStream(big)).length);
    }

    private static final class CharsetForTest {
        static final java.nio.charset.Charset GB18030 = java.nio.charset.Charset.forName("GB18030");
    }
}
