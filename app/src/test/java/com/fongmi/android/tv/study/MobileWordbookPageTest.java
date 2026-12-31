package com.fongmi.android.tv.study;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 源码级回归：查词卡片与生词本页面（Android 移动端）布局、绑定与入口。
 */
public class MobileWordbookPageTest {

    private static final String WORD_CARD = "app/src/mobile/java/com/fongmi/android/tv/ui/dialog/WordCardDialog.java";
    private static final String WORDBOOK = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/WordbookActivity.java";
    private static final String ADAPTER = "app/src/mobile/java/com/fongmi/android/tv/ui/adapter/WordbookAdapter.java";
    private static final String SUB_ADAPTER = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentAdapter.java";
    private static final String SUB_PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";

    @Test public void manifestRegistersWordbookActivity() throws Exception {
        String manifest = source("app/src/mobile/AndroidManifest.xml");
        assertTrue(manifest.contains("android:name=\".ui.activity.WordbookActivity\""));
    }

    @Test public void wordbookPageLayoutHasSearchFilterSortExportList() throws Exception {
        String xml = source("app/src/mobile/res/layout/activity_wordbook.xml");
        for (String id : new String[]{"toolbar", "searchInput", "filterRow", "countText", "sortBtn", "exportBtn", "recycler", "emptyText"}) {
            assertTrue("missing @" + id, xml.contains("@+id/" + id));
        }
        assertTrue(xml.contains("@drawable/ic_action_back"));
        String item = source("app/src/mobile/res/layout/item_wordbook.xml");
        for (String id : new String[]{"word", "phonetic", "meaning", "tags", "time", "removeBtn", "statusUnknown", "statusFuzzy", "statusKnown"}) {
            assertTrue("missing item @" + id, item.contains("@+id/" + id));
        }
    }

    @Test public void wordbookUsesDeferredStoreLoadAndCompleteToolsLayout() throws Exception {
        String xml = source("app/src/mobile/res/layout/activity_wordbook.xml");
        for (String id : new String[]{"topHeader", "wbTopTabScroll", "wbTopTabRow", "wbTopImportBtn",
                "wbOpenToolsBtn", "dynQuickSwitch", "dynQuickStats", "toolsOverlay", "toolsScrim", "toolsSheet",
                "wbToolsClose", "wbLoadingOverlay", "exportBox", "dynCard", "wbSetCard", "trainEntryRow"}) {
            assertTrue("missing new wordbook @" + id, xml.contains("@+id/" + id));
        }
        assertTrue("synBox must stay before exportBox", xml.indexOf("@+id/synBox") < xml.indexOf("@+id/exportBox"));
        assertTrue("exportBox must stay before dynCard", xml.indexOf("@+id/exportBox") < xml.indexOf("@+id/dynCard"));
        String act = source(WORDBOOK);
        assertTrue(act.contains("mWordbookLoadExecutor = Executors.newSingleThreadExecutor();"));
        assertTrue(act.contains("WordbookStore store = WordbookStore.shared(app);"));
        assertTrue(act.contains("mBinding.wbLoadingOverlay.setVisibility(View.VISIBLE);"));
        assertTrue(act.contains("bindWordbookStores();"));
        assertTrue(act.contains("mBinding.wbTopTabRow.removeAllViews();"));
        assertTrue(act.contains("mBinding.wbTopImportBtn.setOnClickListener(v -> openWordListPicker());"));
        assertTrue(act.contains("private void setupToolsSheet()"));
        assertTrue(act.contains("private void openToolsSheet()"));
        assertTrue(act.contains("mBinding.toolsOverlay.setVisibility(View.VISIBLE);"));
        assertTrue(act.contains("mBinding.wordbookMainPane.setVisibility(View.GONE);"));
        assertTrue(act.contains("mWordbookLoadExecutor.shutdownNow();"));
    }

    @Test public void wordCardLayoutHasAllSections() throws Exception {
        String xml = source("app/src/mobile/res/layout/dialog_word_card.xml");
        for (String id : new String[]{"word", "phonetic", "closeBtn", "tags", "lemmaRow", "lemmaLabel", "lemmaList", "body", "source", "favBtn", "statusUnknown", "statusFuzzy", "statusKnown"}) {
            assertTrue("missing card @" + id, xml.contains("@+id/" + id));
        }
        assertTrue(xml.contains("@drawable/bg_word_card"));
        assertTrue(source("app/src/mobile/res/drawable/bg_word_card.xml").contains("#1B2433"));
    }

    @Test public void wordbookActivityWiresSearchSortExportAndCard() throws Exception {
        String act = source(WORDBOOK);
        assertTrue(act.contains("mStore = WordbookStore.shared(this);"));
        assertTrue(act.contains("addTextChangedListener"));
        assertTrue(act.contains("showSortDialog()"));
        assertTrue(act.contains("showExportDialog()"));
        assertTrue(act.contains("new WordCardDialog(this, entry.word, this::refresh).show()"));
        assertTrue(act.contains("mStore.setStatus(entry.word, status)"));
        assertTrue(act.contains("mStore.remove(entry.word)"));
        assertTrue(act.contains("ActivityResultContracts.CreateDocument"));
        assertTrue(act.contains("WordbookExporter.build("));
        assertTrue(act.contains("WordbookExporter.extensionOf(format)"));
        assertTrue(act.contains("openOutputStream(uri)"));
        assertTrue(act.contains("SORT_KEYS"));
        assertTrue(act.contains("FILTERS"));
        assertTrue(act.contains("mStore.sorted(mSort)"));
        assertTrue(act.contains("mStore.countByStatus(f)"));
    }

    @Test public void wordbookAdapterBindsStatusAndRemove() throws Exception {
        String adapter = source(ADAPTER);
        for (String s : new String[]{"onWordClick(e)", "onRemoveClick(e)", "onStatusClick(e, WordbookStore.STATUS_UNKNOWN)", "onStatusClick(e, WordbookStore.STATUS_FUZZY)", "onStatusClick(e, WordbookStore.STATUS_KNOWN)", "e.tagText()", "player_study_added"}) {
            assertTrue("missing " + s, adapter.contains(s));
        }
    }

    @Test public void wordCardDialogSupportsLemmaFavoritesAndStatus() throws Exception {
        String card = source(WORD_CARD);
        assertTrue(card.contains("DictionaryRepository.lookupLocal(word)"));
        assertTrue(card.contains("DictionaryRepository.fetchOnlineZhFirst(word, current.base"));
        assertTrue(card.contains("LemmaEngine.detect(word, texts, store)"));
        assertTrue(card.contains("LemmaEngine.dictTagsForPreferSet(word, store, setTags)"));
        assertTrue(card.contains("tv.setOnClickListener(v -> load(it.base))"));
        assertTrue(card.contains("store.toggle(e)"));
        assertTrue(card.contains("store.setStatus(word, status)"));
        assertTrue(card.contains("store.updateInfo("));
        assertTrue(card.contains("player_study_lemma_guess"));
        assertTrue(card.contains("dialog.setOnDismissListener"));
        assertTrue(card.contains("if (onDismiss != null) onDismiss.run();"));
    }

    @Test public void subtitleWordsAreClickableForLookup() throws Exception {
        String adapter = source(SUB_ADAPTER);
        assertTrue(adapter.contains("interface OnWordClickListener"));
        assertTrue(adapter.contains("WORD_PATTERN"));
        assertTrue(adapter.contains("new ClickableSpan()"));
        assertTrue(adapter.contains("wordListener.onWordClick(word, host)"));
        assertTrue(adapter.contains("LinkMovementMethod.getInstance()"));
        assertTrue(adapter.contains("setHighlightColor(Color.TRANSPARENT)"));
        assertFalse("clickable span keeps original subtitle style", adapter.contains("ds.setColor("));
        String panel = source(SUB_PANEL);
        assertTrue(panel.contains("implements SubtitleContentAdapter.OnItemClickListener, SubtitleContentAdapter.OnWordClickListener"));
        assertTrue(panel.contains("WordLookupBridge.show(context, word"));
        assertTrue(panel.contains("player.pause()"));
        assertTrue(panel.contains("player.play()"));
        String bridge = source("app/src/main/java/com/fongmi/android/tv/study/WordLookupBridge.java");
        assertTrue(bridge.contains("public interface Handler"));
        assertTrue(bridge.contains("public static boolean show("));
    }

    @Test public void videoActivityRegistersLookupHandlerAndOpensWordbook() throws Exception {
        String video = source("app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
        assertTrue(video.contains("WordLookupBridge.setHandler((activity, word, onDismiss) -> new WordCardDialog(activity, word, null, onDismiss).show());"));
        assertTrue(video.contains("WordbookActivity.start(this);"));
        String setting = source("app/src/mobile/java/com/fongmi/android/tv/ui/fragment/SettingFragment.java");
        assertTrue(setting.contains("WordbookActivity.start(requireActivity())"));
    }

    @Test public void stringsAvailableInThreeLocales() throws Exception {
        for (String path : new String[]{"app/src/main/res/values/player_study.xml", "app/src/main/res/values-zh-rCN/player_study.xml", "app/src/main/res/values-zh-rTW/player_study.xml"}) {
            String s = source(path);
            for (String key : new String[]{"player_study_wordbook_title", "player_study_search_hint", "player_study_filter_all", "player_study_sort_alpha", "player_study_export", "player_study_empty", "player_study_lemma", "player_study_favorite", "player_study_learn_status", "player_study_status_unknown", "player_study_status_fuzzy", "player_study_status_known", "player_study_no_match", "player_study_export_done"}) {
                assertTrue(path + " missing " + key, s.contains("name=\"" + key + "\""));
            }
            for (String key : new String[]{"player_study_tools_title", "player_study_wordbook_loading"}) {
                assertTrue(path + " missing " + key, s.contains("name=\"" + key + "\""));
            }
        }
    }

    @Test public void wordbookPageAdaptsToPhoneAndTablet() throws Exception {
        String xml = source("app/src/mobile/res/layout/activity_wordbook.xml");
        for (String id : new String[]{"controls", "filterScroll", "toolRow"}) {
            assertTrue("missing responsive @" + id, xml.contains("@+id/" + id));
        }
        String act = source(WORDBOOK);
        assertTrue(act.contains("import androidx.recyclerview.widget.GridLayoutManager;"));
        assertTrue(act.contains("new GridLayoutManager(this, 1)"));
        assertTrue(act.contains("StudyLayoutPolicy.wordbookColumns(widthDp)"));
        assertTrue(act.contains("StudyLayoutPolicy.wordbookPaddingDp(widthDp)"));
        assertTrue(act.contains("StudyLayoutPolicy.compactHeight(cfg.screenHeightDp)"));
        assertTrue(act.contains("manager.setSpanCount(span)"));
        assertTrue(act.contains("invalidateItemDecorations()"));
        assertTrue(act.contains("class GridGapDecoration extends RecyclerView.ItemDecoration"));
        assertTrue(act.contains("mBinding.controls.setPadding(padH"));
        assertTrue(act.contains("mBinding.recycler.setPadding(padH"));
        assertTrue(act.contains("public void onConfigurationChanged(@NonNull Configuration newConfig)"));
        assertTrue(act.contains("onSaveInstanceState(@NonNull Bundle outState)"));
        assertTrue(act.contains("KEY_FILTER"));
        assertTrue(act.contains("KEY_SORT"));
        assertTrue(act.contains("KEY_KEYWORD"));
    }

    @Test public void wordCardAdaptsToPhoneAndTablet() throws Exception {
        String xml = source("app/src/mobile/res/layout/dialog_word_card.xml");
        assertTrue("missing cardBody", xml.contains("@+id/cardBody"));
        assertTrue("status buttons should share width", xml.contains("android:layout_weight=\"1\""));
        // 标题区(1) + 词形列表(1) + 三个学习状态按钮(3) 均分宽度
        assertEquals(5, countOf(xml, "android:layout_weight=\"1\""));
        String card = source(WORD_CARD);
        assertTrue(card.contains("StudyLayoutPolicy.wordCardWidthPx(MobileWindow.getWidth(activity), pad, density)"));
        assertTrue(card.contains("StudyLayoutPolicy.wordCardMaxHeightPx(MobileWindow.getHeight(activity), density)"));
        assertTrue(card.contains("b.cardBody.setPadding("));
        assertTrue(card.contains("applyResponsivePadding()"));
        String item = source("app/src/mobile/res/layout/item_wordbook.xml");
        assertTrue(item.contains("android:ellipsize=\"end\""));
        assertTrue(item.contains("android:layout_weight=\"1\""));
    }

    private static int countOf(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private static String source(String path) throws Exception {
        return Files.readString(Files.exists(Path.of(path)) ? Path.of(path) : Path.of("../" + path));
    }
}
