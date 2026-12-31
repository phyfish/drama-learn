package com.fongmi.android.tv.study;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * 动态字幕开关与「认识的词在字幕中的显示方式」持久化（对应网页 DYN_KEY = webhtv-learn-dyn-sub-v1）。
 */
public final class DynSubStore {

    public static final String PREFS = "webhtv_learn_dyn_sub_v1";
    public static final String KEY_ON = "on";
    public static final String KEY_MASTER_STYLE = "masterStyle";
    public static final String KEY_MATCH = "match";

    /** 存储抽象：生产环境用 SharedPreferences，单测用内存实现。 */
    public interface KeyValueStore {
        String get(String key);
        void put(String key, String value);
    }

    private static volatile DynSubStore shared;

    private final KeyValueStore store;
    private final List<Runnable> changeListeners = new ArrayList<>();

    public DynSubStore(KeyValueStore store) {
        this.store = store;
    }

    public static DynSubStore shared(Context context) {
        if (shared == null) {
            synchronized (DynSubStore.class) {
                if (shared == null) {
                    Context app = context.getApplicationContext();
                    SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    shared = new DynSubStore(new KeyValueStore() {
                        @Override
                        public String get(String key) {
                            return sp.getString(key, null);
                        }

                        @Override
                        public void put(String key, String value) {
                            sp.edit().putString(key, value).apply();
                        }
                    });
                }
            }
        }
        return shared;
    }

    /** 默认开启，与网页 dynOn: true 一致。 */
    public boolean isEnabled() {
        return !"0".equals(store.get(KEY_ON));
    }

    public void setEnabled(boolean enabled) {
        if (isEnabled() == enabled) return;
        store.put(KEY_ON, enabled ? "1" : "0");
        notifyChanged();
    }

    public String masterStyle() {
        return DynSubPolicy.normalizeMasterStyle(store.get(KEY_MASTER_STYLE));
    }

    public void setMasterStyle(String style) {
        String next = DynSubPolicy.normalizeMasterStyle(style);
        if (next.equals(masterStyle())) return;
        store.put(KEY_MASTER_STYLE, next);
        notifyChanged();
    }

    /** 字幕匹配词表范围原始值（book / all / set:<id>），默认 all（与网页 dynMatch 初值一致）。 */
    public String matchMode() {
        String m = store.get(KEY_MATCH);
        return m == null || m.isEmpty() ? DynSubPolicy.MATCH_ALL : m;
    }

    /** 写入字幕匹配范围；setId 有效性由调用方结合 WordSetStore 通过 DynSubPolicy.normalizeMatchMode 校验。 */
    public void setMatchMode(String mode) {
        String next;
        if (mode == null || mode.isEmpty() || DynSubPolicy.MATCH_ALL.equals(mode)) next = DynSubPolicy.MATCH_ALL;
        else if (DynSubPolicy.MATCH_BOOK.equals(mode) || mode.startsWith(DynSubPolicy.MATCH_SET_PREFIX)) next = mode;
        else next = DynSubPolicy.MATCH_BOOK;
        if (next.equals(matchMode())) return;
        store.put(KEY_MATCH, next);
        notifyChanged();
    }

    public void addChangeListener(Runnable listener) {
        if (listener == null) return;
        synchronized (changeListeners) {
            if (!changeListeners.contains(listener)) changeListeners.add(listener);
        }
    }

    public void removeChangeListener(Runnable listener) {
        synchronized (changeListeners) {
            changeListeners.remove(listener);
        }
    }

    private void notifyChanged() {
        List<Runnable> snapshot;
        synchronized (changeListeners) {
            snapshot = new ArrayList<>(changeListeners);
        }
        for (Runnable r : snapshot) {
            try {
                r.run();
            } catch (RuntimeException ignored) {
            }
        }
    }
}
