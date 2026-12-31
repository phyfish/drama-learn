package com.fongmi.android.tv.study;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 播放画面字幕点词查词的词边界策略（纯 Java，不依赖 Android View）。
 * <p>
 * 命中测试基于画面上实际绘制所用的 {@code StaticLayout}：调用方给出某行文本、
 * 点击横坐标（相对该行 Layout 左边缘）以及「字符偏移 → 水平坐标」解析器，
 * 用每个单词字形实际占用的水平区间 [horizontal(start), horizontal(end)] 判断命中，
 * 因此词间空格、标点和行尾空白不会误触发查词。
 */
public final class OverlayWordPolicy {

    /** 与字幕列表点词查词保持一致的英文单词定义（含 don't / friend's / well-known 等）。 */
    public static final Pattern WORD_PATTERN = Pattern.compile("[A-Za-z]+(?:['’\\-][A-Za-z]+)*");

    public interface HorizontalResolver {
        /** 返回字符偏移 offset 在该行 Layout 中的主水平坐标（与 x 同一坐标系）。 */
        float horizontal(int offset);
    }

    public static final class WordHit {
        public final String word;
        public final int start;
        public final int end;

        public WordHit(String word, int start, int end) {
            this.word = word;
            this.start = start;
            this.end = end;
        }
    }

    private OverlayWordPolicy() {
    }

    /**
     * 在给定文本与横坐标 x 下查找被点中的英文单词。
     * 若极小容差导致两个词同时候选，取中点离 x 最近的一个。
     */
    public static WordHit findWordAtX(CharSequence text, float x, HorizontalResolver resolver, float slop) {
        if (text == null || text.length() == 0 || resolver == null || Float.isNaN(x)) return null;
        float pad = Math.max(0f, slop);
        WordHit best = null;
        float bestDistance = Float.MAX_VALUE;
        Matcher matcher = WORD_PATTERN.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            int end = matcher.end();
            if (end <= start) continue;
            float x1 = resolver.horizontal(start);
            float x2 = resolver.horizontal(end);
            float left = Math.min(x1, x2) - pad;
            float right = Math.max(x1, x2) + pad;
            if (x < left || x > right) continue;
            String word = text.subSequence(start, end).toString();
            if (word.isEmpty()) continue;
            float distance = Math.abs((x1 + x2) * 0.5f - x);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = new WordHit(word, start, end);
            }
        }
        return best;
    }

    /**
     * 播放器按钮 / 控制栏排除区判断（纯 Java，屏幕 raw 坐标系）：
     * 每个元素为 {left, top, right, bottom}。落进任一排除区时返回 true，
     * 表示本次点按应优先交给播放器按钮 / 控制栏 / 原有点击显隐逻辑，不触发字幕查词。
     */
    public static boolean isInsideExclusion(float x, float y, List<float[]> zones) {
        if (Float.isNaN(x) || Float.isNaN(y)) return true;
        if (zones == null || zones.isEmpty()) return false;
        for (float[] z : zones) {
            if (z == null || z.length < 4) continue;
            if (x >= z[0] && x <= z[2] && y >= z[1] && y <= z[3]) return true;
        }
        return false;
    }
}
