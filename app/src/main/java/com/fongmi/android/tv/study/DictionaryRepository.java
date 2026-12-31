package com.fongmi.android.tv.study;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.github.catvod.net.OkHttp;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 查词仓库：离线词库 / 由词形反推原形释义优先，再调用在线词典（dictionaryapi.dev）与英汉翻译（mymemory）补全。
 * 与网页预览 lookupWord / fetchOnline 的逻辑一致。
 */
public final class DictionaryRepository {

    public static final String LOADING_TEXT = "查询中…";

    private static final String DICT_API = "https://api.dictionaryapi.dev/api/v2/entries/en/";
    private static final String TRANSLATE_API = "https://api.mymemory.translated.net/get?q=%s&langpair=en%7Czh-CN";
    private static final String YOUDAO_API = "https://dict.youdao.com/jsonapi_s?doctype=json&q=";
    private static final String GOOGLE_GTX_API = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=zh-CN&dt=t&q=";
    private static final long CN_TIMEOUT_MS = 4500L;
    private static final Pattern ECDICT_POS_LINE = Pattern.compile("^([A-Za-z]{1,5}\\.)\\s+(.+)$");

    public interface Callback {
        void onResult(Result result);
    }

    /** 查词结果（离线结果可先展示，在线补全后再回调一次）。 */
    public static final class Result {
        public String word = "";
        public String phonetic = "";
        /** 在线词典 phonetics 中的发音音频地址（https），可能为空；为空或播放失败时回退 TTS。 */
        public String audio = "";
        public String zh = "";
        public String source = "";
        public final List<DictEntry> entries = new ArrayList<>();
        public boolean needsOnline;
        public boolean online;
        /** 离线词库或词形反推得到的基准释义（在线补全时用于合并）。 */
        public StudyData.Entry base;
    }

    private static final Map<String, Result> CACHE = new ConcurrentHashMap<>();
    private static final long ENRICH_WAIT_MS = 2500L;
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(4, runnable -> {
        Thread thread = new Thread(runnable, "StudyDict");
        thread.setDaemon(true);
        return thread;
    });
    private static final ExecutorService ENRICH_EXECUTOR = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "StudyDictEn");
        thread.setDaemon(true);
        return thread;
    });

    private DictionaryRepository() {
    }

    /** 同步查询离线结果；needsOnline 为 true 时应再调用 {@link #fetchOnline} 补全。 */
    public static Result lookupLocal(String rawWord) {
        String word = StudyData.normalizeSearchText(rawWord);
        Result cached = CACHE.get(word);
        if (cached != null) return cached;
        Result res = new Result();
        res.word = word;
        StudyData.Ecdict ec = StudyData.ecdict(word);
        if (ec != null) {
            res.base = ec.toEntry();
            res.phonetic = ec.phonetic;
            appendEcdictEntries(res, ec);
            res.source = ecdictSource(ec);
            res.needsOnline = false;
            return res;
        }
        StudyData.Entry base = StudyData.offline(word);
        if (base != null) {
            res.base = base;
            res.phonetic = base.phonetic;
            res.entries.add(new DictEntry(base.pos, base.meaning, ""));
            res.source = "离线词库 · 联网补全中…";
            res.needsOnline = true;
            return res;
        }
        StudyData.Entry hint = StudyData.offlineBase(word);
        if (hint != null && !hint.meaning.isEmpty()) {
            res.base = hint;
            res.phonetic = hint.phonetic;
            res.entries.add(new DictEntry(hint.pos, hint.meaning, ""));
            res.source = "离线词库 · 由词形反推 · 联网补全中…";
            res.needsOnline = true;
            return res;
        }
        res.entries.add(new DictEntry("", LOADING_TEXT, ""));
        res.source = "在线词典";
        res.needsOnline = true;
        return res;
    }

    /** 只读查询在线补全缓存（不触发网络请求、不写缓存），供 AB 选词「查词补全」后回填释义。 */
    public static Result cachedOnline(String rawWord) {
        String word = StudyData.normalizeSearchText(rawWord);
        return word.isEmpty() ? null : CACHE.get(word);
    }

    /** ECDICT 词条按释义行拆分：行首词性作为词性标签，其余为释义；领域行（[经]/[计]）原样保留。 */
    private static void appendEcdictEntries(Result res, StudyData.Ecdict ec) {
        boolean any = false;
        for (String raw : ec.translation.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            String pos = "";
            String meaning = line;
            Matcher m = ECDICT_POS_LINE.matcher(line);
            if (m.matches()) {
                pos = m.group(1).toLowerCase(Locale.ROOT);
                meaning = m.group(2).trim();
            }
            if (meaning.isEmpty() && pos.isEmpty()) continue;
            res.entries.add(new DictEntry(pos, meaning, ""));
            any = true;
        }
        if (!any) res.entries.add(new DictEntry(ec.pos, ec.cleanMeaning(), ""));
    }

    /** 内置词典来源行：附带牛津 3000 / 柯林斯星级 / 词频等元数据，无网时也能说明词的重要性。 */
    static String ecdictSource(StudyData.Ecdict ec) {
        StringBuilder sb = new StringBuilder("内置词典");
        if (ec.oxford) sb.append(" · 牛津3000");
        if (ec.collins > 0) {
            sb.append(" · 柯林斯");
            for (int i = 0; i < Math.min(5, ec.collins); i++) sb.append('★');
        }
        int rank = ec.frq > 0 ? ec.frq : ec.bnc;
        if (rank > 0) sb.append(" · 词频 ").append(rank);
        return sb.toString();
    }

    /** 在线补全（后台线程请求，主线程回调）。 */
    public static void fetchOnline(String rawWord, StudyData.Entry base, Callback callback) {
        fetchOnline(rawWord, base, "离线词库", callback);
    }

    /** 被动可选来源前缀重载：baseSourceLabel 传 "离线词库" 时与原成功/失败回退文案逐字一致。 */
    public static void fetchOnline(String rawWord, StudyData.Entry base, String baseSourceLabel, Callback callback) {
        final String baseLabel = baseSourceLabel == null || baseSourceLabel.trim().isEmpty() ? "离线词库" : baseSourceLabel;
        String word = StudyData.normalizeSearchText(rawWord);
        EXECUTOR.execute(() -> {
            Result res;
            try {
                String url = DICT_API + URLEncoder.encode(word, "UTF-8");
                String body = OkHttp.string(url);
                if (body == null || body.isEmpty()) throw new IllegalStateException("empty body");
                JsonArray arr = JsonParser.parseString(body).getAsJsonArray();
                if (arr.size() == 0) throw new IllegalStateException("empty array");
                JsonObject e0 = arr.get(0).getAsJsonObject();
                String phonetic = optString(e0, "phonetic");
                if (phonetic.isEmpty() && e0.has("phonetics") && e0.get("phonetics").isJsonArray()) {
                    for (JsonElement el : e0.getAsJsonArray("phonetics")) {
                        if (!el.isJsonObject()) continue;
                        String t = optString(el.getAsJsonObject(), "text");
                        if (!t.isEmpty()) {
                            phonetic = t;
                            break;
                        }
                    }
                }
                String audio = pickAudioUrl(e0);
                List<DictEntry> online = new ArrayList<>();
                if (e0.has("meanings") && e0.get("meanings").isJsonArray()) {
                    JsonArray meanings = e0.getAsJsonArray("meanings");
                    for (int i = 0; i < meanings.size() && i < 3; i++) {
                        JsonElement me = meanings.get(i);
                        if (!me.isJsonObject()) continue;
                        JsonObject mo = me.getAsJsonObject();
                        String pos = optString(mo, "partOfSpeech");
                        String meaning = "";
                        String en = "";
                        if (mo.has("definitions") && mo.get("definitions").isJsonArray()) {
                            JsonArray defs = mo.getAsJsonArray("definitions");
                            if (defs.size() > 0 && defs.get(0).isJsonObject()) {
                                JsonObject d0 = defs.get(0).getAsJsonObject();
                                meaning = optString(d0, "definition");
                                en = optString(d0, "example");
                            }
                        }
                        online.add(new DictEntry(pos, meaning, en));
                    }
                }
                if (online.isEmpty()) throw new IllegalStateException("no entries");
                String zh = translateZh(word);
                String source;
                if (base != null) source = baseLabel + " + 在线补全";
                else if (!zh.isEmpty() && !zh.toLowerCase(Locale.ROOT).equals(word)) source = "在线词典（英汉）";
                else source = "在线词典（英英）";
                res = new Result();
                res.word = word;
                res.online = true;
                res.needsOnline = false;
                res.phonetic = !phonetic.isEmpty() ? phonetic : (base != null ? base.phonetic : "");
                res.audio = audio;
                res.zh = zh;
                res.source = source;
                if (base != null) {
                    res.entries.add(new DictEntry(base.pos, base.meaning, ""));
                    for (int i = 0; i < Math.min(2, online.size()); i++) res.entries.add(online.get(i));
                } else {
                    res.entries.addAll(online);
                }
                CACHE.put(word, res);
            } catch (Throwable t) {
                res = new Result();
                res.word = word;
                res.online = true;
                res.needsOnline = false;
                if (base != null) {
                    res.phonetic = base.phonetic;
                    res.entries.add(new DictEntry(base.pos, base.meaning, ""));
                    res.source = baseLabel + "（离线可用）";
                } else {
                    res.entries.add(new DictEntry("", "离线词库未收录，联网后可补全查询", ""));
                    res.source = "未找到";
                }
            }
            final Result out = res;
            if (App.get() != null) App.post(() -> callback.onResult(out));
            else callback.onResult(out);
        });
    }

    /**
     * 手机版中文优先查词：有道 ec 英汉词典 → Google GTX → MyMemory。
     * 英英接口（音标 / 发音 / 例句）与中文链并发，最多额外等待 2.5 秒；最终只回调一次，
     * 避免词卡先显示一版、随后又跳一版。没有稳定中文结果时明确标注机翻来源，不把机翻伪装成词典释义。
     */
    public static void fetchOnlineZhFirst(String rawWord, StudyData.Entry base, String baseSourceLabel, Callback callback) {
        final String baseLabel = baseSourceLabel == null || baseSourceLabel.trim().isEmpty() ? "离线词库" : baseSourceLabel;
        String word = StudyData.normalizeSearchText(rawWord);
        EXECUTOR.execute(() -> {
            Result res = new Result();
            res.word = word;
            res.online = true;
            res.needsOnline = false;
            if (base != null) {
                res.base = base;
                res.phonetic = base.phonetic;
                res.entries.add(new DictEntry(base.pos, base.meaning, ""));
            }
            Future<JsonObject> enrichFuture = null;
            try {
                enrichFuture = ENRICH_EXECUTOR.submit(() -> fetchEnEntry(word));
            } catch (Throwable ignored) {
            }

            String cnZh = "";
            String cnSource = "";
            String phonetic = "";
            try {
                WordCnDictParser.CnResult cn = WordCnDictParser.parseYoudao(httpGet(YOUDAO_API + enc(word)));
                phonetic = cn.phonetic;
                for (WordCnDictParser.Entry e : cn.entries) {
                    res.entries.add(new DictEntry(e.pos, e.meaning, ""));
                }
                if (cn.hasChinese()) {
                    cnSource = base != null ? baseLabel + " + 有道英汉" : "有道英汉（在线）";
                    cnZh = joinCnMeanings(cn.entries);
                }
            } catch (Throwable ignored) {
            }
            if (cnZh.isEmpty()) {
                try {
                    cnZh = WordCnDictParser.parseGoogleGtx(httpGet(GOOGLE_GTX_API + enc(word)));
                    if (!cnZh.isEmpty()) cnSource = base != null ? baseLabel + " + 在线翻译（机翻）" : "在线翻译（机翻）";
                } catch (Throwable ignored) {
                }
            }
            if (cnZh.isEmpty()) {
                try {
                    cnZh = WordCnDictParser.parseMyMemory(
                            httpGet(String.format(TRANSLATE_API, enc(word))), word);
                    if (!cnZh.isEmpty()) cnSource = base != null ? baseLabel + " + 在线翻译（机翻）" : "在线翻译（机翻）";
                } catch (Throwable ignored) {
                }
            }
            res.phonetic = phonetic.isEmpty() ? res.phonetic : phonetic;
            if (!cnZh.isEmpty()) {
                res.zh = cnZh;
                res.source = cnSource;
            } else if (base != null) {
                res.source = baseLabel + "（离线可用）";
            } else {
                res.entries.clear();
                res.entries.add(new DictEntry("", "网络不可用/超时，仅显示离线释义", ""));
                res.source = "网络不可用";
            }

            JsonObject e0 = null;
            if (enrichFuture != null) {
                try {
                    e0 = enrichFuture.get(ENRICH_WAIT_MS, TimeUnit.MILLISECONDS);
                } catch (Throwable ignored) {
                    enrichFuture.cancel(true);
                }
            }
            if (e0 != null) applyEnglishEnrichment(res, e0);

            CACHE.put(word, res);
            deliver(callback, res);
        });
    }

    /** 合并英英补充信息：发音、音标、例句；中文缺失时把首条英文释义作为带“机翻”标记的参考译义。 */
    private static void applyEnglishEnrichment(Result res, JsonObject e0) {
        String audio = pickAudioUrl(e0);
        if (!audio.isEmpty()) res.audio = audio;
        if (res.phonetic.isEmpty()) {
            String ph = optString(e0, "phonetic");
            if (ph.isEmpty() && e0.has("phonetics") && e0.get("phonetics").isJsonArray()) {
                for (JsonElement el : e0.getAsJsonArray("phonetics")) {
                    if (!el.isJsonObject()) continue;
                    String t = optString(el.getAsJsonObject(), "text");
                    if (!t.isEmpty()) {
                        ph = t;
                        break;
                    }
                }
            }
            res.phonetic = ph;
        }
        JsonArray meanings = e0.has("meanings") && e0.get("meanings").isJsonArray()
                ? e0.getAsJsonArray("meanings") : null;
        if (meanings == null) return;
        for (int i = 0; i < meanings.size() && i < 2; i++) {
            JsonElement me = meanings.get(i);
            if (!me.isJsonObject()) continue;
            JsonObject mo = me.getAsJsonObject();
            String pos = optString(mo, "partOfSpeech");
            String meaning = "";
            String en = "";
            if (mo.has("definitions") && mo.get("definitions").isJsonArray()
                    && mo.getAsJsonArray("definitions").size() > 0
                    && mo.getAsJsonArray("definitions").get(0).isJsonObject()) {
                JsonObject d0 = mo.getAsJsonArray("definitions").get(0).getAsJsonObject();
                meaning = optString(d0, "definition");
                en = optString(d0, "example");
                if (!meaning.isEmpty() && res.zh.isEmpty()) {
                    String zhRef = WordCnDictParser.parseGoogleGtx(httpGet(GOOGLE_GTX_API + enc(meaning)));
                    if (!zhRef.isEmpty()) {
                        res.zh = zhRef;
                        res.source = "参考译义（英英机翻）";
                    }
                }
            }
            if (!meaning.isEmpty() || !pos.isEmpty()) res.entries.add(new DictEntry(pos, meaning, en));
        }
    }

    private static String joinCnMeanings(List<WordCnDictParser.Entry> entries) {
        StringBuilder sb = new StringBuilder();
        for (WordCnDictParser.Entry e : entries) {
            if (e.meaning.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            if (!e.pos.isEmpty()) sb.append(e.pos).append(' ');
            sb.append(e.meaning);
        }
        return sb.toString();
    }

    @Nullable
    private static JsonObject fetchEnEntry(String word) {
        String body = httpGet(DICT_API + enc(word));
        if (body == null || body.isEmpty()) return null;
        JsonArray arr = JsonParser.parseString(body).getAsJsonArray();
        return arr.size() > 0 && arr.get(0).isJsonObject() ? arr.get(0).getAsJsonObject() : null;
    }

    /** 显式超时并检查 HTTP 200 的 GET；失败统一返回空串，不吞掉调用方已有中文。 */
    private static String httpGet(String url) {
        try (okhttp3.Response r = OkHttp.newCall(OkHttp.client(CN_TIMEOUT_MS), url).execute()) {
            if (r == null || !r.isSuccessful() || r.body() == null) return "";
            return r.body().string();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Throwable ignored) {
            return s;
        }
    }

    private static void deliver(Callback callback, Result res) {
        if (App.get() != null) App.post(() -> callback.onResult(res));
        else callback.onResult(res);
    }

    private static String translateZh(String word) {
        try {
            String url = String.format(TRANSLATE_API, URLEncoder.encode(word, "UTF-8"));
            String body = OkHttp.string(url);
            if (body == null || body.isEmpty()) return "";
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            if (!o.has("responseData") || !o.get("responseData").isJsonObject()) return "";
            return optString(o.getAsJsonObject("responseData"), "translatedText");
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 从 dictionaryapi.dev 单个词条 JSON 的 phonetics 数组中取第一个有效 https 发音地址（纯 Gson 逻辑，可离线单测）。 */
    public static String pickAudioUrl(JsonObject entryObj) {
        if (entryObj == null || !entryObj.has("phonetics") || !entryObj.get("phonetics").isJsonArray()) return "";
        for (JsonElement el : entryObj.getAsJsonArray("phonetics")) {
            if (!el.isJsonObject()) continue;
            String candidate = WordSpeechPolicy.normalizeAudioUrl(optString(el.getAsJsonObject(), "audio"));
            if (!candidate.isEmpty()) return candidate;
        }
        return "";
    }

    private static String optString(JsonObject o, String key) {
        if (o == null || !o.has(key)) return "";
        JsonElement el = o.get(key);
        if (el == null || el.isJsonNull()) return "";
        try {
            return el.getAsString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    static void clearCacheForTest() {
        CACHE.clear();
    }
}
