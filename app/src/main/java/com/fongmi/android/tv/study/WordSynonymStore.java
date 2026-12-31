package com.fongmi.android.tv.study;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 联网同义词缓存（与网页 synCache 一致）：按 Datamuse rel_syn 拉取结果，存于本地键值存储。
 * 纯 Java 实现（不依赖 android.*），网络请求通过 {@link Fetcher} 接口注入，便于单测与并发控制。
 */
public final class WordSynonymStore {

    public static final String KEY = "webhtv-learn-syn-cache-v1";
    public static final int SYN_CACHE_MAX = 6000;
    public static final int SYN_FETCH_MAX = 120;
    public static final int SYN_CONCURRENCY = 6;
    public static final int SYN_TIMEOUT_MS = 4000;
    public static final int SYN_GROUP_MAX = 16;
    private static final int PER_WORD_STORE_MAX = 30;
    private static final int PER_WORD_FETCH_MAX = 24;

    public interface KeyValueStore {
        String get(String key);

        void put(String key, String value);
    }

    public interface Fetcher {
        List<String> fetch(String word) throws Exception;
    }

    private static final class Holder {
        static volatile WordSynonymStore shared;
    }

    private final KeyValueStore store;
    private final LinkedHashMap<String, List<String>> cache = new LinkedHashMap<>();
    private boolean loaded;

    public WordSynonymStore(KeyValueStore store) {
        this.store = store;
    }

    public static WordSynonymStore shared(android.content.Context context) {
        android.content.Context app = context.getApplicationContext();
        android.content.SharedPreferences sp = app.getSharedPreferences("webhtv_study", android.content.Context.MODE_PRIVATE);
        if (Holder.shared == null) {
            synchronized (WordSynonymStore.class) {
                if (Holder.shared == null) {
                    Holder.shared = new WordSynonymStore(new KeyValueStore() {
                        @Override
                        public String get(String key) {
                            return sp.getString(key, null);
                        }

                        @Override
                        public void put(String key, String value) {
                            sp.edit().putString(key, value).apply();
                        }
                    });
                    Holder.shared.load();
                }
            }
        }
        return Holder.shared;
    }

    private void ensureLoaded() {
        if (!loaded) load();
    }

    public synchronized void load() {
        cache.clear();
        String raw = store == null ? null : store.get(KEY);
        if (raw != null && !raw.isEmpty()) {
            try {
                JsonElement root = JsonParser.parseString(raw);
                if (root.isJsonObject()) {
                    for (Map.Entry<String, JsonElement> en : root.getAsJsonObject().entrySet()) {
                        if (!en.getValue().isJsonArray()) continue;
                        String k = en.getKey().toLowerCase(Locale.ROOT);
                        List<String> list = new ArrayList<>();
                        for (JsonElement el : en.getValue().getAsJsonArray()) {
                            if (!el.isJsonPrimitive()) continue;
                            String s = el.getAsString();
                            if (s != null && !list.contains(s)) list.add(s);
                            if (list.size() >= PER_WORD_STORE_MAX) break;
                        }
                        cache.put(k, list);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        while (cache.size() > SYN_CACHE_MAX) {
            String first = cache.keySet().iterator().next();
            cache.remove(first);
        }
        loaded = true;
    }

    public synchronized void save() {
        if (store == null) return;
        while (cache.size() > SYN_CACHE_MAX) {
            String first = cache.keySet().iterator().next();
            cache.remove(first);
        }
        JsonObject obj = new JsonObject();
        for (Map.Entry<String, List<String>> en : cache.entrySet()) {
            JsonArray arr = new JsonArray();
            for (String s : en.getValue()) arr.add(s);
            obj.add(en.getKey(), arr);
        }
        store.put(KEY, obj.toString());
    }

    public synchronized boolean has(String word) {
        ensureLoaded();
        return cache.containsKey(norm(word));
    }

    public synchronized List<String> get(String word) {
        ensureLoaded();
        List<String> list = cache.get(norm(word));
        return list == null ? null : new ArrayList<>(list);
    }

    public synchronized void put(String word, List<String> synonyms) {
        ensureLoaded();
        String k = norm(word);
        List<String> list = new ArrayList<>();
        if (synonyms != null) {
            for (String s : synonyms) {
                if (s != null && !s.isEmpty() && !list.contains(s)) list.add(s);
            }
        }
        if (cache.containsKey(k)) cache.remove(k);
        cache.put(k, list);
        while (cache.size() > SYN_CACHE_MAX) {
            cache.remove(cache.keySet().iterator().next());
        }
    }

    /** 未缓存过的缺失单词（去重且保持顺序）。 */
    public synchronized List<String> missingWords(List<String> words, int limit) {
        ensureLoaded();
        List<String> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (words == null) return out;
        for (String w : words) {
            String k = norm(w);
            if (k.isEmpty() || cache.containsKey(k) || !seen.add(k)) continue;
            out.add(k);
            if (limit > 0 && out.size() >= limit) break;
        }
        return out;
    }

    public synchronized int[] stats(List<String> words) {
        ensureLoaded();
        int cached = 0, hit = 0;
        Set<String> seen = new LinkedHashSet<>();
        if (words != null) {
            for (String w : words) {
                String k = norm(w);
                if (k.isEmpty() || !seen.add(k)) continue;
                if (cache.containsKey(k)) {
                    cached++;
                    List<String> l = cache.get(k);
                    if (l != null && !l.isEmpty()) hit++;
                }
            }
        }
        return new int[]{cached, hit};
    }

    public synchronized int size() {
        ensureLoaded();
        return cache.size();
    }

    public synchronized void clear() {
        cache.clear();
        loaded = true;
        if (store != null) store.put(KEY, "{}");
    }

    private static String norm(String word) {
        return word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
    }

    /** 解析 Datamuse JSON 数组（纯函数）：小写、过滤非字母词形、去重、最多 24 个。 */
    public static List<String> parseDatamuseResponse(String json, String word) {
        String self = norm(word);
        List<String> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return out;
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonArray()) throw new IllegalArgumentException("bad response");
        for (JsonElement el : root.getAsJsonArray()) {
            if (!el.isJsonObject()) continue;
            JsonElement wEl = el.getAsJsonObject().get("word");
            if (wEl == null || !wEl.isJsonPrimitive()) continue;
            String s = wEl.getAsString().toLowerCase(Locale.ROOT).trim();
            if (s.isEmpty() || s.equals(self) || s.length() > 24 || !s.matches("^[a-z][a-z' -]*$")) continue;
            if (!out.contains(s)) out.add(s);
            if (out.size() >= PER_WORD_FETCH_MAX) break;
        }
        return out;
    }

    /** 基于 HttpURLConnection 的 Datamuse 拉取器（4 秒超时，免密钥）。 */
    public static final class HttpFetcher implements Fetcher {
        @Override
        public List<String> fetch(String word) throws Exception {
            String w = norm(word);
            if (w.isEmpty()) return new ArrayList<>();
            String q = URLEncoder.encode(w, StandardCharsets.UTF_8.name()).replace("+", "%20");
            HttpURLConnection conn = (HttpURLConnection) new URL("https://api.datamuse.com/words?rel_syn=" + q + "&max=24").openConnection();
            conn.setConnectTimeout(SYN_TIMEOUT_MS);
            conn.setReadTimeout(SYN_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json");
            try {
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) throw new java.io.IOException("http " + code);
                InputStream in = conn.getInputStream();
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                return parseDatamuseResponse(sb.toString(), w);
            } finally {
                conn.disconnect();
            }
        }
    }
}
