package com.fongmi.android.tv.ui.dialog;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogWordCardBinding;
import com.fongmi.android.tv.study.DictEntry;
import com.fongmi.android.tv.study.DictionaryRepository;
import com.fongmi.android.tv.study.LemmaEngine;
import com.fongmi.android.tv.study.LemmaItem;
import com.fongmi.android.tv.study.StudyData;
import com.fongmi.android.tv.study.StudyLayoutPolicy;
import com.fongmi.android.tv.study.WordAudioPlayer;
import com.fongmi.android.tv.study.WordEntry;
import com.fongmi.android.tv.study.WordSetCardPolicy;
import com.fongmi.android.tv.study.WordSetLevelPolicy;
import com.fongmi.android.tv.study.WordSetStore;
import com.fongmi.android.tv.study.WordCardPlacement;
import com.fongmi.android.tv.study.WordbookStore;
import com.fongmi.android.tv.utils.MobileWindow;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.flexbox.FlexboxLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * 词条卡片（查词弹窗）：显示单词、音标、考试分级、单词原型（可点击切换查询原形）、释义、收藏与学习状态。
 * 离线词库 / 由词形反推原形释义优先展示，随后在线补全。
 */
public final class WordCardDialog {

    public interface Listener {
        void onWordbookChanged();
    }

    /** 由播放页实现：词卡「在字幕中查找」把当前查询词带回宿主播放页的字幕搜索。 */
    public interface OnSubSearchListener {
        void onFindWordInSubtitles(String word);
    }

    private static final int C_TEXT = 0xFFF2F7FF;
    private static final int C_BASE = 0xFF9FC8FF;
    private static final int C_FORM = 0xFFA9BBD4;
    private static final int C_GLOSS = 0xFF8C9CB4;
    private static final int C_POS = 0xFF9FC8FF;

    private static final int C_BTN_FILL = 0xFF22324A;
    private static final int C_BTN_STROKE = 0xFF3F5B84;
    private static final int C_BTN_TEXT = 0xFFC8D4E6;

    private final Activity activity;
    private final WordbookStore store;
    private final Listener listener;
    private final Runnable onDismiss;
    private final Dialog dialog;
    private final DialogWordCardBinding b;

    private String word = "";
    private DictionaryRepository.Result current;
    private List<String> setCardTags;
    private int token;

    // 非模态锚定模式状态（仅播放页查词走 showAnchored 时启用；原 show() 居中模态行为不变）
    private boolean nonModal;
    private float anchorX;
    private float anchorY;
    private boolean hasAnchor;
    private boolean suppressOutsideDismiss;
    private boolean suppressDismissCallbacks;
    private boolean dismissDelivered;
    private final List<Runnable> extraDismissCallbacks = new ArrayList<>();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable outsideDismissTask;

    public WordCardDialog(Activity activity, String word, Listener listener) {
        this(activity, word, listener, null);
    }

    public WordCardDialog(Activity activity, String word, Listener listener, Runnable onDismiss) {
        this.activity = activity;
        this.store = WordbookStore.shared(activity);
        this.listener = listener;
        this.onDismiss = onDismiss;
        this.dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar) {
            @Override
            public boolean onTouchEvent(MotionEvent event) {
                if (nonModal) {
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_OUTSIDE) {
                        scheduleOutsideDismiss();
                        return true;
                    }
                    if (action == MotionEvent.ACTION_DOWN) cancelOutsideDismiss();
                }
                return super.onTouchEvent(event);
            }
        };
        this.b = DialogWordCardBinding.inflate(activity.getLayoutInflater());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(b.getRoot());
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        applyResponsivePadding();
        this.word = StudyData.normalizeSearchText(word);
        this.outsideDismissTask = () -> {
            if (nonModal && !suppressOutsideDismiss && dialog.isShowing()) dismiss();
        };
        bindActions();
    }

    /** 手机 / 平板、竖屏 / 横屏的卡片内边距与字号：平板更宽松，手机横屏收紧上下留白。 */
    private void applyResponsivePadding() {
        boolean pad = activity.getResources().getConfiguration().smallestScreenWidthDp >= 600;
        boolean compact = StudyLayoutPolicy.compactHeight(activity.getResources().getConfiguration().screenHeightDp);
        if (pad) {
            b.cardBody.setPadding(ResUtil.dp2px(24), ResUtil.dp2px(18), ResUtil.dp2px(20), ResUtil.dp2px(18));
            b.word.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        } else if (compact) {
            b.cardBody.setPadding(ResUtil.dp2px(18), ResUtil.dp2px(10), ResUtil.dp2px(14), ResUtil.dp2px(10));
        }
    }

    private void bindActions() {
        b.closeBtn.setOnClickListener(v -> dismiss());
        b.speakBtn.setOnClickListener(v -> WordAudioPlayer.speak(activity, word, current != null ? current.audio : ""));
        boolean canFindSub = activity instanceof OnSubSearchListener;
        b.findSubBtn.setVisibility(canFindSub ? View.VISIBLE : View.GONE);
        b.findSubBtn.setOnClickListener(v -> {
            if (!(activity instanceof OnSubSearchListener) || word.isEmpty()) return;
            String target = word;
            dismiss();
            ((OnSubSearchListener) activity).onFindWordInSubtitles(target);
        });
        b.favBtn.setOnClickListener(v -> toggleFavorite());
        b.addSetBtn.setOnClickListener(v -> openSetPicker());
        b.statusUnknown.setOnClickListener(v -> setStatus(WordbookStore.STATUS_UNKNOWN));
        b.statusFuzzy.setOnClickListener(v -> setStatus(WordbookStore.STATUS_FUZZY));
        b.statusKnown.setOnClickListener(v -> setStatus(WordbookStore.STATUS_KNOWN));
        dialog.setOnDismissListener(d -> {
            cancelOutsideDismiss();
            WordAudioPlayer.stop();
            if (listener != null) listener.onWordbookChanged();
            if (dismissDelivered) return;
            dismissDelivered = true;
            List<Runnable> callbacks = new ArrayList<>(extraDismissCallbacks);
            extraDismissCallbacks.clear();
            if (suppressDismissCallbacks) return;
            for (Runnable cb : callbacks) {
                try {
                    cb.run();
                } catch (Throwable ignored) {
                }
            }
            if (onDismiss != null) onDismiss.run();
        });
    }

    public void show() {
        dialog.show();
        final Window window = dialog.getWindow();
        if (window != null) {
            boolean pad = activity.getResources().getConfiguration().smallestScreenWidthDp >= 600;
            float density = activity.getResources().getDisplayMetrics().density;
            int width = StudyLayoutPolicy.wordCardWidthPx(MobileWindow.getWidth(activity), pad, density);
            final int maxH = StudyLayoutPolicy.wordCardMaxHeightPx(MobileWindow.getHeight(activity), density);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
            // 释义较多时限制卡片高度不超过当前窗口的 80%，超出部分在卡片内滚动
            b.getRoot().post(() -> {
                int contentH = b.getRoot().getHeight();
                if (contentH > maxH) window.setLayout(width, maxH);
            });
        }
        load(word);
    }

    /**
     * 非模态锚定展示 / 原位刷新（对齐网页 placeDictCard + lookupWord 会话复用）：
     * 首次打开才 show 窗口；已打开时点另一个词不 dismiss 再 show，直接换词并移动位置，
     * 所有 onDismiss 汇总到真正关闭时统一执行一次，保证首次查词的播放恢复不丢失。
     */
    public void showAnchored(String targetWord, float rawX, float rawY, Runnable extraOnDismiss) {
        nonModal = true;
        hasAnchor = rawX >= 0f && rawY >= 0f;
        anchorX = rawX;
        anchorY = rawY;
        cancelOutsideDismiss();
        if (extraOnDismiss != null) extraDismissCallbacks.add(extraOnDismiss);
        configureNonModalWindow();
        if (!dialog.isShowing()) {
            dismissDelivered = false;
            dialog.show();
            configureNonModalWindow();
            placeCard();
        }
        load(targetWord);
        b.getRoot().post(this::placeCard);
    }

    private void configureNonModalWindow() {
        Window window = dialog.getWindow();
        if (window == null) return;
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.TOP | Gravity.START);
        dialog.setCanceledOnTouchOutside(false);
    }

    /** 复刻网页 placeDictCard：夹在所依附屏幕边界内，内容变化后重算高度与落点。 */
    private void placeCard() {
        if (!nonModal || !dialog.isShowing() || dialog.getWindow() == null || !hasAnchor) return;
        Window window = dialog.getWindow();
        int hostW = MobileWindow.getWidth(activity);
        int hostH = MobileWindow.getHeight(activity);
        boolean pad = activity.getResources().getConfiguration().smallestScreenWidthDp >= 600;
        float density = activity.getResources().getDisplayMetrics().density;
        int padPx = ResUtil.dp2px(10);
        int gapPx = ResUtil.dp2px(18);
        int width = StudyLayoutPolicy.wordCardWidthPx(hostW, pad, density);
        int maxH = Math.min(StudyLayoutPolicy.wordCardMaxHeightPx(hostH, density), hostH - padPx * 2);
        maxH = Math.max(ResUtil.dp2px(120), maxH);

        int contentH = maxH;
        if (b.getRoot().getChildCount() > 0) {
            View child = b.getRoot().getChildAt(0);
            child.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            contentH = child.getMeasuredHeight();
        }
        int height = Math.max(ResUtil.dp2px(80), Math.min(maxH, contentH));
        int[] pos = WordCardPlacement.place(anchorX, anchorY, width, height, hostW, hostH, padPx, gapPx);

        WindowManager.LayoutParams lp = window.getAttributes();
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.width = width;
        lp.height = height;
        lp.x = pos[0];
        lp.y = pos[1];
        window.setAttributes(lp);
    }

    private void scheduleOutsideDismiss() {
        cancelOutsideDismiss();
        if (suppressOutsideDismiss) return;
        uiHandler.postDelayed(outsideDismissTask, 100L);
    }

    private void cancelOutsideDismiss() {
        uiHandler.removeCallbacks(outsideDismissTask);
    }

    public void dismiss() {
        cancelOutsideDismiss();
        try {
            dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    /** 宿主销毁时静默关闭，不执行累积的恢复播放回调。 */
    public void dismissWithoutCallbacks() {
        suppressDismissCallbacks = true;
        dismiss();
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    /** 在卡片内切换查询单词（点击原型按钮时调用）。 */
    public void load(String raw) {
        WordAudioPlayer.stop();
        word = StudyData.normalizeSearchText(raw);
        final int myToken = ++token;
        b.word.setText(word);
        b.phonetic.setText("");
        b.phonetic.setVisibility(View.GONE);
        b.tags.removeAllViews();
        b.lemmaRow.setVisibility(View.GONE);
        b.lemmaList.removeAllViews();
        b.body.removeAllViews();
        b.source.setText(R.string.player_study_loading);
        current = DictionaryRepository.lookupLocal(word);
        setCardTags = null;
        if (!current.online) {
            // 内置 ECDICT 词库已给出完整词条，不再用单词集词表覆盖或触发联网。
            if (StudyData.ecdict(word) == null) {
                WordSetStore wordSets = WordSetStore.shared(activity);
                WordEntry setEntry = wordSets != null ? wordSets.findSetEntryForWord(word) : null;
                if (WordSetCardPolicy.hasUsableInfo(setEntry)) {
                    List<String> names = wordSets.setNamesOf(word);
                    String setName = names.isEmpty() ? "" : names.get(0);
                    current = WordSetCardPolicy.toLocalResult(word, setEntry, setName);
                    setCardTags = setEntry.tags == null ? new ArrayList<>() : new ArrayList<>(setEntry.tags);
                }
            }
        }
        render(current);
        if (nonModal) {
            placeCard();
            b.getRoot().post(this::placeCard);
        }
        if (current.needsOnline) {
            final String baseSourceLabel = setCardTags != null ? WordSetCardPolicy.BASE_SOURCE_LABEL : "离线词库";
            DictionaryRepository.fetchOnlineZhFirst(word, current.base, baseSourceLabel, res -> {
                if (myToken != token || !dialog.isShowing()) return;
                current = res;
                render(res);
                if (nonModal) {
                    placeCard();
                    b.getRoot().post(this::placeCard);
                }
                if (res.online && store.isFavorite(word)) {
                    store.updateInfo(word, res.phonetic, posOf(res), meaningOf(res), cardTags());
                }
            });
        }
    }

    private void render(DictionaryRepository.Result res) {
        b.word.setText(word);
        String ph = res.phonetic == null ? "" : res.phonetic;
        b.phonetic.setText(ph);
        b.phonetic.setVisibility(ph.isEmpty() ? View.GONE : View.VISIBLE);
        b.source.setText(res.source == null ? "" : res.source);
        renderTags();
        renderLemmas(res);
        renderBody(res);
        updateFavUI();
        updateStatusUI();
    }

    private List<String> cardTags() {
        WordSetStore sets = WordSetStore.shared(activity);
        List<String> setTags = sets != null
                ? WordSetLevelPolicy.collectTags(sets.orderedSets(), word) : new ArrayList<>();
        if (setCardTags != null) {
            for (String t : setCardTags) if (t != null && !setTags.contains(t)) setTags.add(t);
        }
        return LemmaEngine.dictTagsForPreferSet(word, store, setTags);
    }

    private void renderTags() {
        b.tags.removeAllViews();
        for (String t : cardTags()) {
            int[] c = tagColors(t);
            TextView tv = chip(StudyData.levelLabel(t), c[0], c[1], c[2], 6, false);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            FlexboxLayout.LayoutParams lp = new FlexboxLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = ResUtil.dp2px(6);
            lp.bottomMargin = ResUtil.dp2px(4);
            tv.setLayoutParams(lp);
            b.tags.addView(tv);
        }
    }

    private void renderLemmas(DictionaryRepository.Result res) {
        List<String> texts = new ArrayList<>();
        if (res.zh != null && !res.zh.isEmpty()) texts.add(res.zh);
        for (DictEntry e : res.entries) {
            if (e.meaning != null && !e.meaning.isEmpty()) texts.add(e.meaning);
        }
        List<LemmaItem> items = LemmaEngine.detect(word, texts, store);
        b.lemmaList.removeAllViews();
        if (items.isEmpty()) {
            b.lemmaRow.setVisibility(View.GONE);
            return;
        }
        b.lemmaRow.setVisibility(View.VISIBLE);
        boolean allGuess = true;
        for (LemmaItem it : items) {
            if (!it.guess) {
                allGuess = false;
                break;
            }
        }
        b.lemmaLabel.setText(allGuess ? R.string.player_study_lemma_guess : R.string.player_study_lemma);
        for (LemmaItem it : items) {
            SpannableStringBuilder ssb = new SpannableStringBuilder();
            int s0 = ssb.length();
            ssb.append(it.base);
            ssb.setSpan(new StyleSpan(Typeface.BOLD), s0, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ssb.setSpan(new ForegroundColorSpan(C_BASE), s0, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            String form = it.formText();
            if (!form.isEmpty()) {
                int f0 = ssb.length();
                ssb.append(' ').append(form);
                ssb.setSpan(new ForegroundColorSpan(C_FORM), f0, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            String gloss = it.glossText();
            if (!gloss.isEmpty()) {
                int g0 = ssb.length();
                ssb.append('\n').append(gloss);
                ssb.setSpan(new ForegroundColorSpan(C_GLOSS), g0, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            TextView tv = chip(ssb, 0xFF22324A, 0xFF3F5B84, C_TEXT, 8, it.guess);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            tv.setLineSpacing(0, 1.15f);
            tv.setPadding(ResUtil.dp2px(10), ResUtil.dp2px(7), ResUtil.dp2px(10), ResUtil.dp2px(7));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ResUtil.dp2px(4);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> load(it.base));
            b.lemmaList.addView(tv);
        }
    }

    private void renderBody(DictionaryRepository.Result res) {
        b.body.removeAllViews();
        boolean any = false;
        List<DictEntry> cnEntries = new ArrayList<>();
        List<DictEntry> enEntries = new ArrayList<>();
        for (DictEntry e : res.entries) {
            String meaning = e.meaning == null ? "" : e.meaning;
            boolean hasPos = e.pos != null && !e.pos.isEmpty();
            if (meaning.isEmpty() && !hasPos) continue;
            if (hasCjk(meaning)) cnEntries.add(e);
            else enEntries.add(e);
        }
        // 中文主释义始终置顶展示：在线翻译链（有道 ec / GTX / MyMemory / 参考译义）拿到的整句中文
        // 不再因为词表或离线 seed 里已有中文词条而被吞掉；与词条重复的中文不再重复渲染。
        String zhMain = res.zh == null ? "" : res.zh.trim();
        if (!zhMain.isEmpty()) {
            b.body.addView(entryRow("中文", zhMain, ""));
            any = true;
        }
        for (DictEntry e : cnEntries) {
            String m = e.meaning == null ? "" : e.meaning.trim();
            if (!zhMain.isEmpty() && !m.isEmpty() && zhMain.contains(m)) continue;
            b.body.addView(entryRow(e.pos, e.meaning, e.en));
            any = true;
        }
        if (!enEntries.isEmpty()) {
            LinearLayout enBox = new LinearLayout(activity);
            enBox.setOrientation(LinearLayout.VERTICAL);
            enBox.setVisibility(View.GONE);
            for (DictEntry e : enEntries) enBox.addView(entryRow(e.pos, e.meaning, e.en));
            b.body.addView(enBox);
            TextView toggle = new TextView(activity);
            toggle.setTextColor(C_POS);
            toggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            toggle.setClickable(true);
            toggle.setFocusable(true);
            toggle.setPadding(0, ResUtil.dp2px(8), 0, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ResUtil.dp2px(6);
            toggle.setLayoutParams(lp);
            toggle.setText(activity.getString(R.string.player_study_en_defs_expand_fmt, enEntries.size()));
            toggle.setOnClickListener(v -> {
                boolean show = enBox.getVisibility() != View.VISIBLE;
                enBox.setVisibility(show ? View.VISIBLE : View.GONE);
                toggle.setText(activity.getString(show
                        ? R.string.player_study_en_defs_collapse_fmt : R.string.player_study_en_defs_expand_fmt,
                        enEntries.size()));
            });
            b.body.addView(toggle);
            any = true;
        }
        if (!any) {
            TextView tv = new TextView(activity);
            tv.setText(R.string.player_study_no_meaning);
            tv.setTextColor(C_GLOSS);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            b.body.addView(tv);
        }
    }

    private static boolean hasCjk(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x3400 && c <= 0x9FFF) || (c >= 0xF900 && c <= 0xFAFF)) return true;
        }
        return false;
    }

    private View entryRow(String pos, String meaning, String en) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = ResUtil.dp2px(6);
        row.setLayoutParams(rlp);

        LinearLayout line = new LinearLayout(activity);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.TOP);
        if (pos != null && !pos.isEmpty()) {
            TextView p = chip(pos, 0xFF22324A, 0xFF3F5B84, C_POS, 5, false);
            p.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = ResUtil.dp2px(7);
            p.setLayoutParams(plp);
            line.addView(p);
        }
        TextView m = new TextView(activity);
        m.setText(meaning == null ? "" : meaning);
        m.setTextColor(C_TEXT);
        m.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        m.setLineSpacing(0, 1.2f);
        line.addView(m, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(line);

        if (en != null && !en.isEmpty()) {
            TextView ex = new TextView(activity);
            ex.setText("例：" + en);
            ex.setTextColor(C_FORM);
            ex.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            ex.setLineSpacing(0, 1.15f);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.topMargin = ResUtil.dp2px(3);
            ex.setLayoutParams(elp);
            row.addView(ex);
        }
        return row;
    }

    private void updateFavUI() {
        boolean on = store.isFavorite(word);
        b.favBtn.setText(on ? R.string.player_study_favorited : R.string.player_study_favorite);
        if (on) applyButton(b.favBtn, 0xFF2C4266, 0xFF6FA8FF, 0xFFE8F1FF);
        else applyButton(b.favBtn, C_BTN_FILL, C_BTN_STROKE, 0xFFE8F1FF);
    }

    private void updateStatusUI() {
        WordEntry it = store.get(word);
        String st = it != null ? WordbookStore.normalizeStatus(it.status) : "";
        applyStatus(b.statusUnknown, WordbookStore.STATUS_UNKNOWN, st);
        applyStatus(b.statusFuzzy, WordbookStore.STATUS_FUZZY, st);
        applyStatus(b.statusKnown, WordbookStore.STATUS_KNOWN, st);
    }

    private void applyStatus(TextView btn, String status, String currentStatus) {
        if (status.equals(currentStatus)) {
            if (WordbookStore.STATUS_FUZZY.equals(status)) applyButton(btn, 0xFF3A3320, 0xFFFBBF24, 0xFFFFE08A);
            else if (WordbookStore.STATUS_KNOWN.equals(status)) applyButton(btn, 0xFF1F3A2B, 0xFF4ADE80, 0xFFA7F3C4);
            else applyButton(btn, 0xFF3A2329, 0xFFFF7B6B, 0xFFFFC0B6);
        } else {
            applyButton(btn, C_BTN_FILL, C_BTN_STROKE, C_BTN_TEXT);
        }
    }

    private void toggleFavorite() {
        if (word.isEmpty()) return;
        WordEntry e = buildInfo();
        store.toggle(e);
        updateFavUI();
        updateStatusUI();
        if (listener != null) listener.onWordbookChanged();
    }

    /** 打开多选入集弹窗；弹窗内收藏 / 移出后同步刷新词卡收藏与状态按钮。 */
    private void openSetPicker() {
        if (word.isEmpty() || activity.isFinishing()) return;
        cancelOutsideDismiss();
        suppressOutsideDismiss = true;
        WordSetPickDialog picker = new WordSetPickDialog(activity, word, buildInfo(), () -> {
            updateFavUI();
            updateStatusUI();
            if (listener != null) listener.onWordbookChanged();
        });
        picker.setOnDismissCallback(() -> {
            suppressOutsideDismiss = false;
            cancelOutsideDismiss();
            updateFavUI();
            updateStatusUI();
        });
        picker.show();
    }

    /** 组装当前词条信息：本地/在线词典优先，缺失字段回退到包含该词的单词集词表与离线词库。 */
    private WordEntry buildInfo() {
        WordEntry fromSet = WordSetStore.shared(activity).findSetEntryForWord(word);
        StudyData.Entry base = StudyData.offline(word);
        String ph = current != null && current.phonetic != null && !current.phonetic.isEmpty() ? current.phonetic
                : (fromSet != null && !fromSet.phonetic.isEmpty() ? fromSet.phonetic : (base != null ? base.phonetic : ""));
        String pos = posOf(current);
        if (pos.isEmpty() && fromSet != null) pos = fromSet.pos;
        if (pos.isEmpty()) pos = StudyData.posForWord(word);
        String meaning = meaningOf(current);
        if (meaning.isEmpty() && fromSet != null) meaning = fromSet.meaning;
        if (meaning.isEmpty() && base != null) meaning = base.meaning;
        List<String> tags = cardTags();
        if ((tags == null || tags.isEmpty()) && fromSet != null && fromSet.tags != null) tags = fromSet.tags;
        return new WordEntry(word, ph, pos, meaning, tags, 0L, WordbookStore.STATUS_UNKNOWN);
    }

    private void setStatus(String status) {
        if (word.isEmpty()) return;
        store.setStatus(word, status);
        updateFavUI();
        updateStatusUI();
        if (listener != null) listener.onWordbookChanged();
    }

    private static String posOf(DictionaryRepository.Result res) {
        if (res == null) return "";
        for (DictEntry e : res.entries) {
            if (e.pos != null && !e.pos.isEmpty()) return StudyData.normalizePos(e.pos);
        }
        return "";
    }

    private static String meaningOf(DictionaryRepository.Result res) {
        if (res == null) return "";
        StringBuilder cn = new StringBuilder();
        String first = "";
        for (DictEntry e : res.entries) {
            String meaning = e.meaning == null ? "" : e.meaning.trim();
            if (meaning.isEmpty() || DictionaryRepository.LOADING_TEXT.equals(meaning)) continue;
            if (first.isEmpty()) first = meaning;
            if (!hasCjk(meaning)) continue;
            if (cn.length() > 0) cn.append('\n');
            cn.append(meaning);
        }
        if (cn.length() > 0) return cn.toString();
        if (!first.isEmpty()) return first;
        return res.zh == null ? "" : res.zh;
    }

    private static void applyButton(TextView tv, int fill, int stroke, int textColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(ResUtil.dp2px(10));
        bg.setColor(fill);
        bg.setStroke(ResUtil.dp2px(1), stroke);
        tv.setBackground(bg);
        tv.setTextColor(textColor);
    }

    private TextView chip(CharSequence text, int fill, int stroke, int textColor, int radiusDp, boolean dashed) {
        TextView tv = new TextView(activity);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(ResUtil.dp2px(radiusDp));
        bg.setColor(fill);
        if (dashed) bg.setStroke(ResUtil.dp2px(1), stroke, ResUtil.dp2px(4), ResUtil.dp2px(3));
        else bg.setStroke(ResUtil.dp2px(1), stroke);
        tv.setBackground(bg);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(ResUtil.dp2px(8), ResUtil.dp2px(4), ResUtil.dp2px(8), ResUtil.dp2px(4));
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private static int[] tagColors(String level) {
        if (level == null) level = StudyData.LEVEL_NONE;
        switch (level) {
            case "JUNIOR":
                return new int[]{0xFF1F3833, 0xFF3F8F7F, 0xFFA7F3E3};
            case "HIGH":
                return new int[]{0xFF3A2A1F, 0xFFC07A3F, 0xFFFFC79A};
            case "CET4":
                return new int[]{0xFF1E3A2B, 0xFF3F8F5F, 0xFFA7F3C4};
            case "CET6":
                return new int[]{0xFF1F3247, 0xFF3F6F9F, 0xFFA9D4FF};
            case "KAOYAN":
                return new int[]{0xFF35284A, 0xFF7B5FBF, 0xFFD6C2FF};
            case "TOEFL":
                return new int[]{0xFF3A2E1F, 0xFFB58B3F, 0xFFFFD89A};
            case "IELTS":
                return new int[]{0xFF1F3A3A, 0xFF3F9F9F, 0xFF9EE8E8};
            case "GRE":
                return new int[]{0xFF3A2329, 0xFFB05F6F, 0xFFFFB4C0};
            case "TEM4":
                return new int[]{0xFF1F3340, 0xFF3F7F9F, 0xFFA7DCFF};
            case "TEM8":
                return new int[]{0xFF2E2A40, 0xFF6F5FBF, 0xFFCFC2FF};
            case "SAT":
                return new int[]{0xFF37402A, 0xFF7F9F3F, 0xFFD6F0A7};
            case "GMAT":
                return new int[]{0xFF402A33, 0xFFB85F8F, 0xFFFFB8D6};
            default:
                return new int[]{0xFF2A3342, 0xFF4A5A72, 0xFF9FB0C8};
        }
    }
}
