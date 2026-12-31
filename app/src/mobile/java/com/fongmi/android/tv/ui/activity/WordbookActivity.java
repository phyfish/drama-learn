package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivityWordbookBinding;
import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;
import com.fongmi.android.tv.study.AbRepeatPolicy;
import com.fongmi.android.tv.study.AbCueCachePolicy;
import com.fongmi.android.tv.study.AbRepeatStore;
import com.fongmi.android.tv.study.AbSubtitleBridge;
import com.fongmi.android.tv.study.AbWordPolicy;
import com.fongmi.android.tv.study.AbWordStore;
import com.fongmi.android.tv.study.DynSubPolicy;
import com.fongmi.android.tv.study.DynSubStore;
import com.fongmi.android.tv.study.StudyData;
import com.fongmi.android.tv.study.StudyLayoutPolicy;
import com.fongmi.android.tv.study.WordEntry;
import com.fongmi.android.tv.study.WordGroupPolicy;
import com.fongmi.android.tv.study.WordListImportPolicy;
import com.fongmi.android.tv.study.WordSetPolicy;
import com.fongmi.android.tv.study.WordSetStore;
import com.fongmi.android.tv.study.WordSynonymStore;
import com.fongmi.android.tv.study.WordTrainPolicy;
import com.fongmi.android.tv.study.WordbookExporter;
import com.fongmi.android.tv.study.WordbookStore;
import com.fongmi.android.tv.ui.adapter.WordbookAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.dialog.AbWordPickDialog;
import com.fongmi.android.tv.ui.dialog.WordCardDialog;
import com.fongmi.android.tv.ui.dialog.WordListImportDialog;
import com.fongmi.android.tv.ui.dialog.WordSetPickDialog;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.flexbox.FlexboxLayout;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 生词本页面：收藏单词列表（搜索 / 学习状态筛选 / 排序）、点击词条查词卡片、切换状态、取消收藏、
 * 导出通用单词表（TXT / CSV / Anki TSV）。
 */
public class WordbookActivity extends BaseActivity implements WordbookAdapter.Listener {

    private static final String FILTER_ALL = "all";
    private static final String[] FILTERS = {FILTER_ALL, WordbookStore.STATUS_UNKNOWN, WordbookStore.STATUS_FUZZY, WordbookStore.STATUS_KNOWN};
    private static final String[] SORT_KEYS = WordbookStore.SORTS;
    private static final String STUDY_PREFS = "webhtv_study";
    private static final String PREF_BOOK_SORT = "webhtv-learn-wordbook-sort-v1";
    private static final String PREF_SET_SORT = "webhtv-learn-set-sort-v1";
    private static final int[] POS_NAME_RES = {
            R.string.player_study_grp_pos_0, R.string.player_study_grp_pos_1, R.string.player_study_grp_pos_2,
            R.string.player_study_grp_pos_3, R.string.player_study_grp_pos_4, R.string.player_study_grp_pos_5,
            R.string.player_study_grp_pos_6, R.string.player_study_grp_pos_7, R.string.player_study_grp_pos_8,
            R.string.player_study_grp_pos_9, R.string.player_study_grp_pos_10, R.string.player_study_grp_pos_11,
            R.string.player_study_grp_pos_12, R.string.player_study_grp_pos_13, R.string.player_study_grp_pos_14
    };
    private static final String KEY_FILTER = "wordbook_filter";
    private static final String KEY_SORT = "wordbook_sort";
    private static final String KEY_KEYWORD = "wordbook_keyword";
    private static final String KEY_VIEW_KEY = "wordbook_view_key";
    private static final String KEY_SET_SORT = "wordbook_set_sort";
    private static final String KEY_PAGE = "wordbook_page";
    private static final String KEY_EXPORT_FORMAT = "wordbook_export_format";
    private static final String KEY_EXPORT_PREVIEW = "wordbook_export_preview";

    private ActivityWordbookBinding mBinding;
    /** 生词本上方两张设置卡默认折叠成紧凑摘要行，把主列表空间还给单词（状态记忆，可随时展开）。 */
    private boolean mDynCardExpanded;
    private boolean mWbSetCardExpanded;
    private final Map<View, Integer> mDynCardVisibility = new HashMap<>();
    private final Map<View, Integer> mWbSetCardVisibility = new HashMap<>();
    @Nullable private TextView mDynCardToggle;
    @Nullable private TextView mWbSetCardToggle;
    private WordbookAdapter mAdapter;
    private WordbookStore mStore;
    private DynSubStore mDynStore;
    private WordSetStore mWordSetStore;
    private boolean mDynSwitchGuard;
    private boolean mDynMatchGuard;
    private String mViewKey = WordSetStore.VIEW_BOOK;
    private String mSetSort = WordSetPolicy.SORT_ORDER;
    private int mPage;
    private String mPageKey = "";
    private final Runnable mWordSetChangeListener = this::refresh;
    private final Runnable mWordbookChangeListener = this::refresh;
    private final Runnable mDynConfigListener = this::refreshDynCard;
    private String mFilter = FILTER_ALL;
    private String mSort = WordbookStore.SORT_ALPHA;
    private String mKeyword = "";
    private final List<WordEntry> mShown = new ArrayList<>();
    private String mPendingExport;
    private String mExportFormat = WordbookExporter.FORMAT_TXT;
    private boolean mExportPreviewVisible;
    private int mSpanCount = 1;
    private int mColumnGapPx;
    private WordSynonymStore mSynStore;
    private ExecutorService mWordbookLoadExecutor;
    private boolean mWordbookReady;
    private final Set<String> mGroupOpen = new HashSet<>();
    private final Set<String> mGroupClosed = new HashSet<>();
    private final Map<String, Integer> mGroupLimits = new HashMap<>();
    private final List<GroupViewModel> mGroupVMs = new ArrayList<>();
    private Handler mMainHandler;
    private ExecutorService mSynCoordExecutor;
    private volatile ExecutorService mSynBatchPool;
    private volatile boolean mSynPauseRequested;
    private volatile int mSynRunId;
    private boolean mSynLoading;
    private boolean mSynFailed;
    private String mSynError = "";
    private int mSynDone;
    private int mSynTotal;
    private String mSynAutoKey = "";
    private boolean mAbCuesLoading;
    private final Runnable mSynDebounceTask = this::runSynAutoDebounce;
    private final Runnable mSynChainTask = () -> startSynFetch(false, true);

    private static final class GroupViewModel {
        final WordGroupPolicy.Group group;
        final int totalCount;

        GroupViewModel(WordGroupPolicy.Group group, int totalCount) {
            this.group = group;
            this.totalCount = totalCount;
        }
    }

    private final WordTrainPolicy mTrain = new WordTrainPolicy();

    private static final String EXTRA_TRAIN_WORDS = "word_train_words";
    private static final String EXTRA_TRAIN_LABEL = "word_train_label";
    private static final String EXTRA_TRAIN_KIND = "word_train_kind";
    private static final String EXTRA_TRAIN_GROUPS = "word_train_groups";
    private static final String EXTRA_TRAIN_GROUP_LABELS = "word_train_group_labels";

    private final ActivityResultLauncher<String> mCreateDoc = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("text/plain"), this::writeExport);

    private final ActivityResultLauncher<String> mOpenWordList = registerForActivityResult(
            new ActivityResultContract<String, Uri>() {
                @NonNull
                @Override
                public Intent createIntent(@NonNull Context context, String input) {
                    return new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*")
                            .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                                    "text/plain", "text/csv", "text/tab-separated-values", "text/markdown",
                                    "application/json", "text/json", "application/x-ndjson", "application/octet-stream"});
                }

                @Override
                public Uri parseResult(int resultCode, Intent intent) {
                    return resultCode == Activity.RESULT_OK && intent != null ? intent.getData() : null;
                }
            }, this::onImportWordList);

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, WordbookActivity.class));
    }

    /** 从播放页字幕面板 / AB 栏跳转过来直接开始指定范围训练（AB 选词按级别分组、组内推荐优先级出题）。 */
    public static void startTraining(Activity activity, List<String> words, String scopeLabel, String scopeKind) {
        startTraining(activity, words, scopeLabel, scopeKind, null, null);
    }

    /** 5 参重载：额外携带按级别分组后的各组词数（组界换批，同级别不混批）；groupSizes 为空时按每批 10 词。 */
    public static void startTraining(Activity activity, List<String> words, String scopeLabel, String scopeKind,
                                     List<Integer> groupSizes) {
        startTraining(activity, words, scopeLabel, scopeKind, groupSizes, null);
    }

    /**
     * 6 参重载：额外携带与 groupSizes 一一对应的级别显示名，训练页据此显示当前级别；
     * groupLabels 为空时保持旧行为（只显示第几组）。
     */
    public static void startTraining(Activity activity, List<String> words, String scopeLabel, String scopeKind,
                                     List<Integer> groupSizes, List<String> groupLabels) {
        if (words == null || words.isEmpty()) {
            start(activity);
            return;
        }
        Intent intent = new Intent(activity, WordbookActivity.class)
                .putStringArrayListExtra(EXTRA_TRAIN_WORDS, new ArrayList<>(words))
                .putExtra(EXTRA_TRAIN_LABEL, scopeLabel)
                .putExtra(EXTRA_TRAIN_KIND, scopeKind == null ? WordTrainPolicy.SCOPE_AB : scopeKind);
        if (groupSizes != null && !groupSizes.isEmpty()) {
            int[] arr = new int[groupSizes.size()];
            for (int i = 0; i < arr.length; i++) {
                Integer n = groupSizes.get(i);
                arr[i] = n == null ? 0 : n;
            }
            intent.putExtra(EXTRA_TRAIN_GROUPS, arr);
        }
        if (groupLabels != null && !groupLabels.isEmpty()) {
            intent.putStringArrayListExtra(EXTRA_TRAIN_GROUP_LABELS, new ArrayList<>(groupLabels));
        }
        activity.startActivity(intent);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityWordbookBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mMainHandler = new Handler(Looper.getMainLooper());
        if (savedInstanceState != null) {
            mFilter = savedInstanceState.getString(KEY_FILTER, FILTER_ALL);
            mSort = savedInstanceState.getString(KEY_SORT, loadBookSortPref());
            mKeyword = savedInstanceState.getString(KEY_KEYWORD, "");
            mViewKey = savedInstanceState.getString(KEY_VIEW_KEY, WordSetStore.VIEW_BOOK);
            mSetSort = savedInstanceState.getString(KEY_SET_SORT, loadSetSortPref());
            mPage = savedInstanceState.getInt(KEY_PAGE, 0);
            mExportFormat = normalizeExportFormat(savedInstanceState.getString(KEY_EXPORT_FORMAT, WordbookExporter.FORMAT_TXT));
            mExportPreviewVisible = savedInstanceState.getBoolean(KEY_EXPORT_PREVIEW, false);
        } else {
            mSort = loadBookSortPref();
            mSetSort = loadSetSortPref();
        }
        if (!WordGroupPolicy.isValidBookSort(mSort)) mSort = WordbookStore.SORT_ALPHA;
        if (!WordSetPolicy.isValidSetSort(mSetSort)) mSetSort = WordSetPolicy.SORT_ORDER;
        mBinding.toolbar.setNavigationOnClickListener(v -> {
            if (mBinding.toolsOverlay != null && mBinding.toolsOverlay.getVisibility() == View.VISIBLE) {
                closeToolsSheet();
                return;
            }
            if (mTrain.active()) exitTraining();
            else finish();
        });
        setupRecycler();
        if (!mKeyword.isEmpty()) {
            mBinding.searchInput.setText(mKeyword);
            mBinding.searchInput.setSelection(mKeyword.length());
        }
        mBinding.searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                mKeyword = s == null ? "" : s.toString();
                refresh();
            }
        });
        setupToolsSheet();
        startWordbookLoad();
    }

    private void setupRecycler() {
        GridLayoutManager gridLayoutManager = new GridLayoutManager(this, 1);
        gridLayoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                if (mSpanCount <= 1 || mAdapter == null) return 1;
                return mAdapter.getItemViewType(position) == WordbookAdapter.TYPE_WORD ? 1 : mSpanCount;
            }
        });
        mBinding.recycler.setLayoutManager(gridLayoutManager);
        mBinding.recycler.addItemDecoration(new GridGapDecoration());
        mBinding.recycler.setAdapter(mAdapter = new WordbookAdapter(this));
    }

    /**
     * 生词本首次进入：页面先显示壳和加载提示，词库 / 生词本 / 单词集在后台完成首次加载，
     * 再回到主线程绑定监听与列表，避免点击入口后主线程同步等待 ECDICT 初始化。
     */
    private void startWordbookLoad() {
        if (mWordbookReady) return;
        mBinding.wbLoadingOverlay.setVisibility(View.VISIBLE);
        Context app = getApplicationContext();
        mWordbookLoadExecutor = Executors.newSingleThreadExecutor();
        mWordbookLoadExecutor.execute(() -> {
            try {
                WordbookStore store = WordbookStore.shared(app);
                store.all();
                WordSetStore sets = WordSetStore.shared(app);
                sets.orderedSets();
                DynSubStore.shared(app);
                WordSynonymStore.shared(app);
            } catch (Throwable ignored) {
            }
            mMainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || mBinding == null) return;
                bindWordbookStores();
            });
        });
    }

    private void bindWordbookStores() {
        if (mWordbookReady) return;
        mStore = WordbookStore.shared(this);
        mDynStore = DynSubStore.shared(this);
        mWordSetStore = WordSetStore.shared(this);
        mSynStore = WordSynonymStore.shared(this);
        mBinding.sortBtn.setOnClickListener(v -> showSortDialog());
        mBinding.exportBtn.setOnClickListener(v -> showExportDialog());
        mBinding.exportFormatBtn.setOnClickListener(v -> showExportFormatPicker());
        mBinding.exportPreviewBtn.setOnClickListener(v -> {
            mExportPreviewVisible = !mExportPreviewVisible;
            syncExportBox();
        });
        mBinding.exportCopyBtn.setOnClickListener(v -> copyExportToClipboard());
        mBinding.synMoreBtn.setOnClickListener(v -> onSynMoreClick());
        buildFilterChips();
        setupDynCard();
        setupTrainingViews();
        setupWordSetViews();
        setupCardCollapse();
        mStore.addChangeListener(mWordbookChangeListener);
        mDynStore.addChangeListener(mDynConfigListener);
        mWordSetStore.addChangeListener(mWordSetChangeListener);
        applyResponsiveLayout();
        refresh();
        consumeTrainingExtras();
        mWordbookReady = true;
        mBinding.wbLoadingOverlay.setVisibility(View.GONE);
    }

    @Override
    protected void onStop() {
        cancelRunningSynFetch(false);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        cancelRunningSynFetch(true);
        if (mWordbookLoadExecutor != null) {
            mWordbookLoadExecutor.shutdownNow();
            mWordbookLoadExecutor = null;
        }
        if (mSynCoordExecutor != null) {
            mSynCoordExecutor.shutdownNow();
            mSynCoordExecutor = null;
        }
        if (mStore != null) mStore.removeChangeListener(mWordbookChangeListener);
        if (mDynStore != null) mDynStore.removeChangeListener(mDynConfigListener);
        if (mWordSetStore != null) mWordSetStore.removeChangeListener(mWordSetChangeListener);
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_FILTER, mFilter);
        outState.putString(KEY_SORT, mSort);
        outState.putString(KEY_KEYWORD, mKeyword);
        outState.putString(KEY_VIEW_KEY, mViewKey);
        outState.putString(KEY_SET_SORT, mSetSort);
        outState.putInt(KEY_PAGE, mPage);
        outState.putString(KEY_EXPORT_FORMAT, mExportFormat);
        outState.putBoolean(KEY_EXPORT_PREVIEW, mExportPreviewVisible);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyResponsiveLayout();
    }

    /**
     * 手机 / 平板、竖屏 / 横屏响应式：列数、左右留白、横屏矮窗口收紧纵向间距。
     * 列数由 {@link StudyLayoutPolicy#wordbookColumns(int)} 统一决定，保证与查词卡片同套策略。
     */
    private void applyResponsiveLayout() {
        if (mBinding == null) return;
        Configuration cfg = getResources().getConfiguration();
        int widthDp = cfg.screenWidthDp;
        boolean compact = StudyLayoutPolicy.compactHeight(cfg.screenHeightDp);
        int padH = ResUtil.dp2px(StudyLayoutPolicy.wordbookPaddingDp(widthDp));
        int span = StudyLayoutPolicy.wordbookColumns(widthDp);
        mColumnGapPx = ResUtil.dp2px(span > 1 ? 12 : 0);
        if (span != mSpanCount) {
            mSpanCount = span;
            if (mBinding.recycler.getLayoutManager() instanceof GridLayoutManager manager) manager.setSpanCount(span);
            mBinding.recycler.invalidateItemDecorations();
        }
        mBinding.topHeader.setPadding(padH, ResUtil.dp2px(compact ? 0 : 4), padH, 0);
        mBinding.controls.setPadding(padH, ResUtil.dp2px(compact ? 0 : 4), padH, 0);
        setTopMargin(mBinding.filterScroll, ResUtil.dp2px(compact ? 6 : 8));
        setTopMargin(mBinding.toolRow, ResUtil.dp2px(compact ? 6 : 8));
        setTopMargin(mBinding.wbTopTabScroll, ResUtil.dp2px(compact ? 6 : 8));
        setTopMargin(mBinding.wbQuickDynStrip, ResUtil.dp2px(compact ? 6 : 8));
        setTopMargin(mBinding.exportBox, ResUtil.dp2px(compact ? 4 : 6));
        setTopMargin(mBinding.synBox, ResUtil.dp2px(compact ? 4 : 6));
        setTopMargin(mBinding.dynCard, ResUtil.dp2px(compact ? 6 : 8));
        int searchHeight = ResUtil.dp2px(compact ? 38 : (widthDp >= 600 ? 44 : 42));
        ViewGroup.LayoutParams lp = mBinding.searchInput.getLayoutParams();
        if (lp != null && lp.height != searchHeight) {
            lp.height = searchHeight;
            mBinding.searchInput.setLayoutParams(lp);
        }
        mBinding.recycler.setPadding(padH, ResUtil.dp2px(compact ? 6 : 10), padH, ResUtil.dp2px(compact ? 10 : 16));
        mBinding.wbSetTip.setVisibility(compact ? View.GONE : View.VISIBLE);
        setTopMargin(mBinding.wbSetCard, ResUtil.dp2px(compact ? 6 : 8));
        mBinding.controlsScroll.post(this::updateControlsMaxHeight);
    }

    /** 学习工具抽屉里的卡片滚动区最多占抽屉约 72%，避免展开后超出屏幕；隐藏时恢复自适应高度。 */
    private void updateControlsMaxHeight() {
        if (mBinding == null || mBinding.controlsScroll == null || mBinding.toolsOverlay == null) return;
        ViewGroup.LayoutParams lp = mBinding.controlsScroll.getLayoutParams();
        if (lp == null) return;
        int nextH = ViewGroup.LayoutParams.WRAP_CONTENT;
        if (mBinding.toolsOverlay.getVisibility() == View.VISIBLE) {
            int overlayH = mBinding.toolsOverlay.getHeight();
            if (overlayH <= 0) overlayH = mBinding.getRoot().getHeight();
            if (overlayH <= 0) return;
            int maxControlsH = Math.max(ResUtil.dp2px(160), Math.round(overlayH * 0.72f));
            int naturalH = mBinding.controls.getHeight();
            if (naturalH > maxControlsH) nextH = maxControlsH;
        }
        if (lp.height != nextH) {
            lp.height = nextH;
            mBinding.controlsScroll.setLayoutParams(lp);
        }
    }

    private void setupToolsSheet() {
        mBinding.wbOpenToolsBtn.setOnClickListener(v -> openToolsSheet());
        mBinding.toolsScrim.setOnClickListener(v -> closeToolsSheet());
        mBinding.wbToolsClose.setOnClickListener(v -> closeToolsSheet());
    }

    private void openToolsSheet() {
        if (!mWordbookReady || mBinding == null || mBinding.toolsOverlay == null) return;
        mBinding.toolsOverlay.setVisibility(View.VISIBLE);
        mBinding.controlsScroll.post(this::updateControlsMaxHeight);
        mBinding.controlsScroll.postDelayed(this::updateControlsMaxHeight, 80L);
    }

    private void closeToolsSheet() {
        if (mBinding == null || mBinding.toolsOverlay == null) return;
        mBinding.toolsOverlay.setVisibility(View.GONE);
        mBinding.controlsScroll.post(this::updateControlsMaxHeight);
    }

    /** 给 dynCard / wbSetCard 头部追加「展开▸ / 收起▾」，默认收起详细按钮区。 */
    private void setupCardCollapse() {
        mDynCardExpanded = getSharedPreferences("webhtv_study", MODE_PRIVATE).getBoolean("wb_dyn_card_expanded", false);
        mWbSetCardExpanded = getSharedPreferences("webhtv_study", MODE_PRIVATE).getBoolean("wb_set_card_expanded", false);
        View dynHeader = mBinding.dynCard.getChildCount() > 0 ? mBinding.dynCard.getChildAt(0) : null;
        View setHeader = mBinding.wbSetCard.getChildCount() > 0 ? mBinding.wbSetCard.getChildAt(0) : null;
        if (dynHeader instanceof ViewGroup dynBar) {
            TextView toggle = new TextView(this);
            toggle.setTextColor(getResources().getColor(R.color.webhtv_color_player_control_muted));
            toggle.setTextSize(11);
            toggle.setPadding(ResUtil.dp2px(6), 0, 0, 0);
            toggle.setClickable(true);
            toggle.setFocusable(true);
            toggle.setOnClickListener(v -> {
                mDynCardExpanded = !mDynCardExpanded;
                getSharedPreferences("webhtv_study", MODE_PRIVATE).edit()
                        .putBoolean("wb_dyn_card_expanded", mDynCardExpanded).apply();
                applyCardCollapse();
            });
            dynBar.addView(toggle, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            mDynCardToggle = toggle;
        }
        if (setHeader instanceof ViewGroup setBar) {
            TextView toggle = new TextView(this);
            toggle.setTextColor(getResources().getColor(R.color.webhtv_color_player_control_muted));
            toggle.setTextSize(11);
            toggle.setPadding(ResUtil.dp2px(6), 0, 0, 0);
            toggle.setClickable(true);
            toggle.setFocusable(true);
            toggle.setOnClickListener(v -> {
                mWbSetCardExpanded = !mWbSetCardExpanded;
                getSharedPreferences("webhtv_study", MODE_PRIVATE).edit()
                        .putBoolean("wb_set_card_expanded", mWbSetCardExpanded).apply();
                applyCardCollapse();
            });
            setBar.addView(toggle, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            mWbSetCardToggle = toggle;
        }
        applyCardCollapse();
    }

    private void applyCardCollapse() {
        if (mBinding == null) return;
        applyCardCollapse(mBinding.dynCard, mDynCardExpanded, mDynCardVisibility, mDynCardToggle,
                getString(R.string.player_study_dyn_title));
        applyCardCollapse(mBinding.wbSetCard, mWbSetCardExpanded, mWbSetCardVisibility, mWbSetCardToggle,
                getString(R.string.player_study_wordset_card_title));
        mBinding.controlsScroll.post(this::updateControlsMaxHeight);
    }

    private void applyCardCollapse(ViewGroup card, boolean expanded, Map<View, Integer> savedVis,
                                   @Nullable TextView toggle, @NonNull String baseTitle) {
        if (card.getChildCount() == 0) return;
        View header = card.getChildAt(0);
        if (savedVis.isEmpty()) {
            for (int i = 1; i < card.getChildCount(); i++) {
                View child = card.getChildAt(i);
                savedVis.put(child, child.getVisibility());
            }
        }
        for (int i = 1; i < card.getChildCount(); i++) {
            View child = card.getChildAt(i);
            Integer original = savedVis.get(child);
            child.setVisibility(expanded ? (original == null ? View.VISIBLE : original) : View.GONE);
        }
        if (header instanceof ViewGroup bar && bar.getChildCount() > 0 && bar.getChildAt(0) instanceof TextView title) {
            String text = baseTitle;
            if (!expanded) {
                if (card == mBinding.dynCard) {
                    text += " · " + (mDynStore != null && mDynStore.isEnabled()
                            ? getString(R.string.player_study_dyn_state_on) : getString(R.string.player_study_dyn_state_off));
                } else {
                    CharSequence setName = mBinding.wbSetBarName.getText();
                    if (setName != null && setName.length() > 0) text += " · " + setName;
                }
            }
            title.setText(text);
        }
        if (toggle != null) {
            toggle.setText(expanded ? R.string.player_study_card_collapse : R.string.player_study_card_expand);
        }
    }

    private static void setTopMargin(View view, int top) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams params && params.topMargin != top) {
            params.topMargin = top;
            view.setLayoutParams(lp);
        }
    }

    /** 多列时在列间补间距；单列不占位。 */
    private final class GridGapDecoration extends RecyclerView.ItemDecoration {
        @Override
        public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            int gap = mColumnGapPx;
            if (gap <= 0 || mSpanCount <= 1 || !(view.getLayoutParams() instanceof GridLayoutManager.LayoutParams params)) {
                outRect.set(0, 0, 0, 0);
                return;
            }
            if (params.getSpanSize() >= mSpanCount) {
                outRect.set(0, 0, 0, 0);
                return;
            }
            int col = params.getSpanIndex();
            outRect.left = gap * col / mSpanCount;
            outRect.right = gap - gap * (col + 1) / mSpanCount;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mStore != null) refresh();
    }

    private void buildFilterChips() {
        mBinding.filterRow.removeAllViews();
        for (String f : FILTERS) {
            TextView chip = new TextView(this);
            chip.setTag(f);
            chip.setClickable(true);
            chip.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = ResUtil.dp2px(6);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                mFilter = String.valueOf(v.getTag());
                refresh();
            });
            mBinding.filterRow.addView(chip);
        }
    }

    private boolean isBookView() {
        return mViewKey == null || WordSetStore.VIEW_BOOK.equals(mViewKey);
    }

    private WordSetStore.WordSet currentSet() {
        return isBookView() ? null : mWordSetStore.get(mViewKey);
    }

    private void refresh() {
        if (mBinding == null || mStore == null || mWordSetStore == null) return;
        if (!isBookView() && !mWordSetStore.containsSet(mViewKey)) mViewKey = WordSetStore.VIEW_BOOK;
        boolean bookView = isBookView();
        String currentSort = bookView ? mSort : mSetSort;
        boolean grouped = WordGroupPolicy.isGroupSort(currentSort);
        List<WordSetStore.WordSet> sets = mWordSetStore.orderedSets();
        buildSetTabs(sets);
        mBinding.filterScroll.setVisibility(bookView ? View.VISIBLE : View.GONE);
        mBinding.exportBtn.setVisibility(bookView ? View.VISIBLE : View.GONE);
        mBinding.exportBox.setVisibility(bookView ? View.VISIBLE : View.GONE);
        mBinding.wbSetFavAllBtn.setVisibility(bookView ? View.GONE : View.VISIBLE);

        String kw = mKeyword == null ? "" : mKeyword.trim().toLowerCase(Locale.ROOT);
        String pageKey = mViewKey + "|" + (bookView ? mSort + "|" + mFilter : mSetSort) + "|" + kw;
        if (!pageKey.equals(mPageKey)) {
            mPageKey = pageKey;
            mPage = 0;
        }

        mShown.clear();
        mGroupVMs.clear();
        Set<String> favWords = new HashSet<>();
        int favCount = 0;
        if (bookView) {
            List<WordEntry> all = mStore.sorted(mSort);
            List<WordEntry> byStatus = new ArrayList<>();
            for (WordEntry e : all) {
                if (!FILTER_ALL.equals(mFilter) && !mFilter.equals(WordbookStore.normalizeStatus(e.status))) continue;
                byStatus.add(e);
                if (!kw.isEmpty() && !matches(e, kw)) continue;
                mShown.add(e);
            }
            mBinding.wbSetBarName.setText(mWordSetStore.bookLabel());
            int known = mStore.countByStatus(WordbookStore.STATUS_KNOWN);
            int totalBook = mStore.count();
            mBinding.wbSetBarMeta.setText(getString(R.string.player_study_wordset_book_meta, totalBook,
                    totalBook > 0 ? getString(R.string.player_study_wordset_book_known_fmt, known) : ""));
            String countText = getString(R.string.player_study_count, mShown.size());
            if (grouped && !mShown.isEmpty()) {
                List<WordGroupPolicy.Group> rawGroups = WordGroupPolicy.buildGroups(byStatus, mSort, mSynStore);
                Set<String> shownSet = new HashSet<>();
                for (WordEntry e : mShown) shownSet.add(e.word);
                mShown.clear();
                for (WordGroupPolicy.Group g : rawGroups) {
                    List<WordEntry> matchedInGroup = new ArrayList<>();
                    for (WordEntry e : g.items) if (shownSet.contains(e.word)) matchedInGroup.add(e);
                    if (matchedInGroup.isEmpty()) continue;
                    WordGroupPolicy.Group viewGroup = g.withItems(matchedInGroup);
                    mGroupVMs.add(new GroupViewModel(viewGroup, g.items.size()));
                    mShown.addAll(matchedInGroup);
                }
                countText += " · " + getString(R.string.player_study_grp_count_fmt, mGroupVMs.size());
            }
            mBinding.countText.setText(countText);
            mBinding.wbSetTrainBtn.setEnabled(totalBook > 0);
            mBinding.wbSetTrainBtn.setAlpha(totalBook > 0 ? 1f : 0.45f);
            syncBottomTrainAction(true, totalBook);
            mBinding.wbSetDeleteBtn.setText(R.string.player_study_wordset_delete_book);
            mBinding.wbSetRenameInput.setHint(R.string.player_study_wordset_book_rename_hint);
        } else {
            WordSetStore.WordSet s = currentSet();
            if (s == null) {
                mViewKey = WordSetStore.VIEW_BOOK;
                refresh();
                return;
            }
            for (WordEntry e : mStore.all()) {
                favWords.add(StudyData.normalizeSearchText(e.word));
            }
            int totalWords = s.words == null ? 0 : s.words.size();
            List<WordEntry> merged = new ArrayList<>();
            for (WordEntry en : s.words) {
                WordEntry fav = mStore.get(en.word);
                if (fav != null) favCount++;
                WordEntry row = mergeSetRow(en, fav);
                if (!kw.isEmpty() && !matches(row, kw)) continue;
                merged.add(row);
            }
            List<WordEntry> ordered = WordSetPolicy.sortSetEntries(merged, mSetSort, mStore);
            List<WordGroupPolicy.Group> setGroups = grouped
                    ? WordGroupPolicy.buildGroups(merged, mSetSort, mSynStore) : new ArrayList<>();
            if (grouped) {
                for (WordGroupPolicy.Group g : setGroups) {
                    mGroupVMs.add(new GroupViewModel(g, g.items.size()));
                }
                ordered = WordGroupPolicy.flattenGroups(setGroups);
            }
            mShown.addAll(ordered);
            mBinding.wbSetBarName.setText(s.name);
            mBinding.wbSetBarMeta.setText(getString(R.string.player_study_wordset_meta, totalWords, favCount,
                    getString(WordSetStore.SOURCE_IMPORT.equals(s.source)
                            ? R.string.player_study_wordset_source_import : R.string.player_study_wordset_source_manual)));
            mBinding.countText.setText(getString(R.string.player_study_wordset_count_text, s.name, totalWords)
                    + (kw.isEmpty() && ordered.size() == totalWords ? "" : " · " + getString(R.string.player_study_count, ordered.size()))
                    + (grouped && !mShown.isEmpty() ? " · " + getString(R.string.player_study_grp_count_fmt, mGroupVMs.size()) : ""));
            mBinding.wbSetTrainBtn.setEnabled(totalWords > 0);
            mBinding.wbSetTrainBtn.setAlpha(totalWords > 0 ? 1f : 0.45f);
            syncBottomTrainAction(false, totalWords);
            int left = Math.max(0, totalWords - favCount);
            mBinding.wbSetFavAllBtn.setEnabled(left > 0);
            mBinding.wbSetFavAllBtn.setAlpha(left > 0 ? 1f : 0.45f);
            mBinding.wbSetFavAllBtn.setText(left > 0
                    ? getString(R.string.player_study_wordset_fav_all_left, left) : getString(R.string.player_study_wordset_fav_all));
            mBinding.wbSetDeleteBtn.setText(R.string.player_study_wordset_delete);
            mBinding.wbSetRenameInput.setHint(R.string.player_study_wordset_rename_hint);
        }

        if (grouped) {
            // 与网页一致：分组视图不显示 1-100 分页条，按组展开显示（大组每次先显示 200 条）
            renderPager(null, mShown.size());
            mAdapter.submitRows(buildGroupRows(bookView, !kw.isEmpty()), !bookView, favWords);
        } else {
            WordSetPolicy.Page page = WordSetPolicy.pageState(mShown.size(), mPage);
            mPage = page.page;
            renderPager(page, mShown.size());
            mAdapter.submit(WordSetPolicy.slice(mShown, page), !bookView, favWords);
        }

        boolean empty = mShown.isEmpty();
        mBinding.emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            if (bookView) {
                mBinding.emptyText.setText(mStore.count() == 0 ? R.string.player_study_empty : R.string.player_study_no_match);
            } else {
                WordSetStore.WordSet s = currentSet();
                boolean noWords = s == null || s.words == null || s.words.isEmpty();
                mBinding.emptyText.setText(noWords ? R.string.player_study_wordset_empty_list : R.string.player_study_no_match);
            }
        }
        updateFilterChips();
        syncExportBox();
        refreshDynCard();
        applyCardCollapse();
        syncSynRow();
        scheduleSynFetch();
    }

    /** 集内展示行合并收藏实时状态与词表释义/词性：已收藏显示生词本学习状态，未收藏显示「未学」。 */
    private static WordEntry mergeSetRow(WordEntry en, WordEntry fav) {
        String ph = en.phonetic != null && !en.phonetic.isEmpty() ? en.phonetic : (fav != null ? fav.phonetic : "");
        String pos = en.pos != null && !en.pos.isEmpty() ? en.pos : (fav != null && fav.pos != null && !fav.pos.isEmpty() ? fav.pos : StudyData.posForWord(en.word));
        String meaning = en.meaning != null && !en.meaning.isEmpty() ? en.meaning : (fav != null ? fav.meaning : "");
        List<String> tags = en.tags != null && !en.tags.isEmpty() ? en.tags : (fav != null ? fav.tags : en.tags);
        long addedAt = fav != null ? fav.addedAt : 0L;
        String status = fav != null ? fav.status : WordbookStore.STATUS_UNKNOWN;
        return new WordEntry(en.word, ph, pos, meaning, tags, addedAt, status);
    }

    private void buildSetTabs(List<WordSetStore.WordSet> sets) {
        mBinding.wbTopTabRow.removeAllViews();
        addSetTabChip(WordSetStore.VIEW_BOOK, mWordSetStore.bookLabel(), mStore.count());
        for (WordSetStore.WordSet s : sets) addSetTabChip(s.id, s.name, s.words == null ? 0 : s.words.size());
    }

    private void addSetTabChip(String key, String label, int count) {
        TextView chip = new TextView(this);
        chip.setTag(key);
        chip.setSingleLine(true);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setText(label + " " + count);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = ResUtil.dp2px(6);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> {
            mViewKey = key;
            mPage = 0;
            mGroupOpen.clear();
            mGroupClosed.clear();
            cancelRunningSynFetch(true);
            mBinding.wbSetRenameRow.setVisibility(View.GONE);
            mBinding.wbSetCreateRow.setVisibility(View.GONE);
            refresh();
        });
        applyChip(chip, key.equals(mViewKey), themeColor());
        mBinding.wbTopTabRow.addView(chip);
    }

    private void renderPager(WordSetPolicy.Page page, int total) {
        mBinding.wbPagerRow.removeAllViews();
        if (page == null || page.pages <= 1 || total <= WordSetPolicy.PAGE_SIZE) {
            mBinding.wbPagerScroll.setVisibility(View.GONE);
            return;
        }
        mBinding.wbPagerScroll.setVisibility(View.VISIBLE);
        for (int i = 0; i < page.pages; i++) {
            final int targetPage = i;
            int from = i * WordSetPolicy.PAGE_SIZE + 1;
            int to = Math.min(total, (i + 1) * WordSetPolicy.PAGE_SIZE);
            TextView chip = new TextView(this);
            chip.setTag(targetPage);
            chip.setText(from + "-" + to);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = ResUtil.dp2px(6);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                mPage = targetPage;
                refresh();
                mBinding.recycler.scrollToPosition(0);
            });
            applyChip(chip, i == page.page, themeColor());
            mBinding.wbPagerRow.addView(chip);
        }
    }

    private void setupDynCard() {
        mBinding.dynSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (mDynSwitchGuard || mDynStore == null) return;
            mDynStore.setEnabled(isChecked);
            refreshDynCard();
            Notify.show(isChecked ? R.string.player_study_dyn_toast_on : R.string.player_study_dyn_toast_off);
        });
        mBinding.dynQuickSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (mDynSwitchGuard || mDynStore == null) return;
            mDynStore.setEnabled(isChecked);
            refreshDynCard();
            Notify.show(isChecked ? R.string.player_study_dyn_toast_on : R.string.player_study_dyn_toast_off);
        });
        mBinding.dynMasterFade.setOnClickListener(v -> {
            if (mDynStore == null) return;
            mDynStore.setMasterStyle(DynSubPolicy.MASTER_FADE);
            refreshDynCard();
        });
        mBinding.dynMasterNormal.setOnClickListener(v -> {
            if (mDynStore == null) return;
            mDynStore.setMasterStyle(DynSubPolicy.MASTER_NORMAL);
            refreshDynCard();
        });
        refreshDynCard();
    }

    private void refreshDynCard() {
        if (mBinding == null || mDynStore == null || mStore == null) return;
        boolean on = mDynStore.isEnabled();
        mDynSwitchGuard = true;
        mBinding.dynSwitch.setChecked(on);
        mBinding.dynQuickSwitch.setChecked(on);
        mDynSwitchGuard = false;
        int known = mStore.countByStatus(WordbookStore.STATUS_KNOWN);
        int fuzzy = mStore.countByStatus(WordbookStore.STATUS_FUZZY);
        int unknown = mStore.countByStatus(WordbookStore.STATUS_UNKNOWN);
        String stats = getString(R.string.player_study_dyn_stats,
                getString(on ? R.string.player_study_dyn_state_on : R.string.player_study_dyn_state_off),
                known, fuzzy, unknown);
        mBinding.dynStats.setText(stats);
        mBinding.dynQuickStats.setText(stats);
        mBinding.dynBar.setProgress(DynSubPolicy.masteryPercent(known, mStore.count()));
        boolean fade = DynSubPolicy.MASTER_FADE.equals(mDynStore.masterStyle());
        int color = themeColor();
        applyChip(mBinding.dynMasterFade, fade, color);
        applyChip(mBinding.dynMasterNormal, !fade, color);
        mBinding.dynCard.setAlpha(on ? 1f : 0.65f);
        updateDynMatchButton();
    }

    private void updateDynMatchButton() {
        if (mWordSetStore == null || mDynStore == null) return;
        String rawMode = mDynStore.matchMode();
        String mode = DynSubPolicy.normalizeMatchMode(rawMode, mWordSetStore.ids());
        if (!mode.equals(rawMode) && !mDynMatchGuard) {
            mDynMatchGuard = true;
            mDynStore.setMatchMode(mode);
            mDynMatchGuard = false;
        }
        List<WordSetStore.WordSet> sets = mWordSetStore.orderedSets();
        if (DynSubPolicy.MATCH_ALL.equals(mode)) {
            mBinding.dynMatchBtn.setText(sets.isEmpty()
                    ? getString(R.string.player_study_dyn_match_all_empty)
                    : getString(R.string.player_study_dyn_match_all_fmt, WordSetPolicy.distinctWordCount(sets)));
        } else if (mode.startsWith(DynSubPolicy.MATCH_SET_PREFIX)) {
            WordSetStore.WordSet s = mWordSetStore.get(mode.substring(DynSubPolicy.MATCH_SET_PREFIX.length()));
            mBinding.dynMatchBtn.setText(s != null
                    ? getString(R.string.player_study_dyn_match_set_fmt, s.name, s.words.size())
                    : getString(R.string.player_study_dyn_match_book_fmt, mStore.count()));
        } else {
            mBinding.dynMatchBtn.setText(getString(R.string.player_study_dyn_match_book_fmt, mStore.count()));
        }
    }

    private static boolean matches(WordEntry e, String kw) {
        return contains(e.word, kw) || contains(e.meaning, kw) || contains(e.pos, kw) || contains(e.phonetic, kw);
    }

    private static boolean contains(String s, String kw) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(kw);
    }

    private void updateFilterChips() {
        int total = mStore.count();
        int color = themeColor();
        for (int i = 0; i < mBinding.filterRow.getChildCount(); i++) {
            TextView chip = (TextView) mBinding.filterRow.getChildAt(i);
            String f = String.valueOf(chip.getTag());
            int n = FILTER_ALL.equals(f) ? total : mStore.countByStatus(f);
            String label = FILTER_ALL.equals(f) ? getString(R.string.player_study_filter_all) : WordbookStore.statusLabel(f);
            chip.setText(label + " " + n);
            applyChip(chip, f.equals(mFilter), color);
        }
    }

    private void applyChip(TextView chip, boolean active, int textColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(ResUtil.dp2px(16));
        bg.setColor(active ? 0x332563EB : 0x1AFFFFFF);
        bg.setStroke(ResUtil.dp2px(1), active ? 0xFF6FA8FF : 0x40FFFFFF);
        chip.setBackground(bg);
        chip.setTextColor(active ? 0xFFFFFFFF : textColor);
        chip.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        chip.setPadding(ResUtil.dp2px(12), ResUtil.dp2px(6), ResUtil.dp2px(12), ResUtil.dp2px(6));
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    }

    private int themeColor() {
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(R.attr.webhtvColorOnWallpaper, tv, true)) return tv.data;
        return 0xFFFFFFFF;
    }

    private String sortLabelFor(String sort) {
        switch (sort) {
            case WordSetPolicy.SORT_ORDER:
                return getString(R.string.player_study_wordset_sort_order);
            case WordbookStore.SORT_TIME_DESC:
                return getString(R.string.player_study_sort_time_desc);
            case WordbookStore.SORT_TIME_ASC:
                return getString(R.string.player_study_sort_time_asc);
            case WordbookStore.SORT_POS:
                return getString(R.string.player_study_sort_pos);
            case WordbookStore.SORT_FAMILY:
                return getString(R.string.player_study_sort_family);
            case WordbookStore.SORT_MEANING:
                return getString(R.string.player_study_sort_meaning);
            case WordbookStore.SORT_ALPHA:
            default:
                return getString(R.string.player_study_sort_alpha);
        }
    }

    private void showSortDialog() {
        if (!isBookView()) {
            String[] setLabels = new String[WordSetPolicy.SET_SORTS.length];
            for (int i = 0; i < WordSetPolicy.SET_SORTS.length; i++) {
                setLabels[i] = sortLabelFor(WordSetPolicy.SET_SORTS[i]);
            }
            int setChecked = 0;
            for (int i = 0; i < WordSetPolicy.SET_SORTS.length; i++) {
                if (WordSetPolicy.SET_SORTS[i].equals(mSetSort)) setChecked = i;
            }
            new AlertDialog.Builder(this)
                    .setTitle(R.string.player_study_sort)
                    .setSingleChoiceItems(setLabels, setChecked, (dialog, which) -> {
                        mSetSort = WordSetPolicy.SET_SORTS[which];
                        saveSetSortPref();
                        mPage = 0;
                        onSortChanged();
                        dialog.dismiss();
                    })
                    .show();
            return;
        }
        String[] labels = new String[SORT_KEYS.length];
        for (int i = 0; i < SORT_KEYS.length; i++) {
            labels[i] = sortLabelFor(SORT_KEYS[i]);
        }
        int checked = 0;
        for (int i = 0; i < SORT_KEYS.length; i++) {
            if (SORT_KEYS[i].equals(mSort)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.player_study_sort)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    mSort = SORT_KEYS[which];
                    saveBookSortPref();
                    mPage = 0;
                    onSortChanged();
                    dialog.dismiss();
                })
                .show();
    }

    private void onSortChanged() {
        mGroupOpen.clear();
        mGroupClosed.clear();
        cancelRunningSynFetch(true);
        refresh();
    }

    private String loadBookSortPref() {
        String v = getSharedPreferences(STUDY_PREFS, MODE_PRIVATE).getString(PREF_BOOK_SORT, WordbookStore.SORT_ALPHA);
        return WordGroupPolicy.isValidBookSort(v) ? v : WordbookStore.SORT_ALPHA;
    }

    private String loadSetSortPref() {
        String v = getSharedPreferences(STUDY_PREFS, MODE_PRIVATE).getString(PREF_SET_SORT, WordSetPolicy.SORT_ORDER);
        return WordSetPolicy.isValidSetSort(v) ? v : WordSetPolicy.SORT_ORDER;
    }

    private void saveBookSortPref() {
        getSharedPreferences(STUDY_PREFS, MODE_PRIVATE).edit().putString(PREF_BOOK_SORT, mSort).apply();
    }

    private void saveSetSortPref() {
        getSharedPreferences(STUDY_PREFS, MODE_PRIVATE).edit().putString(PREF_SET_SORT, mSetSort).apply();
    }

    private List<WordbookAdapter.Row> buildGroupRows(boolean bookView, boolean forceOpen) {
        List<WordbookAdapter.Row> rows = new ArrayList<>();
        String ctxKey = bookView
                ? "book|" + mSort + (FILTER_ALL.equals(mFilter) ? "" : "|" + mFilter)
                : "set:" + mViewKey + "|" + mSetSort;
        for (GroupViewModel vm : mGroupVMs) {
            WordGroupPolicy.Group g = vm.group;
            String key = WordGroupPolicy.groupKey(ctxKey, g);
            boolean open = WordGroupPolicy.isGroupOpen(key, forceOpen, mGroupOpen, mGroupClosed);
            String countText = (bookView && forceOpen && vm.totalCount != g.items.size())
                    ? getString(R.string.player_study_grp_match_count_fmt, g.items.size(), vm.totalCount)
                    : getString(R.string.player_study_grp_items_count_fmt, g.items.size());
            rows.add(WordbookAdapter.Row.header(key, groupTitle(g), countText, open));
            if (!open) continue;
            int limit = WordGroupPolicy.groupLimit(mGroupLimits, key);
            List<WordEntry> slice = WordGroupPolicy.sliceGroup(g.items, limit);
            for (WordEntry e : slice) rows.add(WordbookAdapter.Row.word(e));
            if (g.items.size() > slice.size()) {
                rows.add(WordbookAdapter.Row.more(key,
                        getString(R.string.player_study_grp_more_fmt, slice.size(), g.items.size())));
            }
        }
        return rows;
    }

    private String groupTitle(WordGroupPolicy.Group g) {
        switch (g.kind) {
            case WordGroupPolicy.KIND_POS:
                String posName = g.posIndex >= 0 && g.posIndex < POS_NAME_RES.length ? getString(POS_NAME_RES[g.posIndex]) : g.title;
                return getString(R.string.player_study_grp_pos_fmt, posName, g.posKey);
            case WordGroupPolicy.KIND_POS_OTHER:
                return g.title.isEmpty() ? getString(R.string.player_study_grp_other_pos)
                        : getString(R.string.player_study_grp_other_pos_fmt, g.title);
            case WordGroupPolicy.KIND_FAMILY:
                return getString(R.string.player_study_grp_family_fmt, g.title);
            case WordGroupPolicy.KIND_FAMILY_OTHER:
                return getString(R.string.player_study_grp_family_other);
            case WordGroupPolicy.KIND_MEANING:
                return getString(R.string.player_study_grp_meaning_fmt, g.title);
            case WordGroupPolicy.KIND_MEANING_OTHER:
                return getString(R.string.player_study_grp_meaning_other);
            default:
                return g.label();
        }
    }

    @Override
    public void onGroupHeaderClick(@NonNull String groupKey) {
        WordGroupPolicy.toggleGroup(groupKey, !mKeyword.trim().isEmpty(), mGroupOpen, mGroupClosed);
        refresh();
    }

    @Override
    public void onGroupMoreClick(@NonNull String groupKey) {
        int cur = WordGroupPolicy.groupLimit(mGroupLimits, groupKey);
        mGroupLimits.put(groupKey, WordGroupPolicy.nextGroupLimit(cur));
        refresh();
    }

    // ---------- 联网同义词筛选（Datamuse）：并发 6、每批最多 120、结果缓存、支持暂停与分批继续 ----------

    private boolean isSynModeActive() {
        return WordbookStore.SORT_MEANING.equals(isBookView() ? mSort : mSetSort);
    }

    private String currentSynKey() {
        return mViewKey + "|" + (isBookView() ? mSort : mSetSort);
    }

    private List<String> synContextWords() {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (isBookView()) {
            for (WordEntry e : mStore.all()) {
                if (e != null && e.word != null && !e.word.isEmpty() && seen.add(e.word)) out.add(e.word);
            }
        } else {
            WordSetStore.WordSet s = currentSet();
            if (s != null && s.words != null) {
                for (WordEntry e : s.words) {
                    if (e != null && e.word != null && !e.word.isEmpty() && seen.add(e.word)) out.add(e.word);
                }
            }
        }
        return out;
    }

    private void syncSynRow() {
        if (mBinding == null || mSynStore == null) return;
        boolean active = isSynModeActive();
        mBinding.synBox.setVisibility(active ? View.VISIBLE : View.GONE);
        if (!active) return;

        List<String> words = synContextWords();
        int totalWords = words.size();
        int[] stats = mSynStore.stats(words);
        int cached = stats[0];
        int hit = stats[1];
        int missing = Math.max(0, totalWords - cached);
        mBinding.synMoreBtn.setEnabled(true);

        if (mSynLoading) {
            mBinding.synStatusText.setText(getString(R.string.player_study_syn_loading_fmt, mSynDone, mSynTotal, hit));
            mBinding.synMoreBtn.setVisibility(View.VISIBLE);
            if (mSynPauseRequested) {
                mBinding.synMoreBtn.setText(R.string.player_study_syn_pausing);
                mBinding.synMoreBtn.setEnabled(false);
            } else {
                mBinding.synMoreBtn.setText(R.string.player_study_syn_pause);
            }
            return;
        }
        if (totalWords == 0) {
            mBinding.synStatusText.setText(R.string.player_study_syn_empty);
            mBinding.synMoreBtn.setVisibility(View.GONE);
            return;
        }
        if (mSynFailed && cached == 0) {
            mBinding.synStatusText.setText(getString(R.string.player_study_syn_failed_fmt,
                    TextUtils.isEmpty(mSynError) ? "timeout" : mSynError));
            mBinding.synMoreBtn.setVisibility(View.VISIBLE);
            mBinding.synMoreBtn.setText(R.string.player_study_syn_retry);
            return;
        }
        if (missing > 0) {
            mBinding.synStatusText.setText(cached > 0
                    ? getString(R.string.player_study_syn_partial_fmt, cached, totalWords, hit, missing)
                    : getString(R.string.player_study_syn_pending_fmt, totalWords, WordSynonymStore.SYN_FETCH_MAX));
            mBinding.synMoreBtn.setVisibility(View.VISIBLE);
            int n = Math.min(WordSynonymStore.SYN_FETCH_MAX, missing);
            mBinding.synMoreBtn.setText(mSynFailed
                    ? getString(R.string.player_study_syn_retry) + "（" + n + "）"
                    : getString(R.string.player_study_syn_more_fmt, n));
            return;
        }
        mBinding.synStatusText.setText(getString(R.string.player_study_syn_done_fmt, totalWords, hit));
        mBinding.synMoreBtn.setVisibility(View.GONE);
    }

    private void onSynMoreClick() {
        if (!isSynModeActive()) return;
        if (mSynLoading) {
            if (!mSynPauseRequested) {
                mSynPauseRequested = true;
                ExecutorService pool = mSynBatchPool;
                if (pool != null) pool.shutdownNow();
                syncSynRow();
            }
            return;
        }
        mSynAutoKey = currentSynKey();
        mSynFailed = false;
        if (mMainHandler != null) mMainHandler.removeCallbacks(mSynChainTask);
        startSynFetch(true, false);
    }

    private void scheduleSynFetch() {
        if (mMainHandler == null || mSynStore == null) return;
        mMainHandler.removeCallbacks(mSynDebounceTask);
        if (!isSynModeActive() || mSynLoading || isFinishing() || isDestroyed()) return;
        mMainHandler.postDelayed(mSynDebounceTask, 280);
    }

    private void runSynAutoDebounce() {
        if (mSynLoading || !isSynModeActive() || mSynStore == null) return;
        String key = currentSynKey();
        if (key.equals(mSynAutoKey)) return;
        if (mSynStore.missingWords(synContextWords(), 1).isEmpty()) return;
        mSynAutoKey = key;
        startSynFetch(false, false);
    }

    private void cancelRunningSynFetch(boolean clearAutoKey) {
        mSynRunId++;
        mSynPauseRequested = true;
        if (mMainHandler != null) {
            mMainHandler.removeCallbacks(mSynDebounceTask);
            mMainHandler.removeCallbacks(mSynChainTask);
        }
        ExecutorService pool = mSynBatchPool;
        if (pool != null) pool.shutdownNow();
        mSynLoading = false;
        if (clearAutoKey) mSynAutoKey = "";
    }

    private static final class SynOutcome {
        final String word;
        final List<String> list;
        final String error;

        SynOutcome(String word, List<String> list, String error) {
            this.word = word;
            this.list = list;
            this.error = error;
        }
    }

    private void startSynFetch(boolean userTriggered, boolean chained) {
        if (mSynLoading || !isSynModeActive() || mSynStore == null || isFinishing() || isDestroyed()) return;
        List<String> missing = mSynStore.missingWords(synContextWords(), 0);
        if (missing.isEmpty()) {
            syncSynRow();
            return;
        }
        List<String> batch = new ArrayList<>(missing.subList(0, Math.min(WordSynonymStore.SYN_FETCH_MAX, missing.size())));
        final int runId = chained ? mSynRunId : ++mSynRunId;
        mSynPauseRequested = false;
        mSynLoading = true;
        mSynDone = 0;
        mSynTotal = batch.size();
        mSynFailed = false;
        mSynError = "";
        syncSynRow();

        if (mSynCoordExecutor == null || mSynCoordExecutor.isShutdown()) {
            mSynCoordExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "wb-syn-coord");
                t.setDaemon(true);
                return t;
            });
        }
        mSynCoordExecutor.execute(() -> runSynBatchWorker(batch, runId, userTriggered));
    }

    private void runSynBatchWorker(List<String> batch, int runId, boolean userTriggered) {
        int concurrency = Math.min(WordSynonymStore.SYN_CONCURRENCY, batch.size());
        ExecutorService pool = Executors.newFixedThreadPool(concurrency, r -> {
            Thread t = new Thread(r, "wb-syn-fetch");
            t.setDaemon(true);
            return t;
        });
        mSynBatchPool = pool;
        WordSynonymStore.Fetcher fetcher = new WordSynonymStore.HttpFetcher();
        int cursor = 0, ok = 0, hit = 0, fail = 0, processed = 0;
        boolean interrupted = false, failedAbort = false;
        String error = "";
        try {
            outer:
            while (cursor < batch.size()) {
                if (runId != mSynRunId || mSynPauseRequested || Thread.currentThread().isInterrupted()) {
                    interrupted = true;
                    break;
                }
                int end = Math.min(batch.size(), cursor + concurrency);
                List<Callable<SynOutcome>> tasks = new ArrayList<>();
                for (int i = cursor; i < end; i++) {
                    final String w = batch.get(i);
                    tasks.add(() -> {
                        try {
                            return new SynOutcome(w, fetcher.fetch(w), null);
                        } catch (Exception ex) {
                            return new SynOutcome(w, null, ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
                        }
                    });
                }
                List<Future<SynOutcome>> futures;
                try {
                    futures = pool.invokeAll(tasks);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    interrupted = true;
                    break;
                }
                for (Future<SynOutcome> f : futures) {
                    if (runId != mSynRunId || mSynPauseRequested) {
                        interrupted = true;
                        break outer;
                    }
                    try {
                        SynOutcome out = f.get();
                        if (out != null && out.error == null && out.list != null) {
                            mSynStore.put(out.word, out.list);
                            ok++;
                            fail = 0;
                            if (!out.list.isEmpty()) hit++;
                        } else {
                            fail++;
                            if (out != null && out.error != null) error = out.error;
                        }
                    } catch (Exception e) {
                        fail++;
                        error = e.getMessage() == null ? "error" : e.getMessage();
                    }
                    processed++;
                    final int doneNow = processed;
                    mMainHandler.post(() -> {
                        if (runId == mSynRunId) {
                            mSynDone = doneNow;
                            syncSynRow();
                        }
                    });
                    if (ok == 0 && fail >= concurrency) {
                        failedAbort = true;
                        break outer;
                    }
                }
                mSynStore.save();
                cursor = end;
            }
        } finally {
            pool.shutdownNow();
            if (mSynBatchPool == pool) mSynBatchPool = null;
            mSynStore.save();
        }

        final boolean failedFinal = failedAbort && ok == 0;
        final String errFinal = error;
        final int okFinal = ok, hitFinal = hit;
        final boolean chainFinal = ok > 0 && !failedAbort && !interrupted && !mSynPauseRequested && runId == mSynRunId;
        final boolean cancelled = runId != mSynRunId;
        mMainHandler.post(() -> onSynBatchFinished(runId, cancelled, failedFinal, errFinal, okFinal, hitFinal, userTriggered, chainFinal));
    }

    private void onSynBatchFinished(int runId, boolean cancelled, boolean failed, String error,
                                    int ok, int hit, boolean userTriggered, boolean chain) {
        if (cancelled || runId != mSynRunId || mBinding == null) return;
        mSynLoading = false;
        mSynFailed = failed;
        mSynError = error == null ? "" : error;
        if (userTriggered && ok > 0) {
            Notify.show(getString(R.string.player_study_syn_toast_fmt, ok, hit));
        }
        if (ok > 0) refresh();
        else syncSynRow();

        if (chain && !mSynPauseRequested && isSynModeActive() && !isFinishing() && !isDestroyed()
                && !mSynStore.missingWords(synContextWords(), 1).isEmpty()) {
            mMainHandler.removeCallbacks(mSynChainTask);
            mMainHandler.postDelayed(mSynChainTask, 420);
        }
    }

    private void showExportDialog() {
        if (mShown.isEmpty()) {
            Notify.show(R.string.player_study_export_empty);
            return;
        }
        String[] labels = {
                getString(R.string.player_study_export_txt),
                getString(R.string.player_study_export_csv),
                getString(R.string.player_study_export_anki)
        };
        String[] formats = {WordbookExporter.FORMAT_TXT, WordbookExporter.FORMAT_CSV, WordbookExporter.FORMAT_ANKI};
        new AlertDialog.Builder(this)
                .setTitle(R.string.player_study_export)
                .setItems(labels, (dialog, which) -> startExport(formats[which]))
                .show();
    }

    private void startExport(String format) {
        mPendingExport = WordbookExporter.build(new ArrayList<>(mShown), format);
        String date = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        String name = "wordbook-" + format + "-" + date + "." + WordbookExporter.extensionOf(format);
        try {
            mCreateDoc.launch(name);
        } catch (Exception e) {
            mPendingExport = null;
            Notify.show(R.string.player_study_export_failed);
        }
    }

    private void writeExport(Uri uri) {
        String text = mPendingExport;
        mPendingExport = null;
        if (uri == null || text == null) return;
        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
            if (os == null) throw new IllegalStateException("no output stream");
            os.write(text.getBytes(StandardCharsets.UTF_8));
            os.flush();
            Notify.show(R.string.player_study_export_done);
        } catch (Exception e) {
            Notify.show(R.string.player_study_export_failed);
        }
    }

    // ---------- 导出「复制内容 + 文本预览」（与当前筛选、排列顺序一致，取全部匹配项而非仅当前分页） ----------

    private static String normalizeExportFormat(String format) {
        if (WordbookExporter.FORMAT_CSV.equals(format)) return WordbookExporter.FORMAT_CSV;
        if (WordbookExporter.FORMAT_ANKI.equals(format)) return WordbookExporter.FORMAT_ANKI;
        return WordbookExporter.FORMAT_TXT;
    }

    private static String exportFormatShortLabel(String format) {
        if (WordbookExporter.FORMAT_CSV.equals(format)) return "CSV";
        if (WordbookExporter.FORMAT_ANKI.equals(format)) return "Anki";
        return "TXT";
    }

    private String buildClipboardExportText() {
        return WordbookExporter.forClipboard(WordbookExporter.build(new ArrayList<>(mShown), mExportFormat));
    }

    private void showExportFormatPicker() {
        String[] labels = {
                getString(R.string.player_study_export_txt),
                getString(R.string.player_study_export_csv),
                getString(R.string.player_study_export_anki)
        };
        final String[] formats = {WordbookExporter.FORMAT_TXT, WordbookExporter.FORMAT_CSV, WordbookExporter.FORMAT_ANKI};
        int checked = 0;
        for (int i = 0; i < formats.length; i++) {
            if (formats[i].equals(mExportFormat)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.player_study_export_format)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    mExportFormat = formats[which];
                    mExportPreviewVisible = true;
                    dialog.dismiss();
                    syncExportBox();
                })
                .show();
    }

    private void syncExportBox() {
        if (mBinding == null || mBinding.exportBox == null) return;
        mBinding.exportFormatBtn.setText(exportFormatShortLabel(mExportFormat));
        mBinding.exportPreviewText.setVisibility(mExportPreviewVisible ? View.VISIBLE : View.GONE);
        if (mExportPreviewVisible) {
            mBinding.exportPreviewText.setText(WordbookExporter.previewOf(buildClipboardExportText(), 6));
        }
    }

    private void copyExportToClipboard() {
        if (mShown.isEmpty()) {
            Notify.show(R.string.player_study_export_empty);
            return;
        }
        String text = buildClipboardExportText();
        boolean copied = false;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("wordbook", text));
                copied = true;
            }
        } catch (Throwable ignored) {
        }
        mExportPreviewVisible = true;
        syncExportBox();
        if (copied) {
            Notify.show(getString(R.string.player_study_export_copied_fmt, mShown.size()));
        } else {
            Notify.show(R.string.player_study_export_copy_manual);
        }
    }

    @Override
    public void onWordClick(@NonNull WordEntry entry) {
        new WordCardDialog(this, entry.word, this::refresh).show();
    }

    @Override
    public void onStatusClick(@NonNull WordEntry entry, @NonNull String status) {
        mStore.setStatus(entry.word, status);
        refresh();
    }

    @Override
    public void onRemoveClick(@NonNull WordEntry entry) {
        if (isBookView()) {
            mStore.remove(entry.word);
        } else {
            WordSetStore.WordSet s = currentSet();
            String setName = s != null ? s.name : "";
            if (mWordSetStore.removeWord(mViewKey, entry.word)) {
                Notify.show(getString(R.string.player_study_wordset_removed_toast, entry.word, setName));
            }
        }
        refresh();
    }

    @Override
    public void onAddSetClick(@NonNull WordEntry entry) {
        new WordSetPickDialog(this, entry.word, entry, this::refresh).show();
    }

    @Override
    public void onSetFavoriteClick(@NonNull WordEntry entry) {
        if (mStore.isFavorite(entry.word)) {
            mStore.remove(entry.word);
            Notify.show(getString(R.string.player_study_wordset_unfav_keep_toast, entry.word));
        } else {
            mStore.put(WordSetPolicy.toFavorite(entry));
            Notify.show(getString(R.string.player_study_wordset_fav_toast, entry.word));
        }
        refresh();
    }

    // ---------- 单词集：Tab / 新建 / 导入 / 集训练 / 全部收藏 / 重命名 / 删除 / 匹配范围 ----------

    private void setupWordSetViews() {
        mBinding.dynMatchBtn.setOnClickListener(v -> showDynMatchDialog());
        mBinding.wbSetImportBtn.setOnClickListener(v -> openWordListPicker());
        mBinding.wbTopImportBtn.setOnClickListener(v -> openWordListPicker());
        mBinding.wbSetCreateToggle.setOnClickListener(v -> {
            boolean show = mBinding.wbSetCreateRow.getVisibility() != View.VISIBLE;
            mBinding.wbSetCreateRow.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                mBinding.wbSetRenameRow.setVisibility(View.GONE);
                mBinding.wbSetNameInput.requestFocus();
            }
        });
        mBinding.wbSetCreateCancel.setOnClickListener(v -> {
            mBinding.wbSetCreateRow.setVisibility(View.GONE);
            mBinding.wbSetNameInput.setText("");
        });
        mBinding.wbSetCreateOk.setOnClickListener(v -> confirmCreateSet());
        mBinding.wbSetNameInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                confirmCreateSet();
                return true;
            }
            return false;
        });

        mBinding.wbSetTrainBtn.setOnClickListener(v -> {
            if (isBookView()) startBookTraining();
            else startSetTraining();
        });
        mBinding.wbSetFavAllBtn.setOnClickListener(v -> {
            if (isBookView()) return;
            int added = mWordSetStore.favoriteAllInSet(mViewKey, mStore);
            Notify.show(added > 0
                    ? getString(R.string.player_study_wordset_fav_all_toast, added)
                    : getString(R.string.player_study_wordset_fav_all_none));
            refresh();
        });
        mBinding.wbSetRenameBtn.setOnClickListener(v -> {
            if (mBinding.wbSetRenameRow.getVisibility() == View.VISIBLE) {
                mBinding.wbSetRenameRow.setVisibility(View.GONE);
                return;
            }
            mBinding.wbSetCreateRow.setVisibility(View.GONE);
            mBinding.wbSetRenameInput.setHint(isBookView() ? R.string.player_study_wordset_book_rename_hint : R.string.player_study_wordset_rename_hint);
            String curName = isBookView() ? mWordSetStore.bookLabel() : (currentSet() != null ? currentSet().name : "");
            mBinding.wbSetRenameInput.setText(curName);
            mBinding.wbSetRenameInput.setSelection(curName.length());
            mBinding.wbSetRenameRow.setVisibility(View.VISIBLE);
            mBinding.wbSetRenameInput.requestFocus();
        });
        mBinding.wbSetRenameCancel.setOnClickListener(v -> mBinding.wbSetRenameRow.setVisibility(View.GONE));
        mBinding.wbSetRenameOk.setOnClickListener(v -> confirmRename());
        mBinding.wbSetRenameInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                confirmRename();
                return true;
            }
            return false;
        });
        mBinding.wbSetDeleteBtn.setOnClickListener(v -> confirmDeleteCurrentView());
    }

    private void openWordListPicker() {
        try {
            mOpenWordList.launch("text/plain");
        } catch (Exception e) {
            Notify.show(R.string.player_study_wli_read_failed);
        }
    }

    private void confirmCreateSet() {
        String raw = mBinding.wbSetNameInput.getText() == null ? "" : mBinding.wbSetNameInput.getText().toString();
        String nm = WordSetStore.cleanName(raw);
        if (nm.isEmpty()) {
            Notify.show(R.string.player_study_wordset_name_empty);
            return;
        }
        WordSetStore.WordSet created = mWordSetStore.createSet(nm);
        if (created == null) {
            Notify.show(getString(R.string.player_study_wordset_name_duplicate, nm));
            return;
        }
        mViewKey = created.id;
        mPage = 0;
        mBinding.wbSetCreateRow.setVisibility(View.GONE);
        mBinding.wbSetNameInput.setText("");
        refresh();
        Notify.show(getString(R.string.player_study_wordset_created_toast, created.name));
    }

    private void confirmRename() {
        String raw = mBinding.wbSetRenameInput.getText() == null ? "" : mBinding.wbSetRenameInput.getText().toString();
        String nm = WordSetStore.cleanName(raw);
        if (nm.isEmpty()) {
            Notify.show(R.string.player_study_wordset_name_empty);
            return;
        }
        boolean ok;
        if (isBookView()) {
            ok = mWordSetStore.setBookName(nm);
        } else {
            ok = mWordSetStore.renameSet(mViewKey, nm);
        }
        if (!ok) {
            Notify.show(getString(R.string.player_study_wordset_name_duplicate, nm));
            return;
        }
        mBinding.wbSetRenameRow.setVisibility(View.GONE);
        String label = isBookView() ? mWordSetStore.bookLabel() : nm;
        refresh();
        Notify.show(getString(R.string.player_study_wordset_renamed_toast, label));
    }

    private void confirmDeleteCurrentView() {
        if (isBookView()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.player_study_wordset_delete_book_confirm_title)
                    .setMessage(getString(R.string.player_study_wordset_delete_book_confirm_msg, mStore.count()))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        int removed = mStore.clearAll();
                        mWordSetStore.resetBookName();
                        mPage = 0;
                        refresh();
                        Notify.show(getString(R.string.player_study_wordset_book_deleted_toast, removed));
                    })
                    .show();
            return;
        }
        WordSetStore.WordSet s = currentSet();
        if (s == null) return;
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.player_study_wordset_delete_confirm_title, s.name))
                .setMessage(R.string.player_study_wordset_delete_confirm_msg)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    mWordSetStore.deleteSet(s.id);
                    mViewKey = WordSetStore.VIEW_BOOK;
                    mPage = 0;
                    refresh();
                    Notify.show(getString(R.string.player_study_wordset_deleted_toast, s.name));
                })
                .show();
    }

    private void startSetTraining() {
        WordSetStore.WordSet s = currentSet();
        if (s == null || s.words == null || s.words.isEmpty()) {
            Notify.show(R.string.player_study_wordset_train_empty_set);
            return;
        }
        List<WordEntry> items = WordSetPolicy.trainItemsForSet(s.words, mStore);
        List<String> words = new ArrayList<>();
        for (WordEntry e : items) words.add(e.word);
        String label = getString(R.string.player_study_wordset_train_scope_fmt, s.name);
        WordTrainPolicy.Scope scope = new WordTrainPolicy.Scope(WordTrainPolicy.SCOPE_SET, label, words);
        if (!mTrain.start(items, scope, false)) {
            Notify.show(R.string.player_study_wordset_train_empty_set);
            return;
        }
        enterTrainingMode();
    }

    private void showDynMatchDialog() {
        List<WordSetStore.WordSet> sets = mWordSetStore.orderedSets();
        List<String> modes = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        String cur = DynSubPolicy.normalizeMatchMode(mDynStore.matchMode(), mWordSetStore.ids());
        modes.add(DynSubPolicy.MATCH_BOOK);
        labels.add(getString(R.string.player_study_dyn_match_book_fmt, mStore.count()));
        if (sets.isEmpty()) {
            modes.add(DynSubPolicy.MATCH_ALL);
            labels.add(getString(R.string.player_study_dyn_match_all_empty));
        } else {
            modes.add(DynSubPolicy.MATCH_ALL);
            labels.add(getString(R.string.player_study_dyn_match_all_fmt, WordSetPolicy.distinctWordCount(sets)));
            for (WordSetStore.WordSet s : sets) {
                modes.add(DynSubPolicy.MATCH_SET_PREFIX + s.id);
                labels.add(getString(R.string.player_study_dyn_match_set_fmt, s.name, s.words.size()));
            }
        }
        int checked = Math.max(0, modes.indexOf(cur));
        new AlertDialog.Builder(this)
                .setTitle(R.string.player_study_dyn_match_label)
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (dialog, which) -> {
                    mDynStore.setMatchMode(modes.get(which));
                    dialog.dismiss();
                    refreshDynCard();
                })
                .show();
    }

    private void onImportWordList(Uri uri) {
        if (uri == null) return;
        final String fileName = resolveDisplayName(uri);
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("no stream");
                byte[] raw = WordListImportPolicy.readCapped(in);
                if (raw.length > WordListImportPolicy.MAX_FILE_BYTES) {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) Notify.show(R.string.player_study_wli_too_large);
                    });
                    return;
                }
                WordListImportPolicy.Decoded dec = WordListImportPolicy.decode(raw);
                String tag = WordListImportPolicy.inferLevelTag(fileName);
                WordListImportPolicy.Parsed parsed = WordListImportPolicy.parse(dec.text, tag);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (parsed.entries.isEmpty()) {
                        Notify.show(R.string.player_study_wli_unrecognized);
                        return;
                    }
                    new WordListImportDialog(this, parsed, fileName, dec.encoding, setId -> {
                        mViewKey = setId;
                        mPage = 0;
                        mBinding.wbSetCreateRow.setVisibility(View.GONE);
                        mBinding.wbSetRenameRow.setVisibility(View.GONE);
                        mBinding.searchInput.setText("");
                        refresh();
                    }).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) Notify.show(R.string.player_study_wli_read_failed);
                });
            }
        }, "WordListImport").start();
    }

    private String resolveDisplayName(Uri uri) {
        String fallback = getString(R.string.player_study_wli_default_file);
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String name = c.getString(idx);
                    if (name != null && !name.trim().isEmpty()) return name;
                }
            }
        } catch (Exception ignored) {
        }
        String seg = uri.getLastPathSegment();
        return seg == null || seg.trim().isEmpty() ? fallback : seg;
    }

    // ---------- 单词训练（与网页 trainPane / trainSummary 一致，嵌入在生词本页内切换显示） ----------

    private void consumeTrainingExtras() {
        Intent intent = getIntent();
        if (intent == null) return;
        ArrayList<String> words = intent.getStringArrayListExtra(EXTRA_TRAIN_WORDS);
        String label = intent.getStringExtra(EXTRA_TRAIN_LABEL);
        String kind = intent.getStringExtra(EXTRA_TRAIN_KIND);
        int[] groups = intent.getIntArrayExtra(EXTRA_TRAIN_GROUPS);
        ArrayList<String> groupLabels = intent.getStringArrayListExtra(EXTRA_TRAIN_GROUP_LABELS);
        // 消费后立即移除，避免旋转或回到本页时意外重开训练
        intent.removeExtra(EXTRA_TRAIN_WORDS);
        intent.removeExtra(EXTRA_TRAIN_LABEL);
        intent.removeExtra(EXTRA_TRAIN_KIND);
        intent.removeExtra(EXTRA_TRAIN_GROUPS);
        intent.removeExtra(EXTRA_TRAIN_GROUP_LABELS);
        if (words != null && !words.isEmpty()) {
            List<Integer> groupSizes = null;
            if (groups != null && groups.length > 0) {
                groupSizes = new ArrayList<>();
                for (int n : groups) groupSizes.add(n);
            }
            startScopedTrainingInPage(words, label != null ? label : "",
                    kind != null ? kind : WordTrainPolicy.SCOPE_AB, groupSizes, groupLabels);
        }
    }

    private void setupTrainingViews() {
        mBinding.trainStartBtn.setOnClickListener(v -> {
            if (isBookView()) startBookTraining();
            else startSetTraining();
        });
        mBinding.abWordStartBtn.setOnClickListener(v -> openAbWordPickerFromPage());

        mBinding.trainExit.setOnClickListener(v -> exitTraining());
        mBinding.trainSummaryExit.setOnClickListener(v -> exitTraining());
        mBinding.trainUndo.setOnClickListener(v -> undoTraining());
        mBinding.trainReveal.setOnClickListener(v -> {
            if (mTrain.reveal()) renderTraining();
        });
        mBinding.trainUnknown.setOnClickListener(v -> answerTraining(WordbookStore.STATUS_UNKNOWN));
        mBinding.trainFuzzy.setOnClickListener(v -> answerTraining(WordbookStore.STATUS_FUZZY));
        mBinding.trainKnown.setOnClickListener(v -> answerTraining(WordbookStore.STATUS_KNOWN));

        mBinding.trainContinue.setOnClickListener(v -> {
            if (mTrain.continueNextBatch()) renderTraining();
        });
        mBinding.trainAgain.setOnClickListener(v -> {
            if (mTrain.restart(mStore.all())) renderTraining();
        });
        mBinding.trainHardAgain.setOnClickListener(v -> {
            if (mTrain.restartHardNext()) renderTraining();
        });

        styleAnswerButton(mBinding.trainUnknown, 0xFF3A2329, 0xFFFF7B6B, 0xFFFFC0B6);
        styleAnswerButton(mBinding.trainFuzzy, 0xFF3A3320, 0xFFFBBF24, 0xFFFFE08A);
        styleAnswerButton(mBinding.trainKnown, 0xFF1F3A2B, 0xFF4ADE80, 0xFFA7F3C4);
    }

    private void styleAnswerButton(TextView btn, int fill, int stroke, int textColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(ResUtil.dp2px(10));
        bg.setColor(fill);
        bg.setStroke(ResUtil.dp2px(1), stroke);
        btn.setBackground(bg);
        btn.setTextColor(textColor);
    }

    private void startBookTraining() {
        if (!mTrain.startFromBook(mStore.all())) {
            Notify.show(R.string.player_study_train_empty_toast);
            return;
        }
        enterTrainingMode();
    }

    /** 底部主按钮跟随当前标签：生词本训练整个生词本，单词集视图训练当前单词集。 */
    private void syncBottomTrainAction(boolean bookView, int total) {
        mBinding.trainStartBtn.setText(bookView
                ? R.string.player_study_train_start
                : R.string.player_study_wordset_train_current);
        mBinding.trainStartBtn.setEnabled(total > 0);
        mBinding.trainStartBtn.setAlpha(total > 0 ? 1f : 0.45f);
    }

    private void startScopedTrainingInPage(List<String> words, String label, String kind) {
        startScopedTrainingInPage(words, label, kind, null, null);
    }

    private void startScopedTrainingInPage(List<String> words, String label, String kind, List<Integer> groupSizes) {
        startScopedTrainingInPage(words, label, kind, groupSizes, null);
    }

    private void startScopedTrainingInPage(List<String> words, String label, String kind,
                                           List<Integer> groupSizes, List<String> groupLabels) {
        List<WordEntry> items = AbWordPickDialog.buildTrainEntries(words, mStore, mWordSetStore);
        boolean preserveOrder = WordTrainPolicy.SCOPE_AB.equals(kind);
        WordTrainPolicy.Scope scope = new WordTrainPolicy.Scope(kind, label, words, groupSizes, groupLabels);
        if (!mTrain.start(items, scope, preserveOrder)) return;
        enterTrainingMode();
    }

    private void enterTrainingMode() {
        closeToolsSheet();
        mBinding.wordbookMainPane.setVisibility(View.GONE);
        mBinding.controlsScroll.setVisibility(View.GONE);
        mBinding.controls.setVisibility(View.GONE);
        mBinding.listContainer.setVisibility(View.GONE);
        mBinding.trainPane.setVisibility(View.VISIBLE);
        mBinding.toolbar.setTitle(R.string.player_study_train_title);
        renderTraining();
    }

    private void exitTraining() {
        mTrain.exit();
        mBinding.trainPane.setVisibility(View.GONE);
        mBinding.wordbookMainPane.setVisibility(View.VISIBLE);
        mBinding.controlsScroll.setVisibility(View.VISIBLE);
        mBinding.controls.setVisibility(View.VISIBLE);
        mBinding.listContainer.setVisibility(View.VISIBLE);
        mBinding.toolbar.setTitle(R.string.player_study_wordbook_title);
        refresh();
        refreshDynCard();
    }

    private void renderTraining() {
        if (!mTrain.active() || mBinding == null) return;
        int totalGroups = mTrain.totalGroups();
        boolean multiBatch = totalGroups > 1;
        String batchLabel = mTrain.currentBatchLabel();
        if (mTrain.finished()) {
            int remaining = mTrain.remaining();
            mBinding.trainProgress.setText(remaining > 0
                    ? getString(R.string.player_study_train_sum_prog_partial, mTrain.answeredCount(), remaining)
                    : getString(R.string.player_study_train_sum_prog_done, mTrain.answeredCount()));
        } else {
            int cur = mTrain.index() + 1;
            int size = mTrain.queueSize();
            if (multiBatch) {
                String progress = getString(R.string.player_study_train_progress_group,
                        cur, size, mTrain.groupNo(), totalGroups);
                if (!batchLabel.isEmpty()) progress += " · " + batchLabel;
                mBinding.trainProgress.setText(progress);
            } else {
                mBinding.trainProgress.setText(getString(R.string.player_study_train_progress, cur, size));
            }
        }
        mBinding.trainBar.setProgress(mTrain.progressPercent());

        boolean canUndo = mTrain.answeredCount() > 0;
        mBinding.trainUndo.setEnabled(canUndo);
        mBinding.trainUndo.setAlpha(canUndo ? 1f : 0.38f);

        WordTrainPolicy.Scope scope = mTrain.scope();
        if (scope != null && !scope.label.isEmpty()) {
            String s = getString(R.string.player_study_train_scope_base, scope.label, mTrain.totalWords());
            if (multiBatch) {
                s += mTrain.hasBatchLabels()
                        ? getString(R.string.player_study_train_scope_level_groups, totalGroups)
                        : getString(R.string.player_study_train_scope_groups, WordTrainPolicy.BATCH_SIZE, totalGroups);
            }
            if (WordTrainPolicy.SCOPE_AB.equals(scope.kind)) {
                s += mTrain.hasBatchLabels()
                        ? getString(R.string.player_study_train_scope_order_level)
                        : getString(R.string.player_study_train_scope_order_ab);
            } else if (WordTrainPolicy.SCOPE_SET.equals(scope.kind)) {
                s += getString(R.string.player_study_train_scope_order_set);
            }
            mBinding.trainScope.setText(s);
            mBinding.trainScope.setVisibility(View.VISIBLE);
        } else {
            mBinding.trainScope.setVisibility(View.GONE);
        }

        if (mTrain.finished()) renderTrainSummary();
        else renderTrainCard();
    }

    private void renderTrainCard() {
        mBinding.trainSummary.setVisibility(View.GONE);
        mBinding.trainCard.setVisibility(View.VISIBLE);
        mBinding.trainActions.setVisibility(View.VISIBLE);
        mBinding.trainHint.setVisibility(View.VISIBLE);

        WordEntry item = mTrain.current();
        if (item == null) return;
        mBinding.trainWord.setText(item.word);
        String ph = item.phonetic == null ? "" : item.phonetic.replace("/", "").trim();
        mBinding.trainPhonetic.setVisibility(ph.isEmpty() ? View.GONE : View.VISIBLE);
        mBinding.trainPhonetic.setText("/" + ph + "/");
        String pos = !TextUtils.isEmpty(item.pos) ? item.pos : StudyData.posForWord(item.word);
        mBinding.trainPos.setVisibility(TextUtils.isEmpty(pos) ? View.GONE : View.VISIBLE);
        mBinding.trainPos.setText(pos);

        mBinding.trainTags.removeAllViews();
        if (item.tags != null) {
            for (String tag : item.tags) {
                TextView tv = new TextView(this);
                tv.setText(StudyData.levelLabel(tag));
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                tv.setTextColor(0xFFE8F1FF);
                tv.setBackgroundResource(R.drawable.bg_wordbook_chip);
                tv.setPadding(ResUtil.dp2px(8), ResUtil.dp2px(3), ResUtil.dp2px(8), ResUtil.dp2px(3));
                FlexboxLayout.LayoutParams lp = new FlexboxLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(ResUtil.dp2px(6));
                lp.bottomMargin = ResUtil.dp2px(4);
                mBinding.trainTags.addView(tv, lp);
            }
        }

        WordEntry live = mStore.get(item.word);
        String status = live != null ? WordbookStore.normalizeStatus(live.status)
                : WordbookStore.normalizeStatus(item.status);
        String extra = live == null ? getString(R.string.player_study_train_not_fav_hint) : "";
        mBinding.trainStatusNow.setText(getString(R.string.player_study_train_status_fmt, localizedStatus(status), extra));

        String meaning = TextUtils.isEmpty(item.meaning) ? getString(R.string.player_study_train_no_meaning) : item.meaning;
        mBinding.trainMeaning.setText(getString(R.string.player_study_train_meaning_fmt, meaning));
        mBinding.trainMeaning.setVisibility(mTrain.revealed() ? View.VISIBLE : View.GONE);
        mBinding.trainReveal.setVisibility(mTrain.revealed() ? View.GONE : View.VISIBLE);
        mBinding.trainScroll.scrollTo(0, 0);
    }

    private void renderTrainSummary() {
        mBinding.trainCard.setVisibility(View.GONE);
        mBinding.trainActions.setVisibility(View.GONE);
        mBinding.trainHint.setVisibility(View.GONE);
        mBinding.trainSummary.setVisibility(View.VISIBLE);

        int remaining = mTrain.remaining();
        String title = remaining > 0
                ? getString(R.string.player_study_train_sum_title_partial, mTrain.groupNo(), mTrain.totalGroups())
                : getString(R.string.player_study_train_sum_title_done);
        String batchLabel = mTrain.currentBatchLabel();
        if (remaining > 0 && !batchLabel.isEmpty()) title += " · " + batchLabel;
        mBinding.trainSumTitle.setText(title);

        int known = mStore.countByStatus(WordbookStore.STATUS_KNOWN);
        int fuzzyAll = mStore.countByStatus(WordbookStore.STATUS_FUZZY);
        int unknownAll = mStore.countByStatus(WordbookStore.STATUS_UNKNOWN);
        int total = mStore.count();
        int pct = DynSubPolicy.masteryPercent(known, total);

        StringBuilder body = new StringBuilder();
        body.append(getString(R.string.player_study_train_sum_line1,
                mTrain.answeredCount(),
                mTrain.countOf(WordbookStore.STATUS_KNOWN),
                mTrain.countOf(WordbookStore.STATUS_FUZZY),
                mTrain.countOf(WordbookStore.STATUS_UNKNOWN)));
        body.append('\n').append(getString(R.string.player_study_train_sum_progress,
                known, total, pct, unknownAll, fuzzyAll));
        List<String> hard = mTrain.wordsOfStatus(WordbookStore.STATUS_UNKNOWN);
        List<String> fuzzy = mTrain.wordsOfStatus(WordbookStore.STATUS_FUZZY);
        if (!hard.isEmpty()) {
            body.append(getString(R.string.player_study_train_sum_unknown_words, TextUtils.join("、", hard)));
        }
        if (!fuzzy.isEmpty()) {
            body.append(getString(R.string.player_study_train_sum_fuzzy_words, TextUtils.join("、", fuzzy)));
        }
        if (remaining > 0) {
            body.append(getString(R.string.player_study_train_sum_remaining,
                    remaining, mTrain.totalWords(), mTrain.nextBatchCount()));
        }
        mBinding.trainSumBody.setText(body.toString());

        mBinding.trainContinue.setVisibility(remaining > 0 ? View.VISIBLE : View.GONE);
        mBinding.trainContinue.setText(getString(R.string.player_study_train_continue, mTrain.nextBatchCount(), remaining));
        List<String> hardNext = mTrain.hardNext();
        mBinding.trainHardAgain.setVisibility(!hardNext.isEmpty() ? View.VISIBLE : View.GONE);
        mBinding.trainHardAgain.setText(getString(R.string.player_study_train_hard_again, hardNext.size()));
    }

    private void answerTraining(String status) {
        WordEntry cur = mTrain.current();
        if (cur == null) return;
        WordEntry live = mStore.get(cur.word);
        if (!mTrain.answer(status, live)) return;

        // 策略状态已推进后再写库；写库会把释义/音标/词性等 richer 信息一并补入新收藏项
        WordEntry now = mStore.get(cur.word);
        if (now == null) {
            mStore.put(new WordEntry(cur.word, cur.phonetic, cur.pos, cur.meaning, cur.tags,
                    System.currentTimeMillis(), WordbookStore.normalizeStatus(status)));
        } else {
            mStore.setStatus(cur.word, status);
            mStore.updateInfo(cur.word, cur.phonetic, cur.pos, cur.meaning, cur.tags);
        }
        renderTraining();
    }

    private void undoTraining() {
        WordTrainPolicy.UndoResult u = mTrain.undo();
        if (u == null) return;
        if (u.restoreEntry != null) {
            mStore.put(WordTrainPolicy.copyEntry(u.restoreEntry));
        } else {
            // 原本未收藏、是刚才作答自动加入的词：撤销即移出生词本（与网页 trainUndo 一致）
            mStore.remove(u.word);
        }
        renderTraining();
        Notify.show(getString(R.string.player_study_train_undo_toast, u.word));
    }

    private String localizedStatus(String status) {
        switch (WordbookStore.normalizeStatus(status)) {
            case WordbookStore.STATUS_FUZZY -> {
                return getString(R.string.player_study_status_fuzzy);
            }
            case WordbookStore.STATUS_KNOWN -> {
                return getString(R.string.player_study_status_known);
            }
            default -> {
                return getString(R.string.player_study_status_unknown);
            }
        }
    }

    // ---------- AB 片段单词选词入口（生词本页内直接弹窗并开始训练） ----------

    private void openAbWordPickerFromPage() {
        AbRepeatStore ab = AbRepeatStore.shared();
        if (ab.a() == null || ab.b() == null) {
            Notify.show(R.string.player_study_ab_pick_need_ab);
            return;
        }
        AbSubtitleBridge.State st = AbSubtitleBridge.currentState();
        AbWordStore store = AbWordStore.shared();
        // 1) 当前字幕缓存命中：直接弹窗（0 等待）
        if (AbCueCachePolicy.canUseCachedRows(store.hasRows(), store.sourceTag(), st.tag)) {
            store.setTextOffsetMs(st.offsetMs);
            showAbWordPickerFromStore();
            return;
        }
        // 2) 播放器仍在：不打开字幕面板，后台读取当前外挂字幕轨后弹窗
        if (AbSubtitleBridge.isAvailable()) {
            if (mAbCuesLoading) return;
            mAbCuesLoading = true;
            Notify.show(R.string.player_study_ab_cues_loading);
            boolean dispatched = AbSubtitleBridge.requestRows(() -> {
                mAbCuesLoading = false;
                if (isFinishing() || isDestroyed()) return;
                showAbWordPickerFromStore();
            });
            if (!dispatched) {
                mAbCuesLoading = false;
                showAbWordPickerFromStore();
            }
            return;
        }
        // 3) 播放页已退出等场景：回退既有进程内快照
        showAbWordPickerFromStore();
    }

    private void showAbWordPickerFromStore() {
        AbRepeatStore ab = AbRepeatStore.shared();
        Long a = ab.a();
        Long b = ab.b();
        if (a == null || b == null) {
            Notify.show(R.string.player_study_ab_pick_need_ab);
            return;
        }
        List<SubtitleTimeline.Row> rows = AbWordStore.shared().rows();
        if (rows.isEmpty()) {
            Notify.show(R.string.player_study_ab_pick_no_cues);
            return;
        }
        List<AbWordPolicy.Item> raw = AbWordPolicy.collect(rows, a, b);
        if (raw.isEmpty()) {
            Notify.show(R.string.player_study_ab_pick_empty);
            return;
        }
        AbWordStore aws = AbWordStore.shared();
        long offset = aws.textOffsetMs();
        String aText = AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(a, offset, 0L));
        String bText = AbRepeatPolicy.formatTime(AbRepeatPolicy.seekPositionFor(b, offset, 0L));
        String rangeLabel = getString(R.string.player_study_ab_range_label_fmt, aText, bText);
        new AbWordPickDialog(this, raw, rangeLabel, (words, label, kind, groups, groupLabels) ->
                startScopedTrainingInPage(words, label, kind, groups, groupLabels)).show();
    }

    // ---------- 键盘快捷键（外接键盘：空格显示释义，1/2/3 标记，Backspace 撤销，Enter 下一组/再来一轮，Esc 退出） ----------

    @Override
    protected void onBackInvoked() {
        if (mBinding != null && mBinding.toolsOverlay != null
                && mBinding.toolsOverlay.getVisibility() == View.VISIBLE) {
            closeToolsSheet();
            return;
        }
        if (mTrain != null && mTrain.active()) {
            exitTraining();
            return;
        }
        super.onBackInvoked();
    }

    @Override
    public boolean dispatchKeyEvent(@NonNull KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && mBinding != null && mBinding.toolsOverlay != null
                && mBinding.toolsOverlay.getVisibility() == View.VISIBLE
                && event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE) {
            closeToolsSheet();
            return true;
        }
        if (mTrain != null && mTrain.active()
                && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_ESCAPE) {
                exitTraining();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DEL) {
                undoTraining();
                return true;
            }
            if (mTrain.finished()) {
                if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    if (mTrain.continueNextBatch()) {
                        renderTraining();
                    } else if (mTrain.restart(mStore.all())) {
                        renderTraining();
                    }
                    return true;
                }
            } else {
                if (code == KeyEvent.KEYCODE_SPACE) {
                    if (mTrain.reveal()) renderTraining();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_1 || code == KeyEvent.KEYCODE_NUMPAD_1) {
                    answerTraining(WordbookStore.STATUS_UNKNOWN);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_2 || code == KeyEvent.KEYCODE_NUMPAD_2) {
                    answerTraining(WordbookStore.STATUS_FUZZY);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_3 || code == KeyEvent.KEYCODE_NUMPAD_3) {
                    answerTraining(WordbookStore.STATUS_KNOWN);
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
