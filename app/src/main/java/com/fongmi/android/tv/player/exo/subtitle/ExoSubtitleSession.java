package com.fongmi.android.tv.player.exo.subtitle;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.metadata.MetadataOutput;
import androidx.media3.exoplayer.text.TextOutput;
import androidx.media3.exoplayer.text.TextRenderer;
import androidx.media3.exoplayer.trackselection.TrackSelector;
import androidx.media3.exoplayer.video.VideoRendererEventListener;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;

import com.fongmi.android.tv.bean.Track;
import com.fongmi.android.tv.player.exo.ExoUtil;
import com.fongmi.android.tv.player.exo.TrackUtil;
import com.fongmi.android.tv.player.subtitle.SubtitleViewStyle;
import com.fongmi.android.tv.setting.PlayerSetting;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** One player's secondary subtitle state; the Activity owns only the currently attached View. */
public final class ExoSubtitleSession {
    private final Handler handler = new Handler(Looper.getMainLooper());
    @Nullable private DualSubtitleTrackSelector selector;
    @Nullable private PlayerView host;
    @Nullable private SubtitleView view;
    private List<Cue> cues = Collections.emptyList();
    private List<Cue> rawSecondaryCues = Collections.emptyList();
    private boolean preserveSecondarySpans;
    @Nullable private volatile Consumer<String> secondaryCueListener;
    private volatile String currentSecondaryText = "";
    private volatile boolean released;
    /** 被动可选：移动端学习功能注入的副字幕文本染色/语言过滤钩子；默认 null 时原样渲染，leanback 不设置。 */
    @Nullable private volatile Function<List<Cue>, List<Cue>> cueTransformer;
    /** 被动可选：移动端注入的主字幕源头转换器（语言过滤 + 动态染色）；默认 null 时逐字透传，leanback 不设置。 */
    @Nullable private volatile Function<CueGroup, CueGroup> primaryCueTransformer;
    @Nullable private TextOutput primaryTextDelegate;
    private CueGroup lastRawPrimaryGroup = CueGroup.EMPTY_TIME_ZERO;

    public TrackSelector wrapTrackSelector(TrackSelector delegate) {
        if (selector != null) throw new IllegalStateException("Subtitle session already has a selector");
        return selector = new DualSubtitleTrackSelector(delegate);
    }

    public RenderersFactory wrapRenderersFactory(RenderersFactory factory) {
        return new RenderersFactory() {
            @Override
            public Renderer[] createRenderers(
                    Handler eventHandler,
                    VideoRendererEventListener video,
                    AudioRendererEventListener audio,
                    TextOutput primaryText,
                    MetadataOutput metadata) {
                TextOutput wrappedPrimary = group -> {
                    lastRawPrimaryGroup = group != null ? group : CueGroup.EMPTY_TIME_ZERO;
                    primaryTextDelegate = primaryText;
                    Function<CueGroup, CueGroup> transformer = primaryCueTransformer;
                    CueGroup toSend = lastRawPrimaryGroup;
                    if (transformer != null) {
                        try {
                            CueGroup transformed = transformer.apply(lastRawPrimaryGroup);
                            if (transformed != null) toSend = transformed;
                        } catch (Throwable ignored) {
                            toSend = lastRawPrimaryGroup;
                        }
                    }
                    primaryText.onCues(toSend);
                };
                Renderer[] original = factory.createRenderers(eventHandler, video, audio, wrappedPrimary, metadata);
                if (selector == null) throw new IllegalStateException("Create the subtitle selector first");
                selector.setSecondaryRendererIndex(original.length);
                // Keep a real TextRenderer so Media3 still handles offset, final-stream and scheduling.
                // The existing observer supplies stream identity, protecting against queued old Cues.
                TextRenderer secondary = new TextRenderer(cueGroup -> { }, null);
                secondary.setObserver(new SecondaryObserver(selector));
                Renderer[] result = Arrays.copyOf(original, original.length + 1);
                result[original.length] = secondary;
                return result;
            }

            @Override
            @Nullable
            public Renderer createSecondaryRenderer(
                    Renderer renderer,
                    Handler eventHandler,
                    VideoRendererEventListener video,
                    AudioRendererEventListener audio,
                    TextOutput primaryText,
                    MetadataOutput metadata) {
                return factory.createSecondaryRenderer(renderer, eventHandler, video, audio, primaryText, metadata);
            }
        };
    }

    public boolean isPrimarySelected(Format format) {
        return selector != null && selector.isPrimarySelected(format);
    }

    public boolean isSecondarySelected(Format format) {
        return selector != null && selector.isSecondarySelected(format);
    }

    public boolean selectSecondary(Player player, Track track) {
        if (released || selector == null || track == null) return false;
        TrackSelectionOverride override = track.isDisabled() ? null : TrackUtil.findOverride(player, track);
        if (!track.isDisabled() && override == null) return false;
        DualSubtitleTrackSelector.Request previous = selector.request();
        if (!selector.setSecondaryOverride(override)) return false;
        if (previous != selector.request()) clearCues();
        return true;
    }

    public boolean canSelectPrimary(Player player, Track track) {
        if (selector == null || track.getType() != C.TRACK_TYPE_TEXT || track.isDisabled() || !track.isSelected()) {
            return true;
        }
        TrackSelectionOverride override = TrackUtil.findOverride(player, track);
        TrackSelectionOverride secondary = selector.request().override;
        return override == null || secondary == null || !secondary.mediaTrackGroup.equals(override.mediaTrackGroup);
    }

    /** Called before replacing media, stopping or resetting track preferences. */
    public void reset() {
        if (selector != null) selector.reset();
        clearCues();
    }

    public void attach(PlayerView host) {
        if (released) return;
        if (this.host != host) {
            detach();
            this.host = host;
        }
        updateView();
    }

    public void detach() {
        if (view != null && view.getParent() instanceof ViewGroup parent) parent.removeView(view);
        view = null;
        host = null;
    }

    public void release() {
        released = true;
        handler.removeCallbacksAndMessages(null);
        cues = Collections.emptyList();
        rawSecondaryCues = Collections.emptyList();
        currentSecondaryText = "";
        cueTransformer = null;
        primaryCueTransformer = null;
        primaryTextDelegate = null;
        lastRawPrimaryGroup = CueGroup.EMPTY_TIME_ZERO;
        Consumer<String> listener = secondaryCueListener;
        secondaryCueListener = null;
        if (listener != null) listener.accept("");
        detach();
    }

    public void setSecondaryCueListener(@Nullable Consumer<String> listener) {
        secondaryCueListener = listener;
    }

    /** 被动可选：设置或清除副字幕渲染前转换器（输入为 atTop 后的 Cue 列表，返回值写入顶部 SubtitleView）。 */
    public void setCueTransformer(@Nullable Function<List<Cue>, List<Cue>> transformer) {
        cueTransformer = transformer;
        runUpdateViewOnMain();
    }

    /** 被动可选：按当前 cueTransformer 重新渲染一次副字幕视图。 */
    public void reapplyCues() {
        runUpdateViewOnMain();
    }

    /** 手机端富文本字幕：把原始 Span 保留到顶部副字幕；默认 false 保持既有纯文本行为。 */
    public void setPreserveSecondarySpans(boolean preserve) {
        if (preserveSecondarySpans == preserve) return;
        preserveSecondarySpans = preserve;
        Runnable action = () -> {
            if (released) return;
            rebuildSecondaryCues();
            updateView();
        };
        if (Looper.myLooper() == Looper.getMainLooper()) action.run();
        else handler.post(action);
    }

    /** 被动可选：主字幕源头转换器是否已启用（供调用方避免二次写 SubtitleView）。 */
    public boolean hasPrimaryCueTransformer() {
        return primaryCueTransformer != null;
    }

    /** 被动可选：设置主字幕源头转换器；设置后立即用缓存的原始 CueGroup 重推一次，避免先闪原字幕。 */
    public void setPrimaryCueTransformer(@Nullable Function<CueGroup, CueGroup> transformer) {
        primaryCueTransformer = transformer;
        reapplyPrimaryCues();
    }

    /** 被动可选：用缓存的原始双语 CueGroup 同步重推一次过滤后的主字幕（无转换器时原样不动）。 */
    public void reapplyPrimaryCues() {
        if (released) return;
        Runnable action = () -> {
            if (released) return;
            Function<CueGroup, CueGroup> transformer = primaryCueTransformer;
            TextOutput delegate = primaryTextDelegate;
            if (transformer == null || delegate == null) return;
            CueGroup raw = lastRawPrimaryGroup;
            try {
                CueGroup out = transformer.apply(raw);
                delegate.onCues(out != null ? out : raw);
            } catch (Throwable ignored) {
                delegate.onCues(raw);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) action.run();
        else handler.post(action);
    }

    /** 被动可选：当前顶部副字幕 SubtitleView（未创建或已 detach 时为 null），供画面点词定位。 */
    @Nullable
    public SubtitleView getSubtitleView() {
        return view;
    }

    private void runUpdateViewOnMain() {
        if (released) return;
        if (Looper.myLooper() == Looper.getMainLooper()) updateView();
        else handler.post(this::updateView);
    }

    public String getCurrentSecondaryText() {
        return currentSecondaryText;
    }

    public static String extractPlainText(@Nullable List<Cue> input) {
        if (input == null || input.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        for (Cue cue : input) {
            if (cue == null || cue.text == null) continue;
            String line = cue.text.toString().trim();
            if (line.isEmpty()) continue;
            if (text.length() > 0) text.append('\n');
            text.append(line);
        }
        return text.toString();
    }

    private void clearCues() {
        cues = Collections.emptyList();
        rawSecondaryCues = Collections.emptyList();
        updateView();
        notifySecondaryText("");
    }

    private void updateView() {
        if (view == null && !cues.isEmpty() && host != null) {
            SubtitleView primary = host.getSubtitleView();
            if (primary == null || !(primary.getParent() instanceof ViewGroup parent)) return;
            view = new SubtitleView(host.getContext());
            view.setStyle(ExoUtil.getCaptionStyle());
            view.setApplyEmbeddedStyles(false);
            view.setApplyEmbeddedFontSizes(false);
            view.setFocusable(false);
            view.setClickable(false);
            view.setSaveEnabled(false);
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ViewGroup.LayoutParams params = primary.getLayoutParams() instanceof FrameLayout.LayoutParams original
                    ? new FrameLayout.LayoutParams(original) : new ViewGroup.LayoutParams(primary.getLayoutParams());
            parent.addView(view, parent.indexOfChild(primary) + 1, params);
        }
        if (view != null) {
            // 副字幕轨（顶部轨）同步用户设置的字号与位图缩放；位置保持顶部，不受底部字幕 bottomPosition 影响
            SubtitleViewStyle.applySize(view, PlayerSetting.getSubtitleTextSize());
            Function<List<Cue>, List<Cue>> transformer = cueTransformer;
            List<Cue> rendered = cues;
            if (transformer != null) {
                try {
                    List<Cue> out = transformer.apply(cues);
                    if (out != null) rendered = out;
                } catch (Throwable ignored) {
                    rendered = cues;
                }
            }
            view.setCues(rendered);
        }
    }

    /** 用户调整字幕大小后刷新顶部副字幕视图（若当前已创建）。 */
    public void applyStyle() {
        handler.post(() -> {
            if (released || view == null) return;
            SubtitleViewStyle.applySize(view, PlayerSetting.getSubtitleTextSize());
        });
    }

    private void publish(DualSubtitleTrackSelector source, DualSubtitleTrackSelector.Request request, CueGroup group) {
        handler.post(() -> {
            if (released || selector != source || source.request() != request) return;
            rawSecondaryCues = group.cues == null ? Collections.emptyList() : new ArrayList<>(group.cues);
            rebuildSecondaryCues();
            updateView();
            notifySecondaryText(extractPlainText(group.cues));
        });
    }

    private void rebuildSecondaryCues() {
        cues = preserveSecondarySpans
                ? SecondarySubtitleCues.atTopPreservingSpans(rawSecondaryCues)
                : SecondarySubtitleCues.atTop(rawSecondaryCues);
    }

    private void notifySecondaryText(String text) {
        String normalized = text == null ? "" : text;
        currentSecondaryText = normalized;
        Consumer<String> listener = secondaryCueListener;
        if (listener != null) listener.accept(normalized);
    }

    private final class SecondaryObserver implements TextRenderer.Observer {
        private final DualSubtitleTrackSelector source;
        @Nullable private TextRenderer.Stream reading;
        @Nullable private TextRenderer.Stream previous;
        private long readingMediaGeneration = -1;
        private long previousMediaGeneration = -1;

        SecondaryObserver(DualSubtitleTrackSelector source) {
            this.source = source;
        }

        @Override
        public void onStream(TextRenderer.Stream stream, long generation) {
            // Read-ahead can replace the input while the previous stream is still on screen.
            // Keep both identities, but never relabel an old source with a new request's epoch.
            previous = reading;
            previousMediaGeneration = readingMediaGeneration;
            reading = stream;
            readingMediaGeneration = source.request().mediaGeneration;
        }
        @Override public void onReset(TextRenderer.Stream stream, long generation, long positionUs) { }
        @Override public void onSample(TextRenderer.Stream stream, long generation, Format format, ByteBuffer data, long timeUs) { }
        @Override public void onClock(TextRenderer.Stream reading, @Nullable TextRenderer.Stream displaying,
                                      long generation, long positionUs, long textOffsetUs, boolean started, boolean ended) { }

        @Override
        public void onCues(@Nullable TextRenderer.Stream stream, long generation, CueGroup group) {
            if (released) return;
            DualSubtitleTrackSelector.Request current = source.request();
            if (current.override == null || stream == null || !current.accepts(stream.format)) return;
            long mediaGeneration = stream == reading ? readingMediaGeneration
                    : stream == previous ? previousMediaGeneration : -1;
            if (mediaGeneration != current.mediaGeneration) return;
            publish(source, current, group);
        }

        @Override
        public void onDisabled(long generation) {
            reading = previous = null;
            readingMediaGeneration = previousMediaGeneration = -1;
            if (!released) publish(source, source.request(), CueGroup.EMPTY_TIME_ZERO);
        }
    }
}
