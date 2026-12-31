package com.fongmi.android.tv.ui.custom;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewParent;

import androidx.annotation.Nullable;
import androidx.media3.ui.PlayerView;

import com.fongmi.android.tv.study.MaskPolicy;
import com.fongmi.android.tv.study.MaskStore;

/**
 * 遮挡板：优先取当前视频帧做纯背景模糊，顶部与左右羽化后贴在视频底部遮住硬字幕，
 * 不再叠灰色罩层、圆角与常驻边框；取帧失败（受保护画面 / 不支持的宿主）时回退到
 * 不透明中性深灰底，避免硬字幕透出来。
 * 两态与网页预览一致：
 * - 锁定态（editing=false）：只绘制羽化模糊带，不拦截任何触摸，控制栏按钮正常使用；
 * - 编辑态（editing=true）：拦截触摸，拖动主体移动、拖四角缩放，点遮罩外回调退出编辑；
 *   仅此时显示蓝色引导边框与四角标记。
 * 挂载在 PlayerView 内部、主字幕 SubtitleView 之前，因此不会遮挡 SRT/VTT 外挂字幕。
 */
public class MaskOverlayView extends View {

    private static final long CAPTURE_INTERVAL_MS = 140L;
    private static final int MAX_CAPTURE_WIDTH = 320;

    public interface Listener {
        /** 编辑态点击遮挡板以外的区域：退出编辑。 */
        void onMaskOutside();
    }

    private final float density;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint layerPaint = new Paint();
    private final RectF rectPx = new RectF();
    private final Handler frameHandler = new Handler(Looper.getMainLooper());
    private final Runnable captureTask = this::captureFrame;

    private MaskStore store;
    private Listener listener;
    private float[] rect = MaskPolicy.defaults(false);
    private boolean enabled;
    private boolean editing;
    private int dragMode = MaskPolicy.HIT_NONE;
    private float[] dragStart;
    private float downX;
    private float downY;
    private Bitmap capturedFrame;
    private Bitmap blurredFrame;
    private BitmapShader frameShader;
    private boolean frameAvailable;
    private int frameFailures;
    private int blurLevel = MaskStore.DEFAULT_BLUR;
    private int opacityLevel = MaskStore.DEFAULT_OPACITY;
    private boolean solidFallback;

    public MaskOverlayView(Context context) {
        this(context, null);
    }

    public MaskOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = Math.max(0.5f, getResources().getDisplayMetrics().density);
        fillPaint.setStyle(Paint.Style.FILL);
        fadePaint.setStyle(Paint.Style.FILL);
        fadePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        borderPaint.setStyle(Paint.Style.STROKE);
        cornerPaint.setStyle(Paint.Style.STROKE);
        cornerPaint.setStrokeCap(Paint.Cap.SQUARE);
        cornerPaint.setColor(Color.WHITE);
        cornerPaint.setStrokeWidth(2.5f * density);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setMaskStore(MaskStore store) {
        this.store = store;
        if (store != null) {
            blurLevel = store.blurLevel();
            opacityLevel = store.opacityLevel();
            solidFallback = store.useFallbackStyle();
        }
        loadForSize();
        if (enabled) scheduleCapture(0);
    }

    /** 0 关闭模糊并回退不透明中灰；100 为最强背景模糊。 */
    public void setBlurLevel(int level) {
        int next = Math.max(0, Math.min(MaskStore.MAX_BLUR, level));
        if (next == blurLevel) return;
        blurLevel = next;
        if (capturedFrame != null) rebuildBlurredFrame();
        invalidate();
        scheduleCapture(0);
    }

    public int getBlurLevel() {
        return blurLevel;
    }

    /** 0 完全透明，100 为完整遮挡；只影响绘制透明度，不重新取帧。 */
    public void setOpacityLevel(int level) {
        int next = Math.max(0, Math.min(MaskStore.MAX_OPACITY, level));
        if (next == opacityLevel) return;
        opacityLevel = next;
        invalidate();
    }

    public int getOpacityLevel() {
        return opacityLevel;
    }

    /** 强制使用不透明深灰实底兜底（关闭真实背景模糊取帧）；false 时保持背景模糊并在取帧失败时回退。 */
    public void setSolidFallback(boolean fallback) {
        if (solidFallback == fallback) return;
        solidFallback = fallback;
        if (fallback) stopCapture();
        else scheduleCapture(0);
        invalidate();
    }

    public boolean isSolidFallback() {
        return solidFallback;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setMaskEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) editing = false;
        if (enabled) scheduleCapture(0);
        else stopCapture();
        invalidate();
    }

    public boolean isMaskEnabled() {
        return enabled;
    }

    public void setEditing(boolean editing) {
        this.editing = editing;
        if (!editing) {
            dragMode = MaskPolicy.HIT_NONE;
            dragStart = null;
        }
        invalidate();
    }

    public boolean isEditing() {
        return editing;
    }

    public float[] getMaskRect() {
        return rect.clone();
    }

    /** 当前宿主方向（按视图宽高判定，横屏 / 平板 / 分屏都适用）。 */
    public boolean isLandscapeNow() {
        return MaskPolicy.isLandscape(getWidth(), getHeight());
    }

    /** 尺寸变化（首次布局 / 旋转 / 全屏切换）后按方向重新加载位置。 */
    public void syncOrientation() {
        loadForSize();
        invalidate();
    }

    private void loadForSize() {
        if (store == null || getWidth() <= 0 || getHeight() <= 0) return;
        if (editing) return;
        rect = MaskPolicy.clamp(store.rect(isLandscapeNow()), getWidth(), getHeight(), density);
    }

    /** 重置当前方向为默认位置并保存。 */
    public void resetRect() {
        rect = MaskPolicy.clamp(MaskPolicy.defaults(isLandscapeNow()), getWidth(), getHeight(), density);
        if (store != null) store.saveRect(isLandscapeNow(), rect);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        loadForSize();
        scheduleCapture(0);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        scheduleCapture(0);
    }

    @Override
    protected void onDetachedFromWindow() {
        stopCapture();
        releaseFrames();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE) scheduleCapture(0);
        else stopCapture();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!enabled) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float[] r = MaskPolicy.clamp(rect, w, h, density);
        rectPx.set(r[0] * w, r[1] * h, (r[0] + r[2]) * w, (r[1] + r[3]) * h);
        drawMaskFill(canvas, rectPx);
        if (editing) {
            float stroke = 2f * density;
            borderPaint.setStrokeWidth(stroke);
            borderPaint.setColor(0xFF8FC0FF);
            RectF border = new RectF(rectPx);
            border.inset(stroke * 0.5f, stroke * 0.5f);
            canvas.drawRect(border, borderPaint);
            drawCorners(canvas, rectPx);
        }
    }

    private void drawMaskFill(Canvas canvas, RectF rect) {
        View video = findVideoView();
        boolean blur = !solidFallback && blurLevel > 0 && frameAvailable && frameShader != null && blurredFrame != null && video != null;
        layerPaint.setAlpha(Math.round(opacityLevel * 255f / MaskStore.MAX_OPACITY));
        if (blur) {
            int[] here = new int[2];
            int[] there = new int[2];
            getLocationInWindow(here);
            video.getLocationInWindow(there);
            Matrix matrix = new Matrix();
            matrix.setScale(video.getWidth() / (float) blurredFrame.getWidth(),
                    video.getHeight() / (float) blurredFrame.getHeight());
            matrix.postTranslate(there[0] - here[0], there[1] - here[1]);
            frameShader.setLocalMatrix(matrix);
            framePaint.setShader(frameShader);
            drawFeatheredBand(canvas, rect, framePaint, layerPaint, fadePaint);
            framePaint.setShader(null);
        } else {
            fillPaint.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    0xFF4F5155, 0xFF34363A, Shader.TileMode.CLAMP));
            drawFeatheredBand(canvas, rect, fillPaint, layerPaint, fadePaint);
            fillPaint.setShader(null);
        }
    }

    /** 把内容绘制到独立图层后，用纵向 + 横向 DST_IN 渐变把四边渐隐；layerPaint.alpha 控制整体不透明度。 */
    static void drawFeatheredBand(Canvas canvas, RectF rect, Paint contentPaint, Paint layerPaint, Paint fadePaint) {
        int save = canvas.saveLayer(rect, layerPaint);
        canvas.drawRect(rect, contentPaint);
        float feather = featherWidth(rect);
        if (feather > 0f) {
            float fy = feather / Math.max(1f, rect.height());
            // 顶部渐隐；底边保持完全不透明，避免贴近画面底部的小字幕从底边透出
            fadePaint.setShader(new LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
                    new int[]{0x00FFFFFF, 0xFFFFFFFF, 0xFFFFFFFF},
                    new float[]{0f, fy, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(rect, fadePaint);
            float fx = feather / Math.max(1f, rect.width());
            fadePaint.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.top,
                    new int[]{0x00FFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0x00FFFFFF},
                    new float[]{0f, fx, 1f - fx, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(rect, fadePaint);
        }
        fadePaint.setShader(null);
        canvas.restoreToCount(save);
    }

    private static float featherWidth(RectF rect) {
        float minSide = Math.min(rect.width(), rect.height());
        return Math.max(0f, Math.min(Math.min(rect.height() * 0.25f, rect.width() * 0.08f), minSide * 0.45f));
    }

    @Nullable
    private View findVideoView() {
        ViewParent parent = getParent();
        while (parent != null) {
            if (parent instanceof PlayerView playerView) return playerView.getVideoSurfaceView();
            parent = parent.getParent();
        }
        return null;
    }

    private void stopCapture() {
        frameHandler.removeCallbacks(captureTask);
    }

    private void scheduleCapture(long delayMs) {
        frameHandler.removeCallbacks(captureTask);
        if (shouldCapture()) frameHandler.postDelayed(captureTask, Math.max(0L, delayMs));
    }

    private boolean shouldCapture() {
        return enabled && blurLevel > 0 && !solidFallback && getVisibility() == View.VISIBLE && isAttachedToWindow()
                && getWidth() > 0 && getHeight() > 0;
    }

    private void captureFrame() {
        if (!shouldCapture()) return;
        View video = findVideoView();
        if (!(video instanceof SurfaceView) && !(video instanceof TextureView)) {
            markFrameUnavailable();
            scheduleCapture(700);
            return;
        }
        int sourceWidth = video.getWidth();
        int sourceHeight = video.getHeight();
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            markFrameUnavailable();
            scheduleCapture(300);
            return;
        }
        int targetWidth = Math.min(MAX_CAPTURE_WIDTH, sourceWidth);
        int targetHeight = Math.max(1, Math.round(targetWidth * sourceHeight / (float) sourceWidth));
        if (capturedFrame == null || capturedFrame.getWidth() != targetWidth || capturedFrame.getHeight() != targetHeight) {
            releaseFrames();
            try {
                capturedFrame = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888);
                blurredFrame = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888);
            } catch (IllegalArgumentException error) {
                markFrameUnavailable();
                scheduleCapture(700);
                return;
            }
        }
        if (video instanceof SurfaceView surface) {
            try {
                PixelCopy.request(surface, capturedFrame, this::onFrameCaptured, frameHandler);
            } catch (RuntimeException error) {
                onFrameCaptured(PixelCopy.ERROR_UNKNOWN);
            }
        } else {
            TextureView texture = (TextureView) video;
            Bitmap copied = null;
            try {
                copied = texture.getBitmap(capturedFrame);
            } catch (RuntimeException error) {
                copied = null;
            }
            onFrameCaptured(copied != null ? PixelCopy.SUCCESS : PixelCopy.ERROR_UNKNOWN);
        }
    }

    private void onFrameCaptured(int result) {
        if (!shouldCapture()) return;
        if (result == PixelCopy.SUCCESS && capturedFrame != null) {
            frameFailures = 0;
            frameAvailable = true;
            rebuildBlurredFrame();
            invalidate();
            scheduleCapture(CAPTURE_INTERVAL_MS);
        } else {
            markFrameUnavailable();
            scheduleCapture(Math.min(1400L, 200L + 160L * Math.max(1, frameFailures)));
        }
    }

    private void markFrameUnavailable() {
        frameAvailable = false;
        frameFailures++;
        frameShader = null;
        invalidate();
    }

    private void rebuildBlurredFrame() {
        if (capturedFrame == null || blurredFrame == null) return;
        if (blurLevel <= 0) {
            frameShader = null;
            frameAvailable = false;
            return;
        }
        int radius = Math.max(1, Math.round(blurLevel / 100f * 12f));
        try {
            boxBlur(capturedFrame, blurredFrame, radius);
            frameShader = new BitmapShader(blurredFrame, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            frameAvailable = true;
        } catch (RuntimeException error) {
            frameShader = null;
            frameAvailable = false;
        }
    }

    static void boxBlur(Bitmap source, Bitmap dest, int radius) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = new int[width * height];
        int[] temp = new int[pixels.length];
        source.getPixels(pixels, 0, width, 0, 0, width, height);
        blurPass(pixels, temp, width, height, radius, true);
        blurPass(temp, pixels, width, height, radius, false);
        blurPass(pixels, temp, width, height, radius, true);
        blurPass(temp, pixels, width, height, radius, false);
        dest.setPixels(pixels, 0, width, 0, 0, width, height);
    }

    private static void blurPass(int[] source, int[] dest, int width, int height, int radius, boolean horizontal) {
        int outer = horizontal ? height : width;
        int inner = horizontal ? width : height;
        int window = radius * 2 + 1;
        for (int fixed = 0; fixed < outer; fixed++) {
            int red = 0, green = 0, blue = 0;
            for (int offset = -radius; offset <= radius; offset++) {
                int value = source[horizontal ? fixed * width + clampIndex(offset, inner) : clampIndex(offset, inner) * width + fixed];
                red += (value >> 16) & 255;
                green += (value >> 8) & 255;
                blue += value & 255;
            }
            for (int index = 0; index < inner; index++) {
                int target = horizontal ? fixed * width + index : index * width + fixed;
                dest[target] = 0xFF000000 | ((red / window) << 16) | ((green / window) << 8) | (blue / window);
                int removed = source[horizontal ? fixed * width + clampIndex(index - radius, inner)
                        : clampIndex(index - radius, inner) * width + fixed];
                int added = source[horizontal ? fixed * width + clampIndex(index + radius + 1, inner)
                        : clampIndex(index + radius + 1, inner) * width + fixed];
                red += ((added >> 16) & 255) - ((removed >> 16) & 255);
                green += ((added >> 8) & 255) - ((removed >> 8) & 255);
                blue += (added & 255) - (removed & 255);
            }
        }
    }

    private static int clampIndex(int value, int size) {
        return Math.max(0, Math.min(size - 1, value));
    }

    private void releaseFrames() {
        frameShader = null;
        frameAvailable = false;
        if (capturedFrame != null) {
            capturedFrame.recycle();
            capturedFrame = null;
        }
        if (blurredFrame != null) {
            blurredFrame.recycle();
            blurredFrame = null;
        }
    }

    private void drawCorners(Canvas canvas, RectF r) {
        float len = 10f * density;
        float inset = 2f * density;
        float x1 = r.left + inset;
        float y1 = r.top + inset;
        float x2 = r.right - inset;
        float y2 = r.bottom - inset;
        // NW
        canvas.drawLine(x1, y1, x1 + len, y1, cornerPaint);
        canvas.drawLine(x1, y1, x1, y1 + len, cornerPaint);
        // NE
        canvas.drawLine(x2 - len, y1, x2, y1, cornerPaint);
        canvas.drawLine(x2, y1, x2, y1 + len, cornerPaint);
        // SW
        canvas.drawLine(x1, y2, x1 + len, y2, cornerPaint);
        canvas.drawLine(x1, y2 - len, x1, y2, cornerPaint);
        // SE
        canvas.drawLine(x2 - len, y2, x2, y2, cornerPaint);
        canvas.drawLine(x2, y2 - len, x2, y2, cornerPaint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!enabled || !editing) return false;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return false;
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                int hit = MaskPolicy.hit(rect, x, y, w, h, density, 22f * density);
                if (hit == MaskPolicy.HIT_NONE) {
                    if (listener != null) listener.onMaskOutside();
                    return true;
                }
                dragMode = hit;
                dragStart = rect.clone();
                downX = x;
                downY = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragStart == null) return true;
                float dx = x - downX;
                float dy = y - downY;
                if (dragMode == MaskPolicy.HIT_BODY) rect = MaskPolicy.move(dragStart, dx, dy, w, h, density);
                else rect = MaskPolicy.resize(dragStart, dragMode, dx, dy, w, h, density);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragStart != null) {
                    dragStart = null;
                    dragMode = MaskPolicy.HIT_NONE;
                    if (store != null) store.saveRect(isLandscapeNow(), rect);
                }
                return true;
            default:
                return true;
        }
    }
}
