package com.fongmi.android.tv.ui.adapter;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ItemWordbookBinding;
import com.fongmi.android.tv.databinding.ItemWordbookGroupHeaderBinding;
import com.fongmi.android.tv.databinding.ItemWordbookGroupMoreBinding;
import com.fongmi.android.tv.study.WordEntry;
import com.fongmi.android.tv.study.WordSpeaker;
import com.fongmi.android.tv.study.WordbookStore;
import com.fongmi.android.tv.utils.ResUtil;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 生词本 / 单词集列表适配器（支持分组折叠二级列表）：
 * 分组标题行显示箭头 + 组名 + 数量角标，词条行保持原有生词本 / 单词集两种模式样式，组内超量提供「展开更多」行。
 */
public final class WordbookAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public static final int TYPE_WORD = 0;
    public static final int TYPE_HEADER = 1;
    public static final int TYPE_MORE = 2;

    public interface Listener {
        void onWordClick(@NonNull WordEntry entry);

        void onStatusClick(@NonNull WordEntry entry, @NonNull String status);

        void onRemoveClick(@NonNull WordEntry entry);

        default void onAddSetClick(@NonNull WordEntry entry) {
        }

        default void onSetFavoriteClick(@NonNull WordEntry entry) {
        }

        default void onGroupHeaderClick(@NonNull String groupKey) {
        }

        default void onGroupMoreClick(@NonNull String groupKey) {
        }
    }

    /** 列表行模型：词条行 / 分组标题行 / 组内展开更多行。 */
    public static final class Row {
        public final int type;
        public final WordEntry word;
        public final String groupKey;
        public final String title;
        public final String subText;
        public final boolean open;

        private Row(int type, WordEntry word, String groupKey, String title, String subText, boolean open) {
            this.type = type;
            this.word = word;
            this.groupKey = groupKey == null ? "" : groupKey;
            this.title = title == null ? "" : title;
            this.subText = subText == null ? "" : subText;
            this.open = open;
        }

        public static Row word(WordEntry e) {
            return new Row(TYPE_WORD, e, "", "", "", false);
        }

        public static Row header(String groupKey, String title, String countText, boolean open) {
            return new Row(TYPE_HEADER, null, groupKey, title, countText, open);
        }

        public static Row more(String groupKey, String label) {
            return new Row(TYPE_MORE, null, groupKey, "", label, true);
        }
    }

    private final Listener listener;
    private final List<Row> rows = new ArrayList<>();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT);
    private boolean setMode;
    private Set<String> favoriteWords = Collections.emptySet();
    private int textColor = 0xFFFFFFFF;

    public WordbookAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void submit(List<WordEntry> list) {
        submit(list, false, null);
    }

    public void submit(List<WordEntry> list, boolean setMode, Set<String> favoriteWords) {
        List<Row> flat = new ArrayList<>();
        if (list != null) {
            for (WordEntry e : list) flat.add(Row.word(e));
        }
        submitRows(flat, setMode, favoriteWords);
    }

    public void submitRows(List<Row> list, boolean setMode, Set<String> favoriteWords) {
        rows.clear();
        if (list != null) rows.addAll(list);
        this.setMode = setMode;
        this.favoriteWords = favoriteWords == null ? Collections.emptySet() : new HashSet<>(favoriteWords);
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderHolder(ItemWordbookGroupHeaderBinding.inflate(inflater, parent, false));
        }
        if (viewType == TYPE_MORE) {
            return new MoreHolder(ItemWordbookGroupMoreBinding.inflate(inflater, parent, false));
        }
        return new ViewHolder(ItemWordbookBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row r = rows.get(position);
        if (holder instanceof HeaderHolder) {
            HeaderHolder h = (HeaderHolder) holder;
            h.b.groupArrow.setText(r.open ? "▾" : "▸");
            h.b.groupTitle.setText(r.title);
            h.b.groupCount.setText(r.subText);
            h.b.getRoot().setOnClickListener(v -> listener.onGroupHeaderClick(r.groupKey));
            return;
        }
        if (holder instanceof MoreHolder) {
            MoreHolder m = (MoreHolder) holder;
            m.b.groupMoreBtn.setText(r.subText);
            m.b.groupMoreBtn.setOnClickListener(v -> listener.onGroupMoreClick(r.groupKey));
            return;
        }
        bindWord((ViewHolder) holder, r.word);
    }

    private void bindWord(@NonNull ViewHolder holder, @NonNull WordEntry e) {
        ItemWordbookBinding b = holder.binding;
        Context ctx = b.getRoot().getContext();
        resolveTextColor(ctx);
        b.word.setText(e.word);
        String ph = e.phonetic == null ? "" : e.phonetic;
        b.phonetic.setText(ph);
        b.phonetic.setVisibility(ph.isEmpty() ? View.GONE : View.VISIBLE);
        String pos = e.pos == null || e.pos.isEmpty() ? posFallback(e.word) : e.pos;
        String meaning = e.meaning == null ? "" : e.meaning;
        String gloss = (pos + " " + meaning).trim();
        b.meaning.setText(gloss.isEmpty() ? ctx.getString(R.string.player_study_no_meaning) : gloss);
        b.tags.setText(e.tagText());

        b.speakBtn.setOnClickListener(v -> WordSpeaker.speak(ctx, e.word));

        boolean fav = setMode && favoriteWords.contains(e.word);
        if (setMode) {
            b.tags.setVisibility(e.tags == null || e.tags.isEmpty() ? View.GONE : View.VISIBLE);
            b.time.setVisibility(View.GONE);
            b.statusRow.setVisibility(View.GONE);
            b.addSetBtn.setVisibility(View.GONE);
            b.favToggleBtn.setVisibility(View.VISIBLE);
            b.favToggleBtn.setText(fav ? R.string.player_study_wordset_fav_on_short : R.string.player_study_wordset_fav_short);
            b.favToggleBtn.setTypeface(fav ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            b.setStatusBadge.setVisibility(View.VISIBLE);
            if (fav) {
                String st = WordbookStore.normalizeStatus(e.status);
                b.setStatusBadge.setText(statusText(ctx, st));
                b.setStatusBadge.setTextColor(WordbookStore.STATUS_FUZZY.equals(st) ? 0xFFFFE08A
                        : WordbookStore.STATUS_KNOWN.equals(st) ? 0xFF86EFAC : 0xFFFF9A8E);
            } else {
                b.setStatusBadge.setText(R.string.player_study_wordset_unlearned);
                b.setStatusBadge.setTextColor(0xFF9AA7B8);
            }
            b.removeBtn.setText(R.string.player_study_wordset_remove_short);
            b.removeBtn.setContentDescription(ctx.getString(R.string.player_study_wordset_remove_short));
            b.favToggleBtn.setOnClickListener(v -> listener.onSetFavoriteClick(e));
        } else {
            b.tags.setVisibility(View.VISIBLE);
            b.time.setVisibility(View.VISIBLE);
            b.time.setText(ctx.getString(R.string.player_study_added, timeFormat.format(new Date(Math.max(0L, e.addedAt)))));
            b.statusRow.setVisibility(View.VISIBLE);
            b.addSetBtn.setVisibility(View.VISIBLE);
            b.favToggleBtn.setVisibility(View.GONE);
            b.setStatusBadge.setVisibility(View.GONE);
            b.removeBtn.setText("✕");
            b.removeBtn.setContentDescription(ctx.getString(R.string.player_study_remove));
        }

        String st = WordbookStore.normalizeStatus(e.status);
        styleStatus(b.statusUnknown, WordbookStore.STATUS_UNKNOWN, st);
        styleStatus(b.statusFuzzy, WordbookStore.STATUS_FUZZY, st);
        styleStatus(b.statusKnown, WordbookStore.STATUS_KNOWN, st);
        b.getRoot().setOnClickListener(v -> listener.onWordClick(e));
        b.removeBtn.setOnClickListener(v -> listener.onRemoveClick(e));
        b.addSetBtn.setOnClickListener(v -> listener.onAddSetClick(e));
        b.statusUnknown.setOnClickListener(v -> listener.onStatusClick(e, WordbookStore.STATUS_UNKNOWN));
        b.statusFuzzy.setOnClickListener(v -> listener.onStatusClick(e, WordbookStore.STATUS_FUZZY));
        b.statusKnown.setOnClickListener(v -> listener.onStatusClick(e, WordbookStore.STATUS_KNOWN));
    }

    private static String posFallback(String word) {
        String p = com.fongmi.android.tv.study.StudyData.posForWord(word);
        return p == null ? "" : p;
    }

    private static String statusText(Context ctx, String status) {
        switch (WordbookStore.normalizeStatus(status)) {
            case WordbookStore.STATUS_FUZZY -> {
                return ctx.getString(R.string.player_study_status_fuzzy);
            }
            case WordbookStore.STATUS_KNOWN -> {
                return ctx.getString(R.string.player_study_status_known);
            }
            default -> {
                return ctx.getString(R.string.player_study_status_unknown);
            }
        }
    }

    private void styleStatus(TextView btn, String status, String current) {
        boolean active = status.equals(current);
        int fill, stroke, color;
        if (active && WordbookStore.STATUS_FUZZY.equals(status)) {
            fill = 0x33FBBF24;
            stroke = 0xFFFBBF24;
            color = 0xFFFFE08A;
        } else if (active && WordbookStore.STATUS_KNOWN.equals(status)) {
            fill = 0x334ADE80;
            stroke = 0xFF4ADE80;
            color = 0xFFA7F3C4;
        } else if (active) {
            fill = 0x33FF6B5E;
            stroke = 0xFFFF7B6B;
            color = 0xFFFFC0B6;
        } else {
            fill = 0x1AFFFFFF;
            stroke = 0x40FFFFFF;
            color = textColor;
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(ResUtil.dp2px(16));
        bg.setColor(fill);
        bg.setStroke(ResUtil.dp2px(1), stroke);
        btn.setBackground(bg);
        btn.setTextColor(color);
        btn.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        btn.setPadding(ResUtil.dp2px(10), ResUtil.dp2px(4), ResUtil.dp2px(10), ResUtil.dp2px(4));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    }

    private void resolveTextColor(Context ctx) {
        if (ctx == null) return;
        TypedValue tv = new TypedValue();
        if (ctx.getTheme().resolveAttribute(R.attr.webhtvColorOnWallpaper, tv, true)) textColor = tv.data;
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {
        final ItemWordbookBinding binding;

        ViewHolder(ItemWordbookBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }

    static final class HeaderHolder extends RecyclerView.ViewHolder {
        final ItemWordbookGroupHeaderBinding b;

        HeaderHolder(ItemWordbookGroupHeaderBinding binding) {
            super(binding.getRoot());
            this.b = binding;
        }
    }

    static final class MoreHolder extends RecyclerView.ViewHolder {
        final ItemWordbookGroupMoreBinding b;

        MoreHolder(ItemWordbookGroupMoreBinding binding) {
            super(binding.getRoot());
            this.b = binding;
        }
    }
}
