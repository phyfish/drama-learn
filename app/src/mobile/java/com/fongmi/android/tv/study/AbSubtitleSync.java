package com.fongmi.android.tv.study;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.subtitle.SubtitleReader;
import com.fongmi.android.tv.player.subtitle.SubtitleSelection;
import com.fongmi.android.tv.player.subtitle.SubtitleSource;
import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 手机端「AB 片段单词」免开字幕面板的后台字幕读取与缓存（仅 mobile 源集）：
 * 直接按当前播放器的 SubtitleSelection 加载主/副外挂字幕（SRT/VTT/SSA/TTML），
 * 合并写入 AbWordStore（带 sourceTag 与 textOffsetMs），供生词本页选词训练使用。
 */
public final class AbSubtitleSync {

    private static final AtomicInteger GENERATION = new AtomicInteger();
    private static final Object LOCK = new Object();
    @Nullable private static ExecutorService executor;
    @Nullable private static volatile SubtitleReader activeReader;

    private AbSubtitleSync() {
    }

    private static Handler mainHandler() {
        return new Handler(Looper.getMainLooper());
    }

    public static AbSubtitleBridge.State stateOf(@Nullable PlayerManager pm) {
        long offset = safeOffset(pm);
        if (pm == null || pm.isReleased()) return new AbSubtitleBridge.State("", offset);
        try {
            SubtitleSelection sel = pm.getSubtitleSelection();
            if (sel == null) return new AbSubtitleBridge.State("", offset);
            SubtitleSource p = supported(sel.primary());
            SubtitleSource s = supported(sel.secondary());
            String tag = AbCueCachePolicy.sourceTag(sel.playbackId(),
                    p != null ? p.uri().toString() : "",
                    s != null ? s.uri().toString() : "");
            return new AbSubtitleBridge.State(tag, offset);
        } catch (Throwable t) {
            return new AbSubtitleBridge.State("", offset);
        }
    }

    /** 在主线程调用：缓存命中立即回调；未命中后台读取 SubtitleSource，完成后主线程回调 onDone。 */
    public static void requestRows(@Nullable final PlayerManager pm, @Nullable final Runnable onDone) {
        final Runnable done = onDone != null ? onDone : () -> { };
        final AbSubtitleBridge.State st = stateOf(pm);
        final AbWordStore store = AbWordStore.shared();
        if (st.tag.isEmpty()) {
            postMain(done);
            return;
        }
        if (AbCueCachePolicy.canUseCachedRows(store.hasRows(), store.sourceTag(), st.tag)) {
            if (pm != null) store.setTextOffsetMs(safeOffset(pm));
            postMain(done);
            return;
        }

        final SubtitleSelection sel;
        try {
            sel = pm.getSubtitleSelection();
        } catch (Throwable t) {
            postMain(done);
            return;
        }
        if (sel == null) {
            postMain(done);
            return;
        }
        final SubtitleSource primary = supported(sel.primary());
        final SubtitleSource secondary = supported(sel.secondary());
        final String expectedTag = st.tag;
        final int token = GENERATION.incrementAndGet();

        final SubtitleReader reader = new SubtitleReader();
        SubtitleReader previous;
        synchronized (LOCK) {
            previous = activeReader;
            activeReader = reader;
        }
        if (previous != null) previous.cancel();

        executor().execute(() -> {
            List<SubtitleTimeline.Cue> pCues = Collections.emptyList();
            List<SubtitleTimeline.Cue> sCues = Collections.emptyList();
            if (primary != null) {
                try {
                    List<SubtitleTimeline.Cue> loaded = reader.load(primary, true, true);
                    if (loaded != null) pCues = loaded;
                } catch (IOException | RuntimeException ignored) {
                }
            }
            if (token == GENERATION.get() && secondary != null) {
                try {
                    List<SubtitleTimeline.Cue> loaded = reader.load(secondary, true, true);
                    if (loaded != null) sCues = loaded;
                } catch (IOException | RuntimeException ignored) {
                }
            }
            final List<SubtitleTimeline.Row> merged = SubtitleTimeline.merge(pCues, sCues);
            postMain(() -> {
                synchronized (LOCK) {
                    if (activeReader == reader) activeReader = null;
                }
                // 仅当当前播放字幕轨未变时才写入缓存，避免慢网络旧字幕覆盖新视频；无论是否写入都结束调用方等待态
                if (token == GENERATION.get() && expectedTag.equals(stateOf(pm).tag)) {
                    store.updateRows(merged, safeOffset(pm), expectedTag);
                }
                done.run();
            });
        });
    }

    private static ExecutorService executor() {
        synchronized (LOCK) {
            if (executor == null || executor.isShutdown()) {
                executor = Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "AbSubtitleSync");
                    t.setDaemon(true);
                    return t;
                });
            }
            return executor;
        }
    }

    private static SubtitleSource supported(@Nullable SubtitleSource source) {
        // 手机端由 SubtitleReader 扩展模式按内容识别 4 类文本格式，非字幕内容解析失败自然回退为空。
        return source != null && source.uri() != null && !source.uri().toString().trim().isEmpty() ? source : null;
    }

    private static long safeOffset(@Nullable PlayerManager pm) {
        if (pm == null || pm.isReleased()) return 0L;
        try {
            return pm.getTextOffsetMs();
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static void postMain(Runnable task) {
        mainHandler().post(task);
    }
}
