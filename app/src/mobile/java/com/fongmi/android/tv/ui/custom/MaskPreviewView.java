package com.fongmi.android.tv.ui.custom;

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
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.study.MaskPolicy;
import com.fongmi.android.tv.study.MaskStore;

/**
 * 字幕设置里的遮挡板实时预览：绘制一块带硬字幕的示例画面，底部按 MaskPolicy 默认横条位置
 * 用与播放页相同的 Canvas 羽化 + 模糊 + 不透明度逻辑渲染遮罩，方便调参时直接判断小字硬字幕是否遮得住。
 * 示例字幕可在小字 / 双行 / 英文三种之间切换。
 */
public class MaskPreviewView extends View {

    public static final int SAMPLE_COUNT = 3;
    private static final int FRAME_WIDTH = 320;
    private static final int FRAME_HEIGHT = 180;

    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint layerPaint = new Paint();
    private final Paint fadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bandRect = new RectF();
    private final RectF frameRect = new RectF();

    private Bitmap frameBitmap;
    private Bitmap blurredBitmap;
    private BitmapShader blurShader;
    private int blurLevel = MaskStore.DEFAULT_BLUR;
    private int opacityLevel = MaskStore.DEFAULT_OPACITY;
    private int sampleIndex;
    private boolean fallbackStyle;

    public MaskPreviewView(Context context) {
        this(context, null);
    }

    public MaskPreviewView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        fillPaint.setStyle(Paint.Style.FILL);
        fadePaint.setStyle(Paint.Style.FILL);
        fadePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textStrokePaint.setTextAlign(Paint.Align.CENTER);
        textStrokePaint.setTypeface(Typeface.DEFAULT_BOLD);
        textStrokePaint.setStyle(Paint.Style.STROKE);
        textStrokePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setBlurLevel(int level) {
        int next = Math.max(0, Math.min(MaskStore.MAX_BLUR, level));
        if (next == blurLevel) return;
        blurLevel = next;
        rebuildBlur();
        invalidate();
    }

    public void setOpacityLevel(int level) {
        int next = Math.max(0, Math.min(MaskStore.MAX_OPACITY, level));
        if (next == opacityLevel) return;
        opacityLevel = next;
        invalidate();
    }

    public void setSampleIndex(int index) {
        int next = ((index % SAMPLE_COUNT) + SAMPLE_COUNT) % SAMPLE_COUNT;
        if (next == sampleIndex && frameBitmap != null) return;
        sampleIndex = next;
        rebuildFrame();
        invalidate();
    }

    public int getSampleIndex() {
        return sampleIndex;
    }

    public void setFallbackStyle(boolean fallback) {
        if (fallbackStyle == fallback) return;
        fallbackStyle = fallback;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        ensureFrame();
        frameRect.set(0f, 0f, w, h);
        canvas.drawBitmap(frameBitmap, null, frameRect, bitmapPaint);

        float[] r = MaskPolicy.defaults(false);
        bandRect.set(r[0] * w, r[1] * h, (r[0] + r[2]) * w, (r[1] + r[3]) * h);
        layerPaint.setAlpha(Math.round(opacityLevel * 255f / MaskStore.MAX_OPACITY));
        if (!fallbackStyle && blurLevel > 0 && blurShader != null) {
            Matrix matrix = new Matrix();
            matrix.setScale(w / (float) FRAME_WIDTH, h / (float) FRAME_HEIGHT);
            blurShader.setLocalMatrix(matrix);
            framePaint.setShader(blurShader);
            MaskOverlayView.drawFeatheredBand(canvas, bandRect, framePaint, layerPaint, fadePaint);
            framePaint.setShader(null);
        } else {
            fillPaint.setShader(new LinearGradient(bandRect.left, bandRect.top, bandRect.right, bandRect.bottom,
                    0xFF4F5155, 0xFF34363A, Shader.TileMode.CLAMP));
            MaskOverlayView.drawFeatheredBand(canvas, bandRect, fillPaint, layerPaint, fadePaint);
            fillPaint.setShader(null);
        }
    }

    private void ensureFrame() {
        if (frameBitmap == null) rebuildFrame();
    }

    private void rebuildFrame() {
        if (frameBitmap == null) {
            frameBitmap = Bitmap.createBitmap(FRAME_WIDTH, FRAME_HEIGHT, Bitmap.Config.ARGB_8888);
            blurredBitmap = Bitmap.createBitmap(FRAME_WIDTH, FRAME_HEIGHT, Bitmap.Config.ARGB_8888);
        }
        Canvas canvas = new Canvas(frameBitmap);
        drawSampleScene(canvas);
        drawSampleSubtitle(canvas);
        rebuildBlur();
    }

    private void drawSampleScene(Canvas canvas) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0f, 0f, FRAME_WIDTH, FRAME_HEIGHT,
                new int[]{0xFF162A44, 0xFF4B3A2D, 0xFF8B6542}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, FRAME_WIDTH, FRAME_HEIGHT, paint);
        paint.setShader(null);
        // 窗 / 灯 / 桌面与色块，让模糊和羽化有足够可辨认的细节
        paint.setColor(0xFF274E78);
        canvas.drawRect(18f, 16f, 122f, 92f, paint);
        paint.setColor(0xFF9CC6E8);
        canvas.drawRect(26f, 24f, 60f, 44f, paint);
        canvas.drawRect(68f, 52f, 112f, 82f, paint);
        paint.setColor(0xFFE8B25A);
        canvas.drawCircle(256f, 42f, 24f, paint);
        paint.setColor(0xFF6EB6A0);
        canvas.drawCircle(162f, 96f, 26f, paint);
        paint.setColor(0xFFD07A55);
        canvas.drawRect(214f, 84f, 280f, 128f, paint);
        paint.setColor(0xFF3A2A22);
        canvas.drawRect(0f, 126f, FRAME_WIDTH, FRAME_HEIGHT, paint);
        paint.setColor(0xFFBA8E61);
        canvas.drawRect(10f, 112f, 142f, 122f, paint);
        paint.setColor(0xFFF1E4CD);
        canvas.drawRect(188f, 116f, 232f, 126f, paint);
        paint.setColor(0xFF7B4B35);
        canvas.drawRect(246f, 108f, 272f, 130f, paint);
    }

    private void drawSampleSubtitle(Canvas canvas) {
        if (sampleIndex == 0) {
            drawCenteredLine(canvas, getContext().getString(R.string.player_study_mask_preview_sub_small), 156f, 11f, Color.WHITE);
        } else if (sampleIndex == 1) {
            String[] lines = getContext().getString(R.string.player_study_mask_preview_sub_two).split("\\n");
            float y = lines.length > 1 ? 148f : 156f;
            for (String line : lines) {
                drawCenteredLine(canvas, line, y, 10.5f, 0xFFFFE27A);
                y += 12f;
            }
        } else {
            drawCenteredLine(canvas, getContext().getString(R.string.player_study_mask_preview_sub_en), 156f, 10f, Color.WHITE);
        }
    }

    private void drawCenteredLine(Canvas canvas, String text, float y, float size, int color) {
        textPaint.setTextSize(size);
        textPaint.setColor(color);
        textStrokePaint.setTextSize(size);
        textStrokePaint.setColor(Color.BLACK);
        textStrokePaint.setStrokeWidth(size * 0.22f);
        canvas.drawText(text, FRAME_WIDTH * 0.5f, y, textStrokePaint);
        canvas.drawText(text, FRAME_WIDTH * 0.5f, y, textPaint);
    }

    private void rebuildBlur() {
        if (frameBitmap == null || blurredBitmap == null) return;
        if (blurLevel <= 0) {
            blurShader = null;
            return;
        }
        int radius = Math.max(1, Math.round(blurLevel / 100f * 12f));
        try {
            MaskOverlayView.boxBlur(frameBitmap, blurredBitmap, radius);
            blurShader = new BitmapShader(blurredBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            blurShader.setLocalMatrix(null);
        } catch (RuntimeException error) {
            blurShader = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        blurShader = null;
        if (frameBitmap != null) {
            frameBitmap.recycle();
            frameBitmap = null;
        }
        if (blurredBitmap != null) {
            blurredBitmap.recycle();
            blurredBitmap = null;
        }
        super.onDetachedFromWindow();
    }
}
