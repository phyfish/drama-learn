package com.fongmi.android.tv.study;

import android.content.Context;
import android.content.SharedPreferences;

import com.fongmi.android.tv.R;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 单词集存储（与网页 localStorage 的 webhtv-learn-word-sets-v1 字段结构一致）：
 * 自定义分组 / 导入词表独立保存，成员词条含 word/phonetic/pos/meaning/tags 且按规范化单词去重。
 * 默认生词本名称（webhtv-learn-book-name-v1）也在此管理；生词本收藏本身仍由 {@link WordbookStore} 负责。
 */
public final class WordSetStore {

    public static final String SETS_KEY = "webhtv-learn-word-sets-v1";
    public static final String BOOK_NAME_KEY = "webhtv-learn-book-name-v1";
    public static final String VIEW_BOOK = "book";

    public static final String SOURCE_MANUAL = "manual";
    public static final String SOURCE_IMPORT = "import";

    public static final int SET_NAME_MAX = 24;
    public static final int SET_IMPORT_MAX = 20000;
    public static final int MAX_TAGS = 4;

    private static final String PREFS = "webhtv_study";
    private static final String FALLBACK_SET_NAME = "未命名单词集";

    /** 单词集实体；字段保持 public 以兼容 Gson，外部读取请用 {@link #copy()}。 */
    public static final class WordSet {
        public String id;
        public String name;
        public long createdAt;
        public long updatedAt;
        public String source;
        public List<WordEntry> words;

        public WordSet() {
            this.source = SOURCE_MANUAL;
            this.words = new ArrayList<>();
        }

        public WordSet copy() {
            WordSet s = new WordSet();
            s.id = id;
            s.name = name;
            s.createdAt = createdAt;
            s.updatedAt = updatedAt;
            s.source = source;
            s.words = new ArrayList<>();
            if (words != null) {
                for (WordEntry e : words) {
                    if (e != null) s.words.add(WordTrainPolicy.copyEntry(e));
                }
            }
            return s;
        }
    }

    /** 合并导入结果：新增与已存在跳过条数。 */
    public static final class MergeResult {
        public final int added;
        public final int existed;

        MergeResult(int added, int existed) {
            this.added = added;
            this.existed = existed;
        }
    }

    private static volatile WordSetStore shared;

    private final WordbookStore.KeyValueStore store;
    private final String defaultBookName;
    private final Gson gson = new Gson();
    private final Map<String, WordSet> sets = new LinkedHashMap<>();
    private final List<Runnable> changeListeners = new ArrayList<>();
    private String customBookName;
    private boolean loaded;

    public WordSetStore(WordbookStore.KeyValueStore store, String defaultBookName) {
        this.store = store;
        this.defaultBookName = (defaultBookName == null || defaultBookName.trim().isEmpty()) ? "生词本" : defaultBookName.trim();
    }

    public static WordSetStore shared(Context context) {
        if (shared == null) {
            synchronized (WordSetStore.class) {
                if (shared == null) {
                    StudyData.init(context);
                    Context app = context.getApplicationContext();
                    SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    String bookDefault = app.getString(R.string.player_study_wordbook_title);
                    shared = new WordSetStore(new WordbookStore.KeyValueStore() {
                        @Override
                        public String get(String key) {
                            return sp.getString(key, null);
                        }

                        @Override
                        public void put(String key, String value) {
                            sp.edit().putString(key, value).apply();
                        }
                    }, bookDefault);
                }
            }
        }
        return shared;
    }

    /** 名称去首尾空白并截断到 24 字（与网页 SET_NAME_MAX 一致）。 */
    public static String cleanName(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        return s.length() > SET_NAME_MAX ? s.substring(0, SET_NAME_MAX) : s;
    }

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        String raw = store.get(SETS_KEY);
        if (raw != null && !raw.isEmpty()) {
            try {
                Type type = new TypeToken<Map<String, WordSet>>() {
                }.getType();
                Map<String, WordSet> map = gson.fromJson(raw, type);
                if (map != null) {
                    for (Map.Entry<String, WordSet> en : map.entrySet()) {
                        WordSet s = sanitizeSet(en.getKey(), en.getValue());
                        if (s != null) sets.put(s.id, s);
                    }
                }
            } catch (Exception ignored) {
                sets.clear();
            }
        }
        customBookName = cleanName(store.get(BOOK_NAME_KEY));
        if (customBookName.isEmpty()) customBookName = null;
    }

    private static WordSet sanitizeSet(String key, WordSet raw) {
        if (raw == null) return null;
        WordSet s = new WordSet();
        s.id = raw.id == null || raw.id.trim().isEmpty() ? key : raw.id;
        if (s.id == null || s.id.isEmpty()) return null;
        s.name = cleanName(raw.name);
        if (s.name.isEmpty()) s.name = FALLBACK_SET_NAME;
        long now = System.currentTimeMillis();
        s.createdAt = raw.createdAt > 0 ? raw.createdAt : now;
        s.updatedAt = raw.updatedAt > 0 ? raw.updatedAt : now;
        s.source = SOURCE_IMPORT.equals(raw.source) ? SOURCE_IMPORT : SOURCE_MANUAL;
        Set<String> seen = new HashSet<>();
        if (raw.words != null) {
            for (WordEntry item : raw.words) {
                WordEntry clean = normalizeSetItem(item);
                if (clean == null || seen.contains(clean.word)) continue;
                seen.add(clean.word);
                s.words.add(clean);
            }
        }
        return s;
    }

    /** 生成独立单词集词条副本（无学习状态；缺失词性/分级按离线词库补齐）。 */
    static WordEntry normalizeSetItem(WordEntry raw) {
        if (raw == null) return null;
        String w = StudyData.normalizeSearchText(raw.word);
        if (w.isEmpty()) return null;
        String ph = raw.phonetic == null ? "" : raw.phonetic.trim();
        String pos = raw.pos != null ? StudyData.normalizePos(raw.pos) : "";
        if (pos.isEmpty()) pos = StudyData.posForWord(w);
        String meaning = raw.meaning == null ? "" : raw.meaning.trim();
        List<String> tags = new ArrayList<>();
        if (raw.tags != null) {
            for (String t : raw.tags) {
                if (t != null && !t.isEmpty() && tags.size() < MAX_TAGS && !tags.contains(t)) tags.add(t);
            }
        }
        return new WordEntry(w, ph, pos, meaning, tags, 0L, WordbookStore.STATUS_UNKNOWN);
    }

    private void save() {
        store.put(SETS_KEY, gson.toJson(sets));
        store.put(BOOK_NAME_KEY, customBookName == null ? "" : customBookName);
    }

    private void commit() {
        save();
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

    public synchronized String bookLabel() {
        ensureLoaded();
        return customBookName != null ? customBookName : defaultBookName;
    }

    public synchronized List<WordSet> orderedSets() {
        ensureLoaded();
        List<WordSet> list = new ArrayList<>();
        for (WordSet s : sets.values()) list.add(s.copy());
        list.sort(Comparator.comparingLong((WordSet s) -> s.createdAt).thenComparing(s -> s.name == null ? "" : s.name));
        return list;
    }

    public synchronized WordSet get(String id) {
        ensureLoaded();
        WordSet s = id == null ? null : sets.get(id);
        return s == null ? null : s.copy();
    }

    public synchronized boolean containsSet(String id) {
        ensureLoaded();
        return id != null && sets.containsKey(id);
    }

    public synchronized Set<String> ids() {
        ensureLoaded();
        return new HashSet<>(sets.keySet());
    }

    public synchronized int setCount() {
        ensureLoaded();
        return sets.size();
    }

    private boolean customNameTaken(String name) {
        for (WordSet s : sets.values()) {
            if (s.name != null && s.name.equals(name)) return true;
        }
        return false;
    }

    /** 名称是否已被当前生词本标签或其它单词集占用（与网页 nameTaken 一致）。 */
    public synchronized boolean isNameTaken(String rawName) {
        ensureLoaded();
        String name = cleanName(rawName);
        if (name.isEmpty()) return false;
        return name.equals(bookLabel()) || customNameTaken(name);
    }

    public synchronized String uniqueSetName(String base) {
        ensureLoaded();
        return uniqueNameInternal(base);
    }

    private String uniqueNameInternal(String base) {
        String clean = cleanName(base);
        if (clean.isEmpty()) clean = FALLBACK_SET_NAME;
        if (!isNameTaken(clean)) return clean;
        for (int i = 2; i < 1000; i++) {
            String head = clean.length() > SET_NAME_MAX - 4 ? clean.substring(0, SET_NAME_MAX - 4) : clean;
            String cand = cleanName(head + " " + i);
            if (!isNameTaken(cand)) return cand;
        }
        return clean;
    }

    public synchronized WordSet createSet(String name) {
        return createSet(name, SOURCE_MANUAL);
    }

    /** 新建单词集；名称为空或与默认生词本/已有集同名时返回 null（不落盘）。 */
    public synchronized WordSet createSet(String name, String source) {
        ensureLoaded();
        String nm = cleanName(name);
        if (nm.isEmpty() || isNameTaken(nm)) return null;
        long now = System.currentTimeMillis();
        String id = "ws" + Long.toString(now, 36) + Integer.toString((int) (Math.random() * 46656), 36);
        while (sets.containsKey(id)) id += "x";
        WordSet s = new WordSet();
        s.id = id;
        s.name = nm;
        s.createdAt = now;
        s.updatedAt = now;
        s.source = SOURCE_IMPORT.equals(source) ? SOURCE_IMPORT : SOURCE_MANUAL;
        sets.put(id, s);
        commit();
        return s.copy();
    }

    public synchronized boolean renameSet(String id, String name) {
        ensureLoaded();
        WordSet s = id == null ? null : sets.get(id);
        String nm = cleanName(name);
        if (s == null || nm.isEmpty()) return false;
        if (nm.equals(bookLabel())) return false;
        for (Map.Entry<String, WordSet> en : sets.entrySet()) {
            if (!en.getKey().equals(id) && nm.equals(en.getValue().name)) return false;
        }
        if (nm.equals(s.name)) return true;
        s.name = nm;
        s.updatedAt = System.currentTimeMillis();
        commit();
        return true;
    }

    public synchronized boolean setBookName(String name) {
        ensureLoaded();
        String nm = cleanName(name);
        if (nm.isEmpty()) return false;
        if (!nm.equals(bookLabel()) && customNameTaken(nm)) return false;
        if (nm.equals(customBookName)) return true;
        customBookName = nm;
        commit();
        return true;
    }

    public synchronized void resetBookName() {
        ensureLoaded();
        if (customBookName == null) return;
        customBookName = null;
        commit();
    }

    /** 删除自定义单词集；生词本收藏不受影响。 */
    public synchronized boolean deleteSet(String id) {
        ensureLoaded();
        if (id == null || sets.remove(id) == null) return false;
        commit();
        return true;
    }

    public synchronized boolean hasWord(String setId, String word) {
        ensureLoaded();
        WordSet s = setId == null ? null : sets.get(setId);
        String w = StudyData.normalizeSearchText(word);
        if (s == null || w.isEmpty() || s.words == null) return false;
        for (WordEntry e : s.words) {
            if (e != null && w.equals(e.word)) return true;
        }
        return false;
    }

    public synchronized List<String> setNamesOf(String word) {
        ensureLoaded();
        String w = StudyData.normalizeSearchText(word);
        List<String> names = new ArrayList<>();
        if (w.isEmpty()) return names;
        for (WordSet s : orderedSetsInternalByCreation()) {
            if (hasWordInternal(s, w)) names.add(s.name);
        }
        return names;
    }

    private List<WordSet> orderedSetsInternalByCreation() {
        List<WordSet> list = new ArrayList<>(sets.values());
        list.sort(Comparator.comparingLong(s -> s.createdAt));
        return list;
    }

    private static boolean hasWordInternal(WordSet s, String w) {
        if (s.words == null) return false;
        for (WordEntry e : s.words) {
            if (e != null && w.equals(e.word)) return true;
        }
        return false;
    }

    private static int indexOfEntry(WordSet s, String word) {
        if (s.words == null) return -1;
        String w = StudyData.normalizeSearchText(word);
        for (int i = 0; i < s.words.size(); i++) {
            WordEntry e = s.words.get(i);
            if (e != null && w.equals(StudyData.normalizeSearchText(e.word))) return i;
        }
        return -1;
    }

    public synchronized boolean addWord(String setId, WordEntry entry) {
        ensureLoaded();
        WordSet s = setId == null ? null : sets.get(setId);
        WordEntry clean = normalizeSetItem(entry);
        if (s == null || clean == null || hasWordInternal(s, clean.word)) return false;
        if (s.words == null) s.words = new ArrayList<>();
        s.words.add(clean);
        s.updatedAt = System.currentTimeMillis();
        commit();
        return true;
    }

    public synchronized boolean removeWord(String setId, String word) {
        ensureLoaded();
        WordSet s = setId == null ? null : sets.get(setId);
        String w = StudyData.normalizeSearchText(word);
        if (s == null || w.isEmpty() || s.words == null) return false;
        for (int i = 0; i < s.words.size(); i++) {
            WordEntry e = s.words.get(i);
            if (e != null && w.equals(e.word)) {
                s.words.remove(i);
                s.updatedAt = System.currentTimeMillis();
                commit();
                return true;
            }
        }
        return false;
    }

    /** 合并导入到已有单词集（重复词跳过并保留原有位置与释义；首个实际新增把来源标为 import）。 */
    public synchronized MergeResult mergeEntries(String setId, Collection<WordEntry> entries, boolean markImportSource) {
        return mergeEntries(setId, entries, markImportSource, false);
    }

    /** 被动可选重载：unionTagsForExisting=true 时同词仅并集分级标签，不改原有释义/音标/词性。 */
    public synchronized MergeResult mergeEntries(String setId, Collection<WordEntry> entries,
                                                 boolean markImportSource, boolean unionTagsForExisting) {
        ensureLoaded();
        WordSet s = setId == null ? null : sets.get(setId);
        if (s == null) return new MergeResult(0, 0);
        if (s.words == null) s.words = new ArrayList<>();
        int added = 0;
        int existed = 0;
        if (entries != null) {
            for (WordEntry raw : entries) {
                WordEntry clean = normalizeSetItem(raw);
                if (clean == null) continue;
                int at = indexOfEntry(s, clean.word);
                if (at >= 0) {
                    existed++;
                    if (unionTagsForExisting && clean.tags != null && !clean.tags.isEmpty()) {
                        WordEntry old = s.words.get(at);
                        if (old.tags == null) old.tags = new ArrayList<>();
                        for (String tag : clean.tags) {
                            if (tag != null && !tag.isEmpty() && !old.tags.contains(tag)) old.tags.add(tag);
                        }
                    }
                    continue;
                }
                s.words.add(clean);
                added++;
            }
        }
        if (added > 0 && markImportSource) s.source = SOURCE_IMPORT;
        s.updatedAt = System.currentTimeMillis();
        commit();
        return new MergeResult(added, existed);
    }

    /** 入集选择弹窗勾选：未收藏则同时加入生词本（默认状态「不会」），再加入单词集。 */
    public synchronized boolean joinSetFromPicker(String setId, WordEntry info, WordbookStore book) {
        ensureLoaded();
        if (info == null || book == null) return false;
        String w = StudyData.normalizeSearchText(info.word);
        if (w.isEmpty() || !containsSet(setId)) return false;
        if (!book.isFavorite(w)) {
            WordEntry fav = WordSetPolicy.toFavorite(info);
            if (fav != null) book.put(fav);
        }
        return addWord(setId, info);
    }

    /** 全部收藏：把集内尚未收藏的词一次性加入生词本，返回新增数。 */
    public synchronized int favoriteAllInSet(String setId, WordbookStore book) {
        ensureLoaded();
        WordSet s = setId == null ? null : sets.get(setId);
        if (s == null || s.words == null || book == null) return 0;
        List<WordEntry> toAdd = new ArrayList<>();
        for (WordEntry e : s.words) {
            if (e == null || book.isFavorite(e.word)) continue;
            toAdd.add(WordSetPolicy.toFavorite(e));
        }
        return book.addBatchIfAbsent(toAdd);
    }

    /** 供词卡/列表兜底展示：返回包含该词的第一个单词集中的词表词条。 */
    public synchronized WordEntry findSetEntryForWord(String word) {
        ensureLoaded();
        String w = StudyData.normalizeSearchText(word);
        if (w.isEmpty()) return null;
        for (WordSet s : orderedSetsInternalByCreation()) {
            if (s.words == null) continue;
            for (WordEntry e : s.words) {
                if (e != null && w.equals(e.word)) return WordTrainPolicy.copyEntry(e);
            }
        }
        return null;
    }
}
