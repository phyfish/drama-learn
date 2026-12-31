package com.fongmi.android.tv.ui.fragment;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.FragmentSettingSubtitleBinding;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.study.MaskStore;
import com.fongmi.android.tv.study.SubLangPolicy;
import com.fongmi.android.tv.study.SubLangStore;
import com.fongmi.android.tv.setting.SubtitleServiceSetting;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.custom.MaskPreviewView;
import com.fongmi.android.tv.ui.dialog.SubtitleSettingsDialog;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

public class SettingSubtitleFragment extends BaseFragment {

    private FragmentSettingSubtitleBinding mBinding;
    private String[] subtitleLanguageLabels;
    private String[] subtitleLanguageValues;
    private int maskPreviewSample;

    public static SettingSubtitleFragment newInstance() {
        return new SettingSubtitleFragment();
    }

    private String getSwitch(boolean value) {
        return getString(value ? R.string.setting_on : R.string.setting_off);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentSettingSubtitleBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        subtitleLanguageLabels = ResUtil.getStringArray(R.array.select_subtitle_language);
        subtitleLanguageValues = ResUtil.getStringArray(R.array.select_subtitle_language_value);
        mBinding.subtitleAutoMatchText.setText(getSwitch(Setting.isSubtitleAutoMatchEnabled()));
        mBinding.subtitleLanguageText.setText(getSubtitleLanguageText());
        updateSubtitleServicesText();
        renderStudySettings();
    }

    /** 学习字幕设置卡：只读写 SubLangStore / MaskStore，不触碰原版 Setting 存储键。 */
    private void renderStudySettings() {
        if (mBinding == null || getContext() == null) return;
        String mode = SubLangStore.shared(requireContext()).mode();
        mBinding.subLangBilingualBtn.setSelected(SubLangPolicy.MODE_BILINGUAL.equals(mode));
        mBinding.subLangZhBtn.setSelected(SubLangPolicy.MODE_ZH.equals(mode));
        mBinding.subLangEnBtn.setSelected(SubLangPolicy.MODE_EN.equals(mode));
        MaskStore mask = MaskStore.shared(requireContext());
        boolean maskOn = mask.isEnabled();
        mBinding.maskSettingToggleBtn.setSelected(maskOn);
        mBinding.maskSettingToggleBtn.setText(maskOn
                ? R.string.player_study_mask_setting_disable : R.string.player_study_mask_setting_enable);
        int blur = mask.blurLevel();
        mBinding.maskSettingBlur.setProgress(blur);
        mBinding.maskSettingBlurValue.setText(blur + "%");
        int opacity = mask.opacityLevel();
        mBinding.maskSettingOpacity.setProgress(opacity);
        mBinding.maskSettingOpacityValue.setText(opacity + "%");
        boolean fallbackStyle = mask.useFallbackStyle();
        mBinding.maskStyleBlur.setSelected(!fallbackStyle);
        mBinding.maskStyleFallback.setSelected(fallbackStyle);
        mBinding.maskPreview.setBlurLevel(blur);
        mBinding.maskPreview.setOpacityLevel(opacity);
        mBinding.maskPreview.setFallbackStyle(fallbackStyle);
        mBinding.maskPreview.setSampleIndex(maskPreviewSample);
        updateMaskPreviewCounter();
    }

    private void updateMaskPreviewCounter() {
        if (mBinding == null) return;
        mBinding.maskPreviewCounter.setText(getString(R.string.player_study_mask_preview_counter_fmt,
                maskPreviewSample + 1, MaskPreviewView.SAMPLE_COUNT));
    }

    private void setStudySubLang(String mode) {
        SubLangStore.shared(requireContext()).setMode(mode);
        renderStudySettings();
    }

    private void toggleStudyMask() {
        MaskStore mask = MaskStore.shared(requireContext());
        boolean next = !mask.isEnabled();
        mask.setEnabled(next);
        renderStudySettings();
        if (next) Notify.show(R.string.player_study_mask_setting_on_hint);
        else Notify.show(R.string.player_study_mask_toast_off);
    }

    private void resetStudyMaskRect() {
        // 与网页 setMaskReset 一致：只重置当前屏幕方向的位置，保留另一方向记忆
        MaskStore.shared(requireContext()).resetRect(ResUtil.isLand(requireContext()));
        Notify.show(R.string.player_study_mask_toast_reset);
    }

    private void setStudyMaskStyle(boolean fallback) {
        MaskStore.shared(requireContext()).setFallbackStyle(fallback);
        mBinding.maskStyleBlur.setSelected(!fallback);
        mBinding.maskStyleFallback.setSelected(fallback);
        mBinding.maskPreview.setFallbackStyle(fallback);
    }

    @Override
    protected void initEvent() {
        mBinding.subtitleAutoMatch.setOnClickListener(this::setSubtitleAutoMatch);
        mBinding.subtitleLanguage.setOnClickListener(this::onSubtitleLanguage);
        mBinding.subtitleServices.setOnClickListener(view -> { if (getActivity() instanceof HomeActivity home) home.openSubtitleServices(6); });
        mBinding.subLangBilingualBtn.setOnClickListener(v -> setStudySubLang(SubLangPolicy.MODE_BILINGUAL));
        mBinding.subLangZhBtn.setOnClickListener(v -> setStudySubLang(SubLangPolicy.MODE_ZH));
        mBinding.subLangEnBtn.setOnClickListener(v -> setStudySubLang(SubLangPolicy.MODE_EN));
        mBinding.maskSettingToggleBtn.setOnClickListener(v -> toggleStudyMask());
        mBinding.maskSettingResetBtn.setOnClickListener(v -> resetStudyMaskRect());
        mBinding.maskStyleBlur.setOnClickListener(v -> setStudyMaskStyle(false));
        mBinding.maskStyleFallback.setOnClickListener(v -> setStudyMaskStyle(true));
        mBinding.maskPreviewCycle.setOnClickListener(v -> {
            maskPreviewSample = (maskPreviewSample + 1) % MaskPreviewView.SAMPLE_COUNT;
            mBinding.maskPreview.setSampleIndex(maskPreviewSample);
            updateMaskPreviewCounter();
        });
        mBinding.maskSettingBlur.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                MaskStore.shared(requireContext()).setBlurLevel(progress);
                mBinding.maskSettingBlurValue.setText(progress + "%");
                mBinding.maskPreview.setBlurLevel(progress);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        mBinding.maskSettingOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                MaskStore.shared(requireContext()).setOpacityLevel(progress);
                mBinding.maskSettingOpacityValue.setText(progress + "%");
                mBinding.maskPreview.setOpacityLevel(progress);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        renderStudySettings();
    }

    private void updateSubtitleServicesText() {
        if (mBinding != null) mBinding.subtitleServicesText.setText(getString(R.string.subtitle_service_summary, SubtitleServiceSetting.getReadyOptions().size()));
    }

    private void setSubtitleAutoMatch(View view) {
        Setting.putSubtitleAutoMatchEnabled(!Setting.isSubtitleAutoMatchEnabled());
        mBinding.subtitleAutoMatchText.setText(getSwitch(Setting.isSubtitleAutoMatchEnabled()));
    }

    private void onSubtitleLanguage(View view) {
        SubtitleSettingsDialog.showPreferredLanguage(requireActivity(), subtitleLanguageLabels, subtitleLanguageValues, Setting.getSubtitlePreferredLanguage(), value -> {
            Setting.putSubtitlePreferredLanguage(value);
            mBinding.subtitleLanguageText.setText(getSubtitleLanguageText());
        });
    }

    private String getSubtitleLanguageText() {
        int index = getSubtitleLanguageIndex();
        return subtitleLanguageLabels != null && index >= 0 && index < subtitleLanguageLabels.length ? subtitleLanguageLabels[index] : Setting.getSubtitlePreferredLanguage();
    }

    private int getSubtitleLanguageIndex() {
        if (subtitleLanguageValues == null) return 0;
        for (int i = 0; i < subtitleLanguageValues.length; i++) if (TextUtils.equals(subtitleLanguageValues[i], Setting.getSubtitlePreferredLanguage())) return i;
        return 0;
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (!hidden) initView();
    }
}
