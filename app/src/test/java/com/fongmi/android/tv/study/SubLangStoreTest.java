package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;

public class SubLangStoreTest {

    @Test public void defaultsToBilingualAndPersistsMode() {
        Map<String, String> mem = new HashMap<>();
        SubLangStore store = new SubLangStore(new SubLangStore.KeyValueStore() {
            @Override public String get(String key) { return mem.get(key); }
            @Override public void put(String key, String value) { mem.put(key, value); }
        });
        assertEquals(SubLangPolicy.MODE_BILINGUAL, store.mode());
        store.setMode("zh");
        assertEquals("zh", mem.get(SubLangStore.KEY_MODE));
        assertEquals(SubLangPolicy.MODE_ZH, store.mode());
        store.setMode("en");
        assertEquals(SubLangPolicy.MODE_EN, store.mode());
        // 非法值归一化为双语
        store.setMode("nonsense");
        assertEquals(SubLangPolicy.MODE_BILINGUAL, store.mode());
    }

    @Test public void notifiesOnlyOnActualChangeAndSupportsUnsubscribe() {
        Map<String, String> mem = new HashMap<>();
        SubLangStore store = new SubLangStore(new SubLangStore.KeyValueStore() {
            @Override public String get(String key) { return mem.get(key); }
            @Override public void put(String key, String value) { mem.put(key, value); }
        });
        AtomicInteger calls = new AtomicInteger();
        Runnable listener = calls::incrementAndGet;
        store.addChangeListener(listener);
        store.addChangeListener(listener); // 重复注册不应叠加
        store.setMode("zh");
        assertEquals(1, calls.get());
        store.setMode("zh"); // 同值不通知
        assertEquals(1, calls.get());
        store.removeChangeListener(listener);
        store.setMode("en");
        assertEquals(1, calls.get());
        assertEquals("en", store.mode());
    }
}
