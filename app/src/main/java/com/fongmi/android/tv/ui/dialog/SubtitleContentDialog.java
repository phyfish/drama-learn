package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDialogFragment;
import androidx.core.view.WindowCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.media3.common.C;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogDanmakuContentBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.Objects;

public final class SubtitleContentDialog {

    private PlayerManager player;
    private boolean restoreParent;
    @Nullable private String searchQuery;

    public static SubtitleContentDialog create() {
        return new SubtitleContentDialog();
    }

    public SubtitleContentDialog player(@Nullable PlayerManager player) {
        this.player = player;
        return this;
    }

    public SubtitleContentDialog restoreParent(boolean restoreParent) {
        this.restoreParent = restoreParent;
        return this;
    }

    /** 供词卡「在字幕中查找」打开字幕面板时自动带入查询词；不设置则保持原行为。 */
    public SubtitleContentDialog searchWord(@Nullable String query) {
        this.searchQuery = query;
        return this;
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) {
            if (fragment instanceof BottomSheet) {
                if (hasSearchQuery(searchQuery)) ((BottomSheet) fragment).searchWord(searchQuery);
                return;
            }
            if (fragment instanceof SideSheet) {
                if (hasSearchQuery(searchQuery)) ((SideSheet) fragment).searchWord(searchQuery);
                return;
            }
        }
        if (Util.isFullscreenLand(activity) || Util.isLeanback()) new SideSheet(player, restoreParent, searchQuery).show(manager, null);
        else new BottomSheet(player, restoreParent, searchQuery).show(manager, null);
    }

    /** 供竖屏「美剧学习」分屏嵌入同一字幕内容面板；字幕加载完全沿用原版已选轨道。 */
    public static EmbeddedPanel embed(@NonNull DialogDanmakuContentBinding binding, @Nullable PlayerManager player) {
        return new EmbeddedPanel(binding, player);
    }

    public static final class EmbeddedPanel {
        private final SubtitleContentPanel panel;

        private EmbeddedPanel(@NonNull DialogDanmakuContentBinding binding, @Nullable PlayerManager player) {
            panel = new SubtitleContentPanel(binding, player, null);
            panel.setLegacyCharsetFallback(!Util.isLeanback());
            panel.setExtendedTextFormats(!Util.isLeanback());
            panel.setWrapFullLine(!Util.isLeanback());
            panel.setSegmentLoopEnabled(!Util.isLeanback());
            panel.bind();
        }

        public void start() {
            panel.start();
        }

        public void stop() {
            panel.stop();
        }

        public void release() {
            panel.release();
        }

        public void searchWord(@NonNull String word) {
            panel.searchWordFromCard(word);
        }

        public void setCompactMode(boolean compact) {
            panel.setCompactMode(compact);
        }

        public void setLandscapeSplitMode(boolean enabled) {
            panel.setLandscapeSplitMode(enabled);
        }

        public void setWrapFullLine(boolean enabled) {
            panel.setWrapFullLine(enabled);
        }

        public void setSegmentLoopEnabled(boolean enabled) {
            panel.setSegmentLoopEnabled(enabled);
        }

        public boolean isFollowing() {
            return panel.isFollowing();
        }

        public void followCurrent() {
            panel.followCurrent();
        }

        public void setOnFollowChangeListener(@Nullable Runnable listener) {
            panel.setOnFollowChangeListener(listener);
        }
    }

    private static DialogDanmakuContentBinding inflate(LayoutInflater inflater, ViewGroup container) {
        return DialogDanmakuContentBinding.inflate(inflater, container, false);
    }

    private static boolean hasSearchQuery(@Nullable String query) {
        return query != null && !query.trim().isEmpty();
    }

    private static Bundle ownerArguments(@Nullable PlayerManager player, boolean restoreParent, @Nullable String searchQuery) {
        Bundle arguments = new Bundle();
        arguments.putBoolean("restore_parent", restoreParent);
        if (hasSearchQuery(searchQuery)) arguments.putString("word_search", searchQuery);
        if (player != null && !player.isReleased()) {
            arguments.putString("playback_id", player.getSubtitlePlaybackId());
            arguments.putString("trace", player.getPlaybackTraceId());
            arguments.putString("key", player.getKey());
            arguments.putString("url", player.getUrl());
        }
        return arguments;
    }

    @Nullable
    private static PlayerManager currentOwner(Fragment fragment, @Nullable PlayerManager existing) {
        PlayerManager candidate = fragment.getActivity() instanceof DanmakuDialog.Host host ? host.currentDanmakuPlayer() : existing;
        Bundle arguments = fragment.getArguments();
        if (candidate == null || candidate.isReleased() || arguments == null) return null;
        if (!arguments.containsKey("trace")) return candidate;
        return Objects.equals(arguments.getString("playback_id"), candidate.getSubtitlePlaybackId())
                && Objects.equals(arguments.getString("trace"), candidate.getPlaybackTraceId())
                && Objects.equals(arguments.getString("key"), candidate.getKey())
                && Objects.equals(arguments.getString("url"), candidate.getUrl()) ? candidate : null;
    }

    private static void restoreParent(Fragment fragment, @Nullable PlayerManager player, boolean restoreParent) {
        FragmentActivity activity = fragment.getActivity();
        PlayerManager owner = currentOwner(fragment, player);
        if (!restoreParent || activity == null || activity.isFinishing() || owner == null) return;
        TrackDialog.create().player(owner).type(C.TRACK_TYPE_TEXT).show(activity);
    }

    public static final class BottomSheet extends BaseBottomSheetDialog {

        private DialogDanmakuContentBinding binding;
        private SubtitleContentPanel panel;
        private PlayerManager player;
        private boolean restoreParent;

        public BottomSheet() {
        }

        @Nullable private String searchQuery;

        BottomSheet(@Nullable PlayerManager player, boolean restoreParent) {
            this(player, restoreParent, null);
        }

        BottomSheet(@Nullable PlayerManager player, boolean restoreParent, @Nullable String searchQuery) {
            this.player = player;
            this.restoreParent = restoreParent;
            this.searchQuery = searchQuery;
            setArguments(ownerArguments(player, restoreParent, searchQuery));
        }

        public void searchWord(@Nullable String query) {
            this.searchQuery = query;
            if (panel != null && hasSearchQuery(query)) panel.searchWordFromCard(query);
        }

        @Override
        public void onAttach(@NonNull Context context) {
            super.onAttach(context);
            restoreParent = getArguments() != null && getArguments().getBoolean("restore_parent");
            if (!hasSearchQuery(searchQuery) && getArguments() != null) searchQuery = getArguments().getString("word_search");
            player = currentOwner(this, player);
        }

        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            Dialog dialog = super.onCreateDialog(savedInstanceState);
            configureWindow(dialog);
            return dialog;
        }

        @Override
        public void onStart() {
            super.onStart();
            configureWindow(getDialog());
            rebindPanel();
        }

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = SubtitleContentDialog.inflate(inflater, container);
        }

        @Override
        protected void initView() {
            player = currentOwner(this, player);
            bindPanel();
        }

        @Override
        public void onResume() {
            super.onResume();
            rebindPanel();
            if (panel != null) panel.start();
        }

        @Override
        public void onPause() {
            if (panel != null) panel.stop();
            super.onPause();
        }

        @Override
        public void onDismiss(@NonNull DialogInterface dialog) {
            releasePanel();
            super.onDismiss(dialog);
            SubtitleContentDialog.restoreParent(this, player, restoreParent);
        }

        @Override
        public void onDestroyView() {
            releasePanel();
            binding = null;
            super.onDestroyView();
        }

        private void bindPanel() {
            panel = new SubtitleContentPanel(binding, player, () -> {
                restoreParent = false;
                dismissAllowingStateLoss();
            });
            panel.setLegacyCharsetFallback(!Util.isLeanback());
            panel.setExtendedTextFormats(!Util.isLeanback());
            panel.setWrapFullLine(!Util.isLeanback());
            panel.setSegmentLoopEnabled(!Util.isLeanback());
            panel.bind();
            if (hasSearchQuery(searchQuery)) panel.searchWordFromCard(searchQuery);
        }

        private void rebindPanel() {
            PlayerManager current = currentOwner(this, player);
            if (binding == null || current == player) return;
            releasePanel();
            player = current;
            bindPanel();
        }

        private void releasePanel() {
            if (panel != null) {
                panel.release();
                panel = null;
            }
        }

        @Override
        protected boolean transparent() {
            return true;
        }

        @Override
        protected boolean stableOverlay() {
            return true;
        }

        @Override
        protected void setBehavior(BottomSheetDialog dialog) {
            FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet == null) return;
            clearBackground(sheet);
            int height = getPanelHeight();
            ViewGroup.LayoutParams params = sheet.getLayoutParams();
            params.height = height;
            sheet.setLayoutParams(params);
            BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
            behavior.setPeekHeight(height);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
            behavior.setDraggable(false);
        }

        private void configureWindow(Dialog dialog) {
            if (dialog == null || dialog.getWindow() == null) return;
            Window window = dialog.getWindow();
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.setDimAmount(0f);
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            WindowCompat.setDecorFitsSystemWindows(window, true);
        }

        private void clearBackground(FrameLayout sheet) {
            int color = ResUtil.getColor(R.color.transparent);
            sheet.setBackgroundColor(color);
            if (sheet.getParent() instanceof View) ((View) sheet.getParent()).setBackgroundColor(color);
        }

        private int getPanelHeight() {
            int screen = ResUtil.getScreenHeight(requireContext());
            if (ResUtil.isLand(requireContext())) return Math.max(ResUtil.dp2px(280), Math.min(ResUtil.dp2px(460), Math.round(screen * 0.80f)));
            return Math.max(ResUtil.dp2px(380), Math.min(ResUtil.dp2px(560), Math.round(screen * 0.62f)));
        }
    }

    public static final class SideSheet extends AppCompatDialogFragment {

        private DialogDanmakuContentBinding binding;
        private SubtitleContentPanel panel;
        private PlayerManager player;
        private boolean restoreParent;

        public SideSheet() {
        }

        @Nullable private String searchQuery;

        SideSheet(@Nullable PlayerManager player, boolean restoreParent) {
            this(player, restoreParent, null);
        }

        SideSheet(@Nullable PlayerManager player, boolean restoreParent, @Nullable String searchQuery) {
            this.player = player;
            this.restoreParent = restoreParent;
            this.searchQuery = searchQuery;
            setArguments(ownerArguments(player, restoreParent, searchQuery));
        }

        public void searchWord(@Nullable String query) {
            this.searchQuery = query;
            if (panel != null && hasSearchQuery(query)) panel.searchWordFromCard(query);
        }

        @Override
        public void onAttach(@NonNull Context context) {
            super.onAttach(context);
            restoreParent = getArguments() != null && getArguments().getBoolean("restore_parent");
            if (!hasSearchQuery(searchQuery) && getArguments() != null) searchQuery = getArguments().getString("word_search");
            player = currentOwner(this, player);
        }

        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            Dialog dialog = super.onCreateDialog(savedInstanceState);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            configureWindow(dialog);
            return dialog;
        }

        @Override
        public void onStart() {
            super.onStart();
            configureWindow(getDialog());
            rebindPanel();
        }

        @Nullable
        @Override
        public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
            binding = SubtitleContentDialog.inflate(inflater, container);
            FrameLayout overlay = new FrameLayout(requireContext());
            overlay.setBackgroundColor(Color.TRANSPARENT);
            overlay.setOnClickListener(view -> dismiss());
            binding.getRoot().setClickable(true);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(getWidth(), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
            overlay.addView(binding.getRoot(), params);
            return overlay;
        }

        @Override
        public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            player = currentOwner(this, player);
            bindPanel();
        }

        @Override
        public void onResume() {
            super.onResume();
            rebindPanel();
            if (panel != null) panel.start();
        }

        @Override
        public void onPause() {
            if (panel != null) panel.stop();
            super.onPause();
        }

        @Override
        public void onDismiss(@NonNull DialogInterface dialog) {
            releasePanel();
            super.onDismiss(dialog);
            SubtitleContentDialog.restoreParent(this, player, restoreParent);
        }

        @Override
        public void onDestroyView() {
            releasePanel();
            binding = null;
            super.onDestroyView();
        }

        private void bindPanel() {
            panel = new SubtitleContentPanel(binding, player, () -> {
                restoreParent = false;
                dismissAllowingStateLoss();
            });
            panel.setLegacyCharsetFallback(!Util.isLeanback());
            panel.setExtendedTextFormats(!Util.isLeanback());
            panel.setWrapFullLine(!Util.isLeanback());
            panel.setSegmentLoopEnabled(!Util.isLeanback());
            panel.bind();
            if (hasSearchQuery(searchQuery)) panel.searchWordFromCard(searchQuery);
        }

        private void rebindPanel() {
            PlayerManager current = currentOwner(this, player);
            if (binding == null || current == player) return;
            releasePanel();
            player = current;
            bindPanel();
        }

        private void releasePanel() {
            if (panel != null) {
                panel.release();
                panel = null;
            }
        }

        private int getWidth() {
            return Math.min(ResUtil.dp2px(420), ResUtil.getScreenWidth() / 2);
        }

        private void configureWindow(Dialog dialog) {
            if (dialog == null || dialog.getWindow() == null) return;
            Window window = dialog.getWindow();
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.setDimAmount(0f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            WindowCompat.setDecorFitsSystemWindows(window, false);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            Util.hideSystemUI(window);
        }
    }
}
