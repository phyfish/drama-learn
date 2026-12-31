package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DynSubStoreTest {

    @Test public void defaultsEnabledAndFade() {
        Map<String, String> mem = new HashMap<>();
        DynSubStore store = new DynSubStore(new MemStore(mem));
        assertTrue(store.isEnabled());
        assertEquals(DynSubPolicy.MASTER_FADE, store.masterStyle());
    }

    @Test public void persistsAcrossInstancesWithSameStorage() {
        Map<String, String> mem = new HashMap<>();
        DynSubStore store = new DynSubStore(new MemStore(mem));
        store.setEnabled(false);
        store.setMasterStyle(DynSubPolicy.MASTER_NORMAL);
        assertEquals("0", mem.get(DynSubStore.KEY_ON));

        DynSubStore reopened = new DynSubStore(new MemStore(mem));
        assertFalse(reopened.isEnabled());
        assertEquals(DynSubPolicy.MASTER_NORMAL, reopened.masterStyle());
        reopened.setEnabled(true);
        assertTrue(new DynSubStore(new MemStore(mem)).isEnabled());
    }

    @Test public void invalidMasterStyleNormalizedAndListenersOnlyFireOnChange() {
        DynSubStore store = new DynSubStore(new MemStore(new HashMap<>()));
        AtomicInteger calls = new AtomicInteger();
        Runnable listener = calls::incrementAndGet;
        store.addChangeListener(listener);
        store.addChangeListener(listener); // 重复添加只注册一次
        store.setEnabled(false);
        assertEquals(1, calls.get());
        store.setEnabled(false); // 值未变不重复通知
        assertEquals(1, calls.get());
        store.setMasterStyle("garbage"); // 归一化为 fade，与默认一致不通知
        assertEquals(1, calls.get());
        store.setMasterStyle(DynSubPolicy.MASTER_NORMAL);
        assertEquals(2, calls.get());
        store.removeChangeListener(listener);
        store.setEnabled(true);
        assertEquals(2, calls.get());
    }

    @Test public void matchModeDefaultsAllAndPersistsSetModes() {
        Map<String, String> mem = new HashMap<>();
        DynSubStore store = new DynSubStore(new MemStore(mem));
        assertEquals(DynSubPolicy.MATCH_ALL, store.matchMode());
        AtomicInteger calls = new AtomicInteger();
        store.addChangeListener(calls::incrementAndGet);
        store.setMatchMode("all"); // 与默认 all 相同，不重复通知
        assertEquals(0, calls.get());
        store.setMatchMode("book");
        assertEquals(1, calls.get());
        assertEquals("book", new DynSubStore(new MemStore(mem)).matchMode());
        store.setMatchMode("set:ws123");
        assertEquals("set:ws123", new DynSubStore(new MemStore(mem)).matchMode());
        store.setMatchMode("invalid-mode");
        assertEquals("book", new DynSubStore(new MemStore(mem)).matchMode());
    }

    private static final class MemStore implements DynSubStore.KeyValueStore {
        private final Map<String, String> map;
        MemStore(Map<String, String> map) { this.map = map; }
        @Override public String get(String key) { return map.get(key); }
        @Override public void put(String key, String value) { map.put(key, value); }
    }
}
