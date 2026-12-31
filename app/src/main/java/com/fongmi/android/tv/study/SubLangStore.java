package com.fongmi.android.tv.study;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * 字幕语言显示模式持久化（对应网页 localStorage 键 webhtv-learn-sub-lang-v1）。
 */
public final class SubLangStore {

    public static final String PREFS = "webhtv_learn_sub_lang_v1";
    public static final String KEY_MODE = "mode";

    /** 存储抽象：生产环境用 SharedPreferences，单测用内存实现。 */
    public interface KeyValueStore {
        String get(String key);
        void put(String key, String value);
    }

    private static volatile SubLangStore shared;

    private final KeyValueStore store;
    private final List<Runnable> changeListeners = new ArrayList<>();

    public SubLangStore(KeyValueStore store) {
        this.store = store;
    }

    public static SubLangStore shared(Context context) {
        if (shared == null) {
            synchronized (SubLangStore.class) {
                if (shared == null) {
                    Context app = context.getApplicationContext();
                    SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    shared = new SubLangStore(new KeyValueStore() {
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

    /** 默认双语原样显示，与网页 subLang: 'bilingual' 一致。 */
    public String mode() {
        return SubLangPolicy.normalizeMode(store.get(KEY_MODE));
    }

    public void setMode(String mode) {
        String next = SubLangPolicy.normalizeMode(mode);
        if (next.equals(mode())) return;
        store.put(KEY_MODE, next);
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
