package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogWordSetPickBinding;
import com.fongmi.android.tv.databinding.ItemWordSetPickBinding;
import com.fongmi.android.tv.study.StudyData;
import com.fongmi.android.tv.study.WordEntry;
import com.fongmi.android.tv.study.WordSetStore;
import com.fongmi.android.tv.study.WordbookStore;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 收藏到单词集选择面板（与网页 wsPickSheet 一致）：
 * 勾选即加入该单词集（若未收藏则同时加入生词本，默认状态「不会」）；取消勾选只移出该集，生词本保留。
 * 支持面板内直接新建单词集并立即加入当前词。
 */
public final class WordSetPickDialog {

    private final Activity activity;
    private final Dialog dialog;
    private final DialogWordSetPickBinding b;
    private final WordSetStore setStore;
    private final WordbookStore bookStore;
    private final String word;
    @Nullable private final WordEntry info;
    @Nullable private final Runnable onChanged;
    @Nullable private Runnable onDismissCallback;

    private List<WordSetStore.WordSet> sets = new ArrayList<>();
    private final PickAdapter adapter = new PickAdapter();

    public WordSetPickDialog(@NonNull Activity activity, @NonNull String rawWord,
                             @Nullable WordEntry info, @Nullable Runnable onChanged) {
        this.activity = activity;
        this.setStore = WordSetStore.shared(activity);
        this.bookStore = WordbookStore.shared(activity);
        this.word = StudyData.normalizeSearchText(rawWord);
        this.info = info;
        this.onChanged = onChanged;

        this.dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar);
        this.b = DialogWordSetPickBinding.inflate(activity.getLayoutInflater());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(b.getRoot());
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        b.wspWord.setText(word);
        b.wspList.setLayoutManager(new LinearLayoutManager(activity));
        b.wspList.setAdapter(adapter);
        b.wspClose.setOnClickListener(v -> dialog.dismiss());
        b.wspDone.setOnClickListener(v -> dialog.dismiss());
        b.wspNewBtn.setOnClickListener(v -> createAndAdd());
        b.wspNewName.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                createAndAdd();
                return true;
            }
            return false;
        });

        boolean compact = activity.getResources().getConfiguration().screenHeightDp < 460;
        ViewGroup.LayoutParams lp = b.wspList.getLayoutParams();
        if (lp != null) {
            lp.height = ResUtil.dp2px(compact ? 140 : 240);
            b.wspList.setLayoutParams(lp);
        }

        dialog.setOnDismissListener(d -> {
            if (onDismissCallback != null) onDismissCallback.run();
        });
        reloadSets();
    }

    /** 被动可选：弹窗真正关闭时回调一次（供非模态词卡恢复外部点击关闭）。 */
    public void setOnDismissCallback(@Nullable Runnable callback) {
        this.onDismissCallback = callback;
    }

    public void show() {
        if (word.isEmpty()) return;
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            int screenW = activity.getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(screenW - ResUtil.dp2px(28), ResUtil.dp2px(540));
            window.setLayout(Math.max(ResUtil.dp2px(260), width), ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
        renderHeader();
    }

    private WordEntry infoTemplate() {
        if (info != null) {
            return new WordEntry(word, info.phonetic, info.pos, info.meaning, info.tags, 0L, WordbookStore.STATUS_UNKNOWN);
        }
        WordEntry fallback = setStore.findSetEntryForWord(word);
        if (fallback != null) {
            return new WordEntry(word, fallback.phonetic, fallback.pos, fallback.meaning, fallback.tags, 0L, WordbookStore.STATUS_UNKNOWN);
        }
        StudyData.Entry base = StudyData.offline(word);
        return new WordEntry(word, base != null ? base.phonetic : "", base != null ? base.pos : StudyData.posForWord(word),
                base != null ? base.meaning : "", StudyData.tagsFor(word), 0L, WordbookStore.STATUS_UNKNOWN);
    }

    private void reloadSets() {
        sets = setStore.orderedSets();
        adapter.notifyDataSetChanged();
        b.wspEmpty.setVisibility(sets.isEmpty() ? View.VISIBLE : View.GONE);
        renderHeader();
    }

    private void renderHeader() {
        List<String> joined = new ArrayList<>();
        for (WordSetStore.WordSet s : sets) {
            if (setStore.hasWord(s.id, word)) joined.add(s.name);
        }
        String prefix = activity.getString(bookStore.isFavorite(word)
                ? R.string.player_study_wordset_picker_stat_book
                : R.string.player_study_wordset_picker_stat_new);
        String tail = joined.isEmpty()
                ? activity.getString(R.string.player_study_wordset_picker_stat_none)
                : activity.getString(R.string.player_study_wordset_picker_stat_joined, TextUtils.join("、", joined));
        b.wspStat.setText(prefix + tail);
    }

    private void createAndAdd() {
        String raw = b.wspNewName.getText() == null ? "" : b.wspNewName.getText().toString();
        String base = raw.trim().isEmpty()
                ? activity.getString(R.string.player_study_wordset_default_new_name)
                : raw;
        String unique = setStore.uniqueSetName(base);
        WordSetStore.WordSet created = setStore.createSet(unique);
        if (created == null) {
            Notify.show(activity.getString(R.string.player_study_wordset_name_duplicate, WordSetStore.cleanName(unique)));
            return;
        }
        setStore.joinSetFromPicker(created.id, infoTemplate(), bookStore);
        b.wspNewName.setText("");
        reloadSets();
        Notify.show(activity.getString(R.string.player_study_wordset_new_and_added_toast, created.name, word));
        notifyChanged();
    }

    private void notifyChanged() {
        if (onChanged != null) onChanged.run();
    }

    private final class PickAdapter extends RecyclerView.Adapter<PickAdapter.Holder> {

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemWordSetPickBinding.inflate(activity.getLayoutInflater(), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            WordSetStore.WordSet s = sets.get(position);
            ItemWordSetPickBinding row = holder.b;
            row.wspCheck.setOnCheckedChangeListener(null);
            row.wspCheck.setChecked(setStore.hasWord(s.id, word));
            row.wspName.setText(s.name);
            row.wspCount.setText(activity.getString(R.string.player_study_wordset_count_fmt, s.words.size()));
            row.wspCheck.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    setStore.joinSetFromPicker(s.id, infoTemplate(), bookStore);
                    Notify.show(activity.getString(R.string.player_study_wordset_added_toast, word, s.name));
                } else {
                    setStore.removeWord(s.id, word);
                    Notify.show(activity.getString(R.string.player_study_wordset_removed_toast, word, s.name));
                }
                row.wspCount.setText(activity.getString(R.string.player_study_wordset_count_fmt,
                        setStore.get(s.id) != null ? setStore.get(s.id).words.size() : s.words.size()));
                renderHeader();
                notifyChanged();
            });
            row.getRoot().setOnClickListener(v -> row.wspCheck.toggle());
        }

        @Override
        public int getItemCount() {
            return sets.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ItemWordSetPickBinding b;

            Holder(ItemWordSetPickBinding binding) {
                super(binding.getRoot());
                this.b = binding;
            }
        }
    }
}
