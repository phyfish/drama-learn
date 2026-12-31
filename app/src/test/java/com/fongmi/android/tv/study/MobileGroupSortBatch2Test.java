package com.fongmi.android.tv.study;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 第二批契约：词性/派生词/同意思分组折叠、排列方式持久化（单词集独立含词表顺序）、联网同义词分批筛选；leanback 零接入。
 */
public class MobileGroupSortBatch2Test {

    private static final String WB_ACTIVITY = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/WordbookActivity.java";
    private static final String ADAPTER = "app/src/mobile/java/com/fongmi/android/tv/ui/adapter/WordbookAdapter.java";
    private static final String WB_XML = "app/src/mobile/res/layout/activity_wordbook.xml";
    private static final String HEADER_XML = "app/src/mobile/res/layout/item_wordbook_group_header.xml";
    private static final String MORE_XML = "app/src/mobile/res/layout/item_wordbook_group_more.xml";

    @Test public void groupPoliciesArePureJava() throws Exception {
        String groupPolicy = source("app/src/main/java/com/fongmi/android/tv/study/WordGroupPolicy.java");
        assertFalse(groupPolicy.contains("import android."));
        assertTrue(groupPolicy.contains("groupByPos"));
        assertTrue(groupPolicy.contains("groupByFamily"));
        assertTrue(groupPolicy.contains("groupByMeaning"));
        assertTrue(groupPolicy.contains("GROUP_PAGE = 200"));
        assertTrue(groupPolicy.contains("GROUP_PAGE_STEP = 300"));
        assertTrue(groupPolicy.contains("SYN_GROUP_MAX = 16"));

        String synStore = source("app/src/main/java/com/fongmi/android/tv/study/WordSynonymStore.java");
        assertFalse(synStore.contains("import android."));
        assertTrue(synStore.contains("webhtv-learn-syn-cache-v1"));
        assertTrue(synStore.contains("SYN_FETCH_MAX = 120"));
        assertTrue(synStore.contains("SYN_CONCURRENCY = 6"));
        assertTrue(synStore.contains("api.datamuse.com/words?rel_syn="));
    }

    @Test public void sortOptionsAndPersistenceWired() throws Exception {
        String store = source("app/src/main/java/com/fongmi/android/tv/study/WordbookStore.java");
        assertTrue(store.contains("SORT_FAMILY = \"family\""));
        assertTrue(store.contains("SORT_MEANING = \"meaning\""));

        String act = source(WB_ACTIVITY);
        for (String s : new String[]{
                "private static final String[] SORT_KEYS = WordbookStore.SORTS;",
                "webhtv-learn-wordbook-sort-v1", "webhtv-learn-set-sort-v1",
                "loadBookSortPref()", "loadSetSortPref()", "saveBookSortPref()", "saveSetSortPref()",
                "WordSetPolicy.SET_SORTS[which]", "SORT_KEYS[which]",
                "mGroupOpen.clear()", "mGroupClosed.clear()", "onSortChanged()"
        }) {
            assertTrue("WordbookActivity missing " + s, act.contains(s));
        }
    }

    @Test public void groupedRefreshSkipsPagerAndBuildsExpandableRows() throws Exception {
        String act = source(WB_ACTIVITY);
        for (String s : new String[]{
                "WordGroupPolicy.isGroupSort(currentSort)",
                "WordGroupPolicy.buildGroups(byStatus, mSort, mSynStore)",
                "WordGroupPolicy.buildGroups(merged, mSetSort, mSynStore)",
                "WordSetPolicy.sortSetEntries(merged, mSetSort, mStore)",
                "renderPager(null, mShown.size())",
                "WordGroupPolicy.isGroupOpen(key, forceOpen, mGroupOpen, mGroupClosed)",
                "WordGroupPolicy.sliceGroup(g.items, limit)",
                "WordGroupPolicy.nextGroupLimit(cur)",
                "player_study_grp_match_count_fmt", "player_study_grp_more_fmt",
                "onGroupHeaderClick(@NonNull String groupKey)",
                "onGroupMoreClick(@NonNull String groupKey)",
                "getSpanSize(int position)"
        }) {
            assertTrue("WordbookActivity missing " + s, act.contains(s));
        }

        String adapter = source(ADAPTER);
        for (String s : new String[]{
                "TYPE_HEADER", "TYPE_MORE", "submitRows(", "groupArrow", "groupTitle", "groupCount",
                "groupMoreBtn", "onGroupHeaderClick", "onGroupMoreClick",
                "onWordClick(e)", "onRemoveClick(e)", "favToggleBtn", "speakBtn"
        }) {
            assertTrue("WordbookAdapter missing " + s, adapter.contains(s));
        }
    }

    @Test public void synonymFetchStateMachineWiredAndStoppable() throws Exception {
        String act = source(WB_ACTIVITY);
        for (String s : new String[]{
                "WordSynonymStore.shared(this)", "mBinding.synMoreBtn.setOnClickListener(v -> onSynMoreClick())",
                "mSynStore.missingWords(", "WordSynonymStore.SYN_FETCH_MAX", "WordSynonymStore.SYN_CONCURRENCY",
                "pool.invokeAll(tasks)", "mSynStore.save()", "mSynStore.stats(words)",
                "scheduleSynFetch()", "mSynAutoKey", "cancelRunningSynFetch(false)", "cancelRunningSynFetch(true)",
                "pool.shutdownNow()"
        }) {
            assertTrue("WordbookActivity missing " + s, act.contains(s));
        }
        assertTrue("onStop cancels fetch", block(act, "protected void onStop()").contains("cancelRunningSynFetch(false)"));
        assertTrue("onDestroy shuts coord executor", block(act, "protected void onDestroy()").contains("mSynCoordExecutor.shutdownNow()"));
    }

    @Test public void layoutsHaveGroupAndSynIdsWithoutRawHex() throws Exception {
        String wbXml = source(WB_XML);
        for (String id : new String[]{"synBox", "synStatusText", "synMoreBtn", "exportBox"}) {
            assertTrue(wbXml.contains("@+id/" + id));
        }
        assertTrue(wbXml.indexOf("@+id/synBox") < wbXml.indexOf("@+id/exportBox"));
        String headerXml = source(HEADER_XML);
        for (String id : new String[]{"groupArrow", "groupTitle", "groupCount"}) {
            assertTrue(headerXml.contains("@+id/" + id));
        }
        assertTrue(source(MORE_XML).contains("@+id/groupMoreBtn"));

        Pattern hex = Pattern.compile("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})\\b");
        for (String p : new String[]{WB_XML, HEADER_XML, MORE_XML}) {
            assertFalse("raw hex in " + p, hex.matcher(source(p)).find());
        }
    }

    @Test public void stringsPresentInAllThreeLocalesWithIdenticalKeys() throws Exception {
        Set<String> expected = new HashSet<>();
        expected.add("player_study_sort_family");
        expected.add("player_study_sort_meaning");
        expected.add("player_study_syn_more_fmt");
        expected.add("player_study_syn_loading_fmt");
        expected.add("player_study_grp_more_fmt");
        for (int i = 0; i < 15; i++) expected.add("player_study_grp_pos_" + i);
        Set<String> base = null;
        for (String p : new String[]{
                "app/src/main/res/values/player_study.xml",
                "app/src/main/res/values-zh-rCN/player_study.xml",
                "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            Set<String> keys = keysOf(p);
            assertTrue(keys.containsAll(expected));
            if (base == null) base = keys;
            else assertEquals(base, keys);
        }
    }

    @Test public void leanbackSourceSetIsRemoved() {
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    private static String block(String src, String signature) {
        int i = src.indexOf(signature);
        assertTrue("missing " + signature, i >= 0);
        int end = src.indexOf("\n    }\n", i);
        assertTrue(end > i);
        return src.substring(i, end);
    }

    private static Set<String> keysOf(String path) throws Exception {
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(resolve(path).toFile());
        NodeList nodes = doc.getDocumentElement().getElementsByTagName("string");
        Set<String> out = new HashSet<>();
        for (int i = 0; i < nodes.getLength(); i++) out.add(((Element) nodes.item(i)).getAttribute("name"));
        return out;
    }

    private static String source(String relative) throws Exception {
        return Files.readString(resolve(relative));
    }

    private static Path resolve(String relative) {
        Path p = Path.of(relative);
        if (Files.exists(p)) return p;
        Path stripped = Path.of(relative.replaceFirst("^app/", ""));
        if (Files.exists(stripped)) return stripped;
        return Path.of("..").resolve(relative).normalize();
    }
}
