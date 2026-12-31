package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.ui.SubtitleView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.databinding.DialogSubtitleBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.exo.subtitle.ExoSubtitleSession;
import com.fongmi.android.tv.player.subtitle.SubtitleScalePolicy;
import com.fongmi.android.tv.player.subtitle.SubtitleViewStyle;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.github.bassaer.library.MDColor;

public final class SubtitleDialog extends BaseBottomSheetDialog {

    private DialogSubtitleBinding binding;
    private SubtitleView subtitleView;
    private Runnable searchAction;
    private PlayerManager player;

    public static SubtitleDialog create() {
        return new SubtitleDialog();
    }

    public SubtitleDialog view(SubtitleView subtitleView) {
        this.subtitleView = subtitleView;
        return this;
    }

    public SubtitleDialog search(Runnable searchAction) {
        this.searchAction = searchAction;
        return this;
    }

    public SubtitleDialog player(PlayerManager player) {
        this.player = player;
        return this;
    }

    public void show(FragmentActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof SubtitleDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    private boolean isFull() {
        return Util.isFullscreen(getActivity());
    }

    @Override
    protected boolean transparent() {
        return isFull();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogSubtitleBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        int count = binding.getRoot().getChildCount();
        if (isFull()) for (int i = 0; i < count; i++) ((ImageView) binding.getRoot().getChildAt(i)).getDrawable().setTint(MDColor.WHITE);
        binding.search.setVisibility(searchAction == null ? View.GONE : View.VISIBLE);
    }

    @Override
    protected void initEvent() {
        binding.up.setOnClickListener(this::onUp);
        binding.down.setOnClickListener(this::onDown);
        binding.large.setOnClickListener(this::onLarge);
        binding.small.setOnClickListener(this::onSmall);
        binding.reset.setOnClickListener(this::onReset);
        binding.search.setOnClickListener(this::onSearch);
    }

    private void onUp(View view) {
        applyStyle(PlayerSetting.getSubtitleTextSize(), SubtitleScalePolicy.nextPosition(currentPosition(), 1));
    }

    private void onDown(View view) {
        applyStyle(PlayerSetting.getSubtitleTextSize(), SubtitleScalePolicy.nextPosition(currentPosition(), -1));
    }

    private void onLarge(View view) {
        applyStyle(SubtitleScalePolicy.nextTextSize(currentTextSize(), 1), PlayerSetting.getSubtitlePosition());
    }

    private void onSmall(View view) {
        applyStyle(SubtitleScalePolicy.nextTextSize(currentTextSize(), -1), PlayerSetting.getSubtitlePosition());
    }

    private void onReset(View view) {
        applyStyle(0.0f, 0.0f);
    }

    private float currentTextSize() {
        return SubtitleScalePolicy.effectiveTextSize(PlayerSetting.getSubtitleTextSize());
    }

    private float currentPosition() {
        return SubtitleScalePolicy.clampPosition(PlayerSetting.getSubtitlePosition());
    }

    /**
     * 统一把字号/位置同时应用到所有字幕渲染路径，不再因 native/非 native 分支各改一半而漏项：
     * <ul>
     *   <li>引擎原生字幕（libass ASS fontScale / mpv sub-scale 与 sub-pos）；</li>
     *   <li>主 SubtitleView 文本字幕（SRT/VTT/TTML/内嵌文本轨）与位图字幕（PGS/VobSub/DVD 等，经 addTextSize 同步 bitmapSizeScale）；</li>
     *   <li>副字幕轨顶部 SubtitleView（保持顶部位置，同步缩放字号与位图）；</li>
     *   <li>共享偏好 PlayerSetting（主/副字幕、换集、重建 PlayerView 后保持一致）。</li>
     * </ul>
     */
    private void applyStyle(float textSize, float position) {
        PlayerSetting.putSubtitleTextSize(textSize);
        PlayerSetting.putSubtitlePosition(position);
        if (player != null) {
            player.setSubtitleStyle(textSize, position);
            ExoSubtitleSession secondary = player.getSubtitleSession();
            if (secondary != null) secondary.applyStyle();
        }
        SubtitleViewStyle.apply(subtitleView, textSize, position, true);
    }

    private void onSearch(View view) {
        if (searchAction == null) return;
        dismiss();
        App.post(searchAction::run, 100);
    }

    @Override
    public void onResume() {
        super.onResume();
        getDialog().getWindow().setLayout(ResUtil.dp2px(isFull() ? 232 : 216), -1);
    }
}
