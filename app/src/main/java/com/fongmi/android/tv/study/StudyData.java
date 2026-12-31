package com.fongmi.android.tv.study;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 学习模块共享的离线词库数据：离线词典（含 ECDICT 精简内置词库）、考试分级词表、
 * 常用词表（校验原形成词）、不规则词形表，以及由离线词典释义反推的原形释义。
 *
 * <p>数据文件位于 {@code assets/study/}，由网页预览同步导出；{@code ecdict_core.tsv}
 * 由 {@code scripts/build_ecdict_core.py} 从 ECDICT 生成（MIT，见 ECDICT-LICENSE.txt）。
 */
public final class StudyData {

    private static final String TAG = "StudyData";
    private static final String DIR = "study/";

    public static final String LEVEL_NONE = "NONE";
    public static final String[] LEVEL_ORDER = {"CET6", "KAOYAN", "TOEFL", "IELTS", "GRE"};

    private static final Map<String, String> LEVEL_LABELS = new HashMap<>();

    static {
        LEVEL_LABELS.put("CET4", "四级");
        LEVEL_LABELS.put("CET6", "六级");
        LEVEL_LABELS.put("KAOYAN", "考研");
        LEVEL_LABELS.put("TOEFL", "托福");
        LEVEL_LABELS.put("IELTS", "雅思");
        LEVEL_LABELS.put("GRE", "GRE");
        LEVEL_LABELS.put("TEM4", "专四");
        LEVEL_LABELS.put("TEM8", "专八");
        LEVEL_LABELS.put("SAT", "SAT");
        LEVEL_LABELS.put("GMAT", "GMAT");
        LEVEL_LABELS.put("HIGH", "高中");
        LEVEL_LABELS.put("JUNIOR", "初中");
        LEVEL_LABELS.put(LEVEL_NONE, "未分级");
    }

    private static final Map<String, String> POS_ABBR = new HashMap<>();

    static {
        POS_ABBR.put("noun", "n.");
        POS_ABBR.put("verb", "v.");
        POS_ABBR.put("adjective", "adj.");
        POS_ABBR.put("adverb", "adv.");
        POS_ABBR.put("pronoun", "pron.");
        POS_ABBR.put("preposition", "prep.");
        POS_ABBR.put("conjunction", "conj.");
        POS_ABBR.put("interjection", "interj.");
        POS_ABBR.put("determiner", "det.");
        POS_ABBR.put("numeral", "num.");
        POS_ABBR.put("modal verb", "modal v.");
        POS_ABBR.put("phrase", "phr.");
        POS_ABBR.put("abbreviation", "abbr.");
        POS_ABBR.put("auxiliary verb", "aux. v.");
        POS_ABBR.put("article", "art.");
    }

    /** 离线词库 / 由释义反推原形时使用的词条信息。 */
    public static final class Entry {
        public final String phonetic;
        public final String pos;
        public final String meaning;
        public final List<String> tags;
        public final String from;

        public Entry(String phonetic, String pos, String meaning, List<String> tags, String from) {
            this.phonetic = phonetic == null ? "" : phonetic;
            this.pos = pos == null ? "" : pos;
            this.meaning = meaning == null ? "" : meaning;
            this.tags = tags == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(tags));
            this.from = from == null ? "" : from;
        }
    }

    /** ECDICT 精简内置词库词条（含考纲/词频元数据）。 */
    public static final class Ecdict {
        public final String word;
        public final String phonetic;
        /** 合并后的词性（如 "n./vt./vi."），无词性时为 ""。 */
        public final String pos;
        /** 多行中文释义（行间以 '\n' 分隔，行首保留词性/领域前缀）。 */
        public final String translation;
        /** 映射到应用分级词表（JUNIOR/HIGH/CET4/CET6/KAOYAN/TOEFL/IELTS/GRE）。 */
        public final List<String> tags;
        public final int bnc;
        public final int frq;
        public final int collins;
        public final boolean oxford;

        Ecdict(String word, String phonetic, String pos, String translation, List<String> tags,
               int bnc, int frq, int collins, boolean oxford) {
            this.word = word == null ? "" : word;
            this.phonetic = phonetic == null ? "" : phonetic;
            this.pos = pos == null ? "" : pos;
            this.translation = translation == null ? "" : translation;
            this.tags = tags == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(tags));
            this.bnc = Math.max(0, bnc);
            this.frq = Math.max(0, frq);
            this.collins = Math.max(0, collins);
            this.oxford = oxford;
        }

        /** 去掉每行行首词性前缀后的多行中文释义（用于生词本/训练等纯文本展示）。 */
        public String cleanMeaning() {
            StringBuilder sb = new StringBuilder();
            for (String raw : translation.split("\n")) {
                String line = raw.trim();
                if (line.isEmpty()) continue;
                Matcher m = ECDICT_POS_LINE.matcher(line);
                if (m.matches() && !m.group(2).isEmpty()) line = m.group(2).trim();
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
            return sb.toString();
        }

        public Entry toEntry() {
            return new Entry(phonetic, pos, cleanMeaning(), tags, "ecdict");
        }
    }

    /** 不规则词形（一个变式可对应多个原形，如 better → good / well）。 */
    public static final class Irregular {
        public final String base;
        public final String label;

        Irregular(String base, String label) {
            this.base = base;
            this.label = label;
        }
    }

    private static final Pattern NOTE_RE = Pattern.compile(
            "([A-Za-z][A-Za-z'\\-]*)\\s*(?:动词|的)?\\s*(过去分词|过去式|现在分词|第三人称单数|三单|复数|比较级|最高级)"
                    + "(?:\\s*[/、]\\s*(过去分词|过去式|现在分词|第三人称单数|三单|复数|比较级|最高级|分词))?");

    /** ECDICT 释义行行首的词性前缀（如 "n."、"vt."、"[经]" 不匹配）。 */
    private static final Pattern ECDICT_POS_LINE = Pattern.compile("^([A-Za-z]{1,5}\\.)\\s*(.+)$");

    private static volatile boolean loaded;
    private static volatile boolean ecdictLoaded;
    private static AssetManager pendingAssets;
    private static final Map<String, Entry> OFFLINE = new LinkedHashMap<>();
    private static final Map<String, Ecdict> ECDICT = new HashMap<>(32768);
    private static final Map<String, Set<String>> TAG_LISTS = new LinkedHashMap<>();
    private static final Set<String> TAG_WORDS = new HashSet<>();
    private static final Set<String> LEXICON = new HashSet<>();
    /** 通用词频表行号（1 起，越靠前越高频）；仅用于难度带与基础词折叠，不是考试频次。 */
    private static final Map<String, Integer> LEXICON_RANK = new HashMap<>();
    private static final Map<String, List<Irregular>> IRREGULAR = new HashMap<>();
    private static final Map<String, Entry> OFFLINE_BASE = new HashMap<>();

    private StudyData() {
    }

    /** 初始化（读取 assets/study/ 下基础数据；ECDICT 精简词库后台预加载、首次查词时同步兜底，避免拖慢启动）。 */
    public static void init(Context context) {
        if (loaded) return;
        synchronized (StudyData.class) {
            if (loaded) return;
            try {
                Context app = context.getApplicationContext();
                AssetManager assets = app.getAssets();
                try (InputStream a = assets.open(DIR + "offline_dict.tsv");
                     InputStream b = assets.open(DIR + "level_tags.tsv");
                     InputStream c = assets.open(DIR + "lexicon.txt");
                     InputStream d = assets.open(DIR + "lemma_irregular.tsv")) {
                    loadLegacyFrom(a, b, c, d);
                }
                pendingAssets = assets;
                ecdictLoaded = false;
                loaded = true;
                // 后台预加载内置词典：通常用户点第一个词前已完成；未完成时 ensureEcdict 会同步补做一次。
                Thread preload = new Thread(StudyData::ensureEcdict, "StudyDataEcdict");
                preload.setDaemon(true);
                preload.start();
            } catch (Exception e) {
                Log.w(TAG, "load study assets failed", e);
                loaded = true;
            }
        }
    }

    private static InputStream openOptional(AssetManager assets, String name) {
        try {
            return assets.open(name);
        } catch (IOException e) {
            return null;
        }
    }

    /** 供单元测试直接注入数据流（顺序：离线词典 / 分级词表 / 词表 / 不规则表；不含 ECDICT）。 */
    static synchronized void loadFrom(InputStream offlineIn, InputStream tagsIn, InputStream lexiconIn, InputStream irregularIn) {
        loadFrom(offlineIn, tagsIn, lexiconIn, irregularIn, null);
    }

    /** 5 参重载：额外注入 ECDICT 精简词库流（可为 null，行为与原 4 参一致）。 */
    static synchronized void loadFrom(InputStream offlineIn, InputStream tagsIn, InputStream lexiconIn,
                                      InputStream irregularIn, InputStream ecdictIn) {
        pendingAssets = null;
        ecdictLoaded = true;
        ECDICT.clear();
        loadLegacyFrom(offlineIn, tagsIn, lexiconIn, irregularIn);
        parseEcdict(ecdictIn);
    }

    /** 读取基础学习数据（不触碰 ECDICT 状态，供 init 与 loadFrom 共用）。 */
    private static void loadLegacyFrom(InputStream offlineIn, InputStream tagsIn, InputStream lexiconIn, InputStream irregularIn) {
        OFFLINE.clear();
        TAG_LISTS.clear();
        TAG_WORDS.clear();
        LEXICON.clear();
        LEXICON_RANK.clear();
        IRREGULAR.clear();
        OFFLINE_BASE.clear();
        loaded = true;
        try {
            for (String line : readLines(offlineIn)) {
                String[] p = line.split("\t", -1);
                if (p.length < 4 || p[0].isEmpty()) continue;
                OFFLINE.put(p[0], new Entry(p[1], p[2], p[3], null, p[0]));
            }
            for (String line : readLines(tagsIn)) {
                String[] p = line.split("\t", -1);
                if (p.length < 2 || p[0].isEmpty()) continue;
                for (String lv : p[1].trim().split(" ")) {
                    if (lv.isEmpty()) continue;
                    Set<String> set = TAG_LISTS.get(lv);
                    if (set == null) {
                        set = new HashSet<>();
                        TAG_LISTS.put(lv, set);
                    }
                    set.add(p[0]);
                    TAG_WORDS.add(p[0]);
                }
            }
            int lexiconLine = 0;
            for (String line : readLines(lexiconIn)) {
                String w = line.trim().toLowerCase(Locale.ROOT);
                lexiconLine++;
                if (!w.isEmpty()) {
                    LEXICON.add(w);
                    if (!LEXICON_RANK.containsKey(w)) LEXICON_RANK.put(w, lexiconLine);
                }
            }
            for (String line : readLines(irregularIn)) {
                String[] p = line.split("\t", -1);
                if (p.length < 3 || p[0].isEmpty()) continue;
                List<Irregular> list = IRREGULAR.get(p[0]);
                if (list == null) {
                    list = new ArrayList<>();
                    IRREGULAR.put(p[0], list);
                }
                list.add(new Irregular(p[1], p[2]));
            }
            buildOfflineBase();
        } catch (IOException e) {
            Log.w(TAG, "parse study data failed", e);
        }
    }

    /** 解析 ECDICT 精简词库流（直接流式读取，避免先收集整表行再解析的双份开销）；调用方保证互斥与状态标志。 */
    private static void parseEcdict(InputStream ecdictIn) {
        if (ecdictIn == null) return;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(ecdictIn, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) continue;
                String[] p = line.split("\t", -1);
                if (p.length < 9 || p[0].isEmpty()) continue;
                String w = p[0].toLowerCase(Locale.ROOT);
                List<String> tags = p[4].trim().isEmpty()
                        ? Collections.emptyList() : Arrays.asList(p[4].trim().split(" "));
                ECDICT.put(w, new Ecdict(w, p[1], p[2], p[3].replace("\\n", "\n"), tags,
                        parseIntSafe(p[5]), parseIntSafe(p[6]), parseIntSafe(p[7]), "1".equals(p[8].trim())));
            }
        } catch (IOException e) {
            Log.w(TAG, "parse ecdict failed", e);
        }
    }

    /** 确保 ECDICT 词库已加载（后台预加载未完成时在此同步补做一次）。 */
    private static void ensureEcdict() {
        if (ecdictLoaded) return;
        synchronized (StudyData.class) {
            if (ecdictLoaded) return;
            AssetManager assets = pendingAssets;
            pendingAssets = null;
            if (assets != null) parseEcdict(openOptional(assets, DIR + "ecdict_core.tsv"));
            ecdictLoaded = true;
        }
    }

    static boolean isReady() {
        return loaded;
    }

    static int offlineSize() {
        return OFFLINE.size();
    }

    static int ecdictSize() {
        ensureEcdict();
        return ECDICT.size();
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static List<String> readLines(InputStream in) throws IOException {
        List<String> lines = new ArrayList<>();
        if (in == null) return lines;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isEmpty()) lines.add(line);
            }
        }
        return lines;
    }

    /** 与网页 normalizeSearchText 一致：弯撇号转直撇号并转小写。 */
    public static String normalizeSearchText(String s) {
        if (s == null) return "";
        return s.replace('’', '\'').toLowerCase(Locale.ROOT).trim();
    }

    public static String normalizePos(String p) {
        String s = p == null ? "" : p.trim();
        if (s.isEmpty()) return "";
        String v = POS_ABBR.get(s.toLowerCase(Locale.ROOT));
        return v != null ? v : s;
    }

    public static String levelLabel(String t) {
        String v = LEVEL_LABELS.get(t);
        return v != null ? v : String.valueOf(t);
    }

    public static Entry offline(String word) {
        String w = normalizeSearchText(word);
        Entry legacy = OFFLINE.get(w);
        if (legacy != null) return legacy;
        ensureEcdict();
        Ecdict ec = ECDICT.get(w);
        return ec == null ? null : ec.toEntry();
    }

    /** ECDICT 精简内置词库词条；未收录返回 null。 */
    public static Ecdict ecdict(String word) {
        ensureEcdict();
        return ECDICT.get(normalizeSearchText(word));
    }

    /** 通用词频排名兜底：优先 ECDICT 当代语料库 frq，其次 BNC；未收录返回 0。 */
    public static int freqRank(String word) {
        ensureEcdict();
        Ecdict ec = ECDICT.get(normalizeSearchText(word));
        if (ec == null) return 0;
        return ec.frq > 0 ? ec.frq : ec.bnc;
    }

    public static Entry offlineBase(String word) {
        return OFFLINE_BASE.get(normalizeSearchText(word));
    }

    public static boolean inLexicon(String word) {
        return LEXICON.contains(word);
    }

    /** 通用词频表 rank（1 起，越小越高频）；未收录返回 0。仅表达常见度/难度，不是考试考频。 */
    public static int lexiconRank(String word) {
        Integer rank = LEXICON_RANK.get(normalizeSearchText(word));
        return rank == null ? 0 : rank;
    }

    public static boolean inTagWords(String word) {
        return TAG_WORDS.contains(word);
    }

    public static List<Irregular> irregular(String word) {
        List<Irregular> list = IRREGULAR.get(word);
        return list == null ? Collections.emptyList() : list;
    }

    public static boolean isNoS(String w) {
        return LemmaSets.NO_S.contains(w);
    }

    public static boolean isNoEd(String w) {
        return LemmaSets.NO_ED.contains(w);
    }

    public static boolean isNoIng(String w) {
        return LemmaSets.NO_ING.contains(w);
    }

    public static boolean isRuleLock(String w) {
        return LemmaSets.RULE_LOCK.contains(w);
    }

    public static boolean isCommonAdj(String w) {
        return LemmaSets.COMMON_ADJ.contains(w);
    }

    /** 考试分级标志：ECDICT 考纲标签优先，其次六级 / 考研 / 托福 / 雅思 / GRE 词表，离线词库内兜底四级，否则未分级。 */
    public static List<String> tagsFor(String word) {
        String w = normalizeSearchText(word);
        ensureEcdict();
        Ecdict ec = ECDICT.get(w);
        if (ec != null && !ec.tags.isEmpty()) return new ArrayList<>(ec.tags);
        return legacyTagsFor(w);
    }

    private static List<String> legacyTagsFor(String w) {
        List<String> tags = new ArrayList<>();
        for (String lv : LEVEL_ORDER) {
            Set<String> set = TAG_LISTS.get(lv);
            if (set != null && set.contains(w)) tags.add(lv);
        }
        if (tags.isEmpty()) tags.add(OFFLINE.containsKey(w) ? "CET4" : LEVEL_NONE);
        return tags;
    }

    public static String posForWord(String word) {
        Entry e = offline(word);
        return e != null ? normalizePos(e.pos) : "";
    }

    /** 由离线词典释义反推原形释义：如「break 过去式：打破；破产的」→ break 释义「打破；破产的」。 */
    private static void buildOfflineBase() {
        for (Map.Entry<String, Entry> en : OFFLINE.entrySet()) {
            String form = en.getKey();
            Entry entry = en.getValue();
            String meaning = entry.meaning;
            if (meaning.isEmpty()) continue;
            Matcher m = NOTE_RE.matcher(meaning);
            while (m.find()) {
                String base = m.group(1).toLowerCase(Locale.ROOT);
                if (base.equals(form)) continue;
                String before = meaning.substring(0, m.start());
                String after = meaning.substring(m.end());
                int closeIdx = indexOfAny(after, "）)");
                int openParen = Math.max(before.lastIndexOf('（'), before.lastIndexOf('('));
                int colonIdx = indexOfAny(after, "：:");
                String gloss;
                if (colonIdx >= 0 && (closeIdx < 0 || colonIdx < closeIdx)) {
                    gloss = after.substring(colonIdx + 1).replaceFirst("^[（(][^）)]*[）)]\\s*", "").trim();
                } else if (openParen >= 0 && closeIdx >= 0) {
                    gloss = trimPunct(before.substring(0, openParen) + after.substring(closeIdx + 1));
                } else {
                    gloss = trimPunct(meaning.replaceFirst(Pattern.quote(m.group(0)), ""));
                }
                if (gloss.isEmpty()) continue;
                Entry rec = new Entry(entry.phonetic, normalizePos(entry.pos), gloss, legacyTagsFor(form), form);
                Entry old = OFFLINE_BASE.get(base);
                if (old == null || gloss.length() < old.meaning.length()) OFFLINE_BASE.put(base, rec);
            }
        }
    }

    private static int indexOfAny(String s, String chars) {
        for (int i = 0; i < s.length(); i++) {
            if (chars.indexOf(s.charAt(i)) >= 0) return i;
        }
        return -1;
    }

    private static String trimPunct(String s) {
        return s.replaceAll("^[；;，,、\\s]+|[；;，,、\\s]+$", "").trim();
    }
}
