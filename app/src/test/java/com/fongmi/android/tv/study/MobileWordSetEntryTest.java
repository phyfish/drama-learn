package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 源码级契约测试：单词集数据层 / 词表导入 / 生词本页与词卡入集入口 / 动态字幕词表词蓝色点线。
 */
public class MobileWordSetEntryTest {

    private static final String WB_ACTIVITY = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/WordbookActivity.java";
    private static final String ADAPTER = "app/src/mobile/java/com/fongmi/android/tv/ui/adapter/WordbookAdapter.java";
    private static final String CARD = "app/src/mobile/java/com/fongmi/android/tv/ui/dialog/WordCardDialog.java";
    private static final String PICK_DIALOG = "app/src/mobile/java/com/fongmi/android/tv/ui/dialog/WordSetPickDialog.java";
    private static final String IMPORT_DIALOG = "app/src/mobile/java/com/fongmi/android/tv/ui/dialog/WordListImportDialog.java";
    private static final String SUB_ADAPTER = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentAdapter.java";
    private static final String SUB_PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";
    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";

    @Test public void purePoliciesDoNotDependOnAndroidUi() throws Exception {
        assertFalse(source("app/src/main/java/com/fongmi/android/tv/study/WordSetPolicy.java").contains("import android."));
        assertFalse(source("app/src/main/java/com/fongmi/android/tv/study/WordListImportPolicy.java").contains("import android."));
        String span = source("app/src/main/java/com/fongmi/android/tv/study/DottedUnderlineSpan.java");
        assertTrue(span.contains("extends CharacterStyle"));
        assertFalse("must not extend ReplacementSpan", span.contains("extends ReplacementSpan"));
        assertTrue(span.contains("DashPathEffect"));
        assertTrue(span.contains("underlineColor"));
        assertTrue(span.contains("Build.VERSION_CODES.Q"));
    }

    @Test public void storeAndBookBatchApisMatchWebStorageContract() throws Exception {
        String store = source("app/src/main/java/com/fongmi/android/tv/study/WordSetStore.java");
        assertTrue(store.contains("webhtv-learn-word-sets-v1"));
        assertTrue(store.contains("webhtv-learn-book-name-v1"));
        assertTrue(store.contains("SET_NAME_MAX = 24"));
        assertTrue(store.contains("SET_IMPORT_MAX = 20000"));
        for (String s : new String[]{"createSet(", "renameSet(", "deleteSet(", "setBookName(", "resetBookName(",
                "mergeEntries(", "joinSetFromPicker(", "favoriteAllInSet(", "findSetEntryForWord(", "uniqueSetName("}) {
            assertTrue("missing WordSetStore " + s, store.contains(s));
        }
        String book = source("app/src/main/java/com/fongmi/android/tv/study/WordbookStore.java");
        assertTrue(book.contains("addBatchIfAbsent("));
        assertTrue(book.contains("clearAll()"));
        String policy = source("app/src/main/java/com/fongmi/android/tv/study/WordSetPolicy.java");
        assertTrue(policy.contains("SORT_ORDER"));
        assertTrue(policy.contains("PAGE_SIZE = 100"));
        assertTrue(policy.contains("sortSetEntries("));
        assertTrue(policy.contains("listedWords("));
        String imp = source("app/src/main/java/com/fongmi/android/tv/study/WordListImportPolicy.java");
        assertTrue(imp.contains("MAX_FILE_BYTES = 8 * 1024 * 1024"));
        assertTrue(imp.contains("GB18030"));
        assertTrue(imp.contains("StandardCharsets.UTF_16LE"));
        assertTrue(imp.contains("StandardCharsets.UTF_16BE"));
        assertTrue(imp.contains("inferLevelTag("));
        assertTrue(imp.contains("baseNameFromFileName("));
    }

    @Test public void wordbookActivityAndAdapterWireSetModesTrainingAndImport() throws Exception {
        String act = source(WB_ACTIVITY);
        for (String s : new String[]{"WordSetStore.shared(this)", "mWordSetStore.addChangeListener(mWordSetChangeListener)",
                "mWordSetStore.removeChangeListener(mWordSetChangeListener)", "mViewKey", "mSetSort", "WordSetPolicy.SORT_ORDER",
                "WordSetPolicy.sortSetEntries(merged, mSetSort, mStore)", "WordSetPolicy.pageState(", "WordSetPolicy.trainItemsForSet(",
                "WordTrainPolicy.SCOPE_SET", "favoriteAllInSet(mViewKey, mStore)",
                "mWordSetStore.setBookName(", "mWordSetStore.renameSet(", "mWordSetStore.deleteSet(", "mStore.clearAll()",
                "mWordSetStore.resetBookName()", "WordListImportPolicy.readCapped(", "WordListImportPolicy.decode(",
                "WordListImportPolicy.inferLevelTag(", "WordListImportPolicy.parse(", "new WordListImportDialog(this,",
                "new WordSetPickDialog(this,", "mDynStore.setMatchMode(",
                "mWordSetStore.removeWord(mViewKey, entry.word)", "mStore.remove(entry.word)"}) {
            assertTrue("WordbookActivity missing " + s, act.contains(s));
        }
        // 生词本训练与 AB 选词原有入口仍在
        assertTrue(act.contains("if (isBookView()) startBookTraining();\n            else startSetTraining();"));
        assertTrue(act.contains("syncBottomTrainAction(true, totalBook);"));
        assertTrue(act.contains("syncBottomTrainAction(false, totalWords);"));
        assertTrue(act.contains("R.string.player_study_wordset_train_current"));
        assertTrue(act.contains("mBinding.abWordStartBtn.setOnClickListener(v -> openAbWordPickerFromPage());"));

        String adapter = source(ADAPTER);
        for (String s : new String[]{"boolean setMode", "Set<String> favoriteWords", "onAddSetClick(e)", "onSetFavoriteClick(e)",
                "player_study_wordset_unlearned", "favToggleBtn", "setStatusBadge", "statusRow"}) {
            assertTrue("adapter missing " + s, adapter.contains(s));
        }

        String card = source(CARD);
        assertTrue(card.contains("openSetPicker()"));
        assertTrue(card.contains("new WordSetPickDialog(activity, word, buildInfo()"));
        assertTrue(card.contains("b.addSetBtn.setOnClickListener"));

        String pick = source(PICK_DIALOG);
        assertTrue(pick.contains("setStore.joinSetFromPicker("));
        assertTrue(pick.contains("setStore.removeWord(s.id, word)"));
        assertTrue(pick.contains("setStore.uniqueSetName("));
        assertTrue(pick.contains("setStore.createSet("));

        String impDlg = source(IMPORT_DIALOG);
        assertTrue(impDlg.contains("Math.min(6, parsed.entries.size())"));
        assertTrue(impDlg.contains("b.wliAlsoFav.setChecked(false)"));
        assertTrue(impDlg.contains("setStore.mergeEntries("));
        assertTrue(impDlg.contains("bookStore.addBatchIfAbsent("));
        assertTrue(impDlg.contains("listener.onImported(target.id)"));
    }

    @Test public void layoutsContainWordSetIdsAndNoRawHex() throws Exception {
        String wbXml = source("app/src/mobile/res/layout/activity_wordbook.xml");
        for (String id : new String[]{"controlsScroll", "dynMatchBtn", "wbSetCard", "wbSetCreateToggle", "wbSetImportBtn",
                "wbSetTabRow", "wbSetCreateRow", "wbSetNameInput", "wbSetCreateOk", "wbSetCreateCancel", "wbSetBarName",
                "wbSetBarMeta", "wbSetRenameRow", "wbSetRenameInput", "wbSetRenameOk", "wbSetRenameCancel",
                "wbSetTrainBtn", "wbSetFavAllBtn", "wbSetRenameBtn", "wbSetDeleteBtn", "wbSetTip", "wbPagerScroll", "wbPagerRow"}) {
            assertTrue("activity_wordbook missing @" + id, wbXml.contains("@+id/" + id));
        }
        String itemXml = source("app/src/mobile/res/layout/item_wordbook.xml");
        for (String id : new String[]{"addSetBtn", "favToggleBtn", "removeBtn", "setStatusBadge", "statusRow"}) {
            assertTrue("item_wordbook missing @" + id, itemXml.contains("@+id/" + id));
        }
        assertTrue(source("app/src/mobile/res/layout/dialog_word_card.xml").contains("@+id/addSetBtn"));
        for (String id : new String[]{"wspClose", "wspStat", "wspWord", "wspList", "wspEmpty", "wspNewName", "wspNewBtn", "wspNote", "wspDone"}) {
            assertTrue(source("app/src/mobile/res/layout/dialog_word_set_pick.xml").contains("@+id/" + id));
        }
        for (String id : new String[]{"wspCheck", "wspName", "wspCount"}) {
            assertTrue(source("app/src/mobile/res/layout/item_word_set_pick.xml").contains("@+id/" + id));
        }
        for (String id : new String[]{"wliClose", "wliSub", "wliPreviewList", "wliTargetBtn", "wliNameRow", "wliName",
                "wliAlsoFav", "wliNote", "wliCancel", "wliConfirm"}) {
            assertTrue(source("app/src/mobile/res/layout/dialog_word_list_import.xml").contains("@+id/" + id));
        }
        Pattern hex = Pattern.compile("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})\\b");
        for (String p : new String[]{"app/src/mobile/res/layout/activity_wordbook.xml",
                "app/src/mobile/res/layout/item_wordbook.xml",
                "app/src/mobile/res/layout/dialog_word_set_pick.xml",
                "app/src/mobile/res/layout/item_word_set_pick.xml",
                "app/src/mobile/res/layout/dialog_word_list_import.xml"}) {
            assertFalse("raw hex in " + p, hex.matcher(source(p)).find());
        }
    }

    @Test public void dynamicSubtitlesApplyListedWordsAcrossListAndOverlay() throws Exception {
        String policy = source("app/src/main/java/com/fongmi/android/tv/study/DynSubPolicy.java");
        assertTrue(policy.contains("Style.LISTED") || policy.contains("LISTED"));
        assertTrue(policy.contains("normalizeMatchMode("));
        String spans = source("app/src/main/java/com/fongmi/android/tv/study/DynSubSpans.java");
        assertTrue(spans.contains("Set<String> listedWords"));
        assertTrue(spans.contains("new DottedUnderlineSpan()"));

        String adapter = source(SUB_ADAPTER);
        assertTrue(adapter.contains("dynListedWords"));
        assertTrue(adapter.contains("void setDynamicSubtitles(boolean enabled, @Nullable String masterStyle, @NonNull Map<String, String> statusIndex,"));
        int first = adapter.indexOf("DynSubSpans.apply(");
        int second = adapter.indexOf("DynSubSpans.apply(", first + 1);
        assertTrue(first > 0 && second > first);
        assertTrue(adapter.indexOf("dynListedWords", first) > first);
        assertTrue(adapter.indexOf("dynListedWords", second) > second);

        String panel = source(SUB_PANEL);
        assertTrue(panel.contains("WordSetStore.shared(context)"));
        assertTrue(panel.contains("WordSetPolicy.listedWords(wordSetStore.orderedSets(), mode)"));
        assertTrue(panel.contains("wordSetStore.removeChangeListener(dynSubRefreshRunnable)"));
        // 原有生命周期断言相邻性不被破坏
        assertTrue(panel.contains("dynWordbookStore.removeChangeListener(dynSubRefreshRunnable)"));

        String video = source(VIDEO);
        assertTrue(video.contains("mWordSetStore.addChangeListener(mDynStoreListener);"));
        assertTrue(video.contains("mWordSetStore.removeChangeListener(mDynStoreListener);"));
        assertTrue(video.contains("DynSubSpans.apply(base, index, listed, true, masterStyle)"));
        assertTrue(video.contains("setupSubLang();\n        setupDynSubtitles();"));
        assertTrue(video.contains("releaseSubLang();\n        releaseDynSubtitles();"));
        // leanback 源集已移除：单词集 UI 仅存在于手机端
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    @Test public void wordSetStringsPresentInAllThreeLocalesWithIdenticalKeys() throws Exception {
        String[] paths = {"app/src/main/res/values/player_study.xml",
                "app/src/main/res/values-zh-rCN/player_study.xml",
                "app/src/main/res/values-zh-rTW/player_study.xml"};
        String[] required = {"player_study_wordset_card_title", "player_study_wordset_create_short", "player_study_wordset_import_short",
                "player_study_wordset_sort_order", "player_study_wordset_train_scope_fmt", "player_study_train_scope_order_set",
                "player_study_wordset_fav_all_left", "player_study_wordset_unfav_keep_toast", "player_study_wordset_train_empty_set",
                "player_study_wli_title", "player_study_wli_also_fav", "player_study_wli_too_large", "player_study_wli_unrecognized",
                "player_study_dyn_match_label", "player_study_dyn_match_all_fmt", "player_study_dyn_match_set_fmt"};
        for (String p : paths) {
            String s = source(p);
            for (String key : required) assertTrue(p + " missing " + key, s.contains("name=\"" + key + "\""));
        }
        assertEquals(countOccurrences(source(paths[0]), "<string name=\""), countOccurrences(source(paths[1]), "<string name=\""));
        assertEquals(countOccurrences(source(paths[0]), "<string name=\""), countOccurrences(source(paths[2]), "<string name=\""));
    }

    private static int countOccurrences(String text, String needle) {
        int n = 0, idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) {
            n++;
            idx += needle.length();
        }
        return n;
    }

    private static String source(String path) throws Exception {
        Path p = Path.of(path);
        if (!Files.exists(p)) p = Path.of(path.replaceFirst("^app/", ""));
        if (!Files.exists(p)) p = Path.of("..").resolve(path).normalize();
        return Files.readString(p);
    }
}
