package com.fongmi.android.tv.study;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 单词训练与 AB 片段选词训练源码接线契约测试（纯文件断言，不依赖 Robolectric）。
 */
public class MobileWordTrainEntryTest {

    private static final String POLICY_TRAIN = "app/src/main/java/com/fongmi/android/tv/study/WordTrainPolicy.java";
    private static final String POLICY_AB = "app/src/main/java/com/fongmi/android/tv/study/AbWordPolicy.java";
    private static final String BRIDGE = "app/src/main/java/com/fongmi/android/tv/study/WordTrainBridge.java";
    private static final String PANEL = "app/src/main/java/com/fongmi/android/tv/ui/dialog/SubtitleContentPanel.java";
    private static final String WB_ACTIVITY = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/WordbookActivity.java";
    private static final String PICK_DIALOG = "app/src/mobile/java/com/fongmi/android/tv/ui/dialog/AbWordPickDialog.java";
    private static final String VIDEO = "app/src/mobile/java/com/fongmi/android/tv/ui/activity/VideoActivity.java";

    @Test public void purePoliciesHaveNoAndroidViewDependencies() throws Exception {
        assertFalse(source(POLICY_TRAIN).contains("import android."));
        assertFalse(source(POLICY_TRAIN).contains("import androidx."));
        assertFalse(source(POLICY_AB).contains("android.view."));
        assertFalse(source(POLICY_AB).contains("android.widget."));
        // 训练主类不直接写库（通过快照返回给 UI 应用），保证可测与撤销一致
        assertFalse(source(POLICY_TRAIN).contains("WordbookStore.shared"));
        assertTrue(source(BRIDGE).contains("public interface Handler"));
        assertTrue(source(BRIDGE).contains("showAbWordPicker"));
        assertTrue(source(BRIDGE).contains("startScopedTraining"));
    }

    @Test public void subtitlePanelExposesSegmentWordsAndPublishesSnapshot() throws Exception {
        String panel = source(PANEL);
        assertTrue(panel.contains("wordsBtn.setText(R.string.player_study_ab_bar_words);"));
        assertTrue(panel.contains("wordsBtn.setOnClickListener(view -> openAbWordSheet());"));
        assertTrue(panel.contains("void openAbWordSheet()"));
        assertTrue(panel.contains("AbWordPolicy.collect(allRows, a, b)"));
        assertTrue(panel.contains("WordTrainBridge.showAbWordPicker(context, raw, rangeLabel)"));
        assertTrue(panel.contains("if (a == null || b == null)"));
        assertTrue(panel.contains("AbWordStore.shared().updateRows(allRows, renderedOffsetMs)"));
        assertTrue(panel.contains("abWordsBtn.setVisibility(WordTrainBridge.isAvailable() ? View.VISIBLE : View.GONE);"));
    }

    @Test public void videoActivityRegistersBridgeAndOpensTrainingPage() throws Exception {
        String video = source(VIDEO);
        assertTrue(video.contains("WordTrainBridge.setHandler(new WordTrainBridge.Handler()"));
        assertTrue(video.contains("new AbWordPickDialog(activity, items, rangeLabel, (words, label, kind, groups, groupLabels) ->"));
        assertTrue(video.contains("WordbookActivity.startTraining(activity, words, label, kind, groups, groupLabels)"));
        // leanback 源集已移除：训练 UI 仅存在于手机端
        assertFalse("leanback source set must stay removed",
                Files.exists(Path.of("src/leanback")) || Files.exists(Path.of("app/src/leanback")));
    }

    @Test public void playerActionBarHasDirectAbWordTrainingEntry() throws Exception {
        String action = source("app/src/mobile/res/layout/view_control_vod_action.xml");
        assertTrue(action.contains("android:id=\"@+id/abWords\""));
        assertTrue(action.contains("android:text=\"@string/player_study_train_ab_words\""));
        String video = source(VIDEO);
        assertTrue(video.contains("mBinding.control.action.abWords.setOnClickListener(view -> openAbWordTrainingFromPlayer());"));
        assertTrue(video.contains("private void openAbWordTrainingFromPlayer()"));
        assertTrue(video.contains("AbCueCachePolicy.canUseCachedRows(store.hasRows(), store.sourceTag(), state.tag)"));
        assertTrue(video.contains("AbSubtitleBridge.requestRows(() -> {"));
        assertTrue(video.contains("if (!AbCueCachePolicy.canUseCachedRows(store.hasRows(), store.sourceTag(), state.tag)) {"));
        assertTrue(video.contains("WordTrainBridge.showAbWordPicker(this, raw, rangeLabel);"));
        assertTrue(video.contains("mAbWordPickerLoading = false;"));
    }

    @Test public void wordbookActivityHasBothTrainingEntriesAndUndoSafety() throws Exception {
        String wb = source(WB_ACTIVITY);
        assertTrue(wb.contains("if (isBookView()) startBookTraining();\n            else startSetTraining();"));
        assertTrue(wb.contains("mBinding.abWordStartBtn.setOnClickListener(v -> openAbWordPickerFromPage());"));
        assertTrue(wb.contains("if (!mTrain.startFromBook(mStore.all()))"));
        assertTrue(wb.contains("WordTrainPolicy.SCOPE_AB.equals(kind)"));
        assertTrue(wb.contains("boolean preserveOrder = WordTrainPolicy.SCOPE_AB.equals(kind);"));

        // 作答：先推进策略状态并记录快照，再写 WordbookStore，最后刷新训练卡
        int iAnswer = wb.indexOf("if (!mTrain.answer(status, live)) return;");
        int iPut = wb.indexOf("mStore.put(new WordEntry(cur.word");
        int iSetStatus = wb.indexOf("mStore.setStatus(cur.word, status);");
        assertTrue(iAnswer > 0 && iPut > iAnswer && iSetStatus > iPut);

        // 撤销：原本存在则恢复快照 put，原本未收藏则 remove 移出生词本
        assertTrue(wb.contains("if (u.restoreEntry != null) {"));
        assertTrue(wb.contains("mStore.put(WordTrainPolicy.copyEntry(u.restoreEntry));"));
        assertTrue(wb.contains("mStore.remove(u.word);"));

        // 汇总页三个出口 + 撤销 + 键盘快捷键 + 返回键先退训练
        assertTrue(wb.contains("mTrain.continueNextBatch()"));
        assertTrue(wb.contains("mTrain.restart(mStore.all())"));
        assertTrue(wb.contains("mTrain.restartHardNext()"));
        assertTrue(wb.contains("protected void onBackInvoked()"));
        assertTrue(wb.contains("public boolean dispatchKeyEvent(@NonNull KeyEvent event)"));
        assertTrue(wb.contains("case WordbookStore.STATUS_KNOWN"));

        // Intent 额外参数消费后移除，避免旋转重开训练
        assertTrue(wb.contains("intent.removeExtra(EXTRA_TRAIN_WORDS);"));
    }

    @Test public void abPickDialogSupportsDefaultSelectionLookupAndOrderedStart() throws Exception {
        String dlg = source(PICK_DIALOG);
        assertTrue(dlg.contains("selected.addAll(AbWordPolicy.defaultSelection(items));"));
        assertTrue(dlg.contains("AbWordPolicy.MODE_UNMASTERED"));
        assertTrue(dlg.contains("AbWordPolicy.MODE_ALL"));
        assertTrue(dlg.contains("AbWordPolicy.MODE_NONE"));
        assertTrue(dlg.contains("new WordCardDialog(activity, it.word, null, () ->"));
        assertTrue(dlg.contains("store.addChangeListener(storeChangeListener);"));
        assertTrue(dlg.contains("store.removeChangeListener(storeChangeListener)"));
        // 按推荐优先级顺序过滤勾选词，而不是按勾选先后或字幕出现顺序
        assertTrue(dlg.contains("if (selected.contains(it.word)) chosen.add(it.word);"));
        assertTrue(dlg.contains("AbWordPolicy.recommend(items, level, budget)"));
        assertTrue(dlg.contains("R.string.player_study_ab_pick_truncated_fmt"));
        // 按级别分组展示 + 开始训练按级别分组输出（同级别成批）
        assertTrue(dlg.contains("AbWordPolicy.groupByLevel(ordered)"));
        assertTrue(dlg.contains("AbWordPolicy.groupByLevel(AbWordPolicy.trainingOrder(plan, items))"));
        assertTrue(dlg.contains("ItemAbWordPickGroupBinding"));
        assertTrue(dlg.contains("listener.onStart(chosen, label, WordTrainPolicy.SCOPE_AB, groupSizes, groupLabels)"));
        String wb = source(WB_ACTIVITY);
        assertTrue(wb.contains("EXTRA_TRAIN_GROUPS"));
        assertTrue(wb.contains("EXTRA_TRAIN_GROUP_LABELS"));
        assertTrue(wb.contains("intent.removeExtra(EXTRA_TRAIN_GROUP_LABELS);"));
        assertTrue(wb.contains("new WordTrainPolicy.Scope(kind, label, words, groupSizes, groupLabels)"));
        assertTrue(wb.contains("AbWordPickDialog.buildTrainEntries(words, mStore, mWordSetStore)"));
    }

    @Test public void layoutsContainRequiredIdsAndLocalesHaveStrings() throws Exception {
        String wbXml = source("app/src/mobile/res/layout/activity_wordbook.xml");
        for (String id : new String[]{"trainStartBtn", "abWordStartBtn", "listContainer", "trainPane",
                "trainUndo", "trainProgress", "trainBar", "trainScope", "trainCard", "trainWord",
                "trainPhonetic", "trainPos", "trainTags", "trainStatusNow", "trainReveal", "trainMeaning",
                "trainActions", "trainUnknown", "trainFuzzy", "trainKnown", "trainHint", "trainSummary",
                "trainSumTitle", "trainSumBody", "trainContinue", "trainAgain", "trainHardAgain", "trainSummaryExit"}) {
            assertTrue("missing id " + id, wbXml.contains("android:id=\"@+id/" + id + "\""));
        }
        String dlgXml = source("app/src/mobile/res/layout/dialog_ab_word_pick.xml");
        for (String id : new String[]{"abwClose", "abwSub", "abwUnmastered", "abwAll", "abwNone", "abwCount", "abwList", "abwNote", "abwCancel", "abwStart", "abwLevel", "abwBudget", "abwBasic"}) {
            assertTrue("missing dialog id " + id, dlgXml.contains("android:id=\"@+id/" + id + "\""));
        }
        String groupXml = source("app/src/mobile/res/layout/item_ab_word_pick_group.xml");
        for (String id : new String[]{"abwGroupTitle", "abwGroupCount", "abwGroupToggle"}) {
            assertTrue("missing group id " + id, groupXml.contains("android:id=\"@+id/" + id + "\""));
        }

        String[] locales = {"values", "values-zh-rCN", "values-zh-rTW"};
        String[] keys = {
            "player_study_train_start", "player_study_train_ab_words", "player_study_train_undo",
            "player_study_train_reveal", "player_study_train_continue", "player_study_train_again",
            "player_study_train_hard_again", "player_study_train_undo_toast", "player_study_train_empty_toast",
            "player_study_ab_pick_title", "player_study_ab_pick_unmastered", "player_study_ab_pick_lookup",
            "player_study_ab_pick_need_ab", "player_study_ab_pick_empty", "player_study_ab_bar_words",
            "player_study_ab_range_label_fmt",
            "player_study_ab_pick_group_basic", "player_study_ab_pick_group_words_fmt",
            "player_study_ab_pick_group_select", "player_study_ab_pick_group_clear",
            "player_study_train_scope_level_groups", "player_study_train_scope_order_level"
        };
        for (String loc : locales) {
            String xml = source("app/src/main/res/" + loc + "/player_study.xml");
            for (String key : keys) {
                assertTrue(loc + " missing " + key, xml.contains("name=\"" + key + "\""));
            }
        }
    }

    private static String source(String path) throws Exception {
        Path p = Path.of(path);
        if (!Files.exists(p)) p = Path.of(path.replaceFirst("^app/", ""));
        if (!Files.exists(p)) p = Path.of("..").resolve(path).normalize();
        return Files.readString(p);
    }
}
