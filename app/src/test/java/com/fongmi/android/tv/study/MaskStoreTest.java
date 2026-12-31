package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 遮挡板存储回归：开关、竖横屏各自记住位置、重置、格式损坏回退默认值。
 */
public class MaskStoreTest {

    private static final float EPS = 0.0001f;

    private static final class MemoryStore implements MaskStore.KeyValueStore {
        final Map<String, String> map = new HashMap<>();

        @Override
        public String get(String key) {
            return map.get(key);
        }

        @Override
        public void put(String key, String value) {
            map.put(key, value);
        }
    }

    @Test public void defaultsDisabledAndUsesPortraitDefaults() {
        MaskStore store = new MaskStore(new MemoryStore());
        assertFalse(store.isEnabled());
        float[] p = store.rect(false);
        assertEquals(0f, p[0], EPS);
        assertEquals(0.78f, p[1], EPS);
        assertEquals(1f, p[2], EPS);
        assertEquals(0.22f, p[3], EPS);
        float[] l = store.rect(true);
        assertEquals(0f, l[0], EPS);
        assertEquals(0.78f, l[1], EPS);
        assertEquals(1f, l[2], EPS);
        assertEquals(0.22f, l[3], EPS);
    }

    @Test public void enabledFlagRoundTrips() {
        MaskStore store = new MaskStore(new MemoryStore());
        store.setEnabled(true);
        assertTrue(store.isEnabled());
        store.setEnabled(false);
        assertFalse(store.isEnabled());
    }

    @Test public void portraitAndLandscapeRectsAreStoredIndependently() {
        MaskStore store = new MaskStore(new MemoryStore());
        store.saveRect(false, new float[]{0.1f, 0.5f, 0.5f, 0.2f});
        store.saveRect(true, new float[]{0.3f, 0.6f, 0.4f, 0.25f});
        float[] p = store.rect(false);
        float[] l = store.rect(true);
        assertEquals(0.1f, p[0], EPS);
        assertEquals(0.5f, p[2], EPS);
        assertEquals(0.3f, l[0], EPS);
        assertEquals(0.25f, l[3], EPS);
        // 重置只影响当前方向
        store.resetRect(false);
        float[] pReset = store.rect(false);
        assertEquals(0f, pReset[0], EPS);
        assertEquals(1f, pReset[2], EPS);
        float[] lKept = store.rect(true);
        assertEquals(0.3f, lKept[0], EPS);
    }

    @Test public void corruptedValueFallsBackToDefaults() {
        MemoryStore mem = new MemoryStore();
        MaskStore store = new MaskStore(mem);
        mem.put(MaskStore.KEY_PORTRAIT, "oops");
        assertNotNull(store.rect(false));
        assertEquals(0f, store.rect(false)[0], EPS);
        mem.put(MaskStore.KEY_PORTRAIT, "0.1,0.2,0,0.3");
        assertEquals(0f, store.rect(false)[0], EPS);
        mem.put(MaskStore.KEY_PORTRAIT, "0.1,0.2,1.5,0.3");
        assertEquals(0f, store.rect(false)[0], EPS);
        assertNull(MaskStore.parse("1,2,3"));
        assertNull(MaskStore.parse(null));
    }

    @Test public void legacySavedDefaultsMigrateButCustomRectsStay() {
        MemoryStore mem = new MemoryStore();
        MaskStore store = new MaskStore(mem);
        store.saveRect(false, new float[]{0.08f, 0.62f, 0.84f, 0.16f});
        store.saveRect(true, new float[]{0.12f, 0.72f, 0.76f, 0.16f});
        float[] portrait = store.rect(false);
        float[] landscape = store.rect(true);
        assertEquals(0f, portrait[0], EPS);
        assertEquals(0.78f, portrait[1], EPS);
        assertEquals(1f, portrait[2], EPS);
        assertEquals(0f, landscape[0], EPS);
        assertEquals(0.78f, landscape[1], EPS);
        assertEquals(1f, landscape[2], EPS);
        store.saveRect(false, new float[]{0.1f, 0.5f, 0.5f, 0.2f});
        float[] custom = store.rect(false);
        assertEquals(0.1f, custom[0], EPS);
        assertEquals(0.5f, custom[2], EPS);
        assertEquals(0.2f, custom[3], EPS);
    }

    @Test public void formatAndParseRoundTrip() {
        float[] r = {0.1234f, 0.5678f, 0.5f, 0.25f};
        String raw = MaskStore.format(r);
        assertEquals("0.1234,0.5678,0.5000,0.2500", raw);
        float[] parsed = MaskStore.parse(raw);
        assertNotNull(parsed);
        assertEquals(0.1234f, parsed[0], EPS);
        assertEquals(0.25f, parsed[3], EPS);
    }

    @Test public void blurLevelDefaultsClampsAndRejectsCorruptValues() {
        MemoryStore mem = new MemoryStore();
        MaskStore store = new MaskStore(mem);
        assertEquals(MaskStore.DEFAULT_BLUR, store.blurLevel());
        store.setBlurLevel(75);
        assertEquals(75, store.blurLevel());
        store.setBlurLevel(500);
        assertEquals(MaskStore.MAX_BLUR, store.blurLevel());
        store.setBlurLevel(-10);
        assertEquals(0, store.blurLevel());
        mem.put(MaskStore.KEY_BLUR, "oops");
        assertEquals(MaskStore.DEFAULT_BLUR, store.blurLevel());
        mem.put(MaskStore.KEY_BLUR, "101");
        assertEquals(MaskStore.DEFAULT_BLUR, store.blurLevel());
    }

    @Test public void opacityDefaultsClampsAndRejectsCorruptValues() {
        MemoryStore mem = new MemoryStore();
        MaskStore store = new MaskStore(mem);
        assertEquals(MaskStore.DEFAULT_OPACITY, store.opacityLevel());
        store.setOpacityLevel(45);
        assertEquals(45, store.opacityLevel());
        store.setOpacityLevel(500);
        assertEquals(MaskStore.MAX_OPACITY, store.opacityLevel());
        store.setOpacityLevel(-10);
        assertEquals(0, store.opacityLevel());
        mem.put(MaskStore.KEY_OPACITY, "oops");
        assertEquals(MaskStore.DEFAULT_OPACITY, store.opacityLevel());
        mem.put(MaskStore.KEY_OPACITY, "101");
        assertEquals(MaskStore.DEFAULT_OPACITY, store.opacityLevel());
    }

    @Test public void fallbackStyleDefaultsFalseAndRoundTrips() {
        MemoryStore mem = new MemoryStore();
        MaskStore store = new MaskStore(mem);
        assertFalse(store.useFallbackStyle());
        store.setFallbackStyle(true);
        assertTrue(store.useFallbackStyle());
        store.setFallbackStyle(false);
        assertFalse(store.useFallbackStyle());
        mem.put(MaskStore.KEY_STYLE, "unexpected");
        assertFalse(store.useFallbackStyle());
    }
}
