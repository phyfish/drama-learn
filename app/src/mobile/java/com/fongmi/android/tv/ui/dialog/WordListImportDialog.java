package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogWordListImportBinding;
import com.fongmi.android.tv.study.StudyData;
import com.fongmi.android.tv.study.WordEntry;
import com.fongmi.android.tv.study.WordListImportPolicy;
import com.fongmi.android.tv.study.WordSetPolicy;
import com.fongmi.android.tv.study.WordSetStore;
import com.fongmi.android.tv.study.WordbookStore;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 导入单词表预览面板（与网页 wlImportSheet 一致）：前 6 条预览、目标选择（新建 / 合并到已有集）、
 * 新集名称、「同时收藏到生词本」开关、合并导入统计与提示。
 */
public final class WordListImportDialog {

    public interface OnImportedListener {
        void onImported(@NonNull String setId);
    }

    private static final String TARGET_NEW = "__new__";

    private final Activity activity;
    private final Dialog dialog;
    private final DialogWordListImportBinding b;
    private final WordListImportPolicy.Parsed parsed;
    private final String fileName;
    private final String encoding;
    private final String baseName;
    private final WordSetStore setStore;
    private final WordbookStore bookStore;
    @NonNull private final OnImportedListener listener;

    private String targetKey = TARGET_NEW;
    private List<WordSetStore.WordSet> orderedSets = new ArrayList<>();
    private final String autoTag;
    /** null 表示按文件名自动识别；非 null 表示用户手选的分级 key（空串 = 不分级）。 */
    @androidx.annotation.Nullable private String chosenTag;

    public WordListImportDialog(@NonNull Activity activity, @NonNull WordListImportPolicy.Parsed parsed,
                                String fileName, String encoding, @NonNull OnImportedListener listener) {
        this.activity = activity;
        this.parsed = parsed;
        this.fileName = (fileName == null || fileName.isEmpty())
                ? activity.getString(R.string.player_study_wli_default_file) : fileName;
        this.encoding = encoding == null ? "" : encoding;
        this.listener = listener;
        this.setStore = WordSetStore.shared(activity);
        this.bookStore = WordbookStore.shared(activity);

        this.dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar);
        this.b = DialogWordListImportBinding.inflate(activity.getLayoutInflater());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(b.getRoot());
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        String fallbackBase = activity.getString(R.string.player_study_wordset_default_import_name);
        this.baseName = WordListImportPolicy.baseNameFromFileName(fileName, fallbackBase);

        this.autoTag = WordListImportPolicy.inferLevelTag(this.fileName);
        orderedSets = setStore.orderedSets();
        b.wliName.setText(setStore.uniqueSetName(baseName));
        b.wliName.setSelection(b.wliName.getText() != null ? b.wliName.getText().length() : 0);
        b.wliAlsoFav.setChecked(false);

        b.wliClose.setOnClickListener(v -> dialog.dismiss());
        b.wliCancel.setOnClickListener(v -> dialog.dismiss());
        b.wliTargetBtn.setOnClickListener(v -> showTargetPicker());
        b.wliLevelBtn.setOnClickListener(v -> showLevelPicker());
        b.wliConfirm.setOnClickListener(v -> confirmImport());

        bindPreview();
        syncTargetUI();
    }

    public void show() {
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            int screenW = activity.getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(screenW - ResUtil.dp2px(28), ResUtil.dp2px(560));
            window.setLayout(Math.max(ResUtil.dp2px(260), width), ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    private void bindPreview() {
        String sub = activity.getString(R.string.player_study_wli_sub_fmt, fileName, parsed.entries.size());
        if (parsed.merged > 0) sub += activity.getString(R.string.player_study_wli_sub_merged, parsed.merged);
        if (parsed.skipped > 0) sub += activity.getString(R.string.player_study_wli_sub_skipped, parsed.skipped);
        b.wliSub.setText(sub);

        b.wliPreviewList.removeAllViews();
        int previewCount = Math.min(6, parsed.entries.size());
        for (int i = 0; i < previewCount; i++) {
            WordEntry e = parsed.entries.get(i);
            TextView tv = new TextView(activity);
            StringBuilder sb = new StringBuilder(e.word);
            if (e.phonetic != null && !e.phonetic.isEmpty()) sb.append("  /").append(e.phonetic).append('/');
            if (e.pos != null && !e.pos.isEmpty()) sb.append("  ").append(e.pos);
            sb.append('\n').append(e.meaning == null || e.meaning.isEmpty()
                    ? activity.getString(R.string.player_study_wli_no_meaning) : e.meaning);
            tv.setText(sb);
            tv.setTextColor(0xFFE8F1FF);
            tv.setTextSize(12);
            if (i > 0) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = ResUtil.dp2px(6);
                tv.setLayoutParams(lp);
            }
            b.wliPreviewList.addView(tv);
        }
        if (parsed.entries.size() > 6) {
            TextView more = new TextView(activity);
            more.setText(activity.getString(R.string.player_study_wli_more_fmt, parsed.entries.size() - 6));
            more.setTextColor(0xFF98A9C0);
            more.setTextSize(11);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ResUtil.dp2px(8);
            more.setLayoutParams(lp);
            b.wliPreviewList.addView(more);
        }

        String tag = effectiveTag();
        b.wliLevelBtn.setText(activity.getString(tag.isEmpty()
                ? R.string.player_study_wli_level_auto_none : R.string.player_study_wli_level_auto_fmt,
                tag.isEmpty() ? "" : StudyData.levelLabel(tag)));
        String tagNote = tag.isEmpty() ? "" : activity.getString(R.string.player_study_wli_tag_note, StudyData.levelLabel(tag));
        String note = activity.getString(R.string.player_study_wli_note, tagNote);
        if (!encoding.isEmpty()) note += " (" + encoding + ")";
        b.wliNote.setText(note);
    }

    private String effectiveTag() {
        return chosenTag != null ? chosenTag : autoTag;
    }

    private void showLevelPicker() {
        String[] keys = WordListImportPolicy.LEVEL_TAGS;
        String[] labels = new String[keys.length + 1];
        labels[0] = autoTag.isEmpty()
                ? activity.getString(R.string.player_study_wli_level_auto_none)
                : activity.getString(R.string.player_study_wli_level_auto_fmt, StudyData.levelLabel(autoTag));
        int checked = chosenTag == null ? 0 : -1;
        for (int i = 0; i < keys.length; i++) {
            labels[i + 1] = keys[i].isEmpty()
                    ? StudyData.levelLabel(StudyData.LEVEL_NONE) : StudyData.levelLabel(keys[i]);
            if (chosenTag != null && chosenTag.equals(keys[i])) checked = i + 1;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.player_study_wli_level_picker_title)
                .setSingleChoiceItems(labels, Math.max(0, checked), (d, which) -> {
                    chosenTag = which == 0 ? null : keys[which - 1];
                    d.dismiss();
                    bindPreview();
                })
                .show();
    }

    private void showTargetPicker() {
        orderedSets = setStore.orderedSets();
        String[] labels = new String[orderedSets.size() + 1];
        labels[0] = activity.getString(R.string.player_study_wli_target_new);
        int checked = 0;
        for (int i = 0; i < orderedSets.size(); i++) {
            WordSetStore.WordSet s = orderedSets.get(i);
            labels[i + 1] = activity.getString(R.string.player_study_wli_target_merge_fmt, s.name, s.words.size());
            if (s.id.equals(targetKey)) checked = i + 1;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.player_study_wli_target_label)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    targetKey = which == 0 ? TARGET_NEW : orderedSets.get(which - 1).id;
                    d.dismiss();
                    syncTargetUI();
                })
                .show();
    }

    private void syncTargetUI() {
        boolean isNew = TARGET_NEW.equals(targetKey);
        b.wliNameRow.setVisibility(isNew ? View.VISIBLE : View.GONE);
        b.wliUnionTags.setVisibility(isNew ? View.GONE : View.VISIBLE);
        if (isNew) {
            b.wliTargetBtn.setText(R.string.player_study_wli_target_new);
            b.wliConfirm.setText(R.string.player_study_wli_confirm_new);
        } else {
            WordSetStore.WordSet s = setStore.get(targetKey);
            if (s == null) {
                targetKey = TARGET_NEW;
                syncTargetUI();
                return;
            }
            b.wliTargetBtn.setText(activity.getString(R.string.player_study_wli_target_merge_fmt, s.name, s.words.size()));
            b.wliConfirm.setText(R.string.player_study_wli_confirm_merge);
        }
    }

    private void confirmImport() {
        WordSetStore.WordSet target;
        if (TARGET_NEW.equals(targetKey)) {
            String rawName = b.wliName.getText() == null ? "" : b.wliName.getText().toString().trim();
            String nm = rawName.isEmpty() ? setStore.uniqueSetName(baseName) : WordSetStore.cleanName(rawName);
            target = setStore.createSet(nm, WordSetStore.SOURCE_IMPORT);
            if (target == null) {
                if (rawName.isEmpty()) Notify.show(R.string.player_study_wordset_name_empty);
                else Notify.show(activity.getString(R.string.player_study_wordset_name_duplicate, nm));
                return;
            }
        } else {
            target = setStore.get(targetKey);
            if (target == null) {
                Notify.show(R.string.player_study_wli_target_missing);
                return;
            }
        }

        String tag = effectiveTag();
        List<WordEntry> toImport = new ArrayList<>(parsed.entries.size());
        for (WordEntry e : parsed.entries) {
            if (chosenTag != null) {
                List<String> tags = tag.isEmpty() ? new ArrayList<>() : new ArrayList<>(java.util.Collections.singletonList(tag));
                toImport.add(new WordEntry(e.word, e.phonetic, e.pos, e.meaning, tags, e.addedAt, e.status));
            } else {
                toImport.add(e);
            }
        }
        boolean union = !TARGET_NEW.equals(targetKey) && b.wliUnionTags.isChecked();
        WordSetStore.MergeResult mr = setStore.mergeEntries(target.id, toImport, true, union);
        int favAdded = 0;
        if (b.wliAlsoFav.isChecked()) {
            List<WordEntry> favs = new ArrayList<>();
            for (WordEntry e : toImport) {
                WordEntry fav = WordSetPolicy.toFavorite(e);
                if (fav != null) favs.add(fav);
            }
            favAdded = bookStore.addBatchIfAbsent(favs);
        }

        String msg = activity.getString(R.string.player_study_wli_result_added, target.name, mr.added);
        if (mr.existed > 0) msg += activity.getString(R.string.player_study_wli_result_existed, mr.existed);
        if (favAdded > 0) msg += activity.getString(R.string.player_study_wli_result_fav, favAdded);
        String done = activity.getString(R.string.player_study_wli_result_done, msg);
        dialog.dismiss();
        listener.onImported(target.id);
        Notify.show(done);
    }
}
