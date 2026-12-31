package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogDanmakuContentBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.subtitle.SubtitleReader;
import com.fongmi.android.tv.player.subtitle.SubtitleSelection;
import com.fongmi.android.tv.player.subtitle.SubtitleSource;
import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;
import com.fongmi.android.tv.study.AbCueCachePolicy;
import com.fongmi.android.tv.study.AbRepeatController;
import com.fongmi.android.tv.study.AbRepeatPolicy;
import com.fongmi.android.tv.study.AbRepeatStore;
import com.fongmi.android.tv.study.AbWordPolicy;
import com.fongmi.android.tv.study.AbWordStore;
import com.fongmi.android.tv.study.DynSubPolicy;
import com.fongmi.android.tv.study.DynSubStore;
import com.fongmi.android.tv.study.SearchLoopPolicy;
import com.fongmi.android.tv.study.SegmentLoopRunner;
import com.fongmi.android.tv.study.SubLangPolicy;
import com.fongmi.android.tv.study.SubLangStore;
import com.fongmi.android.tv.study.WordLookupBridge;
import com.fongmi.android.tv.study.WordSearchPolicy;
import com.fongmi.android.tv.study.WordSetPolicy;
import com.fongmi.android.tv.study.WordSetStore;
import com.fongmi.android.tv.study.WordTrainBridge;
import com.fongmi.android.tv.study.WordbookStore;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class SubtitleContentPanel implements SubtitleContentAdapter.OnItemClickListener, SubtitleContentAdapter.OnWordClickListener, SubtitleContentAdapter.OnAbPointListener {

    private static final long TICK_INTERVAL_MS = 500L;
    private static final long FILTER_DEBOUNCE_MS = 180L;
    private static final String[] SUB_LANG_MODES = {
            SubLangPolicy.MODE_BILINGUAL, SubLangPolicy.MODE_ZH, SubLangPolicy.MODE_EN
    };
    private static final int[] SUB_LANG_BUTTON_LABELS = {
            R.string.player_study_sub_lang_bilingual,
            R.string.player_study_sub_lang_zh,
            R.string.player_study_sub_lang_en
    };

    interface ReaderSession {
        List<SubtitleTimeline.Cue> load(SubtitleSource source) throws IOException;
        void cancel();
    }

    interface ReaderFactory {
        ReaderSession create();
    }

    private enum State {
        IDLE, LOADING, NO_TRACK, UNSUPPORTED, EMPTY, FAILED, CONTENT
    }

    private record LoadOutcome(State state, List<SubtitleTimeline.Row> rows) {
    }

    private final DialogDanmakuContentBinding binding;
    @Nullable private final PlayerManager player;
    @Nullable private final Runnable onSeekDismiss;
    private final SubtitleContentAdapter adapter;
    private final Executor executor;
    private final boolean ownsExecutor;
    private final ReaderFactory readerFactory;
    private final Runnable tickRunnable = this::onTick;
    private final Runnable filterRunnable = this::applyFilter;
    private final Runnable playbackTraceListener = () -> refresh(false);
    private final Runnable dynSubRefreshRunnable = this::applyDynamicSubtitles;
    private final Runnable subLangRefreshRunnable = this::applySubLangMode;
    private final ViewTreeObserver.OnGlobalFocusChangeListener focusListener = this::onGlobalFocusChanged;

    @Nullable private Object observedPlayer;
    @Nullable private String observedPlaybackId;
    @Nullable private SubtitleSelection inFlightSelection;
    @Nullable private SubtitleSelection loadedSelection;
    @Nullable private ReaderSession activeReader;
    private List<SubtitleTimeline.Row> allRows = Collections.emptyList();
    private State state = State.IDLE;
    private boolean loadedHasSelectedTextTrack;
    private long renderedOffsetMs;
    private String keyword = "";
    private boolean follow = true;
    private boolean running;
    private boolean released;
    private boolean traceListenerRegistered;
    private boolean locateCurrent;
    private boolean suppressTextEvents;
    private volatile int loadGeneration;
    @Nullable private WordbookStore dynWordbookStore;
    @Nullable private DynSubStore dynSubStore;
    @Nullable private WordSetStore wordSetStore;
    private boolean dynListenersRegistered;
    @Nullable private SubLangStore subLangStore;
    private boolean subLangListenerRegistered;
    @Nullable private LinearLayout subLangRow;
    private final TextView[] subLangButtons = new TextView[3];
    @Nullable private TextView subLangHint;
    @Nullable private TextView subLangLabel;
    private boolean compactMode;
    private boolean landscapeSplitMode;
    private boolean wrapFullLine;
    private boolean legacyCharsetFallback;
    private boolean extendedTextFormats;
    @Nullable private Runnable followChangeListener;
    private final AbRepeatStore abStore = AbRepeatStore.shared();
    private final Runnable abStoreListener = this::applyAbState;
    @Nullable private LinearLayout abBarRow;
    @Nullable private TextView abInfoText;
    @Nullable private TextView abWordsBtn;
    @Nullable private TextView abCancelBtn;
    @Nullable private WordSearchPolicy.Result wsResult;
    private String lastSearchQuery = "";
    private int wsIndex = -1;
    private int cardSearchToken;
    private boolean wsVisited;
    @Nullable private LinearLayout wsBarRow;
    @Nullable private TextView wsInfoText;
    @Nullable private TextView wsPrevBtn;
    @Nullable private TextView wsNextBtn;
    private boolean segmentLoopEnabled;
    private int segmentRepeat = 1;
    @Nullable private LinearLayout segmentLoopRow;
    @Nullable private TextView segmentLoopInfo;
    @Nullable private TextView segmentLoopStartBtn;
    @Nullable private TextView segmentLoopRepeatBtn;
    @Nullable private TextView segmentLoopStopBtn;
    @Nullable private SegmentLoopRunner segmentRunner;

    SubtitleContentPanel(@NonNull DialogDanmakuContentBinding binding, @Nullable PlayerManager player, @Nullable Runnable onSeekDismiss) {
        this(binding, player, onSeekDismiss, createDefaultExecutor(), true, null);
    }

    SubtitleContentPanel(@NonNull DialogDanmakuContentBinding binding, @Nullable PlayerManager player, @Nullable Runnable onSeekDismiss, @NonNull Executor executor) {
        this(binding, player, onSeekDismiss, executor, false, null);
    }

    SubtitleContentPanel(@NonNull DialogDanmakuContentBinding binding, @Nullable PlayerManager player, @Nullable Runnable onSeekDismiss, @NonNull Executor executor, @NonNull ReaderFactory readerFactory) {
        this(binding, player, onSeekDismiss, executor, false, (ReaderFactory) readerFactory);
    }

    private SubtitleContentPanel(@NonNull DialogDanmakuContentBinding binding, @Nullable PlayerManager player, @Nullable Runnable onSeekDismiss, @NonNull Executor executor, boolean ownsExecutor, @Nullable ReaderFactory readerFactory) {
        this.binding = binding;
        this.player = player;
        this.onSeekDismiss = onSeekDismiss;
        this.executor = executor;
        this.ownsExecutor = ownsExecutor;
        this.readerFactory = readerFactory != null ? readerFactory : this::createDefaultReader;
        this.adapter = new SubtitleContentAdapter(this, this);
    }

    private static ExecutorService createDefaultExecutor() {
        // Retry / track-switch loads must queue instead of being silently discarded by a full bounded queue.
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "SubtitleContent");
            thread.setDaemon(true);
            return thread;
        });
    }

    private ReaderSession createDefaultReader() {
        SubtitleReader reader = new SubtitleReader();
        return new ReaderSession() {
            @Override public List<SubtitleTimeline.Cue> load(SubtitleSource source) throws IOException {
                return reader.load(source, false, extendedTextFormats);
            }
            @Override public void cancel() {
                reader.cancel();
            }
        };
    }

    private ReaderSession createLegacyCharsetReader() {
        SubtitleReader reader = new SubtitleReader();
        return new ReaderSession() {
            @Override public List<SubtitleTimeline.Cue> load(SubtitleSource source) throws IOException {
                return reader.load(source, true, extendedTextFormats);
            }
            @Override public void cancel() {
                reader.cancel();
            }
        };
    }

    void bind() {
        released = false;
        Context context = binding.getRoot().getContext();
        binding.title.setText(R.string.subtitle_content_title);
        binding.keyword.setHint(R.string.subtitle_content_search_hint);
        binding.clear.setContentDescription(context.getString(R.string.subtitle_content_clear));
        binding.recycler.setItemAnimator(null);
        binding.recycler.setHasFixedSize(false);
        binding.recycler.setAdapter(adapter);
        dynWordbookStore = WordbookStore.shared(context);
        dynSubStore = DynSubStore.shared(context);
        wordSetStore = WordSetStore.shared(context);
        if (!dynListenersRegistered) {
            dynListenersRegistered = true;
            dynWordbookStore.addChangeListener(dynSubRefreshRunnable);
            dynSubStore.addChangeListener(dynSubRefreshRunnable);
            if (wordSetStore != null) wordSetStore.addChangeListener(dynSubRefreshRunnable);
        }
        applyDynamicSubtitles();
        setupSubLangRow(context);
        adapter.setOnAbPointListener(this);
        setupAbBar(context);
        setupWordSearchBar(context);
        if (segmentLoopEnabled) setupSegmentLoopBar(context);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(1, 8));
        binding.recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) setFollow(false);
            }
        });
        binding.recycler.getViewTreeObserver().addOnGlobalFocusChangeListener(focusListener);
        binding.current.setOnClickListener(this::onCurrentClick);
        binding.clear.setOnClickListener(this::onClearClick);
        binding.keyword.setOnKeyListener(this::onKeywordKey);
        binding.keyword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                App.removeCallbacks(filterRunnable);
                applyFilter();
                goToSearchMatch(!wsVisited ? wsIndex : wsIndex + 1);
                Util.hideKeyboard(binding.keyword);
                return true;
            }
            return false;
        });
        binding.keyword.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { onKeywordChanged(s); }
            @Override public void afterTextChanged(Editable s) {}
        });
        if (isPlayerAvailable() && !traceListenerRegistered) {
            traceListenerRegistered = true;
            player.addPlaybackTraceListener(playbackTraceListener);
        }
        if (segmentLoopEnabled) setupSegmentLoopBar(context);
        setFollow(true);
        refresh(false);
    }

    void start() {
        if (released) return;
        running = true;
        applyDynamicSubtitles();
        applySubLangMode();
        applyAbState();
        refresh(false);
        onTick();
    }

    /** 在搜索行下方插入「字幕语言：双语 / 仅中文 / 仅英文」栏（不影响共用同一布局的弹幕面板）。 */
    private void setupSubLangRow(Context context) {
        subLangStore = SubLangStore.shared(context);
        if (!subLangListenerRegistered) {
            subLangListenerRegistered = true;
            subLangStore.addChangeListener(subLangRefreshRunnable);
        }
        if (subLangRow == null && binding.getRoot() instanceof ViewGroup rootGroup
                && binding.keyword.getParent() instanceof View searchRow) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(ResUtil.dp2px(20), 0, ResUtil.dp2px(20), ResUtil.dp2px(12));

            TextView label = new TextView(context);
            label.setText(R.string.player_study_sub_lang_label);
            label.setTextColor(0xFFF4F6FA);
            label.setTextSize(13);
            label.setSingleLine(true);
            subLangLabel = label;
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.setMarginEnd(ResUtil.dp2px(10));
            row.addView(label, labelLp);

            for (int i = 0; i < SUB_LANG_MODES.length; i++) {
                final String mode = SUB_LANG_MODES[i];
                TextView button = new TextView(context);
                button.setText(SUB_LANG_BUTTON_LABELS[i]);
                button.setTextColor(0xFFF4F6FA);
                button.setTextSize(12);
                button.setSingleLine(true);
                button.setGravity(Gravity.CENTER);
                button.setPadding(ResUtil.dp2px(12), 0, ResUtil.dp2px(12), 0);
                button.setBackgroundResource(R.drawable.selector_danmaku_content_row);
                button.setClickable(true);
                button.setFocusable(true);
                button.setOnClickListener(view -> {
                    if (subLangStore != null) subLangStore.setMode(mode);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ResUtil.dp2px(34));
                lp.setMarginEnd(ResUtil.dp2px(8));
                row.addView(button, lp);
                subLangButtons[i] = button;
            }

            TextView hint = new TextView(context);
            hint.setTextColor(0xFFB4BEC9);
            hint.setTextSize(12);
            hint.setSingleLine(true);
            subLangHint = hint;
            LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hintLp.setMarginStart(ResUtil.dp2px(4));
            row.addView(hint, hintLp);

            subLangRow = row;
            int index = rootGroup.indexOfChild(searchRow);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rootGroup.addView(row, index >= 0 ? index + 1 : rootGroup.getChildCount(), rowLp);
        }
        applySubLangMode();
    }

    /** 同步语言显示模式：更新三档按钮选中态与提示，并立即按新模式过滤列表。 */
    void applySubLangMode() {
        if (released || subLangStore == null) return;
        String mode = subLangStore.mode();
        for (int i = 0; i < SUB_LANG_MODES.length; i++) {
            if (subLangButtons[i] != null) subLangButtons[i].setSelected(SUB_LANG_MODES[i].equals(mode));
        }
        int hintRes = SubLangPolicy.MODE_ZH.equals(mode) ? R.string.player_study_sub_lang_hint_zh
                : SubLangPolicy.MODE_EN.equals(mode) ? R.string.player_study_sub_lang_hint_en
                : R.string.player_study_sub_lang_hint_bilingual;
        if (subLangHint != null) subLangHint.setText(hintRes);
        if (state == State.CONTENT) applyFilter();
    }

    /** 在语言切换栏下方插入「AB 复读」状态条（含取消复读按钮），未设 A 点时隐藏。 */
    private void setupAbBar(Context context) {
        abStore.addChangeListener(abStoreListener);
        if (isPlayerAvailable()) AbRepeatController.shared().attach(player, null);
        if (abBarRow == null && binding.getRoot() instanceof ViewGroup rootGroup
                && binding.keyword.getParent() instanceof View searchRow) {
            LinearLayout bar = new LinearLayout(context);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(ResUtil.dp2px(10), ResUtil.dp2px(7), ResUtil.dp2px(10), ResUtil.dp2px(7));
            bar.setBackgroundResource(R.drawable.bg_ab_bar);

            TextView info = new TextView(context);
            info.setTextColor(0xFFC7DCFF);
            info.setTextSize(12);
            info.setMaxLines(2);
            abInfoText = info;
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            infoLp.setMarginEnd(ResUtil.dp2px(10));
            bar.addView(info, infoLp);

            TextView wordsBtn = new TextView(context);
            wordsBtn.setText(R.string.player_study_ab_bar_words);
            wordsBtn.setTextColor(0xFFFFE08A);
            wordsBtn.setTextSize(11);
            wordsBtn.setSingleLine(true);
            wordsBtn.setGravity(Gravity.CENTER);
            wordsBtn.setPadding(ResUtil.dp2px(10), ResUtil.dp2px(5), ResUtil.dp2px(10), ResUtil.dp2px(5));
            wordsBtn.setBackgroundResource(R.drawable.bg_ab_cancel_btn);
            wordsBtn.setClickable(true);
            wordsBtn.setFocusable(true);
            wordsBtn.setOnClickListener(view -> openAbWordSheet());
            LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wordsLp.setMarginEnd(ResUtil.dp2px(6));
            bar.addView(wordsBtn, wordsLp);
            abWordsBtn = wordsBtn;

            TextView cancel = new TextView(context);
            cancel.setText(R.string.player_study_ab_cancel);
            cancel.setTextColor(0xFFDCE9FF);
            cancel.setTextSize(11);
            cancel.setSingleLine(true);
            cancel.setGravity(Gravity.CENTER);
            cancel.setPadding(ResUtil.dp2px(10), ResUtil.dp2px(5), ResUtil.dp2px(10), ResUtil.dp2px(5));
            cancel.setBackgroundResource(R.drawable.bg_ab_cancel_btn);
            cancel.setClickable(true);
            cancel.setFocusable(true);
            cancel.setOnClickListener(view -> AbRepeatController.shared().clear(player));
            LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            abCancelBtn = cancel;
            bar.addView(cancel, cancelLp);

            abBarRow = bar;
            View anchor = subLangRow != null ? subLangRow : searchRow;
            int index = rootGroup.indexOfChild(anchor);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(ResUtil.dp2px(16), 0, ResUtil.dp2px(16), ResUtil.dp2px(10));
            rootGroup.addView(bar, index >= 0 ? index + 1 : rootGroup.getChildCount(), rowLp);
        }
        applyAbState();
    }

    /** 同步 AB 端点状态条与字幕行 A/B 高亮（字幕原始时间加播放器字幕偏移后显示）。 */
    void applyAbState() {
        if (released || abStore == null) return;
        Long a = abStore.a();
        Long b = abStore.b();
        if (abBarRow != null) abBarRow.setVisibility(a != null ? View.VISIBLE : View.GONE);
        if (a != null && abInfoText != null) {
            long offset = isPlayerAvailable() ? player.getTextOffsetMs() : 0L;
            String aText = AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(a, offset, 0L));
            if (b != null) {
                String bText = AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(b, offset, 0L));
                abInfoText.setText(binding.getRoot().getContext().getString(
                        R.string.player_study_ab_bar_hint_range, aText, bText));
            } else {
                abInfoText.setText(binding.getRoot().getContext().getString(
                        R.string.player_study_ab_bar_hint_a, aText));
            }
        }
        if (abWordsBtn != null) {
            abWordsBtn.setVisibility(WordTrainBridge.isAvailable() ? View.VISIBLE : View.GONE);
        }
        adapter.setAbRepeat(a, b);
    }

    /** 打开 AB 片段选词弹窗（与网页 openAbWordSheet 一致）：校验 A/B 与片段内候选词后通过桥接打开。 */
    void openAbWordSheet() {
        if (released) return;
        Long a = abStore.a();
        Long b = abStore.b();
        if (a == null || b == null) {
            Notify.show(R.string.player_study_ab_pick_need_ab);
            return;
        }
        List<AbWordPolicy.Item> raw = AbWordPolicy.collect(allRows, a, b);
        if (raw.isEmpty()) {
            Notify.show(R.string.player_study_ab_pick_empty);
            return;
        }
        Context context = binding.getRoot().getContext();
        long offset = isPlayerAvailable() ? player.getTextOffsetMs() : 0L;
        String aText = AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(a, offset, 0L));
        String bText = AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(b, offset, 0L));
        String rangeLabel = context.getString(R.string.player_study_ab_range_label_fmt, aText, bText);
        WordTrainBridge.showAbWordPicker(context, raw, rangeLabel);
    }

    /** 在搜索框正下方插入黄色命中计数与「上一处 ‹ / 下一处 ›」导航条（未输入关键词时隐藏）。 */
    private void setupWordSearchBar(Context context) {
        if (wsBarRow == null && binding.getRoot() instanceof ViewGroup rootGroup
                && binding.keyword.getParent() instanceof View searchRow) {
            LinearLayout bar = new LinearLayout(context);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(ResUtil.dp2px(10), ResUtil.dp2px(6), ResUtil.dp2px(10), ResUtil.dp2px(6));
            bar.setBackgroundResource(R.drawable.bg_ws_bar);

            TextView info = new TextView(context);
            info.setTextColor(0xFFFFE58A);
            info.setTextSize(12);
            info.setMaxLines(2);
            wsInfoText = info;
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            infoLp.setMarginEnd(ResUtil.dp2px(8));
            bar.addView(info, infoLp);

            wsPrevBtn = buildWordSearchNavButton(context, "‹", R.string.player_study_ws_prev_desc);
            wsPrevBtn.setOnClickListener(view -> goToSearchMatch(wsIndex - 1));
            LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                    ResUtil.dp2px(32), ResUtil.dp2px(30));
            prevLp.setMarginEnd(ResUtil.dp2px(6));
            bar.addView(wsPrevBtn, prevLp);

            wsNextBtn = buildWordSearchNavButton(context, "›", R.string.player_study_ws_next_desc);
            wsNextBtn.setOnClickListener(view -> goToSearchMatch(wsIndex + 1));
            bar.addView(wsNextBtn, new LinearLayout.LayoutParams(
                    ResUtil.dp2px(32), ResUtil.dp2px(30)));

            wsBarRow = bar;
            int index = rootGroup.indexOfChild(searchRow);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(ResUtil.dp2px(20), 0, ResUtil.dp2px(20), ResUtil.dp2px(10));
            rootGroup.addView(bar, index >= 0 ? index + 1 : rootGroup.getChildCount(), rowLp);
        }
        updateWordSearchBar();
    }

    private TextView buildWordSearchNavButton(Context context, String text, int descRes) {
        TextView button = new TextView(context);
        button.setText(text);
        button.setContentDescription(context.getString(descRes));
        button.setTextColor(0xFFFFE58A);
        button.setTextSize(18);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundResource(R.drawable.bg_ws_nav_btn);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    /** 同步搜索计数文案与上/下一处按钮可用态。 */
    void updateWordSearchBar() {
        if (released || wsBarRow == null || wsInfoText == null) return;
        String q = WordSearchPolicy.normalizeQuery(keyword);
        boolean hasQuery = !q.isEmpty();
        wsBarRow.setVisibility(hasQuery ? View.VISIBLE : View.GONE);
        int total = wsResult != null ? wsResult.total : 0;
        int lines = wsResult != null ? wsResult.rows.size() : 0;
        Context context = binding.getRoot().getContext();
        if (!hasQuery) return;
        if (total == 0) {
            wsInfoText.setText(context.getString(R.string.player_study_ws_not_found, q));
        } else {
            int currentNumber = wsIndex >= 0 ? wsIndex + 1 : 1;
            wsInfoText.setText(context.getString(R.string.player_study_ws_summary, lines, total, currentNumber, total));
        }
        for (TextView btn : new TextView[]{wsPrevBtn, wsNextBtn}) {
            if (btn != null) {
                btn.setEnabled(total > 0);
                btn.setAlpha(total > 0 ? 1f : 0.38f);
            }
        }
    }

    private int currentSearchMatchOrdinal() {
        if (wsResult == null || wsResult.total == 0 || wsIndex < 0 || wsIndex >= wsResult.total) return -1;
        return wsResult.matches.get(wsIndex).ordinal;
    }

    private int currentSearchMatchRowIndex() {
        if (wsResult == null || wsResult.total == 0 || wsIndex < 0 || wsIndex >= wsResult.total) return -1;
        return wsResult.matches.get(wsIndex).rowIndex;
    }

    /**
     * 跳转到第 requested 处命中（自动循环首尾）：高亮当前命中、滚动到所在行，并跳转播放进度到该句起点（不关闭面板）。
     */
    boolean goToSearchMatch(int requested) {
        return goToSearchMatch(requested, false);
    }

    boolean goToSearchMatch(int requested, boolean silentToast) {
        if (released) return false;
        Context context = binding.getRoot().getContext();
        int total = wsResult != null ? wsResult.total : 0;
        if (total == 0) {
            updateWordSearchBar();
            if (!silentToast) {
                Notify.show(context.getString(R.string.player_study_ws_toast_none, WordSearchPolicy.normalizeQuery(keyword)));
            }
            return false;
        }
        int idx = WordSearchPolicy.wrapIndex(requested, total);
        wsIndex = idx;
        wsVisited = true;
        WordSearchPolicy.Match match = wsResult.matches.get(idx);
        adapter.updateWordSearchCurrent(match.ordinal, match.rowIndex);
        updateWordSearchBar();

        if (isPlayerAvailable()) {
            Player nativePlayer = player.getPlayer();
            if (nativePlayer != null && nativePlayer.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    && nativePlayer.isCurrentMediaItemSeekable()) {
                long targetMs = seekPosition(match.rowStartMs, player.getTextOffsetMs(), player.getDuration());
                player.seekTo(targetMs);
            }
        }
        if (match.rowIndex >= 0 && match.rowIndex < adapter.getItemCount()) scrollToPosition(match.rowIndex);
        long offset = isPlayerAvailable() ? player.getTextOffsetMs() : 0L;
        String timeText = AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(match.rowStartMs, offset, 0L));
        if (!silentToast) Notify.show(context.getString(R.string.player_study_ws_toast_pos, idx + 1, total, timeText));
        return true;
    }

    /**
     * 供词卡「在字幕中查找」调用：带入查询词立即过滤、跳到第一处命中（seek 到该句起点）并提示命中汇总；
     * 字幕仍在异步加载时最多等待约 5 秒，超时或没有字幕后给出提示。
     */
    public void searchWordFromCard(@NonNull String rawWord) {
        final String q = WordSearchPolicy.normalizeQuery(rawWord);
        if (q.isEmpty() || released) return;
        final int myToken = ++cardSearchToken;
        runCardSearch(q, myToken, 0);
    }

    private void runCardSearch(String q, int myToken, int attempt) {
        if (released || myToken != cardSearchToken) return;
        Context context = binding.getRoot().getContext();
        if (state != State.CONTENT) {
            if (attempt >= 20) {
                Notify.show(context.getString(R.string.player_study_card_find_no_sub));
                return;
            }
            binding.getRoot().postDelayed(() -> runCardSearch(q, myToken, attempt + 1), 250L);
            return;
        }
        setFilterNow(q);
        binding.keyword.clearFocus();
        Util.hideKeyboard(binding.keyword);
        if (wsResult != null && wsResult.total > 0) {
            int total = wsResult.total;
            int rowCount = wsResult.rows != null ? wsResult.rows.size() : 0;
            goToSearchMatch(0, true);
            Notify.show(context.getString(R.string.player_study_card_find_hit_fmt, q, total, rowCount));
        } else {
            Notify.show(context.getString(R.string.player_study_ws_toast_none, q));
        }
    }

    @Override
    public void onSetA(@NonNull SubtitleTimeline.Row row, int position) {
        if (released) return;
        int rowNumber = allRows.indexOf(row);
        rowNumber = rowNumber >= 0 ? rowNumber + 1 : Math.max(1, position + 1);
        AbRepeatController.shared().setLoopA(player, row.startMs(), rowNumber);
    }

    @Override
    public void onSetB(@NonNull SubtitleTimeline.Row row, int position) {
        if (released) return;
        int rowNumber = allRows.indexOf(row);
        rowNumber = rowNumber >= 0 ? rowNumber + 1 : Math.max(1, position + 1);
        AbRepeatController.shared().setLoopB(player, SubtitleContentAdapter.rowEndMs(row), rowNumber);
    }

    /** 同步动态字幕开关与学习状态索引到字幕列表。 */
    void applyDynamicSubtitles() {
        if (released || dynSubStore == null) return;
        Map<String, String> index = dynWordbookStore != null ? DynSubPolicy.buildStatusIndex(dynWordbookStore.all()) : Collections.emptyMap();
        Set<String> listed = Collections.emptySet();
        if (wordSetStore != null) {
            String mode = DynSubPolicy.normalizeMatchMode(dynSubStore.matchMode(), wordSetStore.ids());
            listed = WordSetPolicy.listedWords(wordSetStore.orderedSets(), mode);
        }
        adapter.setDynamicSubtitles(dynSubStore.isEnabled(), dynSubStore.masterStyle(), index, listed);
    }

    void stop() {
        running = false;
        stopSegmentLoop(null);
        App.removeCallbacks(tickRunnable, filterRunnable);
        cancelActiveLoad();
    }

    void release() {
        if (released) return;
        released = true;
        cardSearchToken++;
        stop();
        if (traceListenerRegistered && player != null) {
            traceListenerRegistered = false;
            player.removePlaybackTraceListener(playbackTraceListener);
        }
        if (dynListenersRegistered) {
            dynListenersRegistered = false;
            if (dynWordbookStore != null) dynWordbookStore.removeChangeListener(dynSubRefreshRunnable);
            if (dynSubStore != null) dynSubStore.removeChangeListener(dynSubRefreshRunnable);
            if (wordSetStore != null) wordSetStore.removeChangeListener(dynSubRefreshRunnable);
        }
        dynWordbookStore = null;
        dynSubStore = null;
        wordSetStore = null;
        if (subLangListenerRegistered) {
            subLangListenerRegistered = false;
            if (subLangStore != null) subLangStore.removeChangeListener(subLangRefreshRunnable);
        }
        if (subLangRow != null && subLangRow.getParent() instanceof ViewGroup parent) {
            parent.removeView(subLangRow);
        }
        subLangRow = null;
        subLangHint = null;
        subLangLabel = null;
        followChangeListener = null;
        for (int i = 0; i < subLangButtons.length; i++) subLangButtons[i] = null;
        subLangStore = null;
        abStore.removeChangeListener(abStoreListener);
        if (abBarRow != null && abBarRow.getParent() instanceof ViewGroup parent) {
            parent.removeView(abBarRow);
        }
        abBarRow = null;
        abInfoText = null;
        abWordsBtn = null;
        abCancelBtn = null;
        if (segmentRunner != null) {
            segmentRunner.release();
            segmentRunner = null;
        }
        if (segmentLoopRow != null && segmentLoopRow.getParent() instanceof ViewGroup parent) {
            parent.removeView(segmentLoopRow);
        }
        segmentLoopRow = null;
        segmentLoopInfo = null;
        segmentLoopStartBtn = null;
        segmentLoopRepeatBtn = null;
        segmentLoopStopBtn = null;
        if (wsBarRow != null && wsBarRow.getParent() instanceof ViewGroup parent) {
            parent.removeView(wsBarRow);
        }
        wsBarRow = null;
        wsInfoText = null;
        wsPrevBtn = null;
        wsNextBtn = null;
        wsResult = null;
        adapter.setOnAbPointListener(null);
        binding.recycler.getViewTreeObserver().removeOnGlobalFocusChangeListener(focusListener);
        binding.empty.setOnClickListener(null);
        binding.recycler.setAdapter(null);
        if (ownsExecutor && executor instanceof ExecutorService service) service.shutdownNow();
    }

    void setFilterNow(@Nullable String text) {
        if (released) return;
        suppressTextEvents = true;
        binding.keyword.setText(text == null ? "" : text);
        suppressTextEvents = false;
        keyword = text == null ? "" : text;
        binding.clear.setVisibility(keyword.isEmpty() ? View.GONE : View.VISIBLE);
        if (!keyword.isEmpty()) setFollow(false);
        App.removeCallbacks(filterRunnable);
        applyFilter();
    }

    void retry() {
        if (released) return;
        refresh(true);
    }

    private void onTick() {
        if (released || !running) return;
        if (isPlayerAvailable()) {
            refresh(false);
            if (state == State.CONTENT && adapter.getItemCount() > 0) {
                updateOffsetIfChanged(player.getTextOffsetMs());
                int previous = adapter.getActiveIndex();
                int active = adapter.updatePlaybackPosition(player.getPosition());
                if (follow && active >= 0 && active != previous) scrollToPosition(active);
            }
        }
        App.post(tickRunnable, TICK_INTERVAL_MS);
    }

    private void onKeywordChanged(CharSequence s) {
        if (suppressTextEvents || released) return;
        keyword = s == null ? "" : s.toString();
        binding.clear.setVisibility(keyword.isEmpty() ? View.GONE : View.VISIBLE);
        setFollow(false);
        App.removeCallbacks(filterRunnable);
        App.post(filterRunnable, FILTER_DEBOUNCE_MS);
    }

    private boolean onKeywordKey(View view, int keyCode, KeyEvent event) {
        if (!KeyUtil.isActionDown(event)) return false;
        if (keyCode == KeyEvent.KEYCODE_ENTER) {
            // 与网页一致：首次 Enter 跳到当前命中（默认第 1 处），再次 Enter 下一处，Shift+Enter 上一处
            App.removeCallbacks(filterRunnable);
            applyFilter();
            int target = !wsVisited ? wsIndex : wsIndex + (event.isShiftPressed() ? -1 : 1);
            goToSearchMatch(target);
            return true;
        }
        if (KeyUtil.isUpKey(event)) return binding.current.requestFocus();
        if (!KeyUtil.isDownKey(event)) return false;
        App.removeCallbacks(filterRunnable);
        applyFilter();
        if (adapter.getItemCount() > 0) binding.recycler.requestFocus();
        else if (state == State.FAILED && binding.empty.isFocusable()) binding.empty.requestFocus();
        return true;
    }

    private void onClearClick(View view) {
        setFilterNow("");
        binding.keyword.requestFocus();
    }

    private void onCurrentClick(View view) {
        if (state == State.FAILED) {
            retry();
            return;
        }
        if (!keyword.isEmpty()) setFilterNow("");
        setFollow(true);
        locateCurrent = true;
        if (isPlayerAvailable() && state == State.CONTENT && adapter.getItemCount() > 0) {
            long positionMs = player.getPosition();
            int active = adapter.updatePlaybackPosition(positionMs);
            int target = active >= 0 ? active : adapter.nearestIndex(positionMs);
            if (target >= 0) scrollToPosition(target);
            locateCurrent = false;
        }
        refresh(false);
    }

    private void onGlobalFocusChanged(View oldFocus, View newFocus) {
        if (released || newFocus == null) return;
        if (isDescendantOf(newFocus, binding.recycler)) setFollow(false);
    }

    private static boolean isDescendantOf(View view, View ancestor) {
        for (ViewParent parent = view.getParent(); parent != null; parent = parent.getParent()) {
            if (parent == ancestor) return true;
        }
        return false;
    }

    private void setFollow(boolean enabled) {
        this.follow = enabled;
        updateFollowButton();
        if (followChangeListener != null) followChangeListener.run();
    }

    // ---------- 被动可选接口：供手机端横屏窄栏紧凑模式与「回到当前字幕」胶囊使用（默认关闭/不设置，不影响原调用方） ----------

    void setOnFollowChangeListener(@Nullable Runnable listener) {
        followChangeListener = listener;
        if (listener != null) listener.run();
    }

    boolean isFollowing() {
        return follow;
    }

    void followCurrent() {
        if (released) return;
        onCurrentClick(binding.current);
    }

    /** 被动开启：true 时默认 ReaderSession 使用 legacyCharsetFallback 解码；不调用保持原行为。 */
    void setLegacyCharsetFallback(boolean enabled) {
        legacyCharsetFallback = enabled;
    }

    /** 被动开启：true 时放宽外挂文本字幕 MIME 白名单并按内容识别 4 类文本格式；不调用保持原行为。 */
    void setExtendedTextFormats(boolean enabled) {
        extendedTextFormats = enabled;
    }

    void setCompactMode(boolean compact) {
        compactMode = compact;
        applyCompactLayout();
    }

    /** 被动可选：横屏常驻字幕栏进一步压缩语言行与搜索行高度；默认 false，弹窗与 leanback 不受影响。 */
    void setLandscapeSplitMode(boolean enabled) {
        landscapeSplitMode = enabled;
        applyCompactLayout();
    }

    /** 被动可选：字幕行完整折行不省略；默认 false。 */
    void setWrapFullLine(boolean enabled) {
        if (released || wrapFullLine == enabled) return;
        wrapFullLine = enabled;
        adapter.setWrapFullLine(enabled);
    }

    /** 被动可选：开启搜索后「跳句连听」状态条；默认 false，leanback 不设置。 */
    void setSegmentLoopEnabled(boolean enabled) {
        segmentLoopEnabled = enabled;
        if (!enabled) stopSegmentLoop(null);
        if (!released && enabled && segmentLoopRow == null) setupSegmentLoopBar(binding.getRoot().getContext());
        updateSegmentLoopBar();
    }

    private void setupSegmentLoopBar(Context context) {
        if (segmentLoopRow != null || !(binding.getRoot() instanceof ViewGroup rootGroup)
                || !(binding.keyword.getParent() instanceof View searchRow)) return;
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ResUtil.dp2px(10), ResUtil.dp2px(6), ResUtil.dp2px(10), ResUtil.dp2px(6));
        bar.setBackgroundResource(R.drawable.bg_ab_bar);
        bar.setVisibility(View.GONE);

        TextView info = new TextView(context);
        info.setTextColor(0xFFC7DCFF);
        info.setTextSize(11);
        info.setSingleLine(true);
        info.setEllipsize(TextUtils.TruncateAt.END);
        segmentLoopInfo = info;
        bar.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView start = new TextView(context);
        start.setText(R.string.player_study_seg_loop_start);
        start.setTextColor(0xFF20242C);
        start.setTextSize(10);
        start.setSingleLine(true);
        start.setPadding(ResUtil.dp2px(8), ResUtil.dp2px(4), ResUtil.dp2px(8), ResUtil.dp2px(4));
        start.setBackgroundResource(R.drawable.bg_ab_cancel_btn);
        start.setClickable(true);
        start.setFocusable(true);
        start.setOnClickListener(v -> startSegmentLoop());
        bar.addView(start, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        segmentLoopStartBtn = start;

        TextView repeat = new TextView(context);
        repeat.setTextColor(0xFFFDE047);
        repeat.setTextSize(10);
        repeat.setSingleLine(true);
        repeat.setPadding(ResUtil.dp2px(6), ResUtil.dp2px(4), ResUtil.dp2px(6), ResUtil.dp2px(4));
        repeat.setBackgroundResource(R.drawable.bg_ab_cancel_btn);
        repeat.setClickable(true);
        repeat.setFocusable(true);
        repeat.setVisibility(View.GONE);
        repeat.setOnClickListener(v -> {
            if (segmentRunner == null) return;
            segmentRepeat = segmentRepeat % 3 + 1;
            segmentRunner.setRepeatPerSegment(segmentRepeat);
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMarginStart(ResUtil.dp2px(4));
        bar.addView(repeat, rlp);
        segmentLoopRepeatBtn = repeat;

        TextView stop = new TextView(context);
        stop.setText(R.string.player_study_seg_loop_stop);
        stop.setTextColor(0xFFDCE9FF);
        stop.setTextSize(10);
        stop.setSingleLine(true);
        stop.setPadding(ResUtil.dp2px(8), ResUtil.dp2px(4), ResUtil.dp2px(8), ResUtil.dp2px(4));
        stop.setBackgroundResource(R.drawable.bg_ab_cancel_btn);
        stop.setClickable(true);
        stop.setFocusable(true);
        stop.setVisibility(View.GONE);
        stop.setOnClickListener(v -> stopSegmentLoop(null));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginStart(ResUtil.dp2px(4));
        bar.addView(stop, slp);
        segmentLoopStopBtn = stop;

        segmentLoopRow = bar;
        int index = rootGroup.indexOfChild(searchRow);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(ResUtil.dp2px(8), 0, ResUtil.dp2px(8), ResUtil.dp2px(6));
        rootGroup.addView(bar, index >= 0 ? index + 1 : rootGroup.getChildCount(), rowLp);
        updateSegmentLoopBar();
    }

    private void startSegmentLoop() {
        if (released || !segmentLoopEnabled || !isPlayerAvailable() || state != State.CONTENT) return;
        String q = WordSearchPolicy.normalizeQuery(keyword);
        if (q.isEmpty()) return;
        List<SubtitleTimeline.Row> matched = adapter.getItemsSnapshot();
        if (matched.isEmpty()) return;
        if (segmentRunner == null) {
            segmentRunner = new SegmentLoopRunner(new SegmentLoopRunner.Host() {
                @Override public long getPositionMs() { return player.getPosition(); }
                @Override public long getDurationMs() { return player.getDuration(); }
                @Override public long getTextOffsetMs() { return player.getTextOffsetMs(); }
                @Override public boolean canSeek() { return player.canSeek(); }
                @Override public void seekTo(long playerPositionMs) { player.seekTo(playerPositionMs); }
                @Override public void onLoopState(boolean running, int index, int total,
                                                  int repeat, @Nullable String message) {
                    if (released) return;
                    segmentRepeat = repeat;
                    updateSegmentLoopBar(running, index, total, message);
                }
            });
        }
        // 与原 AB 互斥：先清掉 A/B，再把当前搜索命中句送进跳句队列
        AbRepeatController.shared().clear(player);
        segmentRunner.start(matched, -1, segmentRepeat);
    }

    private void stopSegmentLoop(@Nullable String message) {
        if (segmentRunner != null) segmentRunner.stop(message);
        updateSegmentLoopBar();
    }

    private void updateSegmentLoopBar() {
        boolean running = segmentRunner != null && segmentRunner.isRunning();
        int total = running ? segmentRunner.totalSegments()
                : (state == State.CONTENT && !WordSearchPolicy.normalizeQuery(keyword).isEmpty()
                    ? SearchLoopPolicy.buildSegments(adapter.getItemsSnapshot()).size() : 0);
        updateSegmentLoopBar(running, running ? segmentRunner.currentIndex() + 1 : 0, total, null);
    }

    private void updateSegmentLoopBar(boolean running, int index, int total, @Nullable String message) {
        if (released || segmentLoopRow == null) return;
        boolean show = segmentLoopEnabled && (running || (!WordSearchPolicy.normalizeQuery(keyword).isEmpty()
                && state == State.CONTENT && total > 0));
        segmentLoopRow.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        Context context = binding.getRoot().getContext();
        if (message != null && !message.isEmpty()) {
            if (segmentLoopInfo != null) segmentLoopInfo.setText(message);
        } else if (segmentLoopInfo != null) {
            segmentLoopInfo.setText(running
                    ? context.getString(R.string.player_study_seg_loop_running_fmt, index, total)
                    : context.getString(R.string.player_study_seg_loop_idle_fmt, total));
        }
        if (segmentLoopStartBtn != null) segmentLoopStartBtn.setVisibility(running ? View.GONE : View.VISIBLE);
        if (segmentLoopRepeatBtn != null) {
            segmentLoopRepeatBtn.setVisibility(running ? View.VISIBLE : View.GONE);
            segmentLoopRepeatBtn.setText(context.getString(R.string.player_study_seg_loop_repeat_fmt, segmentRepeat));
        }
        if (segmentLoopStopBtn != null) segmentLoopStopBtn.setVisibility(running ? View.VISIBLE : View.GONE);
    }

    private void applyCompactLayout() {
        if (released) return;
        boolean land = compactMode && landscapeSplitMode;
        if (subLangLabel != null) subLangLabel.setVisibility(compactMode ? View.GONE : View.VISIBLE);
        if (subLangHint != null) subLangHint.setVisibility(compactMode ? View.GONE : View.VISIBLE);
        if (subLangRow != null) {
            int h = compactMode ? ResUtil.dp2px(8) : ResUtil.dp2px(20);
            subLangRow.setPadding(h, 0, h, ResUtil.dp2px(land ? 2 : (compactMode ? 6 : 12)));
            for (int i = 0; i < subLangButtons.length; i++) {
                TextView btn = subLangButtons[i];
                if (btn == null) continue;
                LinearLayout.LayoutParams lp = compactMode
                        ? new LinearLayout.LayoutParams(0, ResUtil.dp2px(land ? 28 : 32), 1f)
                        : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ResUtil.dp2px(34));
                lp.setMarginEnd(compactMode ? (i < subLangButtons.length - 1 ? ResUtil.dp2px(4) : 0) : ResUtil.dp2px(8));
                btn.setLayoutParams(lp);
                int bp = land ? ResUtil.dp2px(2) : (compactMode ? ResUtil.dp2px(4) : ResUtil.dp2px(12));
                btn.setPadding(bp, 0, bp, 0);
                btn.setTextSize(compactMode ? 11.5f : 12f);
            }
        }
        if (binding.keyword.getLayoutParams() != null) {
            binding.keyword.getLayoutParams().height = ResUtil.dp2px(land ? 38 : 44);
            binding.keyword.requestLayout();
        }
        if (binding.clear.getLayoutParams() != null) {
            binding.clear.getLayoutParams().height = ResUtil.dp2px(land ? 36 : 40);
            binding.clear.getLayoutParams().width = ResUtil.dp2px(land ? 36 : 40);
            binding.clear.requestLayout();
        }
        if (abBarRow != null) {
            if (abBarRow.getLayoutParams() instanceof ViewGroup.MarginLayoutParams mlp) {
                int m = compactMode ? ResUtil.dp2px(8) : ResUtil.dp2px(16);
                mlp.setMargins(m, 0, m, ResUtil.dp2px(compactMode ? 8 : 10));
                abBarRow.setLayoutParams(mlp);
            }
            abBarRow.setPadding(ResUtil.dp2px(compactMode ? 8 : 10), ResUtil.dp2px(compactMode ? 5 : 7),
                    ResUtil.dp2px(compactMode ? 8 : 10), ResUtil.dp2px(compactMode ? 5 : 7));
            if (abInfoText != null) {
                abInfoText.setTextSize(compactMode ? 11f : 12f);
                if (abInfoText.getLayoutParams() instanceof ViewGroup.MarginLayoutParams ilp) {
                    ilp.setMarginEnd(ResUtil.dp2px(compactMode ? 6 : 10));
                    abInfoText.setLayoutParams(ilp);
                }
            }
            for (TextView btn : new TextView[]{abWordsBtn, abCancelBtn}) {
                if (btn == null) continue;
                int bp = compactMode ? ResUtil.dp2px(6) : ResUtil.dp2px(10);
                btn.setPadding(bp, ResUtil.dp2px(compactMode ? 4 : 5), bp, ResUtil.dp2px(compactMode ? 4 : 5));
                if (btn == abWordsBtn && btn.getLayoutParams() instanceof ViewGroup.MarginLayoutParams wlp) {
                    wlp.setMarginEnd(ResUtil.dp2px(compactMode ? 4 : 6));
                    btn.setLayoutParams(wlp);
                }
            }
        }
        if (wsBarRow != null) {
            if (wsBarRow.getLayoutParams() instanceof ViewGroup.MarginLayoutParams wml) {
                int m = compactMode ? ResUtil.dp2px(8) : ResUtil.dp2px(20);
                wml.setMargins(m, 0, m, ResUtil.dp2px(compactMode ? 6 : 10));
                wsBarRow.setLayoutParams(wml);
            }
            wsBarRow.setPadding(ResUtil.dp2px(compactMode ? 8 : 10), ResUtil.dp2px(compactMode ? 5 : 6),
                    ResUtil.dp2px(compactMode ? 8 : 10), ResUtil.dp2px(compactMode ? 5 : 6));
            if (wsInfoText != null) wsInfoText.setTextSize(compactMode ? 11f : 12f);
            for (TextView btn : new TextView[]{wsPrevBtn, wsNextBtn}) {
                if (btn == null || !(btn.getLayoutParams() instanceof ViewGroup.MarginLayoutParams nlp)) continue;
                nlp.width = ResUtil.dp2px(compactMode ? 28 : 32);
                nlp.height = ResUtil.dp2px(compactMode ? 28 : 30);
                btn.setLayoutParams(nlp);
            }
        }
        if (compactMode) {
            binding.recycler.setPadding(ResUtil.dp2px(8), binding.recycler.getPaddingTop(),
                    ResUtil.dp2px(8), binding.recycler.getPaddingBottom());
        }
    }

    private void updateFollowButton() {
        Context context = binding.getRoot().getContext();
        if (state == State.FAILED) {
            binding.current.setEnabled(true);
            binding.current.setSelected(false);
            binding.current.setText(R.string.subtitle_content_retry);
            setStateDescription(context.getString(R.string.subtitle_content_retry));
            return;
        }
        binding.current.setSelected(follow && binding.current.isEnabled());
        binding.current.setText(follow ? R.string.subtitle_content_following : R.string.subtitle_content_browsing);
        setStateDescription(context.getString(follow ? R.string.subtitle_content_following : R.string.subtitle_content_browsing));
    }

    private void setStateDescription(String stateDesc) {
        if (!TextUtils.equals(ViewCompat.getStateDescription(binding.current), stateDesc)) {
            ViewCompat.setStateDescription(binding.current, stateDesc);
        }
    }

    void refresh(boolean force) {
        if (released) return;
        if (!isPlayerAvailable()) {
            cancelActiveLoad();
            resetLoadedState();
            showStaticState(State.NO_TRACK);
            return;
        }
        SubtitleSelection selection = player.getSubtitleSelection();
        if (selection == null) {
            cancelActiveLoad();
            resetLoadedState();
            showStaticState(State.NO_TRACK);
            return;
        }
        long offsetMs = player.getTextOffsetMs();
        boolean mediaChanged = observedPlaybackId != null
                && (selection.player() != observedPlayer || !Objects.equals(selection.playbackId(), observedPlaybackId));
        observedPlayer = selection.player();
        observedPlaybackId = selection.playbackId();
        if (mediaChanged) {
            clearKeywordQuietly();
            setFollow(true);
        }
        if (!force && inFlightSelection != null && Objects.equals(selection, inFlightSelection)) {
            return;
        }
        boolean noExternalSources = selection.primary() == null && selection.secondary() == null;
        boolean selectedTextTrack = noExternalSources && hasSelectedTextTrack();
        if (!force && loadedSelection != null && Objects.equals(selection, loadedSelection)
                && (!noExternalSources || selectedTextTrack == loadedHasSelectedTextTrack)) {
            updateOffsetIfChanged(offsetMs);
            return;
        }
        cancelActiveLoad();
        resetLoadedState();
        renderedOffsetMs = offsetMs;
        if (noExternalSources) {
            loadedSelection = selection;
            loadedHasSelectedTextTrack = selectedTextTrack;
            showStaticState(selectedTextTrack ? State.UNSUPPORTED : State.NO_TRACK);
            return;
        }
        SubtitleSource loadPrimary = isSupportedSource(selection.primary()) ? selection.primary() : null;
        SubtitleSource loadSecondary = isSupportedSource(selection.secondary()) ? selection.secondary() : null;
        if (loadPrimary == null && loadSecondary == null) {
            loadedSelection = selection;
            showStaticState(State.UNSUPPORTED);
            return;
        }
        int token = ++loadGeneration;
        ReaderSession reader = legacyCharsetFallback ? createLegacyCharsetReader() : readerFactory.create();
        activeReader = reader;
        inFlightSelection = selection;
        showStaticState(State.LOADING);
        executor.execute(() -> {
            if (released || token != loadGeneration) return;
            LoadOutcome outcome = loadTracks(reader, loadPrimary, loadSecondary, token);
            if (released || token != loadGeneration) return;
            App.post(() -> applyLoadedResult(token, selection, outcome));
        });
    }

    private LoadOutcome loadTracks(ReaderSession reader, @Nullable SubtitleSource primary, @Nullable SubtitleSource secondary, int token) {
        List<SubtitleTimeline.Cue> primaryCues = Collections.emptyList();
        List<SubtitleTimeline.Cue> secondaryCues = Collections.emptyList();
        boolean anySucceeded = false;
        if (primary != null) {
            try {
                List<SubtitleTimeline.Cue> loaded = reader.load(primary);
                if (loaded != null) primaryCues = loaded;
                anySucceeded = true;
            } catch (IOException | RuntimeException ignored) {
            }
        }
        if (released || token != loadGeneration) return new LoadOutcome(State.IDLE, Collections.emptyList());
        if (secondary != null) {
            try {
                List<SubtitleTimeline.Cue> loaded = reader.load(secondary);
                if (loaded != null) secondaryCues = loaded;
                anySucceeded = true;
            } catch (IOException | RuntimeException ignored) {
            }
        }
        if (released || token != loadGeneration) return new LoadOutcome(State.IDLE, Collections.emptyList());
        if (!anySucceeded) return new LoadOutcome(State.FAILED, Collections.emptyList());
        List<SubtitleTimeline.Row> merged = SubtitleTimeline.merge(primaryCues, secondaryCues);
        if (merged.isEmpty()) return new LoadOutcome(State.EMPTY, Collections.emptyList());
        return new LoadOutcome(State.CONTENT, merged);
    }

    private void applyLoadedResult(int token, SubtitleSelection selection, LoadOutcome outcome) {
        if (released || token != loadGeneration) return;
        activeReader = null;
        inFlightSelection = null;
        if (!isPlayerAvailable()) {
            resetLoadedState();
            showStaticState(State.NO_TRACK);
            return;
        }
        SubtitleSelection current = player.getSubtitleSelection();
        if (!Objects.equals(selection, current)) {
            refresh(false);
            return;
        }
        loadedSelection = selection;
        loadedHasSelectedTextTrack = false;
        renderedOffsetMs = player.getTextOffsetMs();
        allRows = outcome.rows();
        AbWordStore.shared().updateRows(allRows, renderedOffsetMs);
        AbWordStore.shared().setSourceTag(AbCueCachePolicy.sourceTag(selection.playbackId(),
                sourceUriTag(selection.primary()), sourceUriTag(selection.secondary())));
        if (outcome.state() != State.CONTENT) {
            showStaticState(outcome.state());
            return;
        }
        state = State.CONTENT;
        applyFilter();
    }

    private void applyFilter() {
        if (released) return;
        if (state != State.CONTENT) {
            lastSearchQuery = WordSearchPolicy.normalizeQuery(keyword);
            wsResult = null;
            wsIndex = -1;
            wsVisited = false;
            adapter.setWordSearchHighlights(false, null, null, -1, -1);
            updateWordSearchBar();
            return;
        }
        clearEmptyRetryAction();
        // 先按字幕语言显示过滤可见片段，再按网页单词搜索规则（词首前缀/子串、跳过隐藏语言）匹配并计数
        String langMode = subLangStore != null ? subLangStore.mode() : SubLangPolicy.MODE_BILINGUAL;
        List<SubtitleTimeline.Row> langRows = SubLangPolicy.filterRows(allRows, langMode);
        String normQuery = WordSearchPolicy.normalizeQuery(keyword);
        boolean queryChanged = !normQuery.equals(lastSearchQuery);
        lastSearchQuery = normQuery;
        WordSearchPolicy.Result search = WordSearchPolicy.compute(langRows, keyword, langMode);
        wsResult = search;
        wsIndex = WordSearchPolicy.clampIndexAfterRebuild(wsIndex, queryChanged, search.total);
        if (wsIndex < 0) wsVisited = false;
        List<SubtitleTimeline.Row> filtered = search.rows;
        int total = allRows.size();
        adapter.setWordSearchHighlights(!normQuery.isEmpty(), search.primarySpans, search.secondarySpans,
                currentSearchMatchOrdinal(), currentSearchMatchRowIndex());
        adapter.setItems(filtered, keyword, renderedOffsetMs);
        if (segmentRunner != null && segmentRunner.isRunning()
                && (queryChanged || filtered.size() < segmentRunner.totalSegments())) {
            stopSegmentLoop(null);
        }
        updateSegmentLoopBar();
        Context context = binding.getRoot().getContext();
        if (filtered.isEmpty()) {
            binding.count.setText(context.getString(R.string.subtitle_content_count_filtered, 0, total));
            binding.empty.setText(R.string.subtitle_content_no_match);
            binding.empty.setVisibility(View.VISIBLE);
            binding.recycler.setVisibility(View.GONE);
            binding.current.setEnabled(true);
        } else {
            String countText = TextUtils.isEmpty(keyword.trim())
                    ? context.getString(R.string.subtitle_content_count, total)
                    : context.getString(R.string.subtitle_content_count_filtered, filtered.size(), total);
            binding.count.setText(countText);
            binding.empty.setVisibility(View.GONE);
            binding.recycler.setVisibility(View.VISIBLE);
            binding.current.setEnabled(true);
            if (isPlayerAvailable()) {
                long positionMs = player.getPosition();
                int active = adapter.updatePlaybackPosition(positionMs);
                if (follow || locateCurrent) {
                    int target = active >= 0 ? active : (locateCurrent ? adapter.nearestIndex(positionMs) : -1);
                    if (target >= 0) scrollToPosition(target);
                }
            }
        }
        locateCurrent = false;
        updateFollowButton();
        updateWordSearchBar();
    }

    private void showStaticState(State nextState) {
        this.state = nextState;
        binding.count.setText("");
        binding.recycler.setVisibility(View.GONE);
        binding.empty.setVisibility(View.VISIBLE);
        if (nextState == State.FAILED) {
            binding.empty.setText(R.string.subtitle_content_load_failed);
            binding.empty.setClickable(true);
            binding.empty.setFocusable(true);
            binding.empty.setOnClickListener(view -> retry());
            updateFollowButton();
            return;
        }
        clearEmptyRetryAction();
        binding.current.setEnabled(false);
        switch (nextState) {
            case LOADING -> binding.empty.setText(R.string.subtitle_content_loading);
            case UNSUPPORTED -> binding.empty.setText(R.string.subtitle_content_unsupported);
            case EMPTY -> binding.empty.setText(R.string.subtitle_content_empty);
            default -> binding.empty.setText(R.string.subtitle_content_no_track);
        }
        updateFollowButton();
    }

    private void clearEmptyRetryAction() {
        binding.empty.setClickable(false);
        binding.empty.setFocusable(false);
        binding.empty.setOnClickListener(null);
    }

    private String sourceUriTag(@Nullable SubtitleSource source) {
        return isSupportedSource(source) && source != null ? source.uri().toString() : "";
    }

    private void updateOffsetIfChanged(long offsetMs) {
        if (offsetMs == renderedOffsetMs) return;
        renderedOffsetMs = offsetMs;
        AbWordStore.shared().setTextOffsetMs(offsetMs);
        if (state == State.CONTENT) {
            adapter.setTimeOffsetMs(offsetMs);
            if (isPlayerAvailable()) {
                int active = adapter.updatePlaybackPosition(player.getPosition());
                if (follow && active >= 0) scrollToPosition(active);
            }
        }
    }

    private void clearKeywordQuietly() {
        if (keyword.isEmpty()) return;
        App.removeCallbacks(filterRunnable);
        suppressTextEvents = true;
        binding.keyword.setText("");
        suppressTextEvents = false;
        keyword = "";
        binding.clear.setVisibility(View.GONE);
    }

    private void cancelActiveLoad() {
        loadGeneration++;
        ReaderSession reader = activeReader;
        activeReader = null;
        inFlightSelection = null;
        if (reader != null) reader.cancel();
    }

    private void resetLoadedState() {
        loadedSelection = null;
        loadedHasSelectedTextTrack = false;
        allRows = Collections.emptyList();
        AbWordStore.shared().updateRows(allRows, renderedOffsetMs);
        AbWordStore.shared().setSourceTag("");
        wsResult = null;
        adapter.setWordSearchHighlights(false, null, null, -1, -1);
        adapter.setItems(Collections.emptyList(), keyword, renderedOffsetMs);
        updateWordSearchBar();
    }

    @Override
    public void onItemClick(@NonNull SubtitleTimeline.Row row) {
        if (released || !isPlayerAvailable() || loadedSelection == null || state != State.CONTENT) return;
        SubtitleSelection current = player.getSubtitleSelection();
        if (!Objects.equals(loadedSelection, current)) {
            refresh(false);
            return;
        }
        Player nativePlayer = player.getPlayer();
        if (nativePlayer == null || !nativePlayer.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                || !nativePlayer.isCurrentMediaItemSeekable()) return;
        long targetMs = seekPosition(row.startMs(), player.getTextOffsetMs(), player.getDuration());
        player.seekTo(targetMs);
        if (onSeekDismiss != null) onSeekDismiss.run();
    }

    /**
     * 点击字幕里的英文单词：弹出词条卡片查词；查词时暂停视频，卡片关闭后恢复此前播放状态。
     */
    @Override
    public void onWordClick(@NonNull String word, @NonNull View view) {
        Context context = binding.getRoot().getContext();
        boolean paused = false;
        if (isPlayerAvailable() && player.isPlaying()) {
            player.pause();
            paused = true;
        }
        final boolean resume = paused;
        boolean opened = WordLookupBridge.show(context, word, () -> {
            if (resume && isPlayerAvailable()) player.play();
        }, view);
        if (!opened && resume && isPlayerAvailable()) player.play();
    }

    static long seekPosition(long cueStartMs, long textOffsetMs, long durationMs) {
        long shifted = saturatingAdd(cueStartMs, textOffsetMs);
        if (shifted <= 0L) return 0L;
        if (durationMs > 0L && shifted > durationMs) return durationMs;
        return shifted;
    }

    static long unshiftedPosition(long positionMs, long textOffsetMs) {
        long diff = positionMs - textOffsetMs;
        if (((positionMs ^ textOffsetMs) & (positionMs ^ diff)) < 0L) {
            return textOffsetMs >= 0L ? Long.MIN_VALUE : Long.MAX_VALUE;
        }
        return diff;
    }

    private static long saturatingAdd(long a, long b) {
        long sum = a + b;
        if (((a ^ sum) & (b ^ sum)) < 0L) return b >= 0L ? Long.MAX_VALUE : Long.MIN_VALUE;
        return sum;
    }

    private boolean isSupportedSource(@Nullable SubtitleSource source) {
        if (source == null) return false;
        if (extendedTextFormats) return source.uri() != null && !source.uri().toString().trim().isEmpty();
        String mime = source.mimeType();
        return MimeTypes.APPLICATION_SUBRIP.equals(mime)
                || MimeTypes.TEXT_SSA.equals(mime)
                || MimeTypes.TEXT_VTT.equals(mime)
                || MimeTypes.APPLICATION_TTML.equals(mime);
    }

    private boolean hasSelectedTextTrack() {
        if (!isPlayerAvailable()) return false;
        Tracks tracks = player.getCurrentTracks();
        if (tracks == null) return false;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int i = 0; i < group.length; i++) {
                Format format = group.getTrackFormat(i);
                if (player.isPrimarySubtitleSelected(format) || player.isSecondarySubtitleSelected(format) || group.isTrackSelected(i)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void scrollToPosition(int position) {
        RecyclerView.LayoutManager lm = binding.recycler.getLayoutManager();
        if (lm instanceof LinearLayoutManager linear) {
            int offset = Math.max(0, binding.recycler.getHeight() / 3);
            linear.scrollToPositionWithOffset(position, offset);
        } else {
            binding.recycler.scrollToPosition(position);
        }
    }

    private boolean isPlayerAvailable() {
        return player != null && !player.isReleased();
    }
}
