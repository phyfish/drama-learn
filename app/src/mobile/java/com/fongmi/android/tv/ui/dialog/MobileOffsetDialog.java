package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.media3.common.C;
import androidx.fragment.app.FragmentActivity;

import com.fongmi.android.tv.databinding.DialogOffsetFloatingBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.slider.Slider;

import java.util.Locale;

/**
 * 手机版横屏「时间轴（字幕/音频偏移）」紧凑非模态悬浮小条：
 * 默认放左上角可拖动，彻底让开底部主字幕区；竖屏与 leanback 不走这里。
 */
public final class MobileOffsetDialog {

    @Nullable private static Dialog active;

    private MobileOffsetDialog() {
    }

    /** 供 OffsetDialog 的被动 FloatingLauncher 调用；返回 true 表示已接管本次展示。 */
    public static boolean showIfLandscape(FragmentActivity activity, PlayerManager player, int type) {
        if (activity == null || player == null || activity.isFinishing() || activity.isDestroyed()) return false;
        if (Util.isLeanback() || !ResUtil.isLand(activity)) return false;
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) {
            if (f instanceof TrackDialog && f instanceof androidx.fragment.app.DialogFragment dialogFragment) {
                dialogFragment.dismissAllowingStateLoss();
            }
        }
        if (activity instanceof VideoActivity videoActivity) videoActivity.hideControlForStudyOverlay();
        dismissActive();
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        DialogOffsetFloatingBinding binding = DialogOffsetFloatingBinding.inflate(dialog.getLayoutInflater());
        dialog.setContentView(binding.getRoot());
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);
        Window window = dialog.getWindow();
        if (window == null) return false;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0f);
        window.setFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        WindowManager.LayoutParams lp = window.getAttributes();
        int margin = ResUtil.dp2px(12);
        int width = Math.min(ResUtil.dp2px(420),
                Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.56f));
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = margin;
        lp.y = margin;
        lp.width = width;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        window.setAttributes(lp);

        long initialMs = type == C.TRACK_TYPE_AUDIO ? player.getAudioOffsetMs() : player.getTextOffsetMs();
        Slider slider = binding.slider;
        slider.setValue(Math.max(slider.getValueFrom(), Math.min(slider.getValueTo(), initialMs)));
        binding.offsetTitle.setText(activity.getString(type == C.TRACK_TYPE_AUDIO ? com.fongmi.android.tv.R.string.offset_audio
                : com.fongmi.android.tv.R.string.offset_text) + "  " + format(initialMs));
        slider.addOnChangeListener((source, value, fromUser) -> {
            if (!fromUser) return;
            long ms = Math.round(value / 100f) * 100L;
            if (type == C.TRACK_TYPE_AUDIO) player.setAudioOffsetMs(ms);
            else player.setTextOffsetMs(ms);
            binding.offsetTitle.setText(activity.getString(type == C.TRACK_TYPE_AUDIO ? com.fongmi.android.tv.R.string.offset_audio
                    : com.fongmi.android.tv.R.string.offset_text) + "  " + format(ms));
        });
        binding.reset.setOnClickListener(v -> {
            slider.setValue(0f);
            if (type == C.TRACK_TYPE_AUDIO) player.setAudioOffsetMs(0);
            else player.setTextOffsetMs(0);
            binding.offsetTitle.setText(activity.getString(type == C.TRACK_TYPE_AUDIO ? com.fongmi.android.tv.R.string.offset_audio
                    : com.fongmi.android.tv.R.string.offset_text) + "  " + format(0));
        });
        binding.close.setOnClickListener(v -> dialog.dismiss());

        // 按住标题行拖动位置，限制在屏幕可视范围内
        final float[] drag = new float[4]; // startX, startY, originX, originY
        binding.offsetTitle.setOnTouchListener((v, event) -> {
            Window w = dialog.getWindow();
            if (w == null) return false;
            WindowManager.LayoutParams params = w.getAttributes();
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                drag[0] = event.getRawX();
                drag[1] = event.getRawY();
                drag[2] = params.x;
                drag[3] = params.y;
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                int maxX = Math.max(0, activity.getResources().getDisplayMetrics().widthPixels
                        - binding.getRoot().getWidth() - margin);
                int maxY = Math.max(0, activity.getResources().getDisplayMetrics().heightPixels
                        - binding.getRoot().getHeight() - margin);
                params.x = Math.max(margin, Math.min(maxX,
                        Math.round(drag[2] + event.getRawX() - drag[0])));
                params.y = Math.max(margin, Math.min(maxY,
                        Math.round(drag[3] + event.getRawY() - drag[1])));
                w.setAttributes(params);
                return true;
            }
            return action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        });
        dialog.setOnDismissListener(d -> {
            if (active == d) active = null;
        });
        active = dialog;
        dialog.show();
        return true;
    }

    public static void dismissActive() {
        Dialog d = active;
        active = null;
        if (d != null && d.isShowing()) d.dismiss();
    }

    private static String format(long ms) {
        return String.format(Locale.getDefault(), "%+.1fs", ms / 1000f);
    }
}
