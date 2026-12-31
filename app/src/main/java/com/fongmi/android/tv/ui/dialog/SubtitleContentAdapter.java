package com.fongmi.android.tv.ui.dialog;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.AdapterSubtitleContentBinding;
import com.fongmi.android.tv.player.subtitle.SubtitleTimeline;
import com.fongmi.android.tv.study.AbRepeatPolicy;
import com.fongmi.android.tv.study.DynSubPolicy;
import com.fongmi.android.tv.study.DynSubSpans;
import com.fongmi.android.tv.study.WordSearchPolicy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SubtitleContentAdapter extends RecyclerView.Adapter<SubtitleContentAdapter.ViewHolder> {

    private static final int HIGHLIGHT_COLOR = 0xFF8BE9FD;
    private static final Pattern WORD_PATTERN = Pattern.compile("[A-Za-z]+(?:['’\\-][A-Za-z]+)*");

    interface OnItemClickListener {
        void onItemClick(@NonNull SubtitleTimeline.Row row);
    }

    /** 点击字幕行里的英文单词（查词）；为 null 时不启用单词点击。 */
    interface OnWordClickListener {
        void onWordClick(@NonNull String word, @NonNull View view);
    }

    /** 字幕行右侧 A / B 复读按钮回调。 */
    interface OnAbPointListener {
        void onSetA(@NonNull SubtitleTimeline.Row row, int position);
        void onSetB(@NonNull SubtitleTimeline.Row row, int position);
    }

    private final OnItemClickListener listener;
    @Nullable private final OnWordClickListener wordListener;
    @Nullable private OnAbPointListener abListener;
    private Long abA;
    private Long abB;
    private boolean wsActive;
    private List<List<WordSearchPolicy.Span>> wsPrimary = Collections.emptyList();
    private List<List<WordSearchPolicy.Span>> wsSecondary = Collections.emptyList();
    private int wsCurrentOrdinal = -1;
    private int wsCurrentRowIndex = -1;
    private List<SubtitleTimeline.Row> items = Collections.emptyList();
    private String keyword = "";
    private long timeOffsetMs;
    private int activeIndex = RecyclerView.NO_POSITION;
    private boolean wrapFullLine;
    private boolean dynEnabled;
    private String dynMasterStyle = DynSubPolicy.MASTER_FADE;
    private Map<String, String> dynStatusIndex = Collections.emptyMap();
    private Set<String> dynListedWords = Collections.emptySet();

    SubtitleContentAdapter(@NonNull OnItemClickListener listener) {
        this(listener, null);
    }

    SubtitleContentAdapter(@NonNull OnItemClickListener listener, @Nullable OnWordClickListener wordListener) {
        this.listener = listener;
        this.wordListener = wordListener;
    }

    void setItems(@NonNull List<SubtitleTimeline.Row> items, @Nullable String keyword, long timeOffsetMs) {
        this.items = items;
        this.keyword = keyword == null ? "" : keyword.trim();
        this.timeOffsetMs = timeOffsetMs;
        this.activeIndex = RecyclerView.NO_POSITION;
        notifyDataSetChanged();
    }

    void setTimeOffsetMs(long timeOffsetMs) {
        if (this.timeOffsetMs == timeOffsetMs) return;
        this.timeOffsetMs = timeOffsetMs;
        notifyDataSetChanged();
    }

    void setOnAbPointListener(@Nullable OnAbPointListener listener) {
        this.abListener = listener;
    }

    /** 设置当前 AB 复读端点（字幕原始时间轴毫秒），变化时刷新行选中态与区间高亮。 */
    void setAbRepeat(@Nullable Long a, @Nullable Long b) {
        if (java.util.Objects.equals(this.abA, a) && java.util.Objects.equals(this.abB, b)) return;
        this.abA = a;
        this.abB = b;
        if (getItemCount() > 0) notifyItemRangeChanged(0, getItemCount());
    }

    /** 设置单词搜索匹配高亮数据；active=false 时恢复普通青色关键词字色高亮。 */
    void setWordSearchHighlights(boolean active, List<List<WordSearchPolicy.Span>> primary,
                                 List<List<WordSearchPolicy.Span>> secondary, int currentOrdinal, int currentRowIndex) {
        wsActive = active;
        wsPrimary = primary != null ? primary : Collections.emptyList();
        wsSecondary = secondary != null ? secondary : Collections.emptyList();
        wsCurrentOrdinal = currentOrdinal;
        wsCurrentRowIndex = currentRowIndex;
        if (getItemCount() > 0) notifyItemRangeChanged(0, getItemCount());
    }

    /** 上一处 / 下一处切换时只局部刷新新旧两个当前命中行（避免整表重绑闪烁）。 */
    void updateWordSearchCurrent(int currentOrdinal, int currentRowIndex) {
        int previousRow = wsCurrentRowIndex;
        wsCurrentOrdinal = currentOrdinal;
        wsCurrentRowIndex = currentRowIndex;
        if (previousRow >= 0 && previousRow < getItemCount()) notifyItemChanged(previousRow);
        if (currentRowIndex >= 0 && currentRowIndex < getItemCount() && currentRowIndex != previousRow) {
            notifyItemChanged(currentRowIndex);
        }
    }

    static long rowEndMs(@NonNull SubtitleTimeline.Row row) {
        if (row.primary() != null) return row.primary().endMs();
        return row.secondary() != null ? row.secondary().endMs() : row.startMs();
    }

    /** 被动可选：放开字幕行最大行数与末尾省略号，长句完整折行；默认 false 保持共享布局原样。 */
    void setWrapFullLine(boolean enabled) {
        if (this.wrapFullLine == enabled) return;
        this.wrapFullLine = enabled;
        if (getItemCount() > 0) notifyItemRangeChanged(0, getItemCount());
    }

    private void applyWrap(@NonNull android.widget.TextView view) {
        int lines = wrapFullLine ? 8 : 3;
        android.text.TextUtils.TruncateAt ellipsize = wrapFullLine
                ? null : android.text.TextUtils.TruncateAt.END;
        if (view.getMaxLines() != lines) view.setMaxLines(lines);
        if (view.getEllipsize() != ellipsize) view.setEllipsize(ellipsize);
    }

    /** 设置动态字幕（学习状态联动）样式参数；参数变化时刷新可见行。 */
    void setDynamicSubtitles(boolean enabled, @Nullable String masterStyle, @NonNull Map<String, String> statusIndex) {
        setDynamicSubtitles(enabled, masterStyle, statusIndex, null);
    }

    void setDynamicSubtitles(boolean enabled, @Nullable String masterStyle, @NonNull Map<String, String> statusIndex,
                             @Nullable Set<String> listedWords) {
        String style = DynSubPolicy.normalizeMasterStyle(masterStyle);
        Map<String, String> copy = statusIndex.isEmpty() ? Collections.emptyMap() : new LinkedHashMap<>(statusIndex);
        Set<String> listedCopy = listedWords == null || listedWords.isEmpty() ? Collections.emptySet() : new HashSet<>(listedWords);
        if (this.dynEnabled == enabled && this.dynMasterStyle.equals(style)
                && this.dynStatusIndex.equals(copy) && this.dynListedWords.equals(listedCopy)) return;
        this.dynEnabled = enabled;
        this.dynMasterStyle = style;
        this.dynStatusIndex = copy;
        this.dynListedWords = listedCopy;
        if (getItemCount() > 0) notifyItemRangeChanged(0, getItemCount());
    }

    int updatePlaybackPosition(long positionMs) {
        long cueTimeMs = SubtitleContentPanel.unshiftedPosition(positionMs, timeOffsetMs);
        int next = SubtitleTimeline.currentIndex(items, cueTimeMs);
        if (next == activeIndex) return activeIndex;
        int previous = activeIndex;
        activeIndex = next;
        if (previous >= 0 && previous < items.size()) notifyItemChanged(previous);
        if (next >= 0 && next < items.size()) notifyItemChanged(next);
        return activeIndex;
    }

    int nearestIndex(long positionMs) {
        if (items.isEmpty()) return RecyclerView.NO_POSITION;
        long cueTimeMs = SubtitleContentPanel.unshiftedPosition(positionMs, timeOffsetMs);
        int low = 0;
        int high = items.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (items.get(mid).startMs() <= cueTimeMs) low = mid + 1;
            else high = mid;
        }
        return Math.max(0, low - 1);
    }

    int getActiveIndex() {
        return activeIndex;
    }

    @Nullable
    SubtitleTimeline.Row getItem(int position) {
        return position >= 0 && position < items.size() ? items.get(position) : null;
    }

    /** 只读快照：供「跳句连听」从当前过滤结果构建区间队列，避免后台改表并发。 */
    List<SubtitleTimeline.Row> getItemsSnapshot() {
        return new ArrayList<>(items);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        AdapterSubtitleContentBinding binding = AdapterSubtitleContentBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        // 启用字幕行内单词点击（查词）；非单词区域仍冒泡到整行点击（跳转进度）
        binding.primary.setMovementMethod(LinkMovementMethod.getInstance());
        binding.primary.setHighlightColor(Color.TRANSPARENT);
        binding.secondary.setMovementMethod(LinkMovementMethod.getInstance());
        binding.secondary.setHighlightColor(Color.TRANSPARENT);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        SubtitleTimeline.Row row = items.get(position);
        long displayTimeMs = SubtitleContentPanel.seekPosition(row.startMs(), timeOffsetMs, -1L);
        holder.binding.time.setText(formatTime(displayTimeMs));
        long rowEndMs = rowEndMs(row);
        boolean aActive = AbRepeatPolicy.isAActive(abA, row.startMs());
        boolean bActive = AbRepeatPolicy.isBActive(abB, rowEndMs);
        boolean inRange = AbRepeatPolicy.inRange(abA, abB, row.startMs(), rowEndMs);
        boolean positionActive = position == activeIndex;
        boolean wsCurrentRow = position == wsCurrentRowIndex;
        holder.binding.time.setTextColor(wsCurrentRow ? 0xFFFDE047 : (inRange ? 0xFFFFD28A : 0xFFB4BEC9));
        holder.binding.row.setBackgroundResource(!positionActive && wsCurrentRow
                ? R.drawable.bg_ws_current_row
                : (inRange && !positionActive
                    ? R.drawable.bg_ab_row_range : R.drawable.selector_danmaku_content_row));
        bindAbButton(holder.binding.abA, aActive, true, view -> {
            if (abListener != null) abListener.onSetA(row, holder.getBindingAdapterPosition());
        });
        bindAbButton(holder.binding.abB, bActive, false, view -> {
            if (abListener != null) abListener.onSetB(row, holder.getBindingAdapterPosition());
        });
        boolean hasPrimary = row.primary() != null;
        boolean hasSecondary = row.secondary() != null;
        if (hasPrimary) {
            holder.binding.primary.setVisibility(View.VISIBLE);
            CharSequence styled = DynSubSpans.apply(row.primary().text(), dynStatusIndex, dynListedWords, dynEnabled, dynMasterStyle);
            styled = applyFieldHighlight(styled, wsActive && position < wsPrimary.size() ? wsPrimary.get(position) : null, keyword);
            holder.binding.primary.setText(linkWords(styled, holder.binding.primary));
            applyWrap(holder.binding.primary);
        } else {
            holder.binding.primary.setVisibility(View.GONE);
            holder.binding.primary.setText("");
        }
        if (hasSecondary) {
            holder.binding.secondary.setVisibility(View.VISIBLE);
            CharSequence styled = DynSubSpans.apply(row.secondary().text(), dynStatusIndex, dynListedWords, dynEnabled, dynMasterStyle);
            styled = applyFieldHighlight(styled, wsActive && position < wsSecondary.size() ? wsSecondary.get(position) : null, keyword);
            holder.binding.secondary.setText(linkWords(styled, holder.binding.secondary));
            applyWrap(holder.binding.secondary);
            ViewGroup.LayoutParams params = holder.binding.secondary.getLayoutParams();
            if (params instanceof ViewGroup.MarginLayoutParams margins) {
                int topMargin = hasPrimary ? holder.secondaryTopMargin : 0;
                if (margins.topMargin != topMargin) {
                    margins.topMargin = topMargin;
                    holder.binding.secondary.setLayoutParams(margins);
                }
            }
        } else {
            holder.binding.secondary.setVisibility(View.GONE);
            holder.binding.secondary.setText("");
        }
        boolean active = position == activeIndex;
        holder.binding.row.setSelected(active);
        holder.binding.row.setActivated(active);
        holder.binding.row.setOnClickListener(view -> listener.onItemClick(row));
    }

    private static void bindAbButton(android.widget.TextView button, boolean active, boolean isA, View.OnClickListener listener) {
        button.setBackgroundResource(!active ? R.drawable.bg_ab_point_normal
                : isA ? R.drawable.bg_ab_point_a_active : R.drawable.bg_ab_point_b_active);
        button.setTextColor(active ? 0xFFFFFFFF : 0xFFB8C4D8);
        button.setOnClickListener(listener);
    }

    static String formatTime(long timeMs) {
        long clamped = Math.max(0L, timeMs);
        long totalSeconds = clamped / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds / 60L) % 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    /** 有单词搜索区间时用黄色背景高亮（当前命中实心黄底深字），否则沿用原青色关键词高亮。 */
    private CharSequence applyFieldHighlight(@Nullable CharSequence text, @Nullable List<WordSearchPolicy.Span> spans, String query) {
        if (!wsActive || spans == null) return highlight(text == null ? null : text.toString(), query);
        if (TextUtils.isEmpty(text) || spans.isEmpty()) return text == null ? "" : text;
        SpannableStringBuilder builder = new SpannableStringBuilder(text);
        for (WordSearchPolicy.Span sp : spans) {
            if (sp.start < 0 || sp.end > builder.length() || sp.start >= sp.end) continue;
            boolean current = sp.ordinal == wsCurrentOrdinal;
            builder.setSpan(new ForegroundColorSpan(current ? 0xFF20242C : 0xFFFFE58A), sp.start, sp.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            builder.setSpan(new BackgroundColorSpan(current ? 0xFFFACC15 : 0x3DFACC15), sp.start, sp.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (current) builder.setSpan(new StyleSpan(Typeface.BOLD), sp.start, sp.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return builder;
    }

    private static CharSequence highlight(@Nullable String text, String query) {
        if (TextUtils.isEmpty(text)) return "";
        if (TextUtils.isEmpty(query)) return text;
        int start = indexOfIgnoreCase(text, query, 0);
        if (start < 0) return text;
        SpannableStringBuilder builder = new SpannableStringBuilder(text);
        while (start >= 0) {
            int end = start + query.length();
            builder.setSpan(new ForegroundColorSpan(HIGHLIGHT_COLOR), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start = indexOfIgnoreCase(text, query, end);
        }
        return builder;
    }

    /** 给字幕行里的英文单词加点击查词 span（不改变字幕原有颜色 / 下划线样式）。 */
    @Nullable
    private CharSequence linkWords(@Nullable CharSequence text, @NonNull View host) {
        if (wordListener == null || TextUtils.isEmpty(text)) return text;
        SpannableStringBuilder builder = text instanceof SpannableStringBuilder
                ? (SpannableStringBuilder) text
                : new SpannableStringBuilder(text);
        Matcher matcher = WORD_PATTERN.matcher(builder);
        while (matcher.find()) {
            final String word = matcher.group();
            int start = matcher.start();
            int end = matcher.end();
            if (start < 0 || end > builder.length()) continue;
            builder.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    if (wordListener != null) wordListener.onWordClick(word, host);
                }

                @Override
                public void updateDrawState(@NonNull TextPaint ds) {
                    // 保持原版字幕样式：不改色、不加下划线
                }
            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return builder;
    }

    private static int indexOfIgnoreCase(String text, String query, int fromIndex) {
        int limit = text.length() - query.length();
        for (int i = Math.max(0, fromIndex); i <= limit; i++) {
            if (text.regionMatches(true, i, query, 0, query.length())) return i;
        }
        return -1;
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {
        final AdapterSubtitleContentBinding binding;
        final int secondaryTopMargin;

        ViewHolder(AdapterSubtitleContentBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            ViewGroup.LayoutParams params = binding.secondary.getLayoutParams();
            this.secondaryTopMargin = params instanceof ViewGroup.MarginLayoutParams margins ? margins.topMargin : 0;
        }
    }
}
