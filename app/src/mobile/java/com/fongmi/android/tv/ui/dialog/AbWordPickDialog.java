package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogAbWordPickBinding;
import com.fongmi.android.tv.databinding.ItemAbWordPickBinding;
import com.fongmi.android.tv.databinding.ItemAbWordPickGroupBinding;
import com.fongmi.android.tv.study.AbWordPolicy;
import com.fongmi.android.tv.study.DictionaryRepository;
import com.fongmi.android.tv.study.DictEntry;
import com.fongmi.android.tv.study.StudyData;
import com.fongmi.android.tv.study.WordEntry;
import com.fongmi.android.tv.study.WordListImportPolicy;
import com.fongmi.android.tv.study.WordSetLevelPolicy;
import com.fongmi.android.tv.study.WordSetStore;
import com.fongmi.android.tv.study.WordbookStore;
import com.fongmi.android.tv.study.WordTrainPolicy;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * AB 片段选词弹窗（与网页 abWordSheet 一致）：按推荐优先级分组展示去重后的片段单词、默认勾选推荐词、
 * 支持只选未掌握 / 全选 / 清空、缺释义「查词补全」联动词卡，勾选后按级别分组开始 AB 选词训练。
 */
public final class AbWordPickDialog {

    public interface OnStartListener {
        /** groupSizes 与 groupLabels 一一对应（按级别分组后的各组词数/显示名，与 words 顺序一致）。 */
        void onStart(List<String> words, String scopeLabel, String scopeKind,
                     List<Integer> groupSizes, List<String> groupLabels);
    }

    private final Activity activity;
    private final Dialog dialog;
    private final DialogAbWordPickBinding b;
    private final WordbookStore store;
    private final WordSetStore setStore;
    private final String rangeLabel;
    @Nullable private final OnStartListener listener;

    private static final String PREF_LEVEL = "ab_pick_level";
    private static final String PREF_BUDGET = "ab_pick_budget";

    private List<AbWordPolicy.Item> items;
    /** 列表行：级别组头（{@link AbWordPolicy.LevelGroup}）或单词（{@link AbWordPolicy.Item}）交替排列。 */
    private final List<Object> display = new ArrayList<>();
    private AbWordPolicy.Plan plan;
    private String level;
    private int budget;
    private boolean showBasic;
    private final Set<String> selected = new LinkedHashSet<>();
    private final PickAdapter adapter = new PickAdapter();
    private final Runnable storeChangeListener;
    private final Runnable setChangeListener;

    public AbWordPickDialog(@NonNull Activity activity, @NonNull List<AbWordPolicy.Item> rawItems,
                            @NonNull String rangeLabel, @Nullable OnStartListener listener) {
        this.activity = activity;
        this.rangeLabel = rangeLabel;
        this.listener = listener;
        this.store = WordbookStore.shared(activity);
        this.setStore = WordSetStore.shared(activity);
        this.dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar);
        this.storeChangeListener = () -> {
            if (this.dialog.isShowing()) refreshItems(false);
        };
        this.setChangeListener = () -> {
            if (this.dialog.isShowing()) refreshItems(false);
        };
        this.b = DialogAbWordPickBinding.inflate(activity.getLayoutInflater());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(b.getRoot());
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        SharedPreferences prefs = activity.getSharedPreferences("webhtv_study", Context.MODE_PRIVATE);
        this.level = prefs.getString(PREF_LEVEL, AbWordPolicy.LEVEL_ALL);
        this.budget = normalizeBudget(prefs.getInt(PREF_BUDGET, AbWordPolicy.DEFAULT_BUDGET));
        this.items = enrichItems(rawItems);
        recomputePlan();
        applyRecommendedSelection();

        b.abwList.setLayoutManager(new LinearLayoutManager(activity));
        b.abwList.setAdapter(adapter);

        b.abwClose.setOnClickListener(v -> dialog.dismiss());
        b.abwCancel.setOnClickListener(v -> dialog.dismiss());
        b.abwUnmastered.setOnClickListener(v -> applyMode(AbWordPolicy.MODE_UNMASTERED));
        b.abwAll.setOnClickListener(v -> applyMode(AbWordPolicy.MODE_ALL));
        b.abwNone.setOnClickListener(v -> applyMode(AbWordPolicy.MODE_NONE));
        b.abwLevel.setOnClickListener(v -> showLevelPicker());
        b.abwBudget.setOnClickListener(v -> showBudgetPicker());
        b.abwBasic.setOnClickListener(v -> toggleBasic());
        b.abwStart.setOnClickListener(v -> startChosen());
        dialog.setOnDismissListener(d -> {
            store.removeChangeListener(storeChangeListener);
            setStore.removeChangeListener(setChangeListener);
        });

        adjustWindowAndListHeight();
        bindHeader();
        bindFooter();
    }

    private void adjustWindowAndListHeight() {
        boolean compact = activity.getResources().getConfiguration().screenHeightDp < 460;
        int listH = ResUtil.dp2px(compact ? 170 : 290);
        ViewGroup.LayoutParams lp = b.abwList.getLayoutParams();
        if (lp != null && lp.height != listH) {
            lp.height = listH;
            b.abwList.setLayoutParams(lp);
        }
    }

    public void show() {
        store.addChangeListener(storeChangeListener);
        setStore.addChangeListener(setChangeListener);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            int screenW = activity.getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(screenW - ResUtil.dp2px(28), ResUtil.dp2px(560));
            window.setLayout(Math.max(ResUtil.dp2px(260), width), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private static int normalizeBudget(int raw) {
        for (int opt : AbWordPolicy.BUDGET_OPTIONS) {
            if (opt == raw) return raw;
        }
        return AbWordPolicy.DEFAULT_BUDGET;
    }

    private void savePrefs() {
        activity.getSharedPreferences("webhtv_study", Context.MODE_PRIVATE).edit()
                .putString(PREF_LEVEL, level)
                .putInt(PREF_BUDGET, budget)
                .apply();
    }

    private void recomputePlan() {
        plan = AbWordPolicy.recommend(items, level, budget);
        // 片段全是基础词（无考纲词/其他词）时 plan 从 basic 兜底推荐，此时必须展示基础词避免列表为空
        boolean basicFallback = plan.syllabus.isEmpty() && plan.others.isEmpty();
        boolean showBasicNow = showBasic || basicFallback;
        // 与开始训练使用同一份推荐优先级顺序，只在这里决定是否隐藏基础高频
        List<AbWordPolicy.Item> ordered = new ArrayList<>();
        for (AbWordPolicy.Item it : AbWordPolicy.trainingOrder(plan, items)) {
            if (!showBasicNow && plan.basic.contains(it)) continue;
            ordered.add(it);
        }
        display.clear();
        for (AbWordPolicy.LevelGroup g : AbWordPolicy.groupByLevel(ordered)) {
            display.add(g);
            display.addAll(g.items);
        }
    }

    private String groupTitle(String level) {
        if (AbWordPolicy.GROUP_BASIC.equals(level)) {
            return activity.getString(R.string.player_study_ab_pick_group_basic);
        }
        return StudyData.levelLabel(level);
    }

    private void toggleGroup(AbWordPolicy.LevelGroup g) {
        boolean all = !g.items.isEmpty();
        for (AbWordPolicy.Item it : g.items) {
            if (!selected.contains(it.word)) {
                all = false;
                break;
            }
        }
        for (AbWordPolicy.Item it : g.items) {
            if (all) selected.remove(it.word);
            else selected.add(it.word);
        }
        adapter.notifyDataSetChanged();
        bindFooter();
    }

    private void applyRecommendedSelection() {
        selected.clear();
        if (plan != null) {
            for (AbWordPolicy.Item it : plan.recommended) selected.add(it.word);
        }
        if (selected.isEmpty() && plan != null && plan.syllabus.isEmpty() && plan.others.isEmpty()
                && plan.basic.isEmpty()) {
            selected.addAll(AbWordPolicy.defaultSelection(items));
        }
    }

    private void showLevelPicker() {
        final List<String> options = new ArrayList<>();
        options.add(AbWordPolicy.LEVEL_ALL);
        Set<String> present = new HashSet<>();
        for (AbWordPolicy.Item it : items) present.addAll(AbWordPolicy.syllabusTags(it));
        for (String tag : WordListImportPolicy.LEVEL_TAGS) {
            if (!tag.isEmpty() && present.contains(tag) && !options.contains(tag)) options.add(tag);
        }
        String[] labels = new String[options.size()];
        int checked = 0;
        for (int i = 0; i < options.size(); i++) {
            String opt = options.get(i);
            labels[i] = AbWordPolicy.LEVEL_ALL.equals(opt)
                    ? activity.getString(R.string.player_study_ab_pick_level_all)
                    : StudyData.levelLabel(opt);
            if (opt.equals(level)) checked = i;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.player_study_ab_pick_level_title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    level = options.get(which);
                    savePrefs();
                    d.dismiss();
                    recomputePlan();
                    applyRecommendedSelection();
                    adapter.notifyDataSetChanged();
                    bindHeader();
                    bindFooter();
                })
                .show();
    }

    private void showBudgetPicker() {
        final int[] options = AbWordPolicy.BUDGET_OPTIONS;
        String[] labels = new String[options.length];
        int checked = 0;
        for (int i = 0; i < options.length; i++) {
            labels[i] = options[i] <= 0
                    ? activity.getString(R.string.player_study_ab_pick_budget_unlimited)
                    : activity.getString(R.string.player_study_ab_pick_budget_fmt, options[i]);
            if (options[i] == budget) checked = i;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.player_study_ab_pick_budget_title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    budget = normalizeBudget(options[which]);
                    savePrefs();
                    d.dismiss();
                    recomputePlan();
                    applyRecommendedSelection();
                    adapter.notifyDataSetChanged();
                    bindHeader();
                    bindFooter();
                })
                .show();
    }

    private void toggleBasic() {
        showBasic = !showBasic;
        recomputePlan();
        adapter.notifyDataSetChanged();
        bindFooter();
    }

    private void bindHeader() {
        String sub = activity.getString(R.string.player_study_ab_pick_sub, rangeLabel, items.size());
        if (plan != null) {
            sub += "\n" + activity.getString(R.string.player_study_ab_pick_funnel_fmt,
                    items.size(), plan.syllabus.size(), plan.basic.size(), plan.recommended.size());
        }
        b.abwSub.setText(sub);
    }

    private void bindOptionChips() {
        String lv = AbWordPolicy.LEVEL_ALL.equals(level)
                ? activity.getString(R.string.player_study_ab_pick_level_all)
                : StudyData.levelLabel(level);
        b.abwLevel.setText(activity.getString(R.string.player_study_ab_pick_level_fmt, lv));
        b.abwBudget.setText(budget <= 0
                ? activity.getString(R.string.player_study_ab_pick_budget_unlimited)
                : activity.getString(R.string.player_study_ab_pick_budget_fmt, budget));
        b.abwBasic.setText(showBasic
                ? R.string.player_study_ab_pick_basic_collapse
                : R.string.player_study_ab_pick_basic_expand);
    }

    private void applyMode(String mode) {
        selected.clear();
        selected.addAll(AbWordPolicy.selectMode(mode, items));
        adapter.notifyDataSetChanged();
        bindFooter();
    }

    private void refreshItems(boolean keepScroll) {
        int firstPos = 0;
        int scrollY = 0;
        LinearLayoutManager lm = (LinearLayoutManager) b.abwList.getLayoutManager();
        View first = b.abwList.getChildAt(0);
        if (keepScroll && lm != null && first != null) {
            firstPos = lm.findFirstVisibleItemPosition();
            scrollY = first.getTop();
        }
        items = enrichItems(items);
        // 若用户在全选后改状态，勾选保持不动（与网页 refreshAbWordSheet 一致）
        recomputePlan();
        adapter.notifyDataSetChanged();
        if (keepScroll && lm != null && firstPos >= 0) {
            lm.scrollToPositionWithOffset(firstPos, scrollY);
        }
        bindHeader();
        bindFooter();
    }

    private List<AbWordPolicy.Item> enrichItems(List<AbWordPolicy.Item> source) {
        return AbWordPolicy.enrich(source, store::get, setStore::findSetEntryForWord, this::onlineGlossOf,
                new AbWordPolicy.SetMetaLookup() {
                    @Override
                    public List<String> setTags(String word) {
                        return WordSetLevelPolicy.collectTags(setStore.orderedSets(), word);
                    }

                    @Override
                    public int setCount(String word) {
                        return setStore.setNamesOf(word).size();
                    }
                });
    }

    @Nullable
    private AbWordPolicy.Gloss onlineGlossOf(String word) {
        DictionaryRepository.Result cached = DictionaryRepository.cachedOnline(word);
        if (cached == null) return null;
        String ph = cached.phonetic == null ? "" : cached.phonetic;
        String pos = "";
        String meaning = "";
        for (DictEntry e : cached.entries) {
            if (e == null) continue;
            if (pos.isEmpty() && !TextUtils.isEmpty(e.pos)) pos = StudyData.normalizePos(e.pos);
            if (meaning.isEmpty() && !TextUtils.isEmpty(e.meaning)
                    && !DictionaryRepository.LOADING_TEXT.equals(e.meaning)) meaning = e.meaning;
        }
        if (meaning.isEmpty() && !TextUtils.isEmpty(cached.zh)) meaning = cached.zh;
        return new AbWordPolicy.Gloss(ph, pos, meaning);
    }

    private void bindFooter() {
        int total = items.size();
        int n = selected.size();
        b.abwCount.setText(activity.getString(R.string.player_study_ab_pick_count, n, total));
        b.abwStart.setText(activity.getString(R.string.player_study_ab_pick_start, n));
        b.abwStart.setEnabled(n > 0);
        b.abwStart.setAlpha(n > 0 ? 1f : 0.45f);
        int missing = 0;
        for (AbWordPolicy.Item it : items) {
            if (TextUtils.isEmpty(it.meaning)) missing++;
        }
        String note = activity.getString(R.string.player_study_ab_pick_note);
        if (missing > 0) note += activity.getString(R.string.player_study_ab_pick_missing_note, missing);
        if (plan != null && plan.truncated > 0) {
            note += activity.getString(R.string.player_study_ab_pick_truncated_fmt, plan.truncated);
        }
        b.abwNote.setText(note);
        bindOptionChips();
    }

    private void startChosen() {
        List<String> chosen = new ArrayList<>();
        List<Integer> groupSizes = new ArrayList<>();
        List<String> groupLabels = new ArrayList<>();
        // 按级别顺序（初中→…→GRE→未分级→基础高频）输出，同级别内保持推荐优先级顺序；组界用于训练分批
        for (AbWordPolicy.LevelGroup g : AbWordPolicy.groupByLevel(AbWordPolicy.trainingOrder(plan, items))) {
            int before = chosen.size();
            for (AbWordPolicy.Item it : g.items) {
                if (selected.contains(it.word)) chosen.add(it.word);
            }
            int n = chosen.size() - before;
            if (n > 0) {
                groupSizes.add(n);
                groupLabels.add(groupTitle(g.level));
            }
        }
        if (chosen.isEmpty()) {
            Notify.show(R.string.player_study_ab_pick_none_selected);
            return;
        }
        String label = rangeLabel;
        dialog.dismiss();
        if (listener != null) listener.onStart(chosen, label, WordTrainPolicy.SCOPE_AB, groupSizes, groupLabels);
    }

    private String localizedStatus(String status) {
        switch (WordbookStore.normalizeStatus(status)) {
            case WordbookStore.STATUS_FUZZY -> {
                return activity.getString(R.string.player_study_status_fuzzy);
            }
            case WordbookStore.STATUS_KNOWN -> {
                return activity.getString(R.string.player_study_status_known);
            }
            default -> {
                return activity.getString(R.string.player_study_status_unknown);
            }
        }
    }

    private int statusColor(String status) {
        switch (WordbookStore.normalizeStatus(status)) {
            case WordbookStore.STATUS_FUZZY -> {
                return 0xFFFFE08A;
            }
            case WordbookStore.STATUS_KNOWN -> {
                return 0xFFA7F3C4;
            }
            default -> {
                return 0xFFFF8A7A;
            }
        }
    }

    private final class PickAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_ITEM = 0;
        private static final int TYPE_GROUP = 1;

        @Override
        public int getItemViewType(int position) {
            return display.get(position) instanceof AbWordPolicy.LevelGroup ? TYPE_GROUP : TYPE_ITEM;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TYPE_GROUP) {
                return new GroupHolder(ItemAbWordPickGroupBinding.inflate(activity.getLayoutInflater(), parent, false));
            }
            return new ItemHolder(ItemAbWordPickBinding.inflate(activity.getLayoutInflater(), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object row = display.get(position);
            if (holder instanceof GroupHolder) bindGroup((GroupHolder) holder, (AbWordPolicy.LevelGroup) row);
            else bindItem((ItemHolder) holder, (AbWordPolicy.Item) row);
        }

        private void bindGroup(GroupHolder holder, AbWordPolicy.LevelGroup g) {
            ItemAbWordPickGroupBinding row = holder.b;
            row.abwGroupTitle.setText(groupTitle(g.level));
            row.abwGroupCount.setText(activity.getString(R.string.player_study_ab_pick_group_words_fmt, g.items.size()));
            boolean all = !g.items.isEmpty();
            for (AbWordPolicy.Item it : g.items) {
                if (!selected.contains(it.word)) {
                    all = false;
                    break;
                }
            }
            row.abwGroupToggle.setText(all
                    ? R.string.player_study_ab_pick_group_clear
                    : R.string.player_study_ab_pick_group_select);
            row.abwGroupToggle.setOnClickListener(v -> toggleGroup(g));
        }

        private void bindItem(ItemHolder holder, AbWordPolicy.Item it) {
            ItemAbWordPickBinding row = holder.b;
            row.abwCheck.setOnCheckedChangeListener(null);
            row.abwCheck.setChecked(selected.contains(it.word));
            row.abwCheck.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) selected.add(it.word);
                else selected.remove(it.word);
                adapter.notifyDataSetChanged();
                bindFooter();
            });
            row.getRoot().setOnClickListener(v -> row.abwCheck.toggle());

            row.abwWord.setText(it.word);
            String ph = it.phonetic == null ? "" : it.phonetic.replace("/", "").trim();
            row.abwPhonetic.setVisibility(ph.isEmpty() ? View.GONE : View.VISIBLE);
            row.abwPhonetic.setText("/" + ph + "/");
            row.abwPos.setVisibility(TextUtils.isEmpty(it.pos) ? View.GONE : View.VISIBLE);
            row.abwPos.setText(it.pos);

            if (TextUtils.isEmpty(it.meaning)) {
                row.abwMeaning.setText(R.string.player_study_ab_pick_missing);
                row.abwMeaning.setTextColor(0xFFB4BEC9);
                row.abwLookup.setVisibility(View.VISIBLE);
            } else {
                row.abwMeaning.setText(it.meaning);
                row.abwMeaning.setTextColor(0xFFE8F1FF);
                row.abwLookup.setVisibility(View.GONE);
            }
            row.abwLookup.setOnClickListener(v -> {
                new WordCardDialog(activity, it.word, null, () -> {
                    if (dialog.isShowing()) refreshItems(true);
                }).show();
            });

            row.abwCountTag.setText(activity.getString(R.string.player_study_ab_pick_count_fmt, it.count));
            if (it.inBook) {
                row.abwStatusTag.setText(localizedStatus(it.status));
                row.abwStatusTag.setTextColor(statusColor(it.status));
                row.abwStatusTag.setContentDescription(null);
            } else if (it.listed) {
                row.abwStatusTag.setText(R.string.player_study_ab_pick_status_listed);
                row.abwStatusTag.setTextColor(0xFF8FC2FF);
                row.abwStatusTag.setContentDescription(activity.getString(R.string.player_study_ab_pick_status_listed_hint));
            } else {
                row.abwStatusTag.setText(R.string.player_study_ab_pick_status_new);
                row.abwStatusTag.setTextColor(0xFFB4BEC9);
                row.abwStatusTag.setContentDescription(null);
            }
            boolean hasLevel = !AbWordPolicy.syllabusTags(it).isEmpty();
            int tier = AbWordPolicy.tierOfRank(it.lexiconRank);
            if (hasLevel && tier >= 2) {
                row.abwTierTag.setVisibility(View.VISIBLE);
                row.abwTierTag.setText(tier == 2
                        ? R.string.player_study_ab_pick_tier_advance
                        : R.string.player_study_ab_pick_tier_high);
            } else {
                row.abwTierTag.setVisibility(View.GONE);
            }
        }

        @Override
        public int getItemCount() {
            return display.size();
        }

        final class ItemHolder extends RecyclerView.ViewHolder {
            final ItemAbWordPickBinding b;

            ItemHolder(ItemAbWordPickBinding binding) {
                super(binding.getRoot());
                this.b = binding;
            }
        }

        final class GroupHolder extends RecyclerView.ViewHolder {
            final ItemAbWordPickGroupBinding b;

            GroupHolder(ItemAbWordPickGroupBinding binding) {
                super(binding.getRoot());
                this.b = binding;
            }
        }
    }

    /** 供外部复用：把选词字符串列表转成训练 WordEntry（优先实时生词本字段）。 */
    public static List<WordEntry> buildTrainEntries(List<String> words, WordbookStore store) {
        return buildTrainEntries(words, store, null);
    }

    /**
     * 3 参重载：额外带入导入词表条目与分级标签，让训练卡片显示的级别与选词分组一致。
     * setStore 为 null 时保持原 2 参行为。
     */
    public static List<WordEntry> buildTrainEntries(List<String> words, WordbookStore store, WordSetStore setStore) {
        List<WordEntry> out = new ArrayList<>();
        if (words == null) return out;
        for (String raw : words) {
            String w = AbWordPolicy.normalizeWord(raw);
            if (w.isEmpty()) continue;
            WordEntry live = store != null ? store.get(w) : null;
            WordEntry setEntry = setStore != null ? setStore.findSetEntryForWord(w) : null;
            List<String> setTags = setStore != null
                    ? WordSetLevelPolicy.collectTags(setStore.orderedSets(), w) : new ArrayList<>();
            StudyData.Entry base = StudyData.offline(w);
            if (live != null) {
                WordEntry copy = WordTrainPolicy.copyEntry(live);
                if (TextUtils.isEmpty(copy.phonetic)) {
                    copy.phonetic = firstNonEmpty(setEntry != null ? setEntry.phonetic : "",
                            base != null ? base.phonetic : "");
                }
                if (TextUtils.isEmpty(copy.pos)) {
                    copy.pos = firstNonEmpty(setEntry != null ? setEntry.pos : "",
                            base != null ? StudyData.normalizePos(base.pos) : StudyData.posForWord(w));
                }
                if (TextUtils.isEmpty(copy.meaning)) {
                    copy.meaning = firstNonEmpty(setEntry != null ? setEntry.meaning : "",
                            base != null ? base.meaning : "");
                }
                if (!setTags.isEmpty()) {
                    copy.tags = new ArrayList<>(setTags);
                } else if (!hasRealTag(copy.tags)) {
                    copy.tags = new ArrayList<>(StudyData.tagsFor(w));
                }
                out.add(copy);
            } else {
                String ph = firstNonEmpty(setEntry != null ? setEntry.phonetic : "",
                        base != null ? base.phonetic : "");
                String pos = firstNonEmpty(setEntry != null ? setEntry.pos : "",
                        base != null ? StudyData.normalizePos(base.pos) : "");
                String meaning = firstNonEmpty(setEntry != null ? setEntry.meaning : "",
                        base != null ? base.meaning : "");
                List<String> tags = !setTags.isEmpty()
                        ? new ArrayList<>(setTags) : new ArrayList<>(StudyData.tagsFor(w));
                out.add(new WordEntry(w, ph, pos, meaning, tags,
                        System.currentTimeMillis(), WordbookStore.STATUS_UNKNOWN));
            }
        }
        return out;
    }

    private static String firstNonEmpty(String a, String b) {
        return !TextUtils.isEmpty(a) ? a : (b == null ? "" : b);
    }

    private static boolean hasRealTag(List<String> tags) {
        if (tags == null || tags.isEmpty()) return false;
        for (String tag : tags) {
            if (tag == null) continue;
            String v = tag.trim();
            if (!v.isEmpty() && !StudyData.LEVEL_NONE.equals(v)) return true;
        }
        return false;
    }
}
