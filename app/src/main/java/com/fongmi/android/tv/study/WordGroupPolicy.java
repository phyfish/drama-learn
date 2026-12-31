package com.fongmi.android.tv.study;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 生词本 / 单词集「分组折叠」纯策略（与网页预览 groupWordbookByPos / ByFamily / ByMeaning 逐条对齐）：
 * 词性分组（15 个固定顺序 + 其他词性）、派生词同词根词族分组、同意思分组（本地中文释义词元 + 精选近义词 + Datamuse 缓存同义词合并），
 * 以及分组展开/收起、大组每次多展开 300 条的规则。纯 Java 不依赖 android.*，可在 JVM 单测。
 */
public final class WordGroupPolicy {

    public static final String SORT_FAMILY = "family";
    public static final String SORT_MEANING = "meaning";

    public static final int GROUP_PAGE = 200;
    public static final int GROUP_PAGE_STEP = 300;
    public static final int SYN_GROUP_MAX = 16;

    public static final int KIND_POS = 0;
    public static final int KIND_FAMILY = 1;
    public static final int KIND_MEANING = 2;
    public static final int KIND_POS_OTHER = 3;
    public static final int KIND_FAMILY_OTHER = 4;
    public static final int KIND_MEANING_OTHER = 5;

    public static final String[] POS_GROUP_KEYS = {
            "n.", "v.", "adj.", "adv.", "pron.", "num.", "det.", "prep.", "conj.", "art.",
            "interj.", "modal v.", "aux. v.", "phr.", "abbr."
    };
    public static final String[] POS_GROUP_ZH = {
            "名词", "动词", "形容词", "副词", "代词", "数词", "限定词", "介词", "连词", "冠词",
            "感叹词", "情态动词", "助动词", "短语", "缩写"
    };

    /** 内置精选近义词组（与网页 WB_SYNONYM_SETS 一致，首命中优先）。 */
    public static final String[] CURATED_LABELS = {
            "港口 / 码头", "证据 / 证明", "货物 / 货运", "档案 / 记录", "船 / 船只", "夜晚 / 晚上", "人 / 人们",
            "看 / 观看", "说 / 讲述", "想 / 认为", "朋友 / 伙伴", "安全 / 安保", "开始 / 启程", "错误 / 不对",
            "相同 / 同样", "安静 / 平静", "隐藏 / 躲藏", "制作 / 做", "找到 / 发现", "离开 / 出发", "保持 / 停留",
            "需要 / 需求", "消失 / 不见", "时间 / 时刻", "结束 / 完成", "支付 / 付款", "工资 / 薪水", "购买 / 买"
    };

    private static final String[][] CURATED_WORDS = {
            {"harbor", "harbour", "port", "dock", "pier", "wharf", "quay", "jetty", "dockyard"},
            {"evidence", "proof", "prove", "verify", "confirm", "demonstrate", "testify"},
            {"cargo", "freight", "goods", "shipment", "load"},
            {"archive", "record", "log", "file", "document"},
            {"boat", "ship", "vessel", "ferry", "yacht", "craft"},
            {"night", "evening", "midnight", "tonight", "nighttime"},
            {"person", "people", "human", "individual", "someone", "somebody"},
            {"look", "see", "watch", "view", "observe"},
            {"say", "tell", "talk", "speak", "mention"},
            {"think", "believe", "consider", "suppose", "reckon"},
            {"friend", "companion", "buddy", "pal"},
            {"security", "safety", "safe", "guard"},
            {"start", "begin", "commence", "launch"},
            {"wrong", "mistake", "error", "incorrect", "false"},
            {"same", "identical", "equal", "alike"},
            {"quiet", "silent", "calm", "peaceful"},
            {"hide", "conceal"},
            {"make", "create", "produce"},
            {"find", "discover", "locate", "spot"},
            {"leave", "depart", "go"},
            {"keep", "stay", "maintain", "remain"},
            {"need", "require", "demand"},
            {"disappear", "vanish"},
            {"time", "moment", "instant"},
            {"finish", "complete", "end", "done"},
            {"pay", "payment"},
            {"salary", "wage", "income"},
            {"buy", "purchase"}
    };

    private static final Map<String, Integer> CURATED_INDEX = new HashMap<>();

    static {
        for (int i = 0; i < CURATED_WORDS.length; i++) {
            for (String w : CURATED_WORDS[i]) {
                if (!CURATED_INDEX.containsKey(w)) CURATED_INDEX.put(w, i);
            }
        }
    }

    private static final Map<String, String> WB_IRREGULAR = new HashMap<>();

    static {
        String[][] pairs = {
                {"am", "be"}, {"is", "be"}, {"are", "be"}, {"was", "be"}, {"were", "be"}, {"been", "be"}, {"being", "be"},
                {"does", "do"}, {"did", "do"}, {"done", "do"}, {"doing", "do"},
                {"has", "have"}, {"had", "have"}, {"having", "have"},
                {"goes", "go"}, {"went", "go"}, {"gone", "go"}, {"going", "go"},
                {"made", "make"}, {"found", "find"}, {"heard", "hear"}, {"said", "say"}, {"told", "tell"},
                {"came", "come"}, {"broke", "break"}, {"broken", "break"},
                {"wrote", "write"}, {"written", "write"}, {"rewrote", "write"}, {"rewritten", "write"},
                {"left", "leave"}, {"meant", "mean"}, {"stuck", "stick"}, {"rose", "rise"}, {"risen", "rise"},
                {"got", "get"}, {"gotten", "get"}, {"kept", "keep"}, {"knew", "know"}, {"known", "know"},
                {"thought", "think"}, {"took", "take"}, {"taken", "take"}, {"gave", "give"}, {"given", "give"},
                {"saw", "see"}, {"seen", "see"}, {"spoke", "speak"}, {"spoken", "speak"},
                {"brought", "bring"}, {"bought", "buy"}, {"caught", "catch"}, {"ran", "run"},
                {"held", "hold"}, {"stood", "stand"}, {"understood", "understand"}, {"felt", "feel"},
                {"met", "meet"}, {"led", "lead"}, {"lost", "lose"}, {"paid", "pay"}, {"sent", "send"},
                {"built", "build"}, {"sat", "sit"}, {"won", "win"}, {"slept", "sleep"}, {"taught", "teach"},
                {"chose", "choose"}, {"chosen", "choose"}, {"hid", "hide"}, {"hidden", "hide"},
                {"ate", "eat"}, {"eaten", "eat"}, {"fell", "fall"}, {"fallen", "fall"},
                {"drove", "drive"}, {"driven", "drive"}, {"swam", "swim"}, {"swum", "swim"},
                {"sang", "sing"}, {"sung", "sing"}, {"drank", "drink"}, {"drunk", "drink"},
                {"began", "begin"}, {"begun", "begin"}, {"drew", "draw"}, {"drawn", "draw"},
                {"grew", "grow"}, {"grown", "grow"}, {"flew", "fly"}, {"flown", "fly"},
                {"better", "good"}, {"best", "good"}, {"worse", "bad"}, {"worst", "bad"}
        };
        for (String[] p : pairs) WB_IRREGULAR.put(p[0], p[1]);
    }

    private static final Set<String> WB_CONTRACTIONS = setOf(
            "it's", "that's", "there's", "let's", "what's", "who's", "he's", "she's", "here's", "where's", "how's",
            "i'm", "i'll", "i've", "i'd", "you're", "you'll", "you've", "you'd", "we're", "we'll", "we've", "we'd",
            "they're", "they'll", "they've", "they'd", "don't", "doesn't", "didn't", "isn't", "aren't", "wasn't", "weren't",
            "hasn't", "haven't", "hadn't", "can't", "couldn't", "won't", "wouldn't", "shouldn't", "mustn't", "needn't", "ain't");
    private static final Set<String> WB_S_EXCEPTIONS = setOf(
            "always", "perhaps", "across", "series", "species", "news", "movies", "cookies", "ties", "pies", "lies", "dies");
    private static final Set<String> WB_ED_EXCEPTIONS = setOf(
            "need", "feed", "speed", "seed", "bed", "red", "shed", "hundred", "indeed", "ahead", "instead", "sacred", "naked", "wicked");
    private static final Set<String> WB_ING_EXCEPTIONS = setOf(
            "something", "nothing", "anything", "everything", "king", "ring", "bring", "spring", "string", "thing",
            "during", "morning", "evening", "ceiling", "darling", "sibling", "wedding");
    private static final Set<String> WB_LY_EXCEPTIONS = setOf(
            "only", "early", "family", "daily", "reply", "apply", "supply", "ally", "fly", "ugly", "silly", "belly",
            "jelly", "rally", "tally", "bully", "holy", "july");

    private static final Set<String> SYN_GENERIC = setOf(("be do make get give take have go come put set hold keep bring call turn use see look say tell work play run move " +
            "lead show feel find think know want need help try ask leave start begin end stop open close pay buy sell hand head back part side " +
            "place way time thing person people man woman good bad big small new old long short high low right left more less best better well " +
            "true real clear free full hard easy strong great large little own same other some any all one two first last next").split(" "));

    private static final Set<String> WB_MEANING_STOP = setOf(("一个 每一 这个 那个 这些 那些 某个 任何 全部 所有 没有 不是 可以 能够 用于 用来 表示 等等 以及 " +
            "或者 但是 因为 所以 还是 已经 正在 将要 打算 可能 应该 必须 一定 非常 十分 比较 一些 一点 一起 一直 有时 有时候 " +
            "然后 接着 于是 如果 即使 虽然 不过 并且 而且 否则 为了 关于 对于 按照 根据 通过 作为 成为 变得 使得 进行 起来 下来 出来 过来 回去 回来").split(" "));

    private static final Pattern ALPHA_LOWER = Pattern.compile("^[a-z]+$");
    private static final Pattern POSSESSIVE = Pattern.compile("'s$");
    private static final Pattern ALNUM_APOS = Pattern.compile("^[a-z']+$");
    private static final Pattern NON_VOWEL_I_END = Pattern.compile("[^aeiou]i$");
    private static final Pattern SUFFIX_IES = Pattern.compile("ies$");
    private static final Pattern SUFFIX_ES_SPEC = Pattern.compile("(ch|sh|x|z|o)es$");
    private static final Pattern SUFFIX_SSES = Pattern.compile("sses$");
    private static final Pattern SUFFIX_SS_US_IS = Pattern.compile("(ss|us|is)$");
    private static final Pattern SUFFIX_ED = Pattern.compile("ed$");
    private static final Pattern SUFFIX_IED = Pattern.compile("ied$");
    private static final Pattern SUFFIX_ING = Pattern.compile("ing$");
    private static final Pattern SUFFIX_LY = Pattern.compile("ly$");
    private static final Pattern ADJ_ADV = Pattern.compile("(adj|adv)");
    private static final Pattern SUFFIX_ER = Pattern.compile("er$");
    private static final Pattern SUFFIX_EST = Pattern.compile("est$");
    private static final Pattern SUFFIX_NESS = Pattern.compile("ness$");
    private static final Pattern SUFFIX_LESS = Pattern.compile("less$");
    private static final Pattern SUFFIX_MENT = Pattern.compile("ment$");
    private static final Pattern SUFFIX_ATION = Pattern.compile("ation$");
    private static final Pattern SUFFIX_TION_SION = Pattern.compile("(tion|sion)$");
    private static final Pattern SUFFIX_ITY = Pattern.compile("ity$");
    private static final Pattern SUFFIX_TY = Pattern.compile("ty$");
    private static final Pattern SUFFIX_FUL = Pattern.compile("ful$");
    private static final Pattern SUFFIX_ABLE_IBLE = Pattern.compile("(able|ible)$");
    private static final Pattern SUFFIX_IVE_OUS = Pattern.compile("(ive|ous)$");
    private static final Pattern SUFFIX_AL = Pattern.compile("al$");
    private static final Pattern SUFFIX_SHIP = Pattern.compile("ship$");
    private static final Pattern SUFFIX_IST = Pattern.compile("ist$");
    private static final Pattern SUFFIX_IZE_ISE = Pattern.compile("(ize|ise)$");

    private static final Pattern MEANING_PAREN = Pattern.compile("[（(][^）)]*[）)]");
    private static final Pattern MEANING_DOTS = Pattern.compile("……");
    private static final Pattern MEANING_EN = Pattern.compile("[A-Za-z][A-Za-z\\s'’\\-]*");
    private static final Pattern MEANING_SPLIT = Pattern.compile("[；;，,、/：:|\\s]+");
    private static final Pattern MEANING_TAIL_DE = Pattern.compile("(?:的|地)$");
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fff]");
    private static final Pattern DIGITS = Pattern.compile("^[0-9]+$");
    private static final Pattern MEANING_META = Pattern.compile("过去式|现在分词|过去分词|第三人称|第一人称|第二人称|复数|单数|缩写|所有格|原形|分词|动词|名词|形容词|副词|代词|介词|连词|冠词|感叹词|数词|限定词|助动词|情态动词|字母|人名|姓氏|女子名|男子名");

    private WordGroupPolicy() {
    }

    private static Set<String> setOf(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }

    public static boolean isGroupSort(String sort) {
        return WordbookStore.SORT_POS.equals(sort) || SORT_FAMILY.equals(sort) || SORT_MEANING.equals(sort);
    }

    public static boolean isValidBookSort(String sort) {
        return WordbookStore.SORT_ALPHA.equals(sort) || WordbookStore.SORT_TIME_DESC.equals(sort)
                || WordbookStore.SORT_TIME_ASC.equals(sort) || isGroupSort(sort);
    }

    public static final class Group {
        public final int kind;
        public final int posIndex;
        public final String posKey;
        public final String title;
        public final List<WordEntry> items;

        Group(int kind, int posIndex, String posKey, String title, List<WordEntry> items) {
            this.kind = kind;
            this.posIndex = posIndex;
            this.posKey = posKey == null ? "" : posKey;
            this.title = title == null ? "" : title;
            this.items = items;
        }

        /** 复制分组并替换组内词条（搜索过滤时用过滤后词条、保留过滤前 total 在 UI 层）。 */
        public Group withItems(List<WordEntry> newItems) {
            return new Group(kind, posIndex, posKey, title, new ArrayList<>(newItems));
        }

        /** 纯文本标签（与网页 label 一致，用作分组状态 key 的一部分）。 */
        public String label() {
            switch (kind) {
                case KIND_POS:
                    return title + "（" + posKey + "）";
                case KIND_POS_OTHER:
                    return title.isEmpty() ? "其他词性" : "其他词性（" + title + "）";
                case KIND_FAMILY:
                    return "派生词 · " + title;
                case KIND_FAMILY_OTHER:
                    return "其他单词（无派生关系）";
                case KIND_MEANING:
                    return "同意思 · " + title;
                case KIND_MEANING_OTHER:
                    return "其他单词（无同义归类）";
                default:
                    return title;
            }
        }
    }

    private static Comparator<WordEntry> alphaCmp() {
        return (a, b) -> {
            String wa = a.word == null ? "" : a.word;
            String wb = b.word == null ? "" : b.word;
            int c = wa.compareToIgnoreCase(wb);
            return c != 0 ? c : wa.compareTo(wb);
        };
    }

    private static Collator zhCollator() {
        return Collator.getInstance(Locale.CHINA);
    }

    /** 词性分组信息（pos 为空时回退离线词库词性；取第一个 '/' 前词性规范化）。 */
    public static Group posGroupOf(WordEntry it) {
        String pos = it.pos != null && !it.pos.isEmpty() ? it.pos : StudyData.posForWord(it.word);
        String raw = pos == null ? "" : pos.trim();
        int slash = raw.indexOf('/');
        String first = (slash >= 0 ? raw.substring(0, slash) : raw).trim();
        String key = StudyData.normalizePos(first);
        if (key.isEmpty()) key = first;
        for (int i = 0; i < POS_GROUP_KEYS.length; i++) {
            if (POS_GROUP_KEYS[i].equals(key)) {
                return new Group(KIND_POS, i, POS_GROUP_KEYS[i], POS_GROUP_ZH[i], new ArrayList<>());
            }
        }
        return new Group(KIND_POS_OTHER, -1, key, raw, new ArrayList<>());
    }

    public static List<Group> buildGroups(List<WordEntry> items, String sort, WordSynonymStore synStore) {
        if (WordbookStore.SORT_POS.equals(sort)) return groupByPos(items);
        if (SORT_FAMILY.equals(sort)) return groupByFamily(items);
        if (SORT_MEANING.equals(sort)) return groupByMeaning(items, synStore);
        return new ArrayList<>();
    }

    // ---------- 词性分组 ----------

    private static List<Group> groupByPos(List<WordEntry> items) {
        List<Group> list = new ArrayList<>();
        Map<String, Group> byKey = new LinkedHashMap<>();
        for (WordEntry e : items) {
            Group g = posGroupOf(e);
            Group acc = byKey.get(g.label());
            if (acc == null) {
                acc = g;
                byKey.put(g.label(), g);
                list.add(g);
            }
            acc.items.add(e);
        }
        list.sort((a, b) -> {
            int oa = a.kind == KIND_POS ? a.posIndex : 999;
            int ob = b.kind == KIND_POS ? b.posIndex : 999;
            if (oa != ob) return Integer.compare(oa, ob);
            return zhCollator().compare(a.label(), b.label());
        });
        for (Group g : list) g.items.sort(alphaCmp());
        return list;
    }

    // ---------- 派生词（同词根词族） ----------

    public static final class FamilyInfo {
        public final boolean derived;
        public final String stem;
        public final String norm;
        public final String kindLabel;

        FamilyInfo(boolean derived, String stem, String norm, String kindLabel) {
            this.derived = derived;
            this.stem = stem;
            this.norm = norm;
            this.kindLabel = kindLabel;
        }
    }

    private static final class StemHit {
        final String stem;
        final String kind;

        StemHit(String stem, String kind) {
            this.stem = stem;
            this.kind = kind;
        }
    }

    private static String fixStemI(String stem) {
        return stem.length() >= 3 && NON_VOWEL_I_END.matcher(stem).find()
                ? stem.substring(0, stem.length() - 1) + "y" : stem;
    }

    private static String stripDoubled(String stem) {
        if (stem.length() >= 3) {
            char last = stem.charAt(stem.length() - 1);
            if (last == stem.charAt(stem.length() - 2) && "aeioulszf".indexOf(last) < 0) {
                return stem.substring(0, stem.length() - 1);
            }
        }
        return stem;
    }

    private static String wbStemKey(String stem) {
        String s = stem == null ? "" : stem;
        return s.length() >= 3 && s.endsWith("e") ? s.substring(0, s.length() - 1) : s;
    }

    private static StemHit applyOneSuffix(String w, String pos, boolean allowCompare) {
        if (w.length() >= 4 && !WB_S_EXCEPTIONS.contains(w) && !SUFFIX_SS_US_IS.matcher(w).find()) {
            if (w.length() >= 5 && SUFFIX_IES.matcher(w).find()) return new StemHit(w.substring(0, w.length() - 3) + "y", "复数/三单");
            if (SUFFIX_ES_SPEC.matcher(w).find() || SUFFIX_SSES.matcher(w).find()) return new StemHit(w.substring(0, w.length() - 2), "复数/三单");
            if (w.endsWith("s")) return new StemHit(w.substring(0, w.length() - 1), "复数/三单");
        }
        if (w.length() >= 4 && !WB_ED_EXCEPTIONS.contains(w) && SUFFIX_ED.matcher(w).find()) {
            if (w.length() >= 5 && SUFFIX_IED.matcher(w).find()) return new StemHit(w.substring(0, w.length() - 3) + "y", "过去式/分词");
            return new StemHit(fixStemI(stripDoubled(w.substring(0, w.length() - 2))), "过去式/分词");
        }
        if (w.length() >= 5 && !WB_ING_EXCEPTIONS.contains(w) && SUFFIX_ING.matcher(w).find()) {
            String stem = fixStemI(stripDoubled(w.substring(0, w.length() - 3)));
            if (stem.length() >= 2) return new StemHit(stem, "现在分词");
        }
        if (w.length() >= 5 && !WB_LY_EXCEPTIONS.contains(w) && SUFFIX_LY.matcher(w).find()) {
            String stem = fixStemI(w.substring(0, w.length() - 2));
            if (stem.length() >= 3) return new StemHit(stem, "副词");
        }
        if (allowCompare && ADJ_ADV.matcher(pos == null ? "" : pos).find() && w.length() >= 5) {
            if (SUFFIX_ER.matcher(w).find()) {
                String stem = fixStemI(stripDoubled(w.substring(0, w.length() - 2)));
                if (stem.length() >= 3) return new StemHit(stem, "比较级");
            }
            if (w.length() >= 6 && SUFFIX_EST.matcher(w).find()) {
                String stem = fixStemI(stripDoubled(w.substring(0, w.length() - 3)));
                if (stem.length() >= 3) return new StemHit(stem, "最高级");
            }
        }
        if (w.length() >= 6 && !w.equals("witness") && SUFFIX_NESS.matcher(w).find()) {
            String s = fixStemI(w.substring(0, w.length() - 4));
            if (s.length() >= 3) return new StemHit(s, "名词");
        }
        if (w.length() >= 6 && SUFFIX_MENT.matcher(w).find()) {
            String s = w.substring(0, w.length() - 4);
            if (s.length() >= 3) return new StemHit(s, "名词");
        }
        if (w.length() >= 7 && SUFFIX_ATION.matcher(w).find()) {
            String s = w.substring(0, w.length() - 5);
            if (s.length() >= 3) return new StemHit(s, "名词");
        }
        if (w.length() >= 6 && SUFFIX_TION_SION.matcher(w).find()) {
            String s = w.substring(0, w.length() - 4);
            if (s.length() >= 3) return new StemHit(s, "名词");
        }
        if (w.length() >= 5 && SUFFIX_ITY.matcher(w).find()) {
            String s = w.substring(0, w.length() - 3);
            if (s.length() >= 3) return new StemHit(s, "名词");
        }
        if (w.length() >= 5 && SUFFIX_TY.matcher(w).find()) {
            String s = w.substring(0, w.length() - 2);
            if (s.length() >= 3) return new StemHit(s, "名词");
        }
        if (w.length() >= 5 && SUFFIX_FUL.matcher(w).find()) {
            String s = w.substring(0, w.length() - 3);
            if (s.length() >= 3) return new StemHit(s, "形容词");
        }
        if (w.length() >= 6 && SUFFIX_LESS.matcher(w).find()) {
            String s = w.substring(0, w.length() - 4);
            if (s.length() >= 3) return new StemHit(s, "形容词");
        }
        if (w.length() >= 6 && SUFFIX_ABLE_IBLE.matcher(w).find()) {
            String s = w.substring(0, w.length() - 4);
            if (s.length() >= 3) return new StemHit(s, "形容词");
        }
        if (w.length() >= 5 && SUFFIX_IVE_OUS.matcher(w).find()) {
            String s = w.substring(0, w.length() - 3);
            if (s.length() >= 3) return new StemHit(s, "形容词");
        }
        if (w.length() >= 6 && SUFFIX_AL.matcher(w).find()) {
            String s = w.substring(0, w.length() - 2);
            if (s.length() >= 3) return new StemHit(s, "形容词");
        }
        if (w.length() >= 8 && SUFFIX_SHIP.matcher(w).find()) {
            String s = w.substring(0, w.length() - 4);
            if (s.length() >= 3) return new StemHit(s, "名词");
        }
        if (w.length() >= 5 && SUFFIX_IST.matcher(w).find()) {
            String s = w.substring(0, w.length() - 3);
            if (s.length() >= 3) return new StemHit(s, "名词");
        }
        if (w.length() >= 5 && SUFFIX_IZE_ISE.matcher(w).find()) {
            String s = w.substring(0, w.length() - 3);
            if (s.length() >= 3) return new StemHit(s, "动词");
        }
        return null;
    }

    public static FamilyInfo analyzeFamily(String word, String pos) {
        String w = (word == null ? "" : word).toLowerCase(Locale.ROOT).replace('’', '\'').trim();
        if (w.isEmpty()) return new FamilyInfo(false, "", "", "");
        String irreg = WB_IRREGULAR.get(w);
        if (irreg != null) return new FamilyInfo(true, irreg, wbStemKey(irreg), "不规则变化");
        if (WB_CONTRACTIONS.contains(w)) return new FamilyInfo(false, w, wbStemKey(w), "");
        if (POSSESSIVE.matcher(w).find() && w.length() >= 4 && ALNUM_APOS.matcher(w).matches()) {
            String base = w.substring(0, w.length() - 2);
            return new FamilyInfo(true, base, wbStemKey(base), "所有格");
        }
        if (!ALPHA_LOWER.matcher(w).matches()) return new FamilyInfo(false, w, wbStemKey(w), "");
        StemHit hit = applyOneSuffix(w, pos, true);
        if (hit == null) return new FamilyInfo(false, w, wbStemKey(w), "");
        String stem = hit.stem;
        if ("副词".equals(hit.kind)) {
            StemHit second = applyOneSuffix(stem, "adj.", false);
            if (second != null && ("形容词".equals(second.kind) || "名词".equals(second.kind)) && second.stem.length() >= 3) {
                stem = second.stem;
            }
        } else if ("名词".equals(hit.kind) && SUFFIX_NESS.matcher(w).find() && SUFFIX_LESS.matcher(stem).find()) {
            StemHit second = applyOneSuffix(stem, "adj.", false);
            if (second != null && "形容词".equals(second.kind) && second.stem.length() >= 3) {
                stem = second.stem;
            }
        }
        return new FamilyInfo(true, stem, wbStemKey(stem), hit.kind);
    }

    private static final class FamilyMember {
        final WordEntry it;
        final String raw;
        final FamilyInfo fam;

        FamilyMember(WordEntry it, FamilyInfo fam) {
            this.it = it;
            this.raw = it.word == null ? "" : it.word.toLowerCase(Locale.ROOT);
            this.fam = fam;
        }
    }

    private static List<Group> groupByFamily(List<WordEntry> items) {
        List<FamilyMember> infos = new ArrayList<>();
        for (WordEntry e : items) {
            String pos = e.pos != null && !e.pos.isEmpty() ? e.pos : StudyData.posForWord(e.word);
            infos.add(new FamilyMember(e, analyzeFamily(e.word, pos)));
        }
        int n = infos.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        Map<String, Integer> rawIdx = new HashMap<>();
        for (int i = 0; i < n; i++) {
            if (!rawIdx.containsKey(infos.get(i).raw)) rawIdx.put(infos.get(i).raw, i);
        }
        Map<String, Integer> stemIdx = new HashMap<>();
        for (int i = 0; i < n; i++) {
            FamilyInfo f = infos.get(i).fam;
            if (!f.derived) continue;
            for (String c : new String[]{f.stem, f.stem + "e"}) {
                Integer j = rawIdx.get(c);
                if (j != null && j != i) union(parent, i, j, 0);
            }
            if (!f.norm.isEmpty()) {
                Integer prev = stemIdx.get(f.norm);
                if (prev != null) union(parent, i, prev, 0);
                else stemIdx.put(f.norm, i);
            }
        }
        Map<Integer, List<FamilyMember>> buckets = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            buckets.computeIfAbsent(r, k -> new ArrayList<>()).add(infos.get(i));
        }
        List<Group> groups = new ArrayList<>();
        List<WordEntry> singles = new ArrayList<>();
        Comparator<WordEntry> byLenAlpha = (a, b) -> {
            int c = Integer.compare(a.word.length(), b.word.length());
            return c != 0 ? c : alphaCmp().compare(a, b);
        };
        for (List<FamilyMember> members : buckets.values()) {
            if (members.size() >= 2) {
                List<FamilyMember> bases = new ArrayList<>();
                for (FamilyMember m : members) if (!m.fam.derived) bases.add(m);
                bases.sort((a, b) -> byLenAlpha.compare(a.it, b.it));
                String label = bases.isEmpty() ? "" : bases.get(0).it.word;
                if (label.isEmpty()) {
                    Set<String> stems = new LinkedHashSet<>();
                    for (FamilyMember m : members) if (!m.fam.stem.isEmpty()) stems.add(m.fam.stem);
                    if (stems.size() == 1) {
                        String s = stems.iterator().next();
                        if (StudyData.inLexicon(s) || CURATED_INDEX.containsKey(s)) label = s;
                    }
                }
                if (label.isEmpty()) {
                    List<FamilyMember> sorted = new ArrayList<>(members);
                    sorted.sort((a, b) -> byLenAlpha.compare(a.it, b.it));
                    label = sorted.get(0).it.word;
                }
                final String fl = label;
                List<WordEntry> sortedItems = new ArrayList<>();
                for (FamilyMember m : members) sortedItems.add(m.it);
                final boolean hasLabel = hasWord(sortedItems, label);
                sortedItems.sort((a, b) -> {
                    if (hasLabel) {
                        int ao = a.word.equals(fl) ? 0 : 1;
                        int bo = b.word.equals(fl) ? 0 : 1;
                        if (ao != bo) return Integer.compare(ao, bo);
                    } else if (a.word.length() != b.word.length()) {
                        return Integer.compare(a.word.length(), b.word.length());
                    }
                    return alphaCmp().compare(a, b);
                });
                groups.add(new Group(KIND_FAMILY, -1, "", label, sortedItems));
            } else {
                singles.add(members.get(0).it);
            }
        }
        Collator col = zhCollator();
        groups.sort((a, b) -> col.compare(a.label(), b.label()));
        if (!singles.isEmpty()) {
            singles.sort(alphaCmp());
            groups.add(new Group(KIND_FAMILY_OTHER, -1, "", "", singles));
        }
        return groups;
    }

    private static boolean hasWord(List<WordEntry> list, String w) {
        for (WordEntry e : list) if (e.word != null && e.word.equals(w)) return true;
        return false;
    }

    // ---------- 同意思分组 ----------

    private static List<String> meaningTokens(WordEntry it) {
        String raw = it.meaning == null ? "" : it.meaning;
        String cleaned = MEANING_EN.matcher(MEANING_DOTS.matcher(MEANING_PAREN.matcher(raw).replaceAll("；")).replaceAll("；")).replaceAll("；");
        List<String> out = new ArrayList<>();
        for (String t : MEANING_SPLIT.split(cleaned)) {
            String s = MEANING_TAIL_DE.matcher(t).replaceFirst("").trim();
            if (s.length() >= 2 && CJK.matcher(s).find() && !WB_MEANING_STOP.contains(s)
                    && !DIGITS.matcher(s).matches() && !MEANING_META.matcher(s).find() && !out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    /** 候选同义词词形（含复数/派生还原候选，与网页 wbSynonymCandidate 一致）。 */
    public static List<String> synonymCandidates(String word) {
        String w = (word == null ? "" : word).toLowerCase(Locale.ROOT).replace('’', '\'').trim();
        List<String> list = new ArrayList<>();
        list.add(w);
        if (POSSESSIVE.matcher(w).find()) list.add(w.substring(0, w.length() - 2));
        FamilyInfo fam = analyzeFamily(w, "");
        if (fam.derived && !fam.stem.isEmpty()) {
            list.add(fam.stem);
            list.add(fam.stem + "e");
        }
        return list;
    }

    private static int findCuratedSynonym(String word) {
        for (String c : synonymCandidates(word)) {
            Integer idx = CURATED_INDEX.get(c);
            if (idx != null) return idx;
        }
        return -1;
    }

    /** 同义词对齐键集合（含 's、词族词干、ies/es/s 还原）。 */
    public static List<String> synMatchKeys(String word) {
        String w = (word == null ? "" : word).toLowerCase(Locale.ROOT).replace('’', '\'').trim();
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        if (w.isEmpty()) return new ArrayList<>();
        keys.add(w);
        if (POSSESSIVE.matcher(w).find()) keys.add(w.substring(0, w.length() - 2));
        for (String c : synonymCandidates(w)) if (!c.isEmpty()) keys.add(c);
        if (w.length() > 4 && w.endsWith("ies")) keys.add(w.substring(0, w.length() - 3) + "y");
        if (w.length() > 4 && w.endsWith("es")) keys.add(w.substring(0, w.length() - 2));
        if (w.length() > 3 && w.endsWith("s")) keys.add(w.substring(0, w.length() - 1));
        return new ArrayList<>(keys);
    }

    private static String sharedSynonymLabel(List<MeaningInfo> members, WordSynonymStore synStore) {
        if (synStore == null) return "";
        Map<String, Integer> freq = new LinkedHashMap<>();
        for (MeaningInfo m : members) {
            List<String> syns = synStore.get(m.it.word);
            if (syns == null) continue;
            for (String s : new LinkedHashSet<>(syns)) {
                if (SYN_GENERIC.contains(s)) continue;
                freq.put(s, freq.getOrDefault(s, 0) + 1);
            }
        }
        String best = "";
        int bestN = 1;
        for (Map.Entry<String, Integer> en : freq.entrySet()) {
            int n = en.getValue();
            String s = en.getKey();
            if (n > bestN || (n == bestN && (best.isEmpty() || s.length() < best.length()
                    || (s.length() == best.length() && s.compareTo(best) < 0)))) {
                best = s;
                bestN = n;
            }
        }
        return bestN >= 2 ? best : "";
    }

    private static final class MeaningInfo {
        final WordEntry it;
        final List<String> tokens;
        final int curated;

        MeaningInfo(WordEntry it) {
            this.it = it;
            this.tokens = meaningTokens(it);
            this.curated = findCuratedSynonym(it.word);
        }
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    /** 并查集合并（cap<=0 不限大小；size 数组记录连通块大小）。 */
    private static boolean union(int[] parent, int a, int b, int cap) {
        return unionWeighted(parent, null, a, b, cap);
    }

    private static boolean unionWeighted(int[] parent, int[] sizes, int a, int b, int cap) {
        a = find(parent, a);
        b = find(parent, b);
        if (a == b) return false;
        if (sizes != null) {
            if (cap > 0 && sizes[a] + sizes[b] > cap) return false;
            if (sizes[a] < sizes[b]) {
                int t = a;
                a = b;
                b = t;
            }
            parent[b] = a;
            sizes[a] += sizes[b];
        } else {
            parent[b] = a;
        }
        return true;
    }

    private static List<Group> groupByMeaning(List<WordEntry> items, WordSynonymStore synStore) {
        List<MeaningInfo> infos = new ArrayList<>();
        for (WordEntry e : items) infos.add(new MeaningInfo(e));
        List<Group> groups = new ArrayList<>();
        List<WordEntry> singles = new ArrayList<>();
        Map<Integer, List<WordEntry>> curatedMap = new LinkedHashMap<>();
        List<MeaningInfo> free = new ArrayList<>();
        for (MeaningInfo info : infos) {
            if (info.curated >= 0) curatedMap.computeIfAbsent(info.curated, k -> new ArrayList<>()).add(info.it);
            else free.add(info);
        }
        for (Map.Entry<Integer, List<WordEntry>> en : curatedMap.entrySet()) {
            if (en.getValue().size() >= 2) {
                List<WordEntry> itemsCopy = new ArrayList<>(en.getValue());
                itemsCopy.sort(alphaCmp());
                groups.add(new Group(KIND_MEANING, -1, "", CURATED_LABELS[en.getKey()], itemsCopy));
            } else {
                singles.add(en.getValue().get(0));
            }
        }

        int n = free.size();
        int[] parent = new int[n];
        int[] sizes = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
            sizes[i] = 1;
        }
        Map<String, List<Integer>> tokenOwners = new HashMap<>();
        for (int i = 0; i < n; i++) {
            for (String t : free.get(i).tokens) {
                tokenOwners.computeIfAbsent(t, k -> new ArrayList<>()).add(i);
            }
        }
        for (Map.Entry<String, List<Integer>> en : tokenOwners.entrySet()) {
            String t = en.getKey();
            List<Integer> owners = en.getValue();
            if (owners.isEmpty()) continue;
            for (int k = 1; k < owners.size(); k++) {
                unionWeighted(parent, sizes, owners.get(0), owners.get(k), 0);
            }
            if (t.length() < 3) continue;
            for (int len = 2; len < t.length(); len++) {
                for (int start = 0; start + len <= t.length(); start++) {
                    List<Integer> other = tokenOwners.get(t.substring(start, start + len));
                    if (other == null) continue;
                    for (Integer o : other) unionWeighted(parent, sizes, owners.get(0), o, 0);
                }
            }
        }

        if (synStore != null) {
            Map<String, List<Integer>> synKeyOwners = new HashMap<>();
            for (int i = 0; i < n; i++) {
                for (String k : synMatchKeys(free.get(i).it.word)) {
                    synKeyOwners.computeIfAbsent(k, key -> new ArrayList<>()).add(i);
                }
            }
            for (int i = 0; i < n; i++) {
                List<String> syns = synStore.get(free.get(i).it.word);
                if (syns == null || syns.isEmpty()) continue;
                for (String s : syns) {
                    if (SYN_GENERIC.contains(s)) continue;
                    for (String k : synMatchKeys(s)) {
                        List<Integer> owners = synKeyOwners.get(k);
                        if (owners == null) continue;
                        for (Integer j : owners) {
                            if (j != i) unionWeighted(parent, sizes, i, j, SYN_GROUP_MAX);
                        }
                    }
                }
            }
        }

        Map<Integer, List<MeaningInfo>> buckets = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            buckets.computeIfAbsent(r, k -> new ArrayList<>()).add(free.get(i));
        }
        Collator col = zhCollator();
        for (List<MeaningInfo> members : buckets.values()) {
            if (members.size() >= 2) {
                Map<String, Integer> freq = new LinkedHashMap<>();
                for (MeaningInfo m : members) {
                    for (String t : m.tokens) freq.put(t, freq.getOrDefault(t, 0) + 1);
                }
                String best = "";
                int bestN = 0;
                for (Map.Entry<String, Integer> en : freq.entrySet()) {
                    int cnt = en.getValue();
                    String t = en.getKey();
                    if (cnt > bestN || (cnt == bestN && bestN > 0 && (t.length() > best.length()
                            || (t.length() == best.length() && col.compare(t, best) < 0)))) {
                        best = t;
                        bestN = cnt;
                    }
                }
                String label = bestN >= 2 ? best : "";
                if (label.isEmpty()) label = sharedSynonymLabel(members, synStore);
                List<WordEntry> list = new ArrayList<>();
                for (MeaningInfo m : members) list.add(m.it);
                if (label.isEmpty()) {
                    list.sort((a, b) -> {
                        int c = Integer.compare(a.word.length(), b.word.length());
                        return c != 0 ? c : alphaCmp().compare(a, b);
                    });
                    label = list.get(0).word + " / " + list.get(1).word;
                }
                list.sort(alphaCmp());
                groups.add(new Group(KIND_MEANING, -1, "", label, list));
            } else {
                singles.add(members.get(0).it);
            }
        }
        groups.sort((a, b) -> {
            int c = Integer.compare(b.items.size(), a.items.size());
            return c != 0 ? c : col.compare(a.label(), b.label());
        });
        if (!singles.isEmpty()) {
            singles.sort(alphaCmp());
            groups.add(new Group(KIND_MEANING_OTHER, -1, "", "", singles));
        }
        return groups;
    }

    // ---------- 分组展开 / 折叠与大组分批展开规则 ----------

    public static String groupKey(String ctx, Group g) {
        String first = g.items.isEmpty() ? "" : g.items.get(0).word;
        return ctx + "|" + g.label() + "|" + first;
    }

    public static boolean isGroupOpen(String key, boolean forceOpen, Set<String> openSet, Set<String> closedSet) {
        return forceOpen ? !closedSet.contains(key) : openSet.contains(key);
    }

    public static void toggleGroup(String key, boolean forceOpen, Set<String> openSet, Set<String> closedSet) {
        if (forceOpen) {
            if (closedSet.contains(key)) closedSet.remove(key);
            else closedSet.add(key);
        } else {
            if (openSet.contains(key)) openSet.remove(key);
            else openSet.add(key);
        }
    }

    public static int groupLimit(Map<String, Integer> limits, String key) {
        Integer v = limits.get(key);
        return v == null || v < GROUP_PAGE ? GROUP_PAGE : v;
    }

    public static int nextGroupLimit(int currentLimit) {
        return currentLimit + GROUP_PAGE_STEP;
    }

    public static List<WordEntry> sliceGroup(List<WordEntry> items, int limit) {
        int to = Math.max(0, Math.min(items.size(), limit));
        return new ArrayList<>(items.subList(0, to));
    }

    /** 把分组展平成词条序列（导出/训练与组内顺序一致）。 */
    public static List<WordEntry> flattenGroups(List<Group> groups) {
        List<WordEntry> out = new ArrayList<>();
        if (groups != null) {
            for (Group g : groups) out.addAll(g.items);
        }
        return out;
    }
}
