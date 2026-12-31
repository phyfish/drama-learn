package com.fongmi.android.tv.study;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 单词原型（词形还原）引擎：通过过去式 / 过去分词 / 现在分词 / 复数 / 三单 / 比较级 / 最高级等
 * 变式反推原形，与网页预览的 detectLemmas 逻辑保持一致。
 *
 * <p>优先级：不规则词形表 → 释义提示（如「break 过去式：…」）→ 规则词形 + 词库校验 → 按规则推测（标注 guess）。
 */
public final class LemmaEngine {

    private static final Pattern NOTE_RE = Pattern.compile(
            "([A-Za-z][A-Za-z'\\-]*)\\s*(?:动词|的)?\\s*(过去分词|过去式|现在分词|第三人称单数|三单|复数|比较级|最高级)"
                    + "(?:\\s*[/、]\\s*(过去分词|过去式|现在分词|第三人称单数|三单|复数|比较级|最高级|分词))?");

    private static final Pattern ALPHA_ONLY = Pattern.compile("^[a-z]+$");
    private static final Pattern BASE_OK = Pattern.compile("^[a-z][a-z'\\-]*$");
    private static final Pattern DOUBLE_ED = Pattern.compile("([bcdfghjklmnpqrstvwxz])\\1ed$");
    private static final Pattern DOUBLE_ING = Pattern.compile("([bcdfghjklmnpqrstvwxz])\\1ing$");
    private static final Pattern DOUBLE_ER = Pattern.compile("([bcdfghjklmnpqrstvwxz])\\1er$");
    private static final Pattern DOUBLE_EST = Pattern.compile("([bcdfghjklmnpqrstvwxz])\\1est$");
    private static final Pattern DOUBLE_END = Pattern.compile("([bcdfghjklmnpqrstvwxz])\\1$");
    private static final Pattern PREFER_ES = Pattern.compile("(?:sses|xes|zes|ches|shes|oes)$");
    private static final Pattern S_FALLBACK_SKIP = Pattern.compile("(?:ous|us|is|as|os|ics)$");
    private static final Pattern CONSONANT_L = Pattern.compile("[^aeiou]l$");
    private static final Pattern RL_WL = Pattern.compile("(?:rl|wl)$");
    private static final Pattern CVC = Pattern.compile("[bcdfghjklmnpqrstvwxz][aeiou][bcdfghjklmnpqrstvwxz]");
    private static final Pattern EN_ER_EL_UR = Pattern.compile("(?:en|er|el|ur)$");
    private static final Pattern POS_N = Pattern.compile("(?:^|[/\\s])n\\.");
    private static final Pattern POS_V = Pattern.compile("(?:^|[/\\s])v\\.");
    private static final Pattern ENDS_VOWEL = Pattern.compile("[aeiou]$");

    private static final String LABEL_S = "复数 / 第三人称单数";
    private static final String LABEL_ED = "过去式 / 过去分词";
    private static final String LABEL_ING = "现在分词";

    private LemmaEngine() {
    }

    private static final class Info {
        final boolean verified;
        final String pos;
        final String meaning;
        final String phonetic;

        Info(boolean verified, String pos, String meaning, String phonetic) {
            this.verified = verified;
            this.pos = pos == null ? "" : pos;
            this.meaning = meaning == null ? "" : meaning;
            this.phonetic = phonetic == null ? "" : phonetic;
        }
    }

    private static final Info NONE = new Info(false, "", "", "");

    private static final class Cand {
        final String base;
        final String label;
        final boolean fallback;
        final boolean needPos;
        final boolean alt;

        Cand(String base, String label, boolean fallback, boolean needPos, boolean alt) {
            this.base = base;
            this.label = label;
            this.fallback = fallback;
            this.needPos = needPos;
            this.alt = alt;
        }
    }

    /**
     * 反推单词原型。
     *
     * @param word          待查词
     * @param meaningTexts  当前词条的中文 / 释义文本（用于匹配「break 过去式：…」这类提示），可为 null
     * @param store         生词本（原形已收藏时视为已确认），可为 null
     */
    public static List<LemmaItem> detect(String word, List<String> meaningTexts, WordbookStore store) {
        String w = StudyData.normalizeSearchText(word);
        List<LemmaItem> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (w.isEmpty()) return out;

        for (StudyData.Irregular it : StudyData.irregular(w)) {
            push(out, seen, w, it.base, it.label, false, baseInfo(it.base, store));
        }
        if (meaningTexts != null) {
            for (String t : meaningTexts) {
                if (t == null || t.isEmpty()) continue;
                Matcher m = NOTE_RE.matcher(t);
                while (m.find()) {
                    String base = m.group(1).toLowerCase(Locale.ROOT);
                    if (base.equals(w) || seen.contains(base)) continue;
                    push(out, seen, w, base, normalizeLemmaLabel(m.group(2), m.group(3)), false, baseInfo(base, store));
                }
            }
        }
        if (ALPHA_ONLY.matcher(w).matches() && w.length() >= 4 && !StudyData.isRuleLock(w)) {
            List<Cand> cands = ruleCandidates(w);
            boolean verifiedAdded = !out.isEmpty();
            // 先处理非“推测”候选：确认存在的原形（needPos 的比较级 / 最高级也在这里）
            for (Cand c : cands) {
                if (c.fallback || seen.contains(c.base)) continue;
                if (c.alt && verifiedAdded) continue;
                if (c.needPos) {
                    if (!StudyData.isCommonAdj(c.base)) continue;
                    push(out, seen, w, c.base, c.label, false, baseInfo(c.base, store));
                    verifiedAdded = true;
                    continue;
                }
                Info info = baseInfo(c.base, store);
                if (!info.verified) continue;
                push(out, seen, w, c.base, LABEL_S.equals(c.label) ? refineSLabel(info) : c.label, false, info);
                verifiedAdded = true;
            }
            // 没有确认原形时，再尝试双写辅音 / 去 e / -ies→y 等“推测”候选（能校验到词库则按确认显示）
            if (!verifiedAdded) {
                for (Cand c : cands) {
                    if (!c.fallback || c.needPos || seen.contains(c.base)) continue;
                    Info info = baseInfo(c.base, store);
                    if (info.verified) {
                        push(out, seen, w, c.base, LABEL_S.equals(c.label) ? refineSLabel(info) : c.label, false, info);
                        verifiedAdded = true;
                        break;
                    }
                }
            }
            if (!verifiedAdded && out.isEmpty()) {
                for (Cand c : cands) {
                    if (!c.fallback || c.needPos || seen.contains(c.base)) continue;
                    push(out, seen, w, c.base, c.label, true, baseInfo(c.base, store));
                    break; // 推测只保留最可能的一个候选，避免多个猜测干扰
                }
            }
        }
        return out.size() > 3 ? new ArrayList<>(out.subList(0, 3)) : out;
    }

    /** 词条卡片的分级标志：变式词本身未分级时沿用原形（或离线反推原形 / 收藏项）的分级。 */
    public static List<String> dictTagsFor(String word, WordbookStore store) {
        return dictTagsFor(word, store, null);
    }

    /**
     * 被动可选：手机版词卡专用「词表分级优先」。
     * 词表里明确写过分级的词优先展示所有命中的词表分级，不被内置 OFFLINE 兜底四级盖掉；
     * 词表没有分级时才回退 {@link #dictTagsFor(String, WordbookStore)} 原逻辑。
     */
    public static List<String> dictTagsForPreferSet(String word, WordbookStore store, List<String> wordSetTags) {
        if (wordSetTags != null && !wordSetTags.isEmpty()) {
            java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
            for (String t : wordSetTags) {
                if (t == null) continue;
                String v = t.trim();
                if (!v.isEmpty() && !StudyData.LEVEL_NONE.equals(v)) out.add(v);
            }
            if (!out.isEmpty()) return new ArrayList<>(out);
        }
        return dictTagsFor(word, store);
    }

    /** 被动可选重载：wordSetTags 非空且单词本身未分级时优先使用词表标签；2 参调用传 null 行为不变。 */
    public static List<String> dictTagsFor(String word, WordbookStore store, List<String> wordSetTags) {
        String w = StudyData.normalizeSearchText(word);
        List<String> tags = StudyData.tagsFor(w);
        if (tags.size() == 1 && StudyData.LEVEL_NONE.equals(tags.get(0))) {
            if (wordSetTags != null && !wordSetTags.isEmpty()) return new ArrayList<>(wordSetTags);
            StudyData.Entry hint = StudyData.offlineBase(w);
            if (hint != null && !hint.tags.isEmpty()) return new ArrayList<>(hint.tags);
            if (store != null) {
                WordEntry fv = store.get(w);
                if (fv != null && fv.tags != null && !fv.tags.isEmpty()) return new ArrayList<>(fv.tags);
            }
            for (LemmaItem it : detect(w, null, store)) {
                List<String> lt = StudyData.tagsFor(it.base);
                if (!(lt.size() == 1 && StudyData.LEVEL_NONE.equals(lt.get(0)))) return lt;
            }
        }
        return tags;
    }

    private static Info baseInfo(String base, WordbookStore store) {
        String b = StudyData.normalizeSearchText(base);
        if (b.isEmpty()) return NONE;
        if (store != null) {
            WordEntry fav = store.get(b);
            if (fav != null) return new Info(true, fav.pos, fav.meaning, fav.phonetic);
        }
        StudyData.Entry off = StudyData.offline(b);
        if (off != null) return new Info(true, StudyData.normalizePos(off.pos), off.meaning, off.phonetic);
        StudyData.Entry hint = StudyData.offlineBase(b);
        if (hint != null) return new Info(true, hint.pos, hint.meaning, hint.phonetic);
        if (StudyData.inLexicon(b)) return new Info(true, "", "", "");
        if (StudyData.inTagWords(b)) return new Info(true, "", "", "");
        return NONE;
    }

    private static void push(List<LemmaItem> out, Set<String> seen, String w, String base, String label, boolean guess, Info info) {
        String b = base == null ? "" : base.toLowerCase(Locale.ROOT);
        if (b.isEmpty() || b.equals(w) || seen.contains(b)) return;
        if (!BASE_OK.matcher(b).matches()) return;
        seen.add(b);
        out.add(new LemmaItem(b, label == null ? "" : label, guess, info == null ? "" : info.pos, info == null ? "" : info.meaning));
    }

    private static String normLemmaForm(String s) {
        String v = s == null ? "" : s.trim();
        if ("分词".equals(v)) return "过去分词";
        if ("三单".equals(v)) return "第三人称单数";
        return v;
    }

    static String normalizeLemmaLabel(String a, String b) {
        String x = normLemmaForm(a);
        String y = normLemmaForm(b);
        if (x.isEmpty()) return y;
        if (y.isEmpty() || y.equals(x)) return x;
        if (("过去式".equals(x) && "过去分词".equals(y)) || ("过去分词".equals(x) && "过去式".equals(y))) return LABEL_ED;
        if (("复数".equals(x) && "第三人称单数".equals(y)) || ("第三人称单数".equals(x) && "复数".equals(y))) return LABEL_S;
        return x + " / " + y;
    }

    private static String refineSLabel(Info info) {
        String p = info == null ? "" : info.pos;
        boolean hasN = POS_N.matcher(p).find();
        boolean hasV = POS_V.matcher(p).find();
        if (hasN && !hasV) return "复数";
        if (hasV && !hasN) return "第三人称单数";
        return LABEL_S;
    }

    private static String lemmaEdFallback(String w) {
        String stem = w.substring(0, w.length() - 2);
        String stemE = w.substring(0, w.length() - 1);
        if (w.endsWith("ied")) {
            String y = w.substring(0, w.length() - 3) + "y";
            return y.length() >= 3 ? y : "";
        }
        if (w.length() >= 5 && DOUBLE_ED.matcher(w).find()) return w.substring(0, w.length() - 3);
        if (stem.endsWith("u")) return stemE; // argue → argued, continue → continued
        if (stem.endsWith("at") && !stem.endsWith("eat")) return stemE; // create / celebrate / translate 类 -ate 动词
        if (stem.endsWith("uad")) return stemE; // persuade → persuaded
        if (CONSONANT_L.matcher(stem).find() && !RL_WL.matcher(stem).find()) return stemE; // handle / settle / disable / table
        if (stem.length() >= 3 && stem.length() <= 5 && CVC.matcher(stem).matches()) return stemE; // move / hope / excite
        if (stem.length() >= 4) return stem;
        if (stemE.length() >= 4) return stemE;
        return "";
    }

    private static String lemmaIngFallback(String w, String stem) {
        if (stem == null || stem.length() < 2) return "";
        if (w.endsWith("ying")) {
            String ie = w.substring(0, w.length() - 4) + "ie";
            if (ie.length() >= 3) return ie;
        }
        if (w.length() >= 6 && DOUBLE_ING.matcher(w).find()) {
            String d = w.substring(0, w.length() - 4);
            return d.length() >= 3 ? d : "";
        }
        char last = stem.charAt(stem.length() - 1);
        if (last == 'w' || last == 'y' || last == 'x') return stem;
        if (last == 'v' || last == 'c' || last == 'z' || last == 'u') return stem + "e";
        if (last == 'g') {
            if (stem.endsWith("ng")) {
                char before = stem.length() >= 3 ? stem.charAt(stem.length() - 3) : 0;
                return before == 'i' ? stem : stem + "e";
            }
            return stem + "e";
        }
        if (EN_ER_EL_UR.matcher(stem).find()) return stem;
        if (CONSONANT_L.matcher(stem).find() && !RL_WL.matcher(stem).find()) return stem + "e";
        if (stem.endsWith("uad")) return stem + "e";
        if (stem.length() >= 3 && stem.length() <= 5 && CVC.matcher(stem).matches()) return stem + "e";
        if (stem.length() < 4) return "";
        return stem;
    }

    private static List<Cand> ruleCandidates(String w) {
        List<Cand> out = new ArrayList<>();
        // 复数 / 第三人称单数（-s / -es / -ies / -ves）
        if (w.length() >= 4 && w.endsWith("s") && !w.endsWith("ss") && !StudyData.isNoS(w)) {
            if (w.endsWith("ies")) {
                add(out, w, w.substring(0, w.length() - 3) + "y", LABEL_S, true, false, false);
                add(out, w, w.substring(0, w.length() - 1), LABEL_S, false, false, false);
                add(out, w, w.substring(0, w.length() - 2), LABEL_S, false, false, false);
            } else if (w.endsWith("ves")) {
                String stem = w.substring(0, w.length() - 3);
                add(out, w, w.substring(0, w.length() - 1), LABEL_S, false, false, false);
                add(out, w, stem + "fe", "复数", false, false, false);
                add(out, w, stem + "f", "复数", false, false, false);
            } else if (w.endsWith("es")) {
                // 双写 s 类（pass → passes、kiss → kisses）或 -xes/-ches/-shes/-zes/-oes（box/watch/dish/buzz/tomato）优先去 -es；其余优先去 -s（case → cases、use → uses）
                boolean preferEs = PREFER_ES.matcher(w).find();
                String a1 = w.substring(0, w.length() - 1);
                String a2 = w.substring(0, w.length() - 2);
                if (preferEs) {
                    add(out, w, a2, LABEL_S, false, false, false);
                    add(out, w, a1, LABEL_S, false, false, false);
                } else {
                    add(out, w, a1, LABEL_S, false, false, false);
                    add(out, w, a2, LABEL_S, false, false, false);
                }
                if (DOUBLE_END.matcher(a2).find()) add(out, w, a2.substring(0, a2.length() - 1), LABEL_S, true, false, false);
            } else {
                boolean ok = w.length() >= 5 && !S_FALLBACK_SKIP.matcher(w).find();
                add(out, w, w.substring(0, w.length() - 1), LABEL_S, ok, false, false);
            }
        }
        // 过去式 / 过去分词（-ed / -ied / 双写辅音）
        if (w.length() >= 4 && w.endsWith("ed") && !StudyData.isNoEd(w)) {
            String stem = w.substring(0, w.length() - 2);
            String stemE = w.substring(0, w.length() - 1);
            if (w.endsWith("ied")) {
                add(out, w, w.substring(0, w.length() - 3) + "y", LABEL_ED, false, false, false);
                add(out, w, stemE, LABEL_ED, false, false, true);
                add(out, w, stem, LABEL_ED, true, false, false);
            } else if (w.length() >= 5 && DOUBLE_ED.matcher(w).find()) {
                add(out, w, stem, LABEL_ED, false, false, false);
                add(out, w, w.substring(0, w.length() - 3), LABEL_ED, true, false, false);
            } else {
                add(out, w, stemE, LABEL_ED, false, false, false);
                add(out, w, stem, LABEL_ED, false, false, true);
                // 推测时优先“去 e 还原”（emerge / inspire / stare），再试去尾词干
                add(out, w, stemE, LABEL_ED, true, false, false);
                add(out, w, stem, LABEL_ED, true, false, false);
            }
            String fb = lemmaEdFallback(w);
            if (!fb.isEmpty()) add(out, w, fb, LABEL_ED, true, false, false);
        }
        // 现在分词 / 动名词（-ing / 双写辅音 / 去 e 加 ing）
        if (w.length() >= 5 && w.endsWith("ing") && !StudyData.isNoIng(w)) {
            String stem = w.substring(0, w.length() - 3);
            if (w.length() >= 6 && DOUBLE_ING.matcher(w).find()) {
                // 优先去双写辅音（putting → put），再试保留双写（adding → add、stuffing → stuff）
                add(out, w, w.substring(0, w.length() - 4), LABEL_ING, false, false, false);
                add(out, w, stem, LABEL_ING, false, false, true);
            } else {
                if (w.endsWith("ying")) add(out, w, w.substring(0, w.length() - 4) + "ie", LABEL_ING, true, false, false);
                if (!stem.isEmpty() && (!ENDS_VOWEL.matcher(stem).find() || stem.endsWith("u"))) {
                    add(out, w, stem + "e", LABEL_ING, false, false, false);
                }
                add(out, w, stem, LABEL_ING, false, false, true);
            }
            String fb = lemmaIngFallback(w, stem);
            if (!fb.isEmpty()) add(out, w, fb, LABEL_ING, true, false, false);
        }
        // 比较级 / 最高级（原形须为常见形容词 / 副词，避免 customer → custom 等误判）
        if (w.length() >= 5 && w.endsWith("er")) {
            if (w.endsWith("ier")) add(out, w, w.substring(0, w.length() - 3) + "y", "比较级", false, true, false);
            if (DOUBLE_ER.matcher(w).find()) add(out, w, w.substring(0, w.length() - 3), "比较级", false, true, false);
            add(out, w, w.substring(0, w.length() - 1), "比较级", false, true, false);
            add(out, w, w.substring(0, w.length() - 2), "比较级", false, true, false);
        }
        if (w.length() >= 6 && w.endsWith("est")) {
            if (w.endsWith("iest")) add(out, w, w.substring(0, w.length() - 4) + "y", "最高级", false, true, false);
            if (DOUBLE_EST.matcher(w).find()) add(out, w, w.substring(0, w.length() - 4), "最高级", false, true, false);
            add(out, w, w.substring(0, w.length() - 2), "最高级", false, true, false);
            add(out, w, w.substring(0, w.length() - 3), "最高级", false, true, false);
        }
        return out;
    }

    private static void add(List<Cand> out, String w, String base, String label, boolean fallback, boolean needPos, boolean alt) {
        if (base == null || base.length() < 3 || base.equals(w)) return;
        if (!ALPHA_ONLY.matcher(base).matches()) return;
        out.add(new Cand(base, label, fallback, needPos, alt));
    }
}
