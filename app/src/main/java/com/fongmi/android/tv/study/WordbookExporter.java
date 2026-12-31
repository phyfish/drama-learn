package com.fongmi.android.tv.study;

import java.util.List;

/**
 * 生词本通用单词表导出（TXT 一行一个词 / CSV / Anki TSV），与网页预览导出格式一致。
 */
public final class WordbookExporter {

    public static final String FORMAT_TXT = "txt";
    public static final String FORMAT_CSV = "csv";
    public static final String FORMAT_ANKI = "anki";

    private WordbookExporter() {
    }

    public static String build(List<WordEntry> items, String format) {
        if (items == null || items.isEmpty()) return "";
        String fmt = format == null ? FORMAT_TXT : format;
        if (FORMAT_CSV.equals(fmt)) {
            StringBuilder sb = new StringBuilder("\uFEFF");
            sb.append("word,phonetic,pos,meaning,tags\r\n");
            for (WordEntry it : items) {
                sb.append(csvCell(it.word)).append(',')
                        .append(csvCell(it.phonetic)).append(',')
                        .append(csvCell(posOf(it))).append(',')
                        .append(csvCell(it.meaning)).append(',')
                        .append(csvCell(it.tagText())).append("\r\n");
            }
            return sb.toString();
        }
        if (FORMAT_ANKI.equals(fmt)) {
            StringBuilder sb = new StringBuilder();
            for (WordEntry it : items) {
                if (sb.length() > 0) sb.append('\n');
                String pos = posOf(it);
                sb.append(it.word).append('\t').append(pos.isEmpty() ? "" : pos + " ").append(it.meaning == null ? "" : it.meaning);
            }
            return sb.toString();
        }
        StringBuilder sb = new StringBuilder();
        for (WordEntry it : items) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(it.word);
        }
        return sb.toString();
    }

    public static String extensionOf(String format) {
        return FORMAT_CSV.equals(format) ? "csv" : "txt";
    }

    public static String mimeOf(String format) {
        return FORMAT_CSV.equals(format) ? "text/csv" : "text/plain";
    }

    /** 剪贴板文本：去掉 CSV 用于 Excel 的 UTF-8 BOM 头，并把 CRLF 统一成 LF（不影响保存到文件的原始内容）。 */
    public static String forClipboard(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.startsWith("\uFEFF") ? raw.substring(1) : raw;
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** 预览文本：取剪贴板清洗后的前 maxLines 行，超出时末行补省略标记，避免长列表撑高卡片或生成超大 TextView 文本。 */
    public static String previewOf(String raw, int maxLines) {
        String s = forClipboard(raw);
        if (s.isEmpty() || maxLines <= 0) return "";
        int line = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != '\n') continue;
            line++;
            if (line >= maxLines) {
                String rest = s.substring(i + 1).trim();
                return rest.isEmpty() ? s.substring(0, i) : s.substring(0, i) + "\n…";
            }
        }
        return s.endsWith("\n") ? s.substring(0, s.length() - 1) : s;
    }

    private static String posOf(WordEntry it) {
        if (it.pos != null && !it.pos.isEmpty()) return it.pos;
        return StudyData.posForWord(it.word);
    }

    private static String csvCell(String s) {
        return "\"" + (s == null ? "" : s.replace("\"", "\"\"")) + "\"";
    }
}
