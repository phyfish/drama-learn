package com.fongmi.android.tv.study;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;

/**
 * AB 片段选词纯策略：从 A-B 区间字幕里按出现顺序提取英文单词、去重、过滤常见虚词，
 * 并计算默认勾选 / 只选未掌握 / 全选 / 清空规则。与网页 collectAbWords / openAbWordSheet / setAbwSelection 一致。
 */
public final class AbWordPolicy {

    public static final String MODE_ALL = "all";
    public static final String MODE_NONE = "none";
    public static final String MODE_UNMASTERED = "unmastered";

    /** 目标考纲：全部考纲（默认）。 */
    public static final String LEVEL_ALL = "ALL";
    /** 智能推荐默认上限（按 WordTrainPolicy.BATCH_SIZE=10 分 2 批）；0 表示不限。 */
    public static final int DEFAULT_BUDGET = 20;
    public static final int[] BUDGET_OPTIONS = {10, 20, 30, 0};
    /** lexicon 词频 rank ≤ 此值且无考纲标签的词折叠为基础高频词。 */
    public static final int BASIC_RANK_LIMIT = 800;

    /** 选词/训练分组键：基础高频（折叠词单独成组，排在最后）。 */
    public static final String GROUP_BASIC = "BASIC";

    /**
     * 级别分组顺序（由易到难，沿用导入分级顺序，把初高中提到最前）：
     * 初中 → 高中 → 四级 → 六级 → 考研 → 托福 → 雅思 → 专四 → 专八 → GRE → SAT → GMAT。
     */
    public static final String[] LEVEL_GROUP_ORDER = {
            "JUNIOR", "HIGH", "CET4", "CET6", "KAOYAN", "TOEFL", "IELTS", "TEM4", "TEM8", "GRE", "SAT", "GMAT"
    };

    private static final Pattern WORD_RE = Pattern.compile("[A-Za-z]+(?:['’\\-][A-Za-z]+)*");

    private static final String STOP_WORD_TEXT =
            "a an the and or but if of to in on at for from by with about as into through during before after above below between out up down off over under again further then once here there when where why how all any both each few more most other some such no nor not only own same so than too very s t can will just don should now i me my myself we our ours ourselves you your yours yourself yourselves he him his himself she her hers herself it its itself they them their theirs themselves what which who whom this that these those am is are was were be been being have has had having do does did doing would could ought "
                    + "it's i'm i've i'll i'd that's there's what's he's she's we're they're you're don't doesn't didn't can't won't isn't aren't wasn't weren't couldn't wouldn't shouldn't haven't hasn't hadn't we've they've you've let's";

    public static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(STOP_WORD_TEXT.split(" ")));

    public interface BookLookup {
        WordEntry lookup(String word);
    }

    public interface SetLookup {
        WordEntry lookup(String word);
    }

    public interface OnlineLookup {
        Gloss lookup(String word);
    }

    /** 导入单词集的分级元信息（被动可选）：标签并集与命中词表数。 */
    public interface SetMetaLookup {
        List<String> setTags(String word);
        int setCount(String word);
    }

    /** 在线查词缓存的最小释义快照（纯 Java，避免策略类耦合网络仓库类初始化）。 */
    public static final class Gloss {
        public final String phonetic;
        public final String pos;
        public final String meaning;

        public Gloss(String phonetic, String pos, String meaning) {
            this.phonetic = phonetic == null ? "" : phonetic;
            this.pos = pos == null ? "" : pos;
            this.meaning = meaning == null ? "" : meaning;
        }
    }

    /** 选词条目：count 为该词在 AB 片段内出现的次数；inBook 为是否已在生词本收藏。 */
    public static final class Item {
        public final String word;
        public int count;
        public boolean inBook;
        /** 未收藏但命中单词集词表条目时为 true（与网页 listed 徽标一致）。 */
        public boolean listed;
        /** 已收藏时为 unknown / fuzzy / known，未收藏为 ""。 */
        public String status = "";
        public String phonetic = "";
        public String pos = "";
        public String meaning = "";
        public List<String> tags = new ArrayList<>();
        /** 命中导入词表的分级标签并集（跨多份词表去重）；空表示无导入词表标注。 */
        public List<String> setTags = new ArrayList<>();
        /** 命中导入单词集的数量（同一词出现在几份导入词表里；用于多词表交叉命中）。 */
        public int setHits;
        /** 通用词频表 rank（0 表示未收录）；仅用于难度带与基础词折叠，不是考频。 */
        public int lexiconRank;

        public Item(String word, int count) {
            this.word = word;
            this.count = count;
        }

        public boolean isMastered() {
            return inBook && WordbookStore.STATUS_KNOWN.equals(WordbookStore.normalizeStatus(status));
        }
    }

    private AbWordPolicy() {
    }

    public static String normalizeWord(String raw) {
        return raw == null ? "" : raw.replace('’', '\'').toLowerCase(Locale.ROOT).trim();
    }

    /**
     * 按 A-B 字幕区间收集英文单词（c.startMs >= a && c.endMs <= b，与行高亮 inRange 完全一致）。
     * 每行先扫主轨文本再扫副轨文本（与网页 ['primary','secondary'] 顺序一致），保留首次出现顺序。
     */
    public static List<Item> collect(List<SubtitleTimeline.Row> rows, Long a, Long b) {
        List<Item> out = new ArrayList<>();
        if (rows == null || a == null || b == null || b <= a) return out;
        Map<String, Item> map = new LinkedHashMap<>();
        for (SubtitleTimeline.Row row : rows) {
            if (row == null) continue;
            long start = row.startMs();
            long end = row.primary() != null ? row.primary().endMs()
                    : (row.secondary() != null ? row.secondary().endMs() : start);
            if (!AbRepeatPolicy.inRange(a, b, start, end)) continue;
            String primary = row.primary() != null ? row.primary().text() : "";
            String secondary = row.secondary() != null ? row.secondary().text() : "";
            appendWords(map, primary);
            appendWords(map, secondary);
        }
        return new ArrayList<>(map.values());
    }

    private static void appendWords(Map<String, Item> map, String text) {
        String scan = SubtitleEventPolicy.maskAnnotations(text);
        if (scan == null || scan.isEmpty()) return;
        Matcher m = WORD_RE.matcher(scan);
        while (m.find()) {
            String w = normalizeWord(m.group());
            if (w.length() < 2 || STOP_WORDS.contains(w)) continue;
            Item item = map.get(w);
            if (item == null) {
                map.put(w, new Item(w, 1));
            } else {
                item.count++;
            }
        }
    }

    /** 用生词本与离线词库补全条目展示信息（保持原 2 参行为：不查词表、listed 恒为 false）。 */
    public static List<Item> enrich(List<Item> items, BookLookup lookup) {
        return enrich(items, lookup, null, null);
    }

    /** 3 参重载：未收藏时追加单词集词表查询与「词表词」标记。 */
    public static List<Item> enrich(List<Item> items, BookLookup lookup, SetLookup setLookup) {
        return enrich(items, lookup, setLookup, null);
    }

    /**
     * 完整补全规则（与网页 abWordItemInfo / abwItemFromSources 对齐）：
     * 已收藏优先用生词本字段覆盖（listed=false）；未收藏按「已显示字段 → 词表词条 → 离线词库 → 在线缓存补缺」
     * 顺序只填空不覆盖（初次 raw 项字段为空，故首屏即「词表词条 → 离线词库 → 在线缓存」），
     * 词表 tags 非空时优先作为未收藏词条标签。
     */
    public static List<Item> enrich(List<Item> items, BookLookup lookup, SetLookup setLookup, OnlineLookup onlineLookup) {
        return enrich(items, lookup, setLookup, onlineLookup, null);
    }

    /**
     * 5 参重载（被动可选）：补全每条词的通用词频 rank 与导入词表分级元信息（setTags/setHits），
     * 供 {@link #recommend} 做智能排序；metaLookup 为 null 时行为与原 4 参一致。
     */
    public static List<Item> enrich(List<Item> items, BookLookup lookup, SetLookup setLookup,
                                    OnlineLookup onlineLookup, SetMetaLookup metaLookup) {
        List<Item> out = new ArrayList<>();
        if (items == null) return out;
        for (Item src : items) {
            if (src == null) continue;
            Item dst = new Item(src.word, src.count);
            dst.lexiconRank = safeLexiconRank(src.word);
            if (metaLookup != null) {
                List<String> metaTags = safeMetaTags(metaLookup, src.word);
                if (!metaTags.isEmpty()) dst.setTags = new ArrayList<>(metaTags);
                dst.setHits = safeMetaCount(metaLookup, src.word);
            }
            WordEntry book = lookup != null ? safeBook(lookup, src.word) : null;
            StudyData.Entry base = safeOffline(src.word);
            if (book != null) {
                dst.inBook = true;
                dst.listed = false;
                dst.status = WordbookStore.normalizeStatus(book.status);
                dst.phonetic = firstNonEmpty(book.phonetic, firstNonEmpty(src.phonetic, base != null ? base.phonetic : ""));
                dst.pos = firstNonEmpty(book.pos, firstNonEmpty(src.pos, base != null ? StudyData.normalizePos(base.pos) : ""));
                dst.meaning = firstNonEmpty(book.meaning, firstNonEmpty(src.meaning, base != null ? base.meaning : ""));
                dst.tags = hasRealTag(book.tags)
                        ? new ArrayList<>(book.tags) : new ArrayList<>(StudyData.tagsFor(src.word));
            } else {
                dst.inBook = false;
                dst.status = "";
                WordEntry setEntry = setLookup != null ? safeBookSet(setLookup, src.word) : null;
                dst.listed = setEntry != null;
                Gloss online = onlineLookup != null ? safeOnline(onlineLookup, src.word) : null;
                String setPh = setEntry != null ? setEntry.phonetic : "";
                String setPos = setEntry != null ? setEntry.pos : "";
                String setMean = setEntry != null ? setEntry.meaning : "";
                String basePos = base != null ? StudyData.normalizePos(base.pos) : "";
                dst.phonetic = firstNonEmpty(src.phonetic,
                        firstNonEmpty(setPh, firstNonEmpty(base != null ? base.phonetic : "", online != null ? online.phonetic : "")));
                dst.pos = firstNonEmpty(src.pos,
                        firstNonEmpty(setPos, firstNonEmpty(basePos, online != null ? online.pos : "")));
                dst.meaning = firstNonEmpty(src.meaning,
                        firstNonEmpty(setMean, firstNonEmpty(base != null ? base.meaning : "", online != null ? online.meaning : "")));
                if (setEntry != null && hasRealTag(setEntry.tags)) {
                    dst.tags = new ArrayList<>(setEntry.tags);
                } else {
                    dst.tags = new ArrayList<>(StudyData.tagsFor(src.word));
                }
            }
            if (!dst.setTags.isEmpty()) dst.tags = new ArrayList<>(dst.setTags);
            out.add(dst);
        }
        return out;
    }

    /** 标签里是否存在真实分级（排除空值与 {@link StudyData#LEVEL_NONE}）。 */
    private static boolean hasRealTag(List<String> tags) {
        if (tags == null || tags.isEmpty()) return false;
        for (String t : tags) {
            if (t == null) continue;
            String v = t.trim();
            if (!v.isEmpty() && !StudyData.LEVEL_NONE.equals(v)) return true;
        }
        return false;
    }

    private static boolean isBasicHighFreq(Item it) {
        return it.lexiconRank > 0 && it.lexiconRank <= BASIC_RANK_LIMIT;
    }

    private static int safeLexiconRank(String word) {
        try {
            int rank = StudyData.lexiconRank(word);
            if (rank > 0) return rank;
            return StudyData.freqRank(word);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static List<String> safeMetaTags(SetMetaLookup lookup, String word) {
        try {
            List<String> tags = lookup.setTags(word);
            return tags == null ? Collections.emptyList() : tags;
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }

    private static int safeMetaCount(SetMetaLookup lookup, String word) {
        try {
            return Math.max(0, lookup.setCount(word));
        } catch (Throwable t) {
            return 0;
        }
    }

    private static WordEntry safeBook(BookLookup lookup, String word) {
        try {
            return lookup.lookup(word);
        } catch (Throwable t) {
            return null;
        }
    }

    private static WordEntry safeBookSet(SetLookup lookup, String word) {
        try {
            return lookup.lookup(word);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Gloss safeOnline(OnlineLookup lookup, String word) {
        try {
            return lookup.lookup(word);
        } catch (Throwable t) {
            return null;
        }
    }

    private static StudyData.Entry safeOffline(String word) {
        try {
            return StudyData.offline(word);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String firstNonEmpty(String a, String b) {
        return a != null && !a.isEmpty() ? a : (b == null ? "" : b);
    }

    /** 难度带：由 lexicon 通用词频 rank 推断（0 基础 / 1 常见 / 2 进阶 / 3 高阶，未收录按高阶）。不是考试考频。 */
    public static int tierOfRank(int rank) {
        if (rank <= 0) return 3;
        if (rank <= BASIC_RANK_LIMIT) return 0;
        if (rank <= 2500) return 1;
        if (rank <= 5500) return 2;
        return 3;
    }

    /** 技能条：候选词的智能推荐方案（纯计算，不依赖 txt 标注）。 */
    public static final class Plan {
        public final String level;
        public final int budget;
        public final List<Item> all = new ArrayList<>();
        /** 未掌握的考纲词（按重点分排序）。 */
        public final List<Item> syllabus = new ArrayList<>();
        /** 折叠的基础高频词（原顺序）。 */
        public final List<Item> basic = new ArrayList<>();
        /** 未掌握的非考纲非基础词（按重点分排序）。 */
        public final List<Item> others = new ArrayList<>();
        /** 默认推荐（考纲优先，按预算截断；无考纲词时从 others 兜底）。 */
        public final List<Item> recommended = new ArrayList<>();
        /** 因预算未入选的考纲词数量。 */
        public final int truncated;

        Plan(String level, int budget, int truncated) {
            this.level = level;
            this.budget = budget;
            this.truncated = truncated;
        }
    }

    /**
     * 智能选词（LEARN-03 方案 A + ECDICT 真实考纲，不依赖 txt 标注）：
     * ① 基础高频词（rank ≤ 800）折叠，不因真实考纲标签（初中/高中等）而被当成重点词；
     * ② 非基础词中，考纲词（导入词表分级标签 > 内置 ECDICT 分级）优先，其余进 others；
     * ③ 排序 = 重点分（词表交叉命中×12 + 模糊/未掌握×6 + 难度带×4）→ 片段频次 → 未掌握程度 → 出现顺序；
     * ④ 预算上限默认 20 词（0 不限），超出部分只在 truncated 计数提示；无考纲词时从 others 兜底，
     *    others 也为空（片段全是基础高频词）时从 basic 兜底，避免默认 0 勾选。
     */
    public static Plan recommend(List<Item> items, String level, int budget) {
        String lv = level == null || level.trim().isEmpty() ? LEVEL_ALL : level.trim();
        int cap = Math.max(0, budget);
        List<Item> all = items == null ? Collections.emptyList() : items;
        List<Item> syllabus = new ArrayList<>();
        List<Item> others = new ArrayList<>();
        List<Item> basic = new ArrayList<>();
        for (Item it : all) {
            if (it == null) continue;
            if (it.isMastered()) continue;
            if (isBasicHighFreq(it)) {
                basic.add(it);
                continue;
            }
            List<String> tags = syllabusTags(it);
            if (matchesLevel(tags, lv)) syllabus.add(it);
            else others.add(it);
        }
        Comparator<Item> cmp = AbWordPolicy::comparePriority;
        Collections.sort(syllabus, cmp);
        Collections.sort(others, cmp);
        List<Item> pool;
        boolean fromSyllabus = !syllabus.isEmpty();
        if (fromSyllabus) {
            pool = syllabus;
        } else if (!others.isEmpty()) {
            pool = others;
        } else {
            pool = new ArrayList<>(basic);
            Collections.sort(pool, cmp);
        }
        List<Item> picked = cap > 0 && pool.size() > cap ? pool.subList(0, cap) : pool;
        int truncated = fromSyllabus ? Math.max(0, syllabus.size() - picked.size()) : 0;
        Plan plan = new Plan(lv, cap, truncated);
        for (Item it : all) if (it != null) plan.all.add(it);
        plan.syllabus.addAll(syllabus);
        plan.basic.addAll(basic);
        plan.others.addAll(others);
        plan.recommended.addAll(picked);
        return plan;
    }

    /**
     * 弹窗展示与训练共用的排序：考纲命中（已按重点分排序）→ 其他非基础词（已排序）→
     * 基础高频（原顺序）→ 其余（已掌握等，原顺序）。展示层只在基础词未展开时隐藏基础高频，
     * 训练层使用同一顺序分组，避免「列表按推荐排序、训练回到片段出现顺序」。
     */
    public static List<Item> trainingOrder(Plan plan, List<Item> items) {
        List<Item> out = new ArrayList<>();
        Set<Item> seen = new HashSet<>();
        if (plan != null) {
            appendOrdered(out, seen, plan.syllabus);
            appendOrdered(out, seen, plan.others);
            appendOrdered(out, seen, plan.basic);
        }
        appendOrdered(out, seen, items);
        return out;
    }

    private static void appendOrdered(List<Item> out, Set<Item> seen, List<Item> src) {
        if (src == null) return;
        for (Item it : src) {
            if (it != null && seen.add(it)) out.add(it);
        }
    }

    /** 选词/训练的一个级别分组（组内保持调用方给定顺序）。 */
    public static final class LevelGroup {
        /** 组键：{@link #LEVEL_GROUP_ORDER} 中的标签、{@link StudyData#LEVEL_NONE} 或 {@link #GROUP_BASIC}。 */
        public final String level;
        public final List<Item> items = new ArrayList<>();

        LevelGroup(String level) {
            this.level = level;
        }

        /** 该组是否为基础高频折叠组。 */
        public boolean isBasicGroup() {
            return GROUP_BASIC.equals(level);
        }
    }

    /** 词条归组键：未掌握的基础高频词归 {@link #GROUP_BASIC}；其余按有效考纲标签取最靠前（最基础）的一级；无标签归未分级。 */
    public static String groupOf(Item item) {
        if (item == null) return StudyData.LEVEL_NONE;
        if (isBasicHighFreq(item) && !item.isMastered()) return GROUP_BASIC;
        List<String> tags = syllabusTags(item);
        if (tags.isEmpty()) return StudyData.LEVEL_NONE;
        for (String lv : LEVEL_GROUP_ORDER) {
            if (tags.contains(lv)) return lv;
        }
        return tags.get(0);
    }

    /**
     * 按级别分组：组顺序固定为 {@link #LEVEL_GROUP_ORDER} → 未分级 → 基础高频；
     * 组内保持输入顺序（调用方先按推荐优先级排好序，分组不再改序）。
     */
    public static List<LevelGroup> groupByLevel(List<Item> orderedItems) {
        Map<String, LevelGroup> map = new LinkedHashMap<>();
        if (orderedItems != null) {
            for (Item it : orderedItems) {
                if (it == null) continue;
                String key = groupOf(it);
                LevelGroup g = map.get(key);
                if (g == null) {
                    g = new LevelGroup(key);
                    map.put(key, g);
                }
                g.items.add(it);
            }
        }
        List<LevelGroup> out = new ArrayList<>();
        for (String lv : LEVEL_GROUP_ORDER) {
            LevelGroup g = map.remove(lv);
            if (g != null) out.add(g);
        }
        LevelGroup none = map.remove(StudyData.LEVEL_NONE);
        if (none != null) out.add(none);
        // 理论上 syllabusTags 只会返回已知标签；未知标签仍保留，避免丢词
        for (LevelGroup g : map.values()) {
            if (!GROUP_BASIC.equals(g.level)) out.add(g);
        }
        LevelGroup basic = map.get(GROUP_BASIC);
        if (basic != null) out.add(basic);
        return out;
    }

    /** 词条的考纲标签：优先导入词表标注 setTags，否则用内置 tags（过滤 NONE）。 */
    public static List<String> syllabusTags(Item item) {
        List<String> out = new ArrayList<>();
        if (item == null) return out;
        List<String> src = item.setTags != null && !item.setTags.isEmpty() ? item.setTags : item.tags;
        if (src == null) return out;
        for (String t : src) {
            if (t == null) continue;
            String v = t.trim();
            if (!v.isEmpty() && !StudyData.LEVEL_NONE.equals(v) && !out.contains(v)) out.add(v);
        }
        return out;
    }

    private static boolean matchesLevel(List<String> tags, String level) {
        if (tags.isEmpty()) return false;
        if (LEVEL_ALL.equals(level)) return true;
        return tags.contains(level);
    }

    private static int priorityScore(Item it) {
        int bias = WordbookStore.STATUS_FUZZY.equals(WordbookStore.normalizeStatus(it.status)) ? 2
                : (it.inBook ? 1 : 0);
        return it.setHits * 12 + bias * 6 + tierOfRank(it.lexiconRank) * 4;
    }

    private static int comparePriority(Item a, Item b) {
        int sa = priorityScore(a);
        int sb = priorityScore(b);
        if (sa != sb) return sb - sa;
        if (a.count != b.count) return b.count - a.count;
        return 0; // 稳定排序保留首次出现顺序
    }

    /**
     * 初次打开弹窗的默认勾选：未掌握的词（未收藏 / 不会 / 模糊）；若全部已掌握则全选。
     */
    public static Set<String> defaultSelection(Collection<Item> items) {
        Set<String> unmastered = selectMode(MODE_UNMASTERED, items);
        if (!unmastered.isEmpty()) return unmastered;
        return selectMode(MODE_ALL, items);
    }

    /** 选词工具栏按钮：all 全选 / none 清空 / unmastered 只选未掌握（全已掌握时结果为空集，与网页按钮一致）。 */
    public static Set<String> selectMode(String mode, Collection<Item> items) {
        Set<String> out = new LinkedHashSet<>();
        if (items == null) return out;
        for (Item it : items) {
            if (it == null) continue;
            if (MODE_ALL.equals(mode)
                    || (MODE_UNMASTERED.equals(mode) && !it.isMastered())) {
                out.add(it.word);
            }
        }
        return out;
    }

    /** 把选词结果转换为训练队列元素（离线词库 / 已补全释义优先，状态默认不会）。 */
    public static WordEntry toTrainEntry(Item item) {
        if (item == null) return null;
        StudyData.Entry base = safeOffline(item.word);
        String phonetic = firstNonEmpty(item.phonetic, base != null ? base.phonetic : "");
        String pos = firstNonEmpty(item.pos, base != null ? StudyData.normalizePos(base.pos) : "");
        String meaning = firstNonEmpty(item.meaning, base != null ? base.meaning : "");
        List<String> tags = item.tags != null && !item.tags.isEmpty()
                ? new ArrayList<>(item.tags) : new ArrayList<>(StudyData.tagsFor(item.word));
        return new WordEntry(item.word, phonetic, pos, meaning, tags,
                System.currentTimeMillis(), WordbookStore.STATUS_UNKNOWN);
    }
}
