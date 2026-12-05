package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * 头版封面：上半清晰、往下逐渐模糊，交界处用渐变 alpha 过渡（没有断层）。
 *
 * <p>实现方式：预先对缩小后的图做盒式模糊（双 pass，很快），绘制时叠在原图上，
 * 再用一条从上到下的 alpha 渐变做遮罩——数学上连续的过渡，而不是几层模糊叠出来的分界。</p>
 */
public final class CoverImageView extends View {

    /** 从卡片高度的这个比例开始进入模糊，越往下越糊。 */
    private static final float FADE_START = 0.52f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap sharp;
    private Bitmap blurred;
    private final RectF dstRect = new RectF();

    public CoverImageView(Context context) {
        super(context);
        maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
    }

    /** 整张图偏亮吗：小卡片文字分布在中部与底部，按整卡判断更稳。 */
    public static boolean isBrightOverall(Bitmap bitmap) {
        if (bitmap == null) return false;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int stepX = Math.max(1, w / 16);
        int stepY = Math.max(1, h / 12);
        long sum = 0;
        int count = 0;
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int p = bitmap.getPixel(x, y);
                sum += (long) (0.299 * ((p >> 16) & 0xff)
                        + 0.587 * ((p >> 8) & 0xff) + 0.114 * (p & 0xff));
                count++;
            }
        }
        return count > 0 && (sum / (double) count) / 255.0 > 0.58;
    }

    /** 封面偏亮吗（采样下半文字区）：亮图要用深色字，暗图用白字。 */
    public static boolean isBright(Bitmap bitmap) {
        if (bitmap == null) return false;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int stepX = Math.max(1, w / 16);
        int stepY = Math.max(1, h / 12);
        long sum = 0;
        int count = 0;
        for (int y = h / 2; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int p = bitmap.getPixel(x, y);
                sum += (long) (0.299 * ((p >> 16) & 0xff)
                        + 0.587 * ((p >> 8) & 0xff) + 0.114 * (p & 0xff));
                count++;
            }
        }
        return count > 0 && (sum / (double) count) / 255.0 > 0.62;
    }

    /** 换封面：清晰图 + 预计算的模糊图；旧的模糊位图立即回收，避免反复重建堆积。 */
    public void setCover(Bitmap bitmap) {
        Bitmap oldBlurred = blurred;
        sharp = bitmap;
        blurred = bitmap == null ? null : blur(bitmap);
        if (oldBlurred != null && oldBlurred != blurred && !oldBlurred.isRecycled()) {
            oldBlurred.recycle();
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (sharp == null || w <= 0 || h <= 0) return;
        drawCropped(canvas, sharp, w, h);
        if (blurred == null) return;
        // 模糊图整体画一遍，再用渐变 alpha 把它从 52% 高度处慢慢"透出来"。
        int sc = canvas.saveLayer(0, 0, w, h, null);
        drawCropped(canvas, blurred, w, h);
        float start = h * FADE_START;
        maskPaint.setShader(new LinearGradient(0, start, 0, h,
                new int[]{0x00000000, 0xFFFFFFFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, maskPaint);
        canvas.restoreToCount(sc);
    }

    /** CENTER_CROP 绘制，和 ImageView 的默认观感一致。 */
    private void drawCropped(Canvas canvas, Bitmap bitmap, int w, int h) {
        float scale = Math.max(w / (float) bitmap.getWidth(), h / (float) bitmap.getHeight());
        float drawW = bitmap.getWidth() * scale;
        float drawH = bitmap.getHeight() * scale;
        float left = (w - drawW) / 2f;
        float top = (h - drawH) / 2f;
        dstRect.set(left, top, left + drawW, top + drawH);
        canvas.drawBitmap(bitmap, null, dstRect, paint);
    }

    /** 缩小到 1/6 再做盒式模糊，放大回来时天然平滑，等效大半径模糊。 */
    private static Bitmap blur(Bitmap src) {
        int sw = Math.max(8, src.getWidth() / 6);
        int sh = Math.max(8, src.getHeight() / 6);
        Bitmap small = Bitmap.createScaledBitmap(src, sw, sh, true);
        Bitmap result = boxBlur(small, Math.max(1, Math.min(sw, sh) / 10));
        if (result != small) small.recycle();
        return result;
    }

    /** 双 pass 盒式模糊（水平 + 垂直），只对缩略图跑，几十毫秒内完成。 */
    private static Bitmap boxBlur(Bitmap src, int radius) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] in = new int[w * h];
        src.getPixels(in, 0, w, 0, 0, w, h);
        int[] tmp = new int[w * h];
        int[] out = new int[w * h];
        int div = radius * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            long r = 0, g = 0, b = 0, a = 0;
            for (int i = -radius; i <= radius; i++) {
                int p = in[row + Math.max(0, Math.min(w - 1, i))];
                r += (p >> 16) & 0xff;
                g += (p >> 8) & 0xff;
                b += p & 0xff;
                a += (p >>> 24);
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = ((int) (a / div) << 24) | ((int) (r / div) << 16)
                        | ((int) (g / div) << 8) | (int) (b / div);
                int pAdd = in[row + Math.min(w - 1, x + radius + 1)];
                int pSub = in[row + Math.max(0, x - radius)];
                r += ((pAdd >> 16) & 0xff) - ((pSub >> 16) & 0xff);
                g += ((pAdd >> 8) & 0xff) - ((pSub >> 8) & 0xff);
                b += (pAdd & 0xff) - (pSub & 0xff);
                a += (pAdd >>> 24) - (pSub >>> 24);
            }
        }
        for (int x = 0; x < w; x++) {
            long r = 0, g = 0, b = 0, a = 0;
            for (int i = -radius; i <= radius; i++) {
                int p = tmp[Math.max(0, Math.min(h - 1, i)) * w + x];
                r += (p >> 16) & 0xff;
                g += (p >> 8) & 0xff;
                b += p & 0xff;
                a += (p >>> 24);
            }
            for (int y = 0; y < h; y++) {
                out[y * w + x] = ((int) (a / div) << 24) | ((int) (r / div) << 16)
                        | ((int) (g / div) << 8) | (int) (b / div);
                int pAdd = tmp[Math.min(h - 1, y + radius + 1) * w + x];
                int pSub = tmp[Math.max(0, y - radius) * w + x];
                r += ((pAdd >> 16) & 0xff) - ((pSub >> 16) & 0xff);
                g += ((pAdd >> 8) & 0xff) - ((pSub >> 8) & 0xff);
                b += (pAdd & 0xff) - (pSub & 0xff);
                a += (pAdd >>> 24) - (pSub >>> 24);
            }
        }
        Bitmap result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        result.setPixels(out, 0, w, 0, 0, w, h);
        return result;
    }
}
