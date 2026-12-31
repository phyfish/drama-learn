package com.fongmi.android.tv.study;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** 第三批纯策略 JVM 单测：AB 缓存 key/MIME 白名单、AbWordStore sourceTag、AbSubtitleBridge 异常隔离。 */
public class Batch3StudyPolicyTest {

    @Test public void supportedMimeMatchesPanelWhitelistExactly() {
        assertTrue(AbCueCachePolicy.isSupportedMime("application/x-subrip"));
        assertTrue(AbCueCachePolicy.isSupportedMime("text/x-ssa"));
        assertTrue(AbCueCachePolicy.isSupportedMime("text/vtt"));
        assertTrue(AbCueCachePolicy.isSupportedMime("application/ttml+xml"));
        assertFalse(AbCueCachePolicy.isSupportedMime(null));
        assertFalse(AbCueCachePolicy.isSupportedMime(""));
        assertFalse(AbCueCachePolicy.isSupportedMime("text/plain"));
        assertFalse(AbCueCachePolicy.isSupportedMime("TEXT/VTT"));
        assertFalse(AbCueCachePolicy.isSupportedMime("application/cea-608"));
    }

    @Test public void sourceTagBindsPlaybackAndExternalUris() {
        assertEquals("", AbCueCachePolicy.sourceTag("p1", "", ""));
        assertEquals("", AbCueCachePolicy.sourceTag(null, null, null));
        String onlySecondary = AbCueCachePolicy.sourceTag("p1", "", "https://cdn/sub.srt");
        assertFalse(onlySecondary.isEmpty());
        String t1 = AbCueCachePolicy.sourceTag("p1", "https://cdn/a.srt", "https://cdn/b.srt");
        String t2 = AbCueCachePolicy.sourceTag("p1", "https://cdn/a.srt", "https://cdn/b.srt");
        assertEquals(t1, t2);
        assertNotEquals(t1, AbCueCachePolicy.sourceTag("p2", "https://cdn/a.srt", "https://cdn/b.srt"));
        assertNotEquals(t1, AbCueCachePolicy.sourceTag("p1", "https://cdn/a2.srt", "https://cdn/b.srt"));
    }

    @Test public void canUseCachedRowsRequiresMatchingNonEmptyTagAndRows() {
        String tag = AbCueCachePolicy.sourceTag("p1", "a.srt", "");
        assertTrue(AbCueCachePolicy.canUseCachedRows(true, tag, tag));
        assertFalse(AbCueCachePolicy.canUseCachedRows(false, tag, tag));
        assertFalse(AbCueCachePolicy.canUseCachedRows(true, tag, ""));
        assertFalse(AbCueCachePolicy.canUseCachedRows(true, tag, null));
        assertFalse(AbCueCachePolicy.canUseCachedRows(true, tag, tag + "|other"));
    }

    @Test public void abWordStoreTracksTagAndOffsetAndKeepsLegacyBehavior() {
        AbWordStore store = new AbWordStore();
        SubtitleTimeline.Row row = new SubtitleTimeline.Row(
                new SubtitleTimeline.Cue(1000, 2000, "hello"), null);
        List<SubtitleTimeline.Row> input = new ArrayList<>();
        input.add(row);

        store.updateRows(input, 120L, "tagA");
        input.clear();
        assertTrue(store.hasRows());
        assertEquals(1, store.rows().size());
        assertEquals(120L, store.textOffsetMs());
        assertEquals("tagA", store.sourceTag());

        store.setSourceTag(null);
        assertEquals("", store.sourceTag());

        // 旧的两参调用保留兼容且清空 tag（不污染新 tag）
        store.updateRows(store.rows(), 300L);
        assertEquals("", store.sourceTag());
        assertEquals(300L, store.textOffsetMs());

        store.updateRows(new ArrayList<>(), 0L, "tagB");
        assertFalse(store.hasRows());
        assertEquals("tagB", store.sourceTag());
    }

    @Test public void bridgeIsolatesFailuresAndClearsOnlyCurrentProvider() {
        AbSubtitleBridge.setProvider(null);
        try {
            AtomicBoolean called = new AtomicBoolean(false);
            assertFalse(AbSubtitleBridge.requestRows(() -> called.set(true)));
            assertFalse(called.get()); // false 时契约保证不回调，避免调用方双重兜底弹两次弹窗

            AbSubtitleBridge.State st = AbSubtitleBridge.currentState();
            assertEquals("", st.tag);
            assertEquals(0L, st.offsetMs);

            AbSubtitleBridge.Provider throwing = new AbSubtitleBridge.Provider() {
                @Override public AbSubtitleBridge.State currentState() { throw new IllegalStateException("boom"); }
                @Override public void requestRows(Runnable onDone) { throw new IllegalStateException("boom"); }
            };
            AbSubtitleBridge.setProvider(throwing);
            assertTrue(AbSubtitleBridge.isAvailable());
            assertEquals("", AbSubtitleBridge.currentState().tag);
            assertFalse(AbSubtitleBridge.requestRows(() -> called.set(true)));
            assertFalse(called.get());

            AbSubtitleBridge.Provider working = new AbSubtitleBridge.Provider() {
                @Override public AbSubtitleBridge.State currentState() { return new AbSubtitleBridge.State("k", 250L); }
                @Override public void requestRows(Runnable onDone) { onDone.run(); }
            };
            // 旧 provider 清除不应覆盖新 provider
            AbSubtitleBridge.setProvider(working);
            AbSubtitleBridge.clearIfCurrent(throwing);
            assertTrue(AbSubtitleBridge.isAvailable());
            assertEquals("k", AbSubtitleBridge.currentState().tag);
            assertEquals(250L, AbSubtitleBridge.currentState().offsetMs);
            assertTrue(AbSubtitleBridge.requestRows(() -> called.set(true)));
            assertTrue(called.get());

            AbSubtitleBridge.clearIfCurrent(working);
            assertFalse(AbSubtitleBridge.isAvailable());
        } finally {
            AbSubtitleBridge.setProvider(null);
        }
    }
}
