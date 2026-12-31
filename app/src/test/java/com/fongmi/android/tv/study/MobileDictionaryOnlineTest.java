package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 源码级回归：手机在线查词的并发补充、单次回调和机翻来源标记。 */
public class MobileDictionaryOnlineTest {

    private static final String REPO = "app/src/main/java/com/fongmi/android/tv/study/DictionaryRepository.java";

    @Test public void onlineZhLookupUsesBoundedPoolAndSingleCallback() throws Exception {
        String repo = source(REPO);
        String block = block(repo, "public static void fetchOnlineZhFirst(");
        assertTrue(repo.contains("Executors.newFixedThreadPool(4"));
        assertTrue(repo.contains("ENRICH_EXECUTOR.submit(() -> fetchEnEntry(word))"));
        assertTrue(repo.contains("enrichFuture.get(ENRICH_WAIT_MS, TimeUnit.MILLISECONDS)"));
        assertTrue(repo.contains("在线翻译（机翻）"));
        assertTrue(repo.contains("参考译义（英英机翻）"));
        assertEquals(1, count(block, "deliver(callback, res)"));
        assertTrue(repo.contains("private static void applyEnglishEnrichment(Result res, JsonObject e0)"));
    }

    private static String source(String path) throws Exception {
        return Files.readString(Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path));
    }

    private static int count(String source, String needle) {
        int count = 0;
        for (int i = source.indexOf(needle); i >= 0; i = source.indexOf(needle, i + needle.length())) count++;
        return count;
    }

    private static String block(String source, String marker) {
        int start = source.indexOf(marker);
        assertTrue("missing " + marker, start >= 0);
        int open = source.indexOf('{', start), depth = 1, end = open + 1;
        for (; depth > 0 && end < source.length(); end++) {
            if (source.charAt(end) == '{') depth++;
            if (source.charAt(end) == '}') depth--;
        }
        return source.substring(start, end);
    }
}
