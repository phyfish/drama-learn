package com.fongmi.android.tv.study;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 有道英汉词典（jsonapi_s）与 Google GTX 翻译响应的纯 Java 解析，可直接 JVM 单测。
 * 目标：把中文词性释义放到主释义位，音标单独取出，不把英英释义当主翻译。
 */
public final class WordCnDictParser {

    private static final Pattern POS_PREFIX = Pattern.compile(
            "^((?:(?:n|v|vt|vi|adj|adv|prep|conj|pron|num|art|int|interj|aux|modal|abbr|pl)\\s*[./&]\\s*)*"
                    + "(?:n|v|vt|vi|adj|adv|prep|conj|pron|num|art|int|interj|aux|modal|abbr|pl)\\.)\\s*",
            Pattern.CASE_INSENSITIVE);

    public static final class Entry {
        public final String pos;
        public final String meaning;

        public Entry(String pos, String meaning) {
            this.pos = pos;
            this.meaning = meaning;
        }
    }

    public static final class CnResult {
        public final String phonetic;
        public final List<Entry> entries;

        CnResult(String phonetic, List<Entry> entries) {
            this.phonetic = phonetic;
            this.entries = entries;
        }

        public boolean hasChinese() {
            for (Entry e : entries) {
                if (!e.meaning.isEmpty() && containsCjk(e.meaning)) return true;
            }
            return false;
        }
    }

    private WordCnDictParser() {
    }

    /** 解析有道 jsonapi_s 响应；无 ec 词条或空 trs 时返回空结果。 */
    public static CnResult parseYoudao(String body) {
        if (body == null || body.trim().isEmpty()) return new CnResult("", new ArrayList<>());
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            if (root == null || !root.has("ec") || !root.get("ec").isJsonObject()) {
                return new CnResult("", new ArrayList<>());
            }
            JsonObject ec = root.getAsJsonObject("ec");
            String phonetic = "";
            if (ec.has("word") && ec.get("word").isJsonArray()) {
                JsonArray words = ec.getAsJsonArray("word");
                if (words.size() > 0 && words.get(0).isJsonObject()) {
                    JsonObject w0 = words.get(0).getAsJsonObject();
                    phonetic = firstNonEmpty(optString(w0, "usphone"), optString(w0, "ukphone"));
                }
            }
            List<Entry> out = new ArrayList<>();
            if (ec.has("trs") && ec.get("trs").isJsonArray()) {
                collectTrs(ec.getAsJsonArray("trs"), out);
            }
            return new CnResult(phonetic, out);
        } catch (Throwable ignored) {
            return new CnResult("", new ArrayList<>());
        }
    }

    private static void collectTrs(JsonArray trs, List<Entry> out) {
        for (JsonElement el : trs) {
            if (el == null || !el.isJsonObject()) continue;
            JsonObject tr = el.getAsJsonObject();
            String explicitPos = "";
            if (tr.has("pos")) explicitPos = clean(optString(tr, "pos"));
            String inline = collectL(tr);
            if (!inline.isEmpty()) addEntry(out, explicitPos, inline);
            if (tr.has("tr") && tr.get("tr").isJsonArray()) {
                collectTrs(tr.getAsJsonArray("tr"), out);
            }
        }
    }

    private static String collectL(JsonObject obj) {
        StringBuilder sb = new StringBuilder();
        if (obj.has("l") && obj.get("l").isJsonObject()) {
            JsonObject l = obj.getAsJsonObject("l");
            if (l.has("i") && l.get("i").isJsonArray()) {
                for (JsonElement s : l.getAsJsonArray("i")) {
                    String text = clean(s.isJsonPrimitive() ? s.getAsString() : "");
                    if (text.isEmpty()) continue;
                    if (sb.length() > 0) sb.append("；");
                    sb.append(text);
                }
            }
        }
        return sb.toString();
    }

    private static void addEntry(List<Entry> out, String explicitPos, String rawMeaning) {
        String pos = clean(explicitPos);
        String meaning = clean(rawMeaning);
        if (pos.isEmpty()) {
            Matcher m = POS_PREFIX.matcher(meaning);
            if (m.find()) {
                pos = m.group(1).trim();
                meaning = clean(meaning.substring(m.end()));
            }
        }
        if (meaning.isEmpty()) return;
        if (!pos.isEmpty()) pos = pos.endsWith(".") ? pos : pos + ".";
        for (Entry e : out) {
            if (e.pos.equals(pos) && e.meaning.equals(meaning)) return;
        }
        out.add(new Entry(pos, meaning));
    }

    /** 解析 Google GTX `translate_a/single?dt=t` 的嵌套数组，取拼接后的译文。 */
    public static String parseGoogleGtx(String body) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            JsonElement root = JsonParser.parseString(body);
            if (root == null || !root.isJsonArray() || root.getAsJsonArray().size() == 0) return "";
            JsonArray first = root.getAsJsonArray().get(0).getAsJsonArray();
            if (!first.isJsonArray()) return "";
            StringBuilder sb = new StringBuilder();
            for (JsonElement seg : first) {
                if (!seg.isJsonArray() || seg.getAsJsonArray().size() == 0) continue;
                String text = clean(optStringArray(seg.getAsJsonArray(), 0));
                if (!text.isEmpty()) sb.append(text);
            }
            return sb.toString().trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** MyMemory 配额与结果严格校验，避免把警告文本或原词回显当翻译。 */
    public static String parseMyMemory(String body, String word) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            if (o == null) return "";
            int status = optInt(o, "responseStatus");
            if (status != 200) return "";
            if (Boolean.TRUE.equals(o.has("quotaFinished") && !o.get("quotaFinished").isJsonNull()
                    ? Boolean.valueOf(o.get("quotaFinished").getAsBoolean()) : Boolean.FALSE)) return "";
            String translated = "";
            if (o.has("responseData") && o.get("responseData").isJsonObject()) {
                translated = clean(optString(o.getAsJsonObject("responseData"), "translatedText"));
            }
            if (translated.isEmpty() || translated.toUpperCase(Locale.ROOT).contains("MYMEMORY WARNING")) return "";
            if (translated.equalsIgnoreCase(word)) return "";
            return translated;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean containsCjk(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x3400 && c <= 0x9FFF) || (c >= 0xF900 && c <= 0xFAFF)) return true;
        }
        return false;
    }

    private static String firstNonEmpty(String a, String b) {
        return a != null && !a.isEmpty() ? a : (b == null ? "" : b);
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\u00A0', ' ').trim();
    }

    private static String optString(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return "";
        try {
            return o.get(key).getAsString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String optStringArray(JsonArray arr, int i) {
        if (arr == null || i >= arr.size() || arr.get(i).isJsonNull()) return "";
        try {
            return arr.get(i).getAsString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static int optInt(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return -1;
        try {
            return o.get(key).getAsInt();
        } catch (Throwable ignored) {
            return -1;
        }
    }
}
