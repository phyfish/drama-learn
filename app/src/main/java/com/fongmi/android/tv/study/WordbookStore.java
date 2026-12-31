package com.fongmi.android.tv.study;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 生词本收藏与学习状态存储（JSON 存于 SharedPreferences，字段与网页预览 localStorage 结构一致）。
 */
public final class WordbookStore {

    public static final String KEY = "webhtv_learn_wordbook_v1";
    public static final String STATUS_UNKNOWN = "unknown";
    public static final String STATUS_FUZZY = "fuzzy";
    public static final String STATUS_KNOWN = "known";
    public static final String[] STATUSES = {STATUS_UNKNOWN, STATUS_FUZZY, STATUS_KNOWN};

    public static final String SORT_ALPHA = "alpha";
    public static final String SORT_TIME_DESC = "time-desc";
    public static final String SORT_TIME_ASC = "time-asc";
    public static final String SORT_POS = "pos";
    public static final String SORT_FAMILY = "family";
    public static final String SORT_MEANING = "meaning";
    public static final String[] SORTS = {SORT_ALPHA, SORT_TIME_DESC, SORT_TIME_ASC, SORT_POS, SORT_FAMILY, SORT_MEANING};

    private static final String PREFS = "webhtv_study";
    private static final String[] SEED_WORDS = {"evidence", "manifest", "harbor"};

    /** 存储抽象：生产环境用 SharedPreferences，单测用内存实现。 */
    public interface KeyValueStore {
        String get(String key);
        void put(String key, String value);
    }

    private static volatile WordbookStore shared;

    private final KeyValueStore store;
    private final Gson gson = new Gson();
    private final Map<String, WordEntry> favorites = new LinkedHashMap<>();
    private final List<Runnable> changeListeners = new ArrayList<>();
    private boolean loaded;

    public WordbookStore(KeyValueStore store) {
        this.store = store;
    }

    /** 进程内共享实例（首次读取时预置 3 个示例收藏词，与网页预览一致）。 */
    public static WordbookStore shared(Context context) {
        if (shared == null) {
            synchronized (WordbookStore.class) {
                if (shared == null) {
                    StudyData.init(context);
                    Context app = context.getApplicationContext();
                    SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    shared = new WordbookStore(new KeyValueStore() {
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

    public static String normalizeStatus(String status) {
        for (String s : STATUSES) {
            if (s.equals(status)) return s;
        }
        return STATUS_UNKNOWN;
    }

    public static String statusLabel(String status) {
        switch (normalizeStatus(status)) {
            case STATUS_FUZZY:
                return "模糊";
            case STATUS_KNOWN:
                return "认识";
            default:
                return "不会";
        }
    }

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        String raw = store.get(KEY);
        boolean ok = false;
        if (raw != null && !raw.isEmpty()) {
            try {
                Type type = new TypeToken<Map<String, WordEntry>>() {
                }.getType();
                Map<String, WordEntry> map = gson.fromJson(raw, type);
                if (map != null) {
                    for (Map.Entry<String, WordEntry> en : map.entrySet()) {
                        WordEntry it = en.getValue();
                        if (it == null) continue;
                        if (it.word == null || it.word.isEmpty()) it.word = en.getKey();
                        normalize(it);
                        favorites.put(it.word, it);
                    }
                    ok = true;
                }
            } catch (Exception ignored) {
                favorites.clear();
            }
        }
        if (!ok) {
            seed();
            save();
        }
    }

    private static void normalize(WordEntry it) {
        it.word = StudyData.normalizeSearchText(it.word);
        if (it.phonetic == null) it.phonetic = "";
        if (it.meaning == null) it.meaning = "";
        if (it.pos == null || it.pos.isEmpty()) it.pos = StudyData.posForWord(it.word);
        if (it.tags == null || it.tags.isEmpty()) it.tags = StudyData.tagsFor(it.word);
        it.status = normalizeStatus(it.status);
    }

    private void seed() {
        long now = System.currentTimeMillis();
        for (int i = 0; i < SEED_WORDS.length; i++) {
            String w = SEED_WORDS[i];
            StudyData.Entry base = StudyData.offline(w);
            WordEntry it = new WordEntry(
                    w,
                    base != null ? base.phonetic : "",
                    base != null ? StudyData.normalizePos(base.pos) : "",
                    base != null ? base.meaning : "",
                    StudyData.tagsFor(w),
                    now - (SEED_WORDS.length - i) * 1000L,
                    STATUS_UNKNOWN);
            favorites.put(w, it);
        }
    }

    private void save() {
        store.put(KEY, gson.toJson(favorites));
    }

    public synchronized List<WordEntry> all() {
        ensureLoaded();
        return new ArrayList<>(favorites.values());
    }

    public synchronized List<WordEntry> sorted(String sort) {
        List<WordEntry> list = all();
        String key = sort == null ? SORT_ALPHA : sort;
        switch (key) {
            case SORT_TIME_DESC:
                list.sort((a, b) -> Long.compare(b.addedAt, a.addedAt));
                break;
            case SORT_TIME_ASC:
                list.sort((a, b) -> Long.compare(a.addedAt, b.addedAt));
                break;
            case SORT_POS:
                list.sort((a, b) -> {
                    String pa = a.pos == null ? "" : a.pos;
                    String pb = b.pos == null ? "" : b.pos;
                    if (pa.isEmpty() != pb.isEmpty()) return pa.isEmpty() ? 1 : -1;
                    int c = pa.compareToIgnoreCase(pb);
                    return c != 0 ? c : a.word.compareToIgnoreCase(b.word);
                });
                break;
            case SORT_ALPHA:
            default:
                list.sort(Comparator.comparing(a -> a.word.toLowerCase(Locale.ROOT)));
                break;
        }
        return list;
    }

    public synchronized WordEntry get(String word) {
        ensureLoaded();
        return favorites.get(StudyData.normalizeSearchText(word));
    }

    public synchronized boolean isFavorite(String word) {
        return get(word) != null;
    }

    /** 加入或更新收藏项（不改变已有收藏时间与状态）。 */
    public synchronized void put(WordEntry entry) {
        ensureLoaded();
        if (entry == null) return;
        String w = StudyData.normalizeSearchText(entry.word);
        if (w.isEmpty()) return;
        entry.word = w;
        WordEntry old = favorites.get(w);
        if (old != null) {
            if (entry.addedAt <= 0) entry.addedAt = old.addedAt;
            if (entry.status == null || entry.status.isEmpty()) entry.status = old.status;
        } else if (entry.addedAt <= 0) {
            entry.addedAt = System.currentTimeMillis();
        }
        normalize(entry);
        favorites.put(w, entry);
        save();
        notifyChanged();
    }

    /** 切换收藏：未收藏则加入并返回 true，已收藏则移除并返回 false。 */
    public synchronized boolean toggle(WordEntry entry) {
        ensureLoaded();
        if (entry == null) return false;
        String w = StudyData.normalizeSearchText(entry.word);
        if (w.isEmpty()) return false;
        if (favorites.containsKey(w)) {
            favorites.remove(w);
            save();
            notifyChanged();
            return false;
        }
        entry.word = w;
        if (entry.addedAt <= 0) entry.addedAt = System.currentTimeMillis();
        if (entry.status == null || entry.status.isEmpty()) entry.status = STATUS_UNKNOWN;
        normalize(entry);
        favorites.put(w, entry);
        save();
        notifyChanged();
        return true;
    }

    public synchronized boolean remove(String word) {
        ensureLoaded();
        boolean removed = favorites.remove(StudyData.normalizeSearchText(word)) != null;
        if (removed) {
            save();
            notifyChanged();
        }
        return removed;
    }

    /** 批量加入尚未收藏的词（单词集「全部收藏」/ 导入同时收藏用），只保存并通知一次；返回新增数。 */
    public synchronized int addBatchIfAbsent(List<WordEntry> entries) {
        ensureLoaded();
        int added = 0;
        if (entries != null) {
            long baseTime = System.currentTimeMillis();
            for (WordEntry e : entries) {
                if (e == null) continue;
                String w = StudyData.normalizeSearchText(e.word);
                if (w.isEmpty() || favorites.containsKey(w)) continue;
                List<String> tags = e.tags != null && !e.tags.isEmpty() ? e.tags : StudyData.tagsFor(w);
                WordEntry it = new WordEntry(w, e.phonetic, e.pos, e.meaning, tags,
                        baseTime + added, normalizeStatus(e.status));
                normalize(it);
                favorites.put(w, it);
                added++;
            }
        }
        if (added > 0) {
            save();
            notifyChanged();
        }
        return added;
    }

    /** 清空生词本全部收藏（删除默认生词本用），返回清空前数量；自定义单词集不受影响。 */
    public synchronized int clearAll() {
        ensureLoaded();
        int n = favorites.size();
        if (n > 0) {
            favorites.clear();
            save();
            notifyChanged();
        }
        return n;
    }

    /** 设置学习状态；未收藏的词会自动加入生词本（与网页卡片一致）。 */
    public synchronized WordEntry setStatus(String word, String status) {
        ensureLoaded();
        String w = StudyData.normalizeSearchText(word);
        if (w.isEmpty()) return null;
        WordEntry it = favorites.get(w);
        if (it == null) {
            StudyData.Entry base = StudyData.offline(w);
            it = new WordEntry(w,
                    base != null ? base.phonetic : "",
                    base != null ? StudyData.normalizePos(base.pos) : "",
                    base != null ? base.meaning : "",
                    StudyData.tagsFor(w),
                    System.currentTimeMillis(),
                    normalizeStatus(status));
            favorites.put(w, it);
        } else {
            it.status = normalizeStatus(status);
        }
        save();
        notifyChanged();
        return it;
    }

    /** 在线补全 / 词条卡片拿到新释义后，回填到已收藏词条。 */
    public synchronized void updateInfo(String word, String phonetic, String pos, String meaning, List<String> tags) {
        ensureLoaded();
        WordEntry it = favorites.get(StudyData.normalizeSearchText(word));
        if (it == null) return;
        if (phonetic != null && !phonetic.isEmpty()) it.phonetic = phonetic;
        if (pos != null && !pos.isEmpty()) it.pos = StudyData.normalizePos(pos);
        if (meaning != null && !meaning.isEmpty()) it.meaning = meaning;
        if (tags != null && !tags.isEmpty()) it.tags = new ArrayList<>(tags);
        save();
        notifyChanged();
    }

    /** 收藏 / 学习状态变更监听（主线程触发，供动态字幕等即时刷新）。 */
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

    public synchronized int count() {
        ensureLoaded();
        return favorites.size();
    }

    public synchronized int countByStatus(String status) {
        ensureLoaded();
        String s = normalizeStatus(status);
        int n = 0;
        for (WordEntry it : favorites.values()) {
            if (s.equals(normalizeStatus(it.status))) n++;
        }
        return n;
    }

    /** 供单测 / 极端场景清空内存缓存（不删除存储）。 */
    synchronized void resetForTest() {
        loaded = false;
        favorites.clear();
    }

    static List<String> emptyTags() {
        return Collections.emptyList();
    }
}
