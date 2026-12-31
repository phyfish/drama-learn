package com.fongmi.android.tv.study;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AbRepeatStoreTest {

    @Test public void applyNotifiesOnlyOnStateChangeAndSupportsRemoval() {
        AbRepeatStore store = new AbRepeatStore();
        AtomicInteger calls = new AtomicInteger();
        Runnable listener = calls::incrementAndGet;
        store.addChangeListener(listener);
        store.addChangeListener(listener); // 重复注册只保留一份

        assertFalse(store.hasA());
        store.apply(AbRepeatPolicy.setA(null, null, 1000L, 1));
        assertTrue(store.hasA());
        assertFalse(store.hasRange());
        assertEquals(1, calls.get());

        // 相同 A 值再次应用（如重复点区间时 seek 但不改变状态）不重复通知
        store.apply(new AbRepeatPolicy.Decision(1000L, null, AbRepeatPolicy.MSG_A_SET, true, false, 1));
        assertEquals(1, calls.get());

        store.apply(AbRepeatPolicy.setB(store.a(), store.b(), 3000L, 2));
        assertTrue(store.hasRange());
        assertEquals(2, calls.get());

        store.removeChangeListener(listener);
        store.clearQuietly();
        assertFalse(store.hasA());
        assertNull(store.b());
        assertEquals(2, calls.get());
    }

    @Test public void brokenListenerDoesNotBreakOthers() {
        AbRepeatStore store = new AbRepeatStore();
        AtomicInteger healthyCalls = new AtomicInteger();
        store.addChangeListener(() -> { throw new IllegalStateException("boom"); });
        store.addChangeListener(healthyCalls::incrementAndGet);
        store.apply(AbRepeatPolicy.setA(null, null, 500L, 1));
        assertEquals(1, healthyCalls.get());
    }

    @Test public void instancesAreIsolatedFromSharedSingleton() {
        AbRepeatStore custom = new AbRepeatStore();
        custom.apply(AbRepeatPolicy.setA(null, null, 777L, 1));
        assertEquals(Long.valueOf(777L), custom.a());
        // 清理测试自身写入 shared 的可能（不触碰 shared 原值，仅校验 custom 独立）
        assertFalse(custom == AbRepeatStore.shared());
        custom.clearQuietly();
        assertNull(custom.a());
    }
}
