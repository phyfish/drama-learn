package com.fongmi.android.tv.study;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * KyleBing/english-vocabulary 词表格式兼容：根目录 txt（word⇥词性. 释义）、
 * full_line_tsv（词性::中文¦多条，句子版带 us/uk 音标列）、json 与 full_line_jsonl。
 */
public class WordListImportKyleBingTest {

    @Test
    public void infersSatGmatAndChineseBookNamesFromFileNames() {
        assertEquals("SAT", WordListImportPolicy.inferLevelTag("7 SAT-乱序.txt"));
        assertEquals("SAT", WordListImportPolicy.inferLevelTag("7-SAT-顺序.json"));
        assertEquals("GMAT", WordListImportPolicy.inferLevelTag("full_line_tsv/simple/正序/GMAT.txt"));
        assertEquals("JUNIOR", WordListImportPolicy.inferLevelTag("1 初中-乱序.txt"));
        assertEquals("HIGH", WordListImportPolicy.inferLevelTag("2 高中-乱序.txt"));
        assertEquals("CET4", WordListImportPolicy.inferLevelTag("3 四级-乱序.txt"));
        assertEquals("CET6", WordListImportPolicy.inferLevelTag("4 六级-乱序.txt"));
        assertEquals("KAOYAN", WordListImportPolicy.inferLevelTag("5 考研-乱序.txt"));
        assertEquals("TOEFL", WordListImportPolicy.inferLevelTag("6 托福-乱序.txt"));
    }

    @Test
    public void parsesRootTxtTabFormatWithMultiWordClassAndAnnotations() {
        String txt = "boat\tn. 小船；轮船 v. 划船\n"
                + "party\tn. 政党，党派；聚会，派对；当事人 [复数 parties] v. 参加社交聚会 [ 过去式 partied 过去分词 partied 现在分词 partying ]\n"
                + "Tuesday\tn. 星期二\n";
        WordListImportPolicy.Parsed p = WordListImportPolicy.parse(txt, "JUNIOR");
        assertEquals(3, p.entries.size());
        assertEquals("boat", p.entries.get(0).word);
        assertEquals("n.", p.entries.get(0).pos);
        assertTrue(p.entries.get(0).meaning.startsWith("小船"));
        assertEquals("party", p.entries.get(1).word);
        assertEquals("JUNIOR", p.entries.get(0).tags.get(0));
        assertEquals("tuesday", p.entries.get(2).word);
    }

    @Test
    public void parsesKyleBingSimpleTsvTranslations() {
        String tsv = "ability\tv::能够¦n::能力\tinnovation ability::创新能力\n"
                + "talk\tv::说话；谈话¦n::交谈\t\n";
        WordListImportPolicy.Parsed p = WordListImportPolicy.parse(tsv, "CET4");
        assertEquals(2, p.entries.size());
        WordEntry a = p.entries.get(0);
        assertEquals("ability", a.word);
        assertEquals("v./n.", a.pos);
        assertEquals("能够；能力", a.meaning);
        assertTrue(a.phonetic.isEmpty());
        assertEquals("talk", p.entries.get(1).word);
        assertEquals("说话；谈话；交谈", p.entries.get(1).meaning);
    }

    @Test
    public void parsesKyleBingSentenceTsvWithPhoneticColumns() {
        String tsv = "abandon\təˈbændən\təˈbændən\tn::放弃¦v::抛弃\tabandon hope::放弃希望\ten::He abandoned the plan::他放弃了这个计划\n"
                + "look\t/lʊk/\t/lʊk/\tv::看\t\t\n";
        WordListImportPolicy.Parsed p = WordListImportPolicy.parse(tsv, "CET4");
        assertEquals(2, p.entries.size());
        WordEntry a = p.entries.get(0);
        assertEquals("abandon", a.word);
        assertEquals("əˈbændən", a.phonetic);
        assertEquals("n./v.", a.pos);
        assertEquals("放弃；抛弃", a.meaning);
        assertEquals("lʊk", p.entries.get(1).phonetic);
    }

    @Test
    public void parsesKyleBingJsonArrayAndJsonlLines() {
        String json = "[{\"word\":\"ability\",\"translations\":[{\"translation\":\"能力，能耐；才能\",\"type\":\"n\"}],\"phrases\":[]},"
                + "{\"word\":\"talk\",\"us\":\"tɔːk\",\"translations\":[{\"translation\":\"说话；谈话\",\"type\":\"v\"},{\"translation\":\"交谈\",\"type\":\"n\"}]}]";
        WordListImportPolicy.Parsed p = WordListImportPolicy.parse(json, "CET4");
        assertEquals(2, p.entries.size());
        assertEquals("ability", p.entries.get(0).word);
        assertEquals("n.", p.entries.get(0).pos);
        assertEquals("能力，能耐；才能", p.entries.get(0).meaning);
        assertEquals("talk", p.entries.get(1).word);
        assertEquals("tɔːk", p.entries.get(1).phonetic);
        assertEquals("v./n.", p.entries.get(1).pos);
        assertEquals("说话；谈话；交谈", p.entries.get(1).meaning);

        String jsonl = "{\"word\":\"boat\",\"translations\":[{\"translation\":\"小船\",\"type\":\"n\"}]}\n"
                + "{\"word\":\"group\",\"translations\":[{\"translation\":\"团体\",\"type\":\"n\"}]}\n";
        WordListImportPolicy.Parsed l = WordListImportPolicy.parse(jsonl, "JUNIOR");
        assertEquals(2, l.entries.size());
        assertEquals("boat", l.entries.get(0).word);
        assertEquals("团体", l.entries.get(1).meaning);
    }

    @Test
    public void nonJsonBraceTextFallsBackToLineParser() {
        // 普通文本不因以花括号/方括号开头就被误判成 JSON
        WordListImportPolicy.Parsed p = WordListImportPolicy.parse("[note] not json\nhello n. 你好\n", "");
        assertEquals(1, p.entries.size());
        assertFalse(p.entries.isEmpty());
        List<WordEntry> list = p.entries;
        assertEquals("hello", list.get(0).word);
    }
}
