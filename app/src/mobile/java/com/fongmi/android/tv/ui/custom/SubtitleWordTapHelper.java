package com.fongmi.android.tv.ui.custom;

import android.text.StaticLayout;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.text.Cue;
import androidx.media3.ui.SubtitleView;

import com.fongmi.android.tv.study.OverlayWordPolicy;

import java.lang.reflect.Field;
import java.util.List;

// 排除区坐标均使用屏幕 raw 坐标（float[]{left, top, right, bottom}），由 VideoActivity 收集控制栏与按钮矩形

/**
 * 播放画面字幕「直接点单词查词」：把一次轻点（非拖动 / 长按 / 多指）映射到画面
 * SubtitleView 当前正在绘制的英文单词。
 * <p>
 * 命中坐标直接读取 Media3 内部 CanvasSubtitleOutput 已排版好的 StaticLayout 与
 * (textLeft, textTop)，保证与屏幕上实际看到的文字位置一致（含动态字幕样式、
 * 仅中英过滤后重排、字幕位置/字号调整）。仅观察触摸流，不改变手势分发：
 * 未命中或手指移动/长按时返回 false，由调用方继续执行原有播放器手势。
 */
public final class SubtitleWordTapHelper {

    public interface Callback {
        /** 弹词卡成功则返回 true（本次抬手事件会被消费，不再触发控制栏显隐）。 */
        boolean onWordTap(@NonNull String word);
    }

    private static final float HIT_SLOP_PX = 1f;

    private static Field paintersField;
    private static Field activeCuesField;
    private static Field textLayoutField;
    private static Field textLeftField;
    private static Field textTopField;

    private final int touchSlop;
    private final int longPressTimeout;
    private final int[] locationBuffer = new int[2];

    private boolean tracking;
    private float downRawX;
    private float downRawY;
    private long downEventTime;

    public SubtitleWordTapHelper(@NonNull android.content.Context context) {
        ViewConfiguration config = ViewConfiguration.get(context);
        this.touchSlop = config.getScaledTouchSlop();
        this.longPressTimeout = ViewConfiguration.getLongPressTimeout();
    }

    /**
     * 在 mBinding.video 或 mBinding.control 的 OnTouchListener 中前置调用。
     *
     * @return true 表示本次 ACTION_UP 命中了画面字幕单词并已触发查词，调用方应取消手势并消费事件
     */
    public boolean onTouchEvent(@NonNull MotionEvent event, @Nullable SubtitleView subtitleView,
                                boolean enabled, @NonNull Callback callback) {
        return onTouchEvent(event, subtitleView, enabled, null, callback);
    }

    /**
     * @param exclusionZones 播放器按钮 / 控制栏屏幕坐标矩形列表（可为 null 或空）：
     *                       起点或终点落在任一排除区内的手势直接放行给播放器原逻辑，绝不触发查词
     */
    public boolean onTouchEvent(@NonNull MotionEvent event, @Nullable SubtitleView subtitleView,
                                boolean enabled, @Nullable List<float[]> exclusionZones,
                                @NonNull Callback callback) {
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                downEventTime = event.getEventTime();
                tracking = enabled && event.getPointerCount() == 1
                        && !OverlayWordPolicy.isInsideExclusion(downRawX, downRawY, exclusionZones);
                return false;
            case MotionEvent.ACTION_MOVE:
                if (tracking) {
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    float limit = touchSlop;
                    if (event.getPointerCount() != 1 || dx * dx + dy * dy > limit * limit) tracking = false;
                }
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                return false;
            case MotionEvent.ACTION_UP:
                float upX = event.getRawX();
                float upY = event.getRawY();
                boolean tap = tracking && enabled && event.getPointerCount() == 1
                        && event.getEventTime() - downEventTime <= longPressTimeout
                        && !OverlayWordPolicy.isInsideExclusion(upX, upY, exclusionZones);
                tracking = false;
                if (!tap || subtitleView == null) return false;
                String word = findWord(subtitleView, upX, upY);
                return word != null && callback.onWordTap(word);
            default:
                return false;
        }
    }

    public void reset() {
        tracking = false;
    }

    /**
     * 在字幕当前显示内容中查找屏幕坐标 (rawX, rawY) 下的英文单词；无命中返回 null。
     */
    @Nullable
    public String findWord(@Nullable SubtitleView subtitleView, float rawX, float rawY) {
        if (subtitleView == null || !subtitleView.isShown() || subtitleView.getHeight() <= 0) return null;
        try {
            for (int c = 0; c < subtitleView.getChildCount(); c++) {
                View child = subtitleView.getChildAt(c);
                if (child == null || child.getVisibility() != View.VISIBLE) continue;
                Field pf = resolveOutputFields(child);
                if (pf == null || activeCuesField == null) continue;
                Object pObj = pf.get(child);
                Object cObj = activeCuesField.get(child);
                if (!(pObj instanceof List) || !(cObj instanceof List)) continue;
                List<?> painters = (List<?>) pObj;
                List<?> activeCues = (List<?>) cObj;
                int count = Math.min(painters.size(), activeCues.size());
                if (count <= 0) continue;
                child.getLocationOnScreen(locationBuffer);
                float localX = rawX - locationBuffer[0];
                float localY = rawY - locationBuffer[1];
                // 后面的 cue 后绘制、层级在上，倒序优先命中上层文字
                for (int i = count - 1; i >= 0; i--) {
                    Cue cue = activeCues.get(i) instanceof Cue ? (Cue) activeCues.get(i) : null;
                    if (cue == null || cue.bitmap != null || TextUtils.isEmpty(cue.text)) continue;
                    Object painter = painters.get(i);
                    if (painter == null || !ensurePainterFields(painter)) continue;
                    StaticLayout layout = (StaticLayout) textLayoutField.get(painter);
                    if (layout == null || layout.getLineCount() <= 0 || layout.getText() == null) continue;
                    // 防御未重绘/旧 painter 残留：排版文本必须与当前激活 cue 文本一致
                    if (!layout.getText().toString().contentEquals(cue.text)) continue;
                    float rx = localX - textLeftField.getInt(painter);
                    float ry = localY - textTopField.getInt(painter);
                    if (ry < 0f || ry >= layout.getHeight() || rx < 0f || rx > layout.getWidth()) continue;
                    int line = layout.getLineForVertical((int) ry);
                    if (line < 0 || line >= layout.getLineCount()) continue;
                    if (ry < layout.getLineTop(line) || ry >= layout.getLineBottom(line)) continue;
                    int lineStart = layout.getLineStart(line);
                    int lineEnd = layout.getLineEnd(line);
                    if (lineEnd <= lineStart) continue;
                    CharSequence lineText = layout.getText().subSequence(lineStart, lineEnd);
                    OverlayWordPolicy.WordHit hit = OverlayWordPolicy.findWordAtX(
                            lineText, rx, offset -> layout.getPrimaryHorizontal(lineStart + offset), HIT_SLOP_PX);
                    if (hit != null && !hit.word.isEmpty()) return hit.word;
                }
            }
        } catch (Throwable ignored) {
            // 反射或布局异常时静默退回普通播放器点按行为
        }
        return null;
    }

    @Nullable
    private Field resolveOutputFields(@NonNull View child) {
        if (paintersField != null && activeCuesField != null
                && paintersField.getDeclaringClass().isAssignableFrom(child.getClass())) {
            return paintersField;
        }
        Field p = findField(child.getClass(), "painters", List.class);
        Field c = findField(child.getClass(), "cues", List.class);
        if (p == null || c == null) return null;
        paintersField = p;
        activeCuesField = c;
        return paintersField;
    }

    private boolean ensurePainterFields(@NonNull Object painter) {
        if (textLayoutField != null && textLeftField != null && textTopField != null) return true;
        Class<?> cls = painter.getClass();
        Field l = findField(cls, "textLayout", StaticLayout.class);
        Field x = findField(cls, "textLeft", int.class);
        Field y = findField(cls, "textTop", int.class);
        if (l == null || x == null || y == null) return false;
        textLayoutField = l;
        textLeftField = x;
        textTopField = y;
        return true;
    }

    @Nullable
    private static Field findField(Class<?> cls, String name, Class<?> type) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                Field field = cur.getDeclaredField(name);
                if (type.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    return field;
                }
                return null;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }
}
