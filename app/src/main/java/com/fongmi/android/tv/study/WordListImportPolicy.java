package com.fongmi.android.tv.study;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 纯文本词表解析与编码识别（与网页 parseWordlistText / inferLevelTag / decodeSubtitleText 逐条对齐）：
 * 支持 CET6_edited.txt 的 `word [音标] 词性. 释义`、KyleBing 的 `word⇥词性. 释义`、序号前缀、
 * 组合词性、无方括号音标、同词多义合并；编码优先 BOM/UTF-8 严格校验，失败回退 GB18030 等。
 */
public final class WordListImportPolicy {

    public static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    public static final int SET_IMPORT_MAX = WordSetStore.SET_IMPORT_MAX;
    private static final Pattern TSV_MULTI_DELIM = Pattern.compile("¦|::");

    private static final Pattern HEADER_NOISE = Pattern.compile("^(?:\\d+[\\.\\)、]\\s*)");
    private static final Pattern TAB_WORD = Pattern.compile(
            "^([A-Za-z][A-Za-z'’\\-.]*(?:\\s+[A-Za-z][A-Za-z'’\\-.]+){0,3}?)(?:\\s+\\d+)?$");
    private static final Pattern PLAIN_WORD_BEFORE_MARK = Pattern.compile(
            "^([A-Za-z][A-Za-z'’\\-.]*(?:\\s+[A-Za-z][A-Za-z'’\\-.]+){0,3}?)\\s*(?:\\d+\\s*)?(?=\\[|/)");
    private static final Pattern PLAIN_WORD_FIRST = Pattern.compile(
            "^([A-Za-z][A-Za-z'’\\-.]*)\\s*(.*)$");
    private static final Pattern HEADER_LABEL = Pattern.compile("释义|meaning|phonetic|音标|翻译", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKET_PHONETIC = Pattern.compile("\\[([^\\[\\]]{1,60})\\]");
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fff]");
    private static final Pattern IPA_CHAR = Pattern.compile("[ˈˌəɪʊɛæʌɒɔɜɑːɡʃʒθðŋɚɝɐ]");
    private static final Pattern UNBRACKET_TOKEN = Pattern.compile("^([^\\s/]{1,48})(?:\\s+|/|\\s*$)");
    private static final Pattern LEADING_SLASH_SPACE = Pattern.compile("^/\\s*");
    private static final Pattern LEADING_SLASHES = Pattern.compile("^/+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private static final String WL_POS_ONE = "(?:adj|adv|interj|modal|abbr|art|aux|prep|conj|pron|num|int|vt|vi|n|v|a|pl)";
    private static final Pattern WL_POS_RE = Pattern.compile(
            "^((?:" + WL_POS_ONE + "\\s*[&/]\\s*)*" + WL_POS_ONE + ")\\.\\s*", Pattern.CASE_INSENSITIVE);

    private static final Map<String, String> WL_POS_MAP = new LinkedHashMap<>();

    static {
        WL_POS_MAP.put("n", "n.");
        WL_POS_MAP.put("v", "v.");
        WL_POS_MAP.put("vt", "v.");
        WL_POS_MAP.put("vi", "v.");
        WL_POS_MAP.put("adj", "adj.");
        WL_POS_MAP.put("adv", "adv.");
        WL_POS_MAP.put("a", "adj.");
        WL_POS_MAP.put("prep", "prep.");
        WL_POS_MAP.put("conj", "conj.");
        WL_POS_MAP.put("pron", "pron.");
        WL_POS_MAP.put("num", "num.");
        WL_POS_MAP.put("art", "art.");
        WL_POS_MAP.put("int", "interj.");
        WL_POS_MAP.put("interj", "interj.");
        WL_POS_MAP.put("aux", "aux. v.");
        WL_POS_MAP.put("modal", "modal v.");
        WL_POS_MAP.put("abbr", "abbr.");
        WL_POS_MAP.put("pl", "");
    }

    public static final class Decoded {
        public final String text;
        public final String encoding;

        Decoded(String text, String encoding) {
            this.text = text;
            this.encoding = encoding;
        }
    }

    public static final class Parsed {
        public final List<WordEntry> entries;
        public final int total;
        public final int merged;
        public final int skipped;

        Parsed(List<WordEntry> entries, int total, int merged, int skipped) {
            this.entries = entries;
            this.total = total;
            this.merged = merged;
            this.skipped = skipped;
        }
    }

    private WordListImportPolicy() {
    }

    /** 从输入流最多读取 MAX_FILE_BYTES+1 字节（超限由调用方拒绝）。 */
    public static byte[] readCapped(InputStream in) throws IOException {
        if (in == null) return new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(MAX_FILE_BYTES, 65536));
        byte[] buf = new byte[8192];
        int limit = MAX_FILE_BYTES + 1;
        int n;
        while (out.size() < limit && (n = in.read(buf, 0, Math.min(buf.length, limit - out.size()))) != -1) {
            if (n <= 0) break;
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    public static String decodeText(InputStream in) throws IOException {
        return decode(readCapped(in)).text;
    }

    private static String strictDecode(byte[] bytes, Charset charset) {
        try {
            CharsetDecoder dec = charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return dec.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException | RuntimeException e) {
            return null;
        }
    }

    /** 与网页 decodeSubtitleText 一致：BOM UTF-8 / UTF-16LE / BE → 无 BOM UTF-16 猜测 → UTF-8 严格 → GB18030 等。 */
    public static Decoded decode(byte[] raw) {
        byte[] bytes = raw == null ? new byte[0] : raw;
        int len = bytes.length;
        if (len >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            String t = new String(bytes, StandardCharsets.UTF_8);
            return new Decoded(stripBom(t), "UTF-8 (BOM)");
        }
        if (len >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            String t = new String(bytes, StandardCharsets.UTF_16LE);
            return new Decoded(stripBom(t), "UTF-16 LE");
        }
        if (len >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            String t = new String(bytes, StandardCharsets.UTF_16BE);
            return new Decoded(stripBom(t), "UTF-16 BE");
        }

        int evenZero = 0, oddZero = 0;
        int sample = Math.min(len, 2048);
        for (int i = 0; i < sample; i++) {
            if (bytes[i] == 0) {
                if (i % 2 == 0) evenZero++;
                else oddZero++;
            }
        }
        if (sample >= 8 && Math.max(evenZero, oddZero) > sample * 0.25) {
            Charset enc = oddZero > evenZero ? StandardCharsets.UTF_16LE : StandardCharsets.UTF_16BE;
            String t = strictDecode(bytes, enc);
            if (t != null) return new Decoded(stripBom(t), oddZero > evenZero ? "UTF-16 LE" : "UTF-16 BE");
        }

        String utf8 = strictDecode(bytes, StandardCharsets.UTF_8);
        if (utf8 != null) return new Decoded(stripBom(utf8), "UTF-8");

        String[][] fallbacks = {
                {"GB18030", "GB18030"}, {"GBK", "GBK"}, {"Big5", "Big5"},
                {"Shift_JIS", "Shift_JIS"}, {"windows-1252", "Windows-1252"}
        };
        for (String[] fb : fallbacks) {
            try {
                String t = strictDecode(bytes, Charset.forName(fb[0]));
                if (t != null) return new Decoded(t, fb[1]);
            } catch (Exception ignored) {
            }
        }
        return new Decoded(new String(bytes, StandardCharsets.UTF_8), "UTF-8");
    }

    private static String stripBom(String s) {
        return s != null && s.startsWith("\uFEFF") ? s.substring(1) : s;
    }


    /** 支持的全部导入分级 key（含自动识别与不分级）。 */
    public static final String[] LEVEL_TAGS = {
            "CET4", "CET6", "KAOYAN", "TOEFL", "IELTS", "GRE", "TEM4", "TEM8", "SAT", "GMAT", "HIGH", "JUNIOR", ""
    };

    /** 由文件名推断考试分级标签（与网页 inferLevelTag 一致，并扩展专四/专八/高中/初中）。 */
    public static String inferLevelTag(String fileName) {
        String n = fileName == null ? "" : fileName;
        if (Pattern.compile("cet[-_ ]?6|六级|6\\s*级", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "CET6";
        if (Pattern.compile("cet[-_ ]?4|四级|4\\s*级", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "CET4";
        if (Pattern.compile("kaoyan|考研", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "KAOYAN";
        if (Pattern.compile("toefl|托福", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "TOEFL";
        if (Pattern.compile("ielts|雅思", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "IELTS";
        if (Pattern.compile("(^|[^a-z])gre([^a-z]|$)", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "GRE";
        if (Pattern.compile("tem[-_ ]?4|专四|专业四级", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "TEM4";
        if (Pattern.compile("tem[-_ ]?8|专八|专业八级", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "TEM8";
        if (Pattern.compile("(^|[^a-z])sat([^a-z]|$)", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "SAT";
        if (Pattern.compile("(^|[^a-z])gmat([^a-z]|$)", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "GMAT";
        if (Pattern.compile("高中|高考|high[\\s_-]*school|senior", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "HIGH";
        if (Pattern.compile("初中|中考|junior", Pattern.CASE_INSENSITIVE).matcher(n).find()) return "JUNIOR";
        return "";
    }

    /** 默认新集名称：去扩展名、下划线转空格、截断 24 字。 */
    public static String baseNameFromFileName(String fileName, String fallback) {
        String base = fileName == null ? "" : fileName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        base = base.replaceAll("_+", " ").trim();
        if (base.length() > WordSetStore.SET_NAME_MAX) base = base.substring(0, WordSetStore.SET_NAME_MAX);
        return base.isEmpty() ? (fallback == null ? "导入词表" : fallback) : base;
    }

    private static boolean looksPhonetic(String tok) {
        return tok != null && !tok.isEmpty() && tok.length() <= 48 && IPA_CHAR.matcher(tok).find();
    }

    private static String cleanInlineSpaces(String s) {
        return s == null ? "" : SPACES.matcher(s).replaceAll(" ").trim();
    }

    /** 解析词表文本；同规范化小写词多行自动合并（补缺失音标/词性，释义用中文分号拼接）。 */
    public static Parsed parse(String text, String levelTag) {
        List<WordEntry> entries = new ArrayList<>();
        Map<String, Integer> index = new LinkedHashMap<>();
        String src = text == null ? "" : text;
        String[] lines = src.split("\\r\\n|\\n|\\r", -1);
        String tag = levelTag == null ? "" : levelTag.trim();
        String trimmed = src.trim();
        // KyleBing/english-vocabulary 等 JSON / JSONL 词表：整段数组、包装对象或每行一个对象
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            Parsed json = parseJsonText(trimmed, tag);
            if (json != null) return json;
        }
        int total = 0, merged = 0, skipped = 0;

        for (String rawLine : lines) {
            String line = (rawLine == null ? "" : rawLine).replace("\uFEFF", "").replace('\u00A0', ' ').trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#") || line.startsWith(";") || line.startsWith("//")) {
                skipped++;
                continue;
            }
            total++;
            if (entries.size() >= SET_IMPORT_MAX) break;

            String word = "";
            String rest = "";
            String kbPhonetic = "";
            String kbPos = "";
            String kbMeaning = "";
            boolean kbParsed = false;
            String[] rawCells = line.split("\\t", -1);
            List<String> cells = new ArrayList<>();
            for (int i = 0; i < rawCells.length; i++) {
                String c = rawCells[i].trim();
                if (i == 0 || !c.isEmpty()) cells.add(c);
            }
            if (cells.size() >= 2) {
                String head = HEADER_NOISE.matcher(cells.get(0)).replaceFirst("");
                Matcher wm = TAB_WORD.matcher(head);
                if (!wm.matches()) {
                    skipped++;
                    continue;
                }
                word = wm.group(1);
                String[] kb = kyleBingTsv(rawCells);
                if (kb != null) {
                    kbParsed = true;
                    kbPhonetic = kb[0];
                    kbPos = kb[1];
                    kbMeaning = kb[2];
                } else {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 1; i < cells.size(); i++) {
                        if (i > 1) sb.append(' ');
                        sb.append(cells.get(i));
                    }
                    rest = sb.toString();
                }
            } else {
                String s = HEADER_NOISE.matcher(line).replaceFirst("");
                Matcher hm = PLAIN_WORD_BEFORE_MARK.matcher(s);
                if (hm.find()) {
                    word = hm.group(1);
                    rest = s.substring(hm.end()).trim();
                } else {
                    Matcher fm = PLAIN_WORD_FIRST.matcher(s);
                    if (!fm.matches()) {
                        skipped++;
                        continue;
                    }
                    word = fm.group(1);
                    rest = fm.group(2).trim();
                }
            }

            word = cleanInlineSpaces(word.replace('’', '\''));
            String wl = word.toLowerCase(Locale.ROOT);
            if (wl.isEmpty() || wl.length() > 48) {
                skipped++;
                continue;
            }
            if ((wl.equals("word") || wl.equals("words")) && HEADER_LABEL.matcher(rest).find()) {
                skipped++;
                continue;
            }

            if (kbParsed) {
                int r = appendParsed(entries, index, word, kbPhonetic, kbPos, kbMeaning, tag);
                if (r == 1) merged++;
                else if (r == 2) skipped++;
                continue;
            }

            String phonetic = "";
            String body = rest;
            Matcher bm = BRACKET_PHONETIC.matcher(body);
            if (bm.find() && !CJK.matcher(bm.group(1)).find()) {
                phonetic = bm.group(1).trim();
                body = cleanInlineSpaces(body.substring(0, bm.start()) + " " + body.substring(bm.end()));
            } else if (!body.isEmpty()) {
                String b = LEADING_SLASH_SPACE.matcher(body).replaceFirst("");
                Matcher tm = UNBRACKET_TOKEN.matcher(b);
                if (tm.find() && looksPhonetic(tm.group(1))) {
                    phonetic = tm.group(1);
                    String after = b.substring(tm.end());
                    after = LEADING_SLASH_SPACE.matcher(after).replaceFirst("");
                    after = LEADING_SLASHES.matcher(after).replaceFirst("");
                    body = after.trim();
                }
            }

            String pos = "";
            String meaning = "";
            Matcher pm = WL_POS_RE.matcher(body);
            if (pm.find()) {
                List<String> mapped = new ArrayList<>();
                String[] parts = pm.group(1).split("[&/]");
                for (String part : parts) {
                    String k = part.trim().toLowerCase(Locale.ROOT);
                    String v = WL_POS_MAP.getOrDefault(k, "");
                    if (!v.isEmpty() && !mapped.contains(v)) mapped.add(v);
                }
                StringBuilder posSb = new StringBuilder();
                for (String v : mapped) {
                    if (posSb.length() > 0) posSb.append('/');
                    posSb.append(v);
                }
                pos = posSb.toString();
                meaning = body.substring(pm.end()).trim();
                if (meaning.isEmpty()) meaning = body;
            } else {
                meaning = LEADING_SLASH_SPACE.matcher(body).replaceFirst("").trim();
            }
            meaning = cleanInlineSpaces(meaning);

            int r = appendParsed(entries, index, word, phonetic, pos, meaning, tag);
            if (r == 1) merged++;
            else if (r == 2) skipped++;
        }
        return new Parsed(entries, total, merged, skipped);
    }

    /**
     * 追加一条解析结果（同词多行合并）：返回 0 新增 / 1 合并 / 2 跳过。
     * 供文本行、KyleBing TSV、JSON/JSONL 三条解析路径共用。
     */
    private static int appendParsed(List<WordEntry> entries, Map<String, Integer> index,
                                    String word, String phonetic, String pos, String meaning, String tag) {
        String cleanWord = cleanInlineSpaces(word == null ? "" : word.replace('’', '\''));
        String wl = cleanWord.toLowerCase(Locale.ROOT);
        if (wl.isEmpty() || wl.length() > 48 || entries.size() >= SET_IMPORT_MAX) return 2;
        String ph = phonetic == null ? "" : phonetic.trim();
        String p = pos == null ? "" : pos.trim();
        String m = cleanInlineSpaces(meaning == null ? "" : meaning);
        if ((wl.equals("word") || wl.equals("words")) && HEADER_LABEL.matcher(m).find()) return 2;
        Integer existing = index.get(wl);
        if (existing != null) {
            WordEntry ex = entries.get(existing);
            if ((ex.phonetic == null || ex.phonetic.isEmpty()) && !ph.isEmpty()) ex.phonetic = ph;
            if ((ex.pos == null || ex.pos.isEmpty()) && !p.isEmpty()) ex.pos = p;
            if (!m.isEmpty() && !m.equals(ex.meaning) && (ex.meaning == null || !ex.meaning.contains(m))) {
                ex.meaning = ex.meaning == null || ex.meaning.isEmpty() ? m : ex.meaning + "；" + m;
            }
            return 1;
        }
        List<String> tags = new ArrayList<>();
        if (tag != null && !tag.isEmpty()) tags.add(tag);
        WordEntry entry = new WordEntry(wl, ph, StudyData.normalizePos(p), m, tags, 0L, WordbookStore.STATUS_UNKNOWN);
        index.put(wl, entries.size());
        entries.add(entry);
        return 0;
    }

    /** 兼容 KyleBing/full_line_tsv：word [us uk] "词性::中文¦词性::中文" [短语...]；命中返回 {音标,词性,释义}，否则 null。 */
    private static String[] kyleBingTsv(String[] rawCells) {
        if (rawCells == null || rawCells.length < 2) return null;
        String[] cols = new String[rawCells.length];
        for (int i = 0; i < rawCells.length; i++) cols[i] = rawCells[i] == null ? "" : rawCells[i].trim();
        int transIdx = -1;
        String ph = "";
        if (TSV_MULTI_DELIM.matcher(cols[1]).find()) {
            transIdx = 1;
        } else if (cols.length >= 4 && TSV_MULTI_DELIM.matcher(cols[3]).find()) {
            transIdx = 3;
            ph = !cols[1].isEmpty() ? cols[1] : cols[2];
        }
        if (transIdx < 0) return null;
        String trans = cols[transIdx];
        if (trans.isEmpty()) return null;
        List<String> posList = new ArrayList<>();
        List<String> meanList = new ArrayList<>();
        for (String item : trans.split("\\u00A6", -1)) {
            String s = item.trim();
            if (s.isEmpty()) continue;
            String[] segs = s.split("::", -1);
            if (segs.length < 2) {
                String cn = unescapeCell(s);
                if (!cn.isEmpty()) meanList.add(cn);
                continue;
            }
            String mapped = mapPosKey(segs[0]);
            if (!mapped.isEmpty() && !posList.contains(mapped)) posList.add(mapped);
            String cn = unescapeCell(segs[1]);
            if (!cn.isEmpty() && !meanList.contains(cn)) meanList.add(cn);
        }
        if (CJK.matcher(ph).find()) ph = "";
        ph = ph.replace("/", "").trim();
        StringBuilder posSb = new StringBuilder();
        for (String v : posList) {
            if (posSb.length() > 0) posSb.append('/');
            posSb.append(v);
        }
        return new String[]{ph, posSb.toString(), String.join("；", meanList)};
    }

    private static String mapPosKey(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "";
        String k = s.toLowerCase(Locale.ROOT).replace(".", "");
        if (WL_POS_MAP.containsKey(k)) return WL_POS_MAP.get(k);
        return s.endsWith(".") ? s : s + ".";
    }

    private static String unescapeCell(String s) {
        if (s == null) return "";
        return s.replace("\\\\", "\u0000")
                .replace("\\n", " ").replace("\\t", " ")
                .replace("\u0000", "\\").trim();
    }

    /** JSON / JSONL 词表（KyleBing json 与 full_line_jsonl）：数组、{"word":...} 单条或 {"data":[...]} 包装。 */
    private static Parsed parseJsonText(String text, String tag) {
        List<JsonObject> objs = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(text);
            if (root != null && root.isJsonArray()) {
                JsonArray arr = root.getAsJsonArray();
                for (JsonElement el : arr) if (el != null && el.isJsonObject()) objs.add(el.getAsJsonObject());
            } else if (root != null && root.isJsonObject()) {
                JsonObject o = root.getAsJsonObject();
                if (o.has("word")) {
                    objs.add(o);
                } else {
                    for (String key : o.keySet()) {
                        JsonElement v = o.get(key);
                        if (v != null && v.isJsonArray()) {
                            for (JsonElement el : v.getAsJsonArray()) {
                                if (el != null && el.isJsonObject()) objs.add(el.getAsJsonObject());
                            }
                            if (!objs.isEmpty()) break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (objs.isEmpty()) {
            // JSONL：每行一个 JSON 对象
            for (String line : text.split("\\r\\n|\\n|\\r", -1)) {
                String l = line.trim();
                if (l.isEmpty()) continue;
                try {
                    JsonElement el = JsonParser.parseString(l);
                    if (el != null && el.isJsonObject()) objs.add(el.getAsJsonObject());
                } catch (Exception ignored) {
                }
            }
        }
        if (objs.isEmpty()) return null;
        List<WordEntry> entries = new ArrayList<>();
        Map<String, Integer> index = new LinkedHashMap<>();
        int total = 0, merged = 0, skipped = 0;
        for (JsonObject o : objs) {
            if (entries.size() >= SET_IMPORT_MAX) break;
            total++;
            String word = optStr(o, "word");
            if (word.isEmpty()) word = optStr(o, "name");
            String phonetic = firstNonEmpty(optStr(o, "us"),
                    firstNonEmpty(optStr(o, "uk"),
                            firstNonEmpty(optStr(o, "phonetic"), optStr(o, "ph"))));
            List<String> posList = new ArrayList<>();
            List<String> meanList = new ArrayList<>();
            JsonElement tr = o.get("translations");
            if (tr != null && tr.isJsonArray()) {
                for (JsonElement el : tr.getAsJsonArray()) {
                    if (el == null || el.isJsonNull()) continue;
                    String type = "";
                    String cn = "";
                    if (el.isJsonObject()) {
                        JsonObject t = el.getAsJsonObject();
                        type = optStr(t, "type");
                        cn = firstNonEmpty(optStr(t, "translation"),
                                firstNonEmpty(optStr(t, "meaning"), optStr(t, "cn")));
                    } else if (el.isJsonPrimitive()) {
                        cn = el.getAsString();
                    }
                    String mapped = mapPosKey(type);
                    if (!mapped.isEmpty() && !posList.contains(mapped)) posList.add(mapped);
                    cn = unescapeCell(cn);
                    if (!cn.isEmpty() && !meanList.contains(cn)) meanList.add(cn);
                }
            } else {
                String cn = firstNonEmpty(optStr(o, "translation"), optStr(o, "meaning"));
                if (!cn.isEmpty()) meanList.add(cn);
            }
            StringBuilder posSb = new StringBuilder();
            for (String v : posList) {
                if (posSb.length() > 0) posSb.append('/');
                posSb.append(v);
            }
            int r = appendParsed(entries, index, word, phonetic, posSb.toString(),
                    String.join("；", meanList), tag);
            if (r == 1) merged++;
            else if (r == 2) skipped++;
        }
        return new Parsed(entries, total, merged, skipped);
    }

    private static String optStr(JsonObject o, String key) {
        if (o == null || !o.has(key)) return "";
        try {
            JsonElement e = o.get(key);
            if (e == null || e.isJsonNull()) return "";
            return e.isJsonPrimitive() ? e.getAsString().trim() : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String firstNonEmpty(String a, String b) {
        return a != null && !a.isEmpty() ? a : (b == null ? "" : b);
    }
}
