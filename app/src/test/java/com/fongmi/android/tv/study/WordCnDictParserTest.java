package com.fongmi.android.tv.study;

import org.junit.Test;

import static org.junit.Assert.*;

public class WordCnDictParserTest {

    @Test public void parsesYoudaoEcTrsWithPosAndPhonetic() {
        String body = "{\"ec\":{\"word\":[{\"usphone\":\"ˈrʌnɪŋ\",\"ukphone\":\"ˈrʌnɪŋ\"}],"
                + "\"trs\":[{\"l\":{\"i\":[\"n. 跑步，赛跑；管理，运作\"]}},"
                + "{\"l\":{\"i\":[\"adj.  runs 连续的\"]}},"
                + "{\"tr\":[{\"l\":{\"i\":[\"v. 跑，奔跑\"]}}]}]}}";
        WordCnDictParser.CnResult cn = WordCnDictParser.parseYoudao(body);
        assertEquals("ˈrʌnɪŋ", cn.phonetic);
        assertEquals(3, cn.entries.size());
        assertEquals("n.", cn.entries.get(0).pos);
        assertEquals("跑步，赛跑；管理，运作", cn.entries.get(0).meaning);
        assertEquals("adj.", cn.entries.get(1).pos);
        assertTrue(cn.hasChinese());
        assertEquals("v.", cn.entries.get(2).pos);
    }

    @Test public void handlesMissingEcAndEmptyTrs() {
        assertTrue(WordCnDictParser.parseYoudao("{}").entries.isEmpty());
        assertTrue(WordCnDictParser.parseYoudao("{\"ec\":{\"trs\":[]}}").entries.isEmpty());
        assertTrue(WordCnDictParser.parseYoudao(null).entries.isEmpty());
        assertTrue(WordCnDictParser.parseYoudao("not json").entries.isEmpty());
        assertFalse(WordCnDictParser.parseYoudao("{\"ec\":{\"trs\":[{\"pos\":\"n.\",\"l\":{\"i\":[\"run\"]}}]}}").hasChinese());
    }

    @Test public void parsesGoogleGtxAndChecksMyMemoryQuota() {
        assertEquals("跑步", WordCnDictParser.parseGoogleGtx("[[[\"跑步\", \"running\",null,null,1]],null,\"en\"]"));
        assertEquals("", WordCnDictParser.parseGoogleGtx("null"));
        assertEquals("跑步", WordCnDictParser.parseMyMemory(
                "{\"responseStatus\":200,\"quotaFinished\":false,\"responseData\":{\"translatedText\":\"跑步\"}}", "run"));
        assertEquals("", WordCnDictParser.parseMyMemory(
                "{\"responseStatus\":200,\"responseData\":{\"translatedText\":\"MYMEMORY WARNING: quota exhausted\"}}", "run"));
        assertEquals("", WordCnDictParser.parseMyMemory(
                "{\"responseStatus\":200,\"quotaFinished\":true,\"responseData\":{\"translatedText\":\"跑步\"}}", "run"));
        assertEquals("", WordCnDictParser.parseMyMemory(
                "{\"responseStatus\":200,\"responseData\":{\"translatedText\":\"run\"}}", "run"));
        assertEquals("", WordCnDictParser.parseMyMemory(
                "{\"responseStatus\":403,\"responseData\":{\"translatedText\":\"跑步\"}}", "run"));
    }
}
