package com.dsh.gamedock.ui.theme;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;

import com.dsh.gamedock.ui.Ui;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Miuix G2 连续超椭圆（Squircle）几何引擎与纯色/微光超椭圆表面绘制器。
 *
 * <p>Adapted from compose-miuix-ui/miuix ({@code SquircleGeometry.kt}, {@code GlassShape.kt}),
 * Apache-2.0 License.</p>
 *
 * <p>核心特性：</p>
 * <ul>
 *   <li>与官方 {@code DEFAULT_SQUIRCLE_EXTENSION = 1.1f} 完全一致的 6 段三次贝塞尔平滑圆角；</li>
 *   <li>内置 {@code enforceConvexCorner} 严格顺时针凸包修正，保证 Skia {@code Path.isConvex} 为真，
 *       可在 Android 11+ 直接用于硬件抗锯齿 {@code Outline.setPath} 与 {@code Canvas.clipPath}；</li>
 *   <li>精确输出 {@code MaterialAgsl.GlassSilhouetteSdf} 所需的
 *       {@code in_topLeft / in_topRight / in_bottomRight / in_bottomLeft} 4 元组参数，
 *       确保 CPU 路径裁剪与 GPU AGSL 玻璃/边缘高光着色器亚像素级完全重合。</li>
 * </ul>
 */
public final class MiuixSquircle {

    public static final float DEFAULT_EXTENSION = 1.1f;
    public static final float MIN_EXTENSION = 1.0f;
    public static final float MAX_EXTENSION = 2.0f;

    // Distance from either rectangle edge to the 45° point on a unit-radius circular corner.
    private static final float CIRCULAR_DIAGONAL_INSET = 0.29289323f;
    private static final float LN_HALF = -0.6931472f;
    private static final int HALF_CORNER_SEGMENTS = 3;
    private static final int HALF_CORNER_POINT_COUNT = HALF_CORNER_SEGMENTS * 3 + 1;
    private static final int CORNER_POINT_COUNT = HALF_CORNER_SEGMENTS * 2 * 3 + 1;
    private static final int ANCHOR_COUNT = HALF_CORNER_SEGMENTS * 2 + 1;
    private static final float FLOAT_ULP_SCALE = 1.1920929e-7f;
    private static final float FLOAT_MIN_NORMAL = 1.1754944e-38f;

    private static final float DEFAULT_SMOOTHING = smoothingForScale(DEFAULT_EXTENSION);

    private static final UnitCorner SYMMETRIC_UNIT = buildUnitCorner(DEFAULT_SMOOTHING, DEFAULT_SMOOTHING);
    private static final UnitCorner HORIZONTAL_CAP_UNIT = buildUnitCorner(DEFAULT_SMOOTHING, 0f);
    private static final UnitCorner VERTICAL_CAP_UNIT = buildUnitCorner(0f, DEFAULT_SMOOTHING);

    private static final AtomicReference<Scratch> SCRATCH_SLOT = new AtomicReference<>(new Scratch());

    private MiuixSquircle() {
    }

    public static float sanitizeExtension(float extension) {
        if (Float.isNaN(extension)) return DEFAULT_EXTENSION;
        return Math.max(MIN_EXTENSION, Math.min(MAX_EXTENSION, extension));
    }

    public static float smoothingForExtension(float extension) {
        return extension == DEFAULT_EXTENSION ? DEFAULT_SMOOTHING : smoothingForScale(extension);
    }

    private static float smoothingForScale(float scale) {
        if (scale <= 1f) return 0f;
        double denom = Math.log1p(-CIRCULAR_DIAGONAL_INSET / (double) scale);
        float val = (float) (LN_HALF / denom - 2.0);
        return Math.max(0f, val);
    }

    public static float cornerSpan(float radius, float halfAxis, float extension) {
        if (radius <= 0f) return 0f;
        if (extension > 1f) {
            return Math.min(radius * extension, radius + (halfAxis - radius) * 0.5f);
        }
        return radius;
    }

    public static boolean hasExtendedCorners(float width, float height,
                                             float tl, float tr, float br, float bl) {
        float halfMax = Math.max(width, height) * 0.5f;
        return (tl > 0f && tl < halfMax) || (tr > 0f && tr < halfMax)
                || (br > 0f && br < halfMax) || (bl > 0f && bl < halfMax);
    }

    /**
     * 按 Miuix {@code withNormalizedGlassRadii} 规则归一化四角半径，并写入 {@code out4}
     * （顺序：topLeft, topRight, bottomRight, bottomLeft）。
     */
    public static void normalizeRadii(float width, float height,
                                      float tl, float tr, float br, float bl,
                                      float[] out4) {
        float minDim = (width > 0f && height > 0f) ? Math.min(width, height) : 0f;
        float halfMin = minDim * 0.5f;
        normalizePair(tl, bl, minDim, halfMin, out4, 0, 3);
        normalizePair(tr, br, minDim, halfMin, out4, 1, 2);
    }

    private static void normalizePair(float first, float second, float minDim, float halfMin,
                                      float[] out4, int idxA, int idxB) {
        float a = first > 0f ? first : 0f;
        float b = second > 0f ? second : 0f;
        if (Float.isInfinite(a) || Float.isInfinite(b)) {
            out4[idxA] = Float.isInfinite(a) ? halfMin : 0f;
            out4[idxB] = Float.isInfinite(b) ? halfMin : 0f;
            return;
        }
        double sum = (double) a + (double) b;
        if (sum > (double) minDim && sum > 0.0) {
            double scale = (double) minDim / sum;
            out4[idxA] = clamp((float) (a * scale), 0f, halfMin);
            out4[idxB] = clamp((float) (b * scale), 0f, halfMin);
        } else {
            out4[idxA] = clamp(a, 0f, halfMin);
            out4[idxB] = clamp(b, 0f, halfMin);
        }
    }

    /**
     * 计算单角超椭圆参数 {@code (spanX, spanY, smoothingX, smoothingY)} 写入 {@code out4}。
     */
    public static void computeCorner(float halfWidth, float halfHeight, float radius,
                                     float extension, float smoothing, float[] out4) {
        if (radius <= 0f) {
            out4[0] = 0f;
            out4[1] = 0f;
            out4[2] = 0f;
            out4[3] = 0f;
            return;
        }
        float desiredSpan = radius * extension;
        float x = cornerSpan(radius, halfWidth, extension);
        float y = cornerSpan(radius, halfHeight, extension);
        float sx = (x == desiredSpan) ? smoothing : smoothingForScale(x / radius);
        float sy;
        if (y == x) {
            sy = sx;
        } else if (y == desiredSpan) {
            sy = smoothing;
        } else {
            sy = smoothingForScale(y / radius);
        }
        out4[0] = x;
        out4[1] = y;
        out4[2] = sx;
        out4[3] = sy;
    }

    /**
     * 构建与 Miuix {@code SquircleGeometry.addPath} 1:1 等价的顺时针超椭圆路径。
     */
    public static void buildPath(Path path, float width, float height, float radiusPx) {
        buildPath(path, width, height, radiusPx, radiusPx, radiusPx, radiusPx, DEFAULT_EXTENSION);
    }

    /**
     * 构建四角独立的 Miuix G2 连续超椭圆路径（顺时针闭合，严格凸包）。
     */
    public static void buildPath(Path path, float width, float height,
                                 float topLeftRadius, float topRightRadius,
                                 float bottomRightRadius, float bottomLeftRadius,
                                 float extension) {
        path.reset();
        if (width <= 0f || height <= 0f) return;

        float ext = sanitizeExtension(extension);
        float[] norm = new float[4];
        normalizeRadii(width, height, topLeftRadius, topRightRadius, bottomRightRadius, bottomLeftRadius, norm);
        float tlR = norm[0];
        float trR = norm[1];
        float brR = norm[2];
        float blR = norm[3];
        if (tlR == 0f && trR == 0f && brR == 0f && blR == 0f) {
            path.addRect(0f, 0f, width, height, Path.Direction.CW);
            return;
        }

        float halfW = width * 0.5f;
        float halfH = height * 0.5f;
        if (ext <= 1f || !hasExtendedCorners(width, height, tlR, trR, brR, blR)
                || (width == height && tlR == halfW && tlR == trR && tlR == brR && tlR == blR)) {
            path.addRoundRect(0f, 0f, width, height,
                    new float[]{tlR, tlR, trR, trR, brR, brR, blR, blR}, Path.Direction.CW);
            return;
        }

        float smoothing = smoothingForExtension(ext);
        Scratch scratch = SCRATCH_SLOT.getAndSet(null);
        if (scratch == null) scratch = new Scratch();
        try {
            computeCorner(halfW, halfH, tlR, ext, smoothing, scratch.tl);
            if (trR == tlR) {
                System.arraycopy(scratch.tl, 0, scratch.tr, 0, 4);
            } else {
                computeCorner(halfW, halfH, trR, ext, smoothing, scratch.tr);
            }
            if (brR == tlR) {
                System.arraycopy(scratch.tl, 0, scratch.br, 0, 4);
            } else {
                computeCorner(halfW, halfH, brR, ext, smoothing, scratch.br);
            }
            if (blR == tlR) {
                System.arraycopy(scratch.tl, 0, scratch.bl, 0, 4);
            } else {
                computeCorner(halfW, halfH, blR, ext, smoothing, scratch.bl);
            }

            float[] tl = scratch.tl;
            float[] tr = scratch.tr;
            float[] br = scratch.br;
            float[] bl = scratch.bl;

            path.moveTo(tl[0], 0f);
            if (width - tr[0] > tl[0]) path.lineTo(width - tr[0], 0f);
            addCorner(path, tr, width, 0f, -tr[0], tr[1], true, scratch);
            if (height - br[1] > tr[1]) path.lineTo(width, height - br[1]);
            addCorner(path, br, width, height, -br[0], -br[1], false, scratch);
            if (width - br[0] > bl[0]) path.lineTo(bl[0], height);
            addCorner(path, bl, 0f, height, bl[0], -bl[1], true, scratch);
            if (height - bl[1] > tl[1]) path.lineTo(0f, tl[1]);
            addCorner(path, tl, 0f, 0f, tl[0], tl[1], false, scratch);
            path.close();
        } finally {
            SCRATCH_SLOT.set(scratch);
        }
    }

    /** 为 View 提供 Miuix 超椭圆 Outline（API 30+ 使用精确超椭圆，低版本回退圆角矩形）。 */
    public static ViewOutlineProvider outlineProvider(final float radiusDp) {
        return new ViewOutlineProvider() {
            private final Path path = new Path();
            private int lastW = -1;
            private int lastH = -1;

            @Override
            public void getOutline(View v, Outline outline) {
                int w = v.getWidth();
                int h = v.getHeight();
                if (w <= 0 || h <= 0) return;
                float r = Math.min(Ui.dpF(v.getContext(), radiusDp), Math.min(w, h) * 0.5f);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    if (w != lastW || h != lastH) {
                        lastW = w;
                        lastH = h;
                        buildPath(path, w, h, r);
                    }
                    outline.setPath(path);
                } else {
                    outline.setRoundRect(0, 0, w, h, r);
                }
                outline.setAlpha(1f);
            }
        };
    }

    // ------------------------------------------------------------------
    // 内部数学实现（严格复刻 Miuix SquircleGeometry.kt）
    // ------------------------------------------------------------------

    private static final class UnitCorner {
        final float[] x;
        final float[] y;

        UnitCorner(float[] x, float[] y) {
            this.x = x;
            this.y = y;
        }
    }

    private static final class Scratch {
        final float[] px = new float[CORNER_POINT_COUNT];
        final float[] py = new float[CORNER_POINT_COUNT];
        final int[] hull = new int[CORNER_POINT_COUNT];
        final float[] tl = new float[4];
        final float[] tr = new float[4];
        final float[] br = new float[4];
        final float[] bl = new float[4];
        final UnitCorner dynamicUnit = new UnitCorner(
                new float[CORNER_POINT_COUNT], new float[CORNER_POINT_COUNT]);
        float cachedSmoothingX = Float.NaN;
        float cachedSmoothingY = Float.NaN;

        UnitCorner unitCorner(float smoothingX, float smoothingY) {
            if (smoothingX == DEFAULT_SMOOTHING) {
                if (smoothingY == DEFAULT_SMOOTHING) return SYMMETRIC_UNIT;
                if (smoothingY == 0f) return HORIZONTAL_CAP_UNIT;
            } else if (smoothingX == 0f && smoothingY == DEFAULT_SMOOTHING) {
                return VERTICAL_CAP_UNIT;
            }
            if (smoothingX != cachedSmoothingX || smoothingY != cachedSmoothingY) {
                populateUnitCorner(smoothingX, smoothingY, dynamicUnit.x, dynamicUnit.y);
                cachedSmoothingX = smoothingX;
                cachedSmoothingY = smoothingY;
            }
            return dynamicUnit;
        }
    }

    private static UnitCorner buildUnitCorner(float smoothingX, float smoothingY) {
        float[] ux = new float[CORNER_POINT_COUNT];
        float[] uy = new float[CORNER_POINT_COUNT];
        populateUnitCorner(smoothingX, smoothingY, ux, uy);
        return new UnitCorner(ux, uy);
    }

    private static void populateUnitCorner(float smoothingX, float smoothingY,
                                           float[] unitX, float[] unitY) {
        float ex = 2f + smoothingX;
        float ey = 2f + smoothingY;
        float midInsetX = (float) (-Math.expm1(LN_HALF / (double) ex));
        float midInsetY = (smoothingX == smoothingY)
                ? midInsetX
                : (float) (-Math.expm1(LN_HALF / (double) ey));

        writeUnitCornerHalf(smoothingX, ex, ey, 1f - midInsetX, midInsetX, midInsetY,
                true, unitX, unitY);
        if (smoothingX == smoothingY) {
            for (int i = 0; i < HALF_CORNER_POINT_COUNT - 1; i++) {
                int mirror = CORNER_POINT_COUNT - 1 - i;
                unitX[mirror] = unitY[i];
                unitY[mirror] = unitX[i];
            }
        } else {
            writeUnitCornerHalf(smoothingY, ey, ex, 1f - midInsetY, midInsetY, midInsetX,
                    false, unitX, unitY);
        }
    }

    private static void writeUnitCornerHalf(float smoothing, float exponent, float otherExponent,
                                            float end, float midInset, float otherMidInset,
                                            boolean forward, float[] unitX, float[] unitY) {
        setUnit(0, 1f, 0f, forward, unitX, unitY);
        float q = 0f;
        float inset = 0f;
        float slope = 0f;
        for (int step = 1; step <= HALF_CORNER_SEGMENTS; step++) {
            boolean isMid = step == HALF_CORNER_SEGMENTS;
            float nextQ = isMid ? end : end * ((float) step / HALF_CORNER_SEGMENTS);
            float nextInset = isMid ? otherMidInset : cornerInset(nextQ, exponent, otherExponent);
            float nextSlope = cornerInsetSlope(nextQ, nextInset, exponent, otherExponent);
            float u1;
            float d1;
            float u2;
            float d2;
            if (step == 1 && smoothing > 0f) {
                float joinU = nextSlope > 0f
                        ? clamp(nextQ - nextInset / nextSlope, 0f, nextQ)
                        : nextQ * (2f / 3f);
                float midD = nextInset * 0.125f;
                float exactMidU = midD > 0f
                        ? (float) Math.pow(-Math.expm1(otherExponent * Math.log1p(-midD)), 1.0 / exponent)
                        : 0f;
                u1 = clamp((8f * exactMidU - nextQ) / 3f - joinU, 0f, joinU);
                d1 = 0f;
                u2 = joinU;
                d2 = 0f;
            } else {
                float handle = (nextQ - q) / 3f;
                float apexU = nextSlope > slope
                        ? clamp((nextInset - inset + slope * q - nextSlope * nextQ) / (slope - nextSlope), q, nextQ)
                        : (q + nextQ) * 0.5f;
                float h1 = Math.min(handle, apexU - q);
                float h2 = Math.min(handle, nextQ - apexU);
                u1 = q + h1;
                d1 = clamp(inset + h1 * slope, inset, nextInset);
                u2 = nextQ - h2;
                d2 = clamp(nextInset - h2 * nextSlope, inset, nextInset);
            }
            int base = (step - 1) * 3;
            setUnit(base + 1, 1f - u1, d1, forward, unitX, unitY);
            setUnit(base + 2, 1f - u2, d2, forward, unitX, unitY);
            if (!isMid) {
                setUnit(base + 3, 1f - nextQ, nextInset, forward, unitX, unitY);
            } else if (forward) {
                setUnit(base + 3, midInset, nextInset, true, unitX, unitY);
            }
            q = nextQ;
            inset = nextInset;
            slope = nextSlope;
        }
    }

    private static void setUnit(int halfIndex, float alongInset, float edgeInset,
                                boolean forward, float[] unitX, float[] unitY) {
        if (forward) {
            unitX[halfIndex] = alongInset;
            unitY[halfIndex] = edgeInset;
        } else {
            int target = CORNER_POINT_COUNT - 1 - halfIndex;
            unitX[target] = edgeInset;
            unitY[target] = alongInset;
        }
    }

    private static void addCorner(Path path, float[] corner, float ox, float oy,
                                  float sx, float sy, boolean horizontalFirst, Scratch scratch) {
        if (corner[0] == 0f) return;
        UnitCorner unit = scratch.unitCorner(corner[2], corner[3]);
        float[] ux = unit.x;
        float[] uy = unit.y;
        float[] px = scratch.px;
        float[] py = scratch.py;
        if (horizontalFirst) {
            for (int i = 0; i < CORNER_POINT_COUNT; i++) {
                px[i] = ox + sx * ux[i];
                py[i] = oy + sy * uy[i];
            }
        } else {
            for (int i = 0; i < CORNER_POINT_COUNT; i++) {
                int src = CORNER_POINT_COUNT - 1 - i;
                px[i] = ox + sx * ux[src];
                py[i] = oy + sy * uy[src];
            }
        }
        enforceConvexCorner(px, py, scratch.hull);
        for (int i = 1; i < CORNER_POINT_COUNT; i += 3) {
            path.cubicTo(px[i], py[i], px[i + 1], py[i + 1], px[i + 2], py[i + 2]);
        }
    }

    private static void enforceConvexCorner(float[] px, float[] py, int[] hull) {
        int last = CORNER_POINT_COUNT - 1;
        boolean xAsc = px[last] >= px[0];
        boolean yAsc = py[last] >= py[0];
        for (int i = 1; i < last; i++) {
            px[i] = xAsc ? clamp(px[i], px[i - 1], px[last]) : clamp(px[i], px[last], px[i - 1]);
            py[i] = yAsc ? clamp(py[i], py[i - 1], py[last]) : clamp(py[i], py[last], py[i - 1]);
        }

        enforceAnchorHull(px, py, hull);

        for (int pass = 0; pass < CORNER_POINT_COUNT; pass++) {
            int m = 0;
            for (int i = 0; i <= last; i++) {
                if (m > 0 && px[i] == px[hull[m - 1]] && py[i] == py[hull[m - 1]]) {
                    if (i % 3 == 0) hull[m - 1] = i;
                    continue;
                }
                hull[m++] = i;
            }

            boolean collapsed = false;
            int k = 0;
            while (k <= m - 3) {
                int a = hull[k];
                int b = hull[k + 1];
                int c = hull[k + 2];
                if (isConvexTurn(px[a], py[a], px[b], py[b], px[c], py[c])) {
                    k++;
                    continue;
                }
                if (b % 3 == 0) {
                    boolean fixed = (a % 3 != 0 && pullHandleInward(px, py, hull, m, k, true))
                            || (c % 3 != 0 && pullHandleInward(px, py, hull, m, k + 2, false));
                    if (fixed) {
                        k++;
                        continue;
                    }
                    if (a % 3 != 0) {
                        replaceHandle(px, py, a, px[b], py[b]);
                    } else if (c % 3 != 0) {
                        replaceHandle(px, py, c, px[b], py[b]);
                    } else {
                        for (int idx = a + 1; idx < c; idx++) {
                            px[idx] = px[a];
                            py[idx] = py[a];
                        }
                    }
                } else {
                    int segStart = (b / 3) * 3;
                    int anchorIdx = (b - segStart == 1) ? segStart : segStart + 3;
                    replaceHandle(px, py, b, px[anchorIdx], py[anchorIdx]);
                }
                collapsed = true;
                break;
            }
            if (!collapsed) return;
        }
    }

    private static void enforceAnchorHull(float[] px, float[] py, int[] hull) {
        int last = CORNER_POINT_COUNT - 1;
        int n = 0;
        for (int a = 0; a <= last; a += 3) {
            float xi = px[a];
            float yi = py[a];
            if (n > 0 && xi == px[hull[n - 1]] && yi == py[hull[n - 1]]) {
                hull[ANCHOR_COUNT + n - 1] = a;
                continue;
            }
            while (n >= 2 && !isConvexTurn(
                    px[hull[n - 2]], py[hull[n - 2]],
                    px[hull[n - 1]], py[hull[n - 1]], xi, yi)) {
                n--;
            }
            hull[n] = a;
            hull[ANCHOR_COUNT + n] = a;
            n++;
        }
        for (int i = 0; i < n - 1; i++) {
            int curEnd = hull[ANCHOR_COUNT + i];
            int nxtStart = hull[i + 1];
            if (nxtStart > curEnd + 3) {
                float cx = px[curEnd];
                float cy = py[curEnd];
                for (int j = curEnd + 1; j < nxtStart; j++) {
                    px[j] = cx;
                    py[j] = cy;
                }
            }
        }
    }

    private static boolean pullHandleInward(float[] px, float[] py, int[] hull,
                                            int m, int hPos, boolean beforeAnchor) {
        int dir = beforeAnchor ? -1 : 1;
        int tPos = hPos + dir;
        if (tPos < 0 || tPos >= m) return false;
        int oPos = hPos + dir * 2;
        int h = hull[hPos];
        int target = hull[tPos];
        int anchor = hull[hPos - dir];
        int other = hull[hPos - dir * 2];
        int outer = (oPos >= 0 && oPos < m) ? hull[oPos] : -1;

        float hx = px[h];
        float hy = py[h];
        float tx = px[target];
        float ty = py[target];
        float ax = px[anchor];
        float ay = py[anchor];
        float ox = px[other];
        float oy = py[other];

        float vx = ox - ax;
        float vy = oy - ay;
        float sign = -dir;
        float dx = tx - hx;
        float dy = ty - hy;
        float rate = sign * (-dx * vy + dy * vx);
        if (!(rate > 0f)) return false;
        float c0 = sign * ((ax - hx) * vy - (ay - hy) * vx);
        float tCross = c0 < 0f ? -c0 / rate : 0f;
        if (!(tCross < 1f)) return false;

        float absDx = Math.abs(dx);
        float absDy = Math.abs(dy);
        float ulpX = absDx > 0f
                ? Math.max(Math.abs(hx) * FLOAT_ULP_SCALE, FLOAT_MIN_NORMAL) / absDx
                : Float.POSITIVE_INFINITY;
        float ulpY = absDy > 0f
                ? Math.max(Math.abs(hy) * FLOAT_ULP_SCALE, FLOAT_MIN_NORMAL) / absDy
                : Float.POSITIVE_INFINITY;

        float lo = 0f;
        float hi = 1f;
        float bestX = Float.NaN;
        float bestY = Float.NaN;
        float t = Math.max(tCross * 0.5f, Math.max(Math.min(Math.min(ulpX, ulpY) * 0.5f, 0.25f), 1e-7f));
        boolean found = false;
        while (t < 1f) {
            float qx = lerpClamped(hx, tx, t);
            float qy = lerpClamped(hy, ty, t);
            if (isHandleValid(px, py, outer, tx, ty, ax, ay, ox, oy, qx, qy, beforeAnchor)) {
                hi = t;
                bestX = qx;
                bestY = qy;
                found = true;
                break;
            }
            if (qx == tx && qy == ty) break;
            lo = t;
            float nextT = t < 0.5f ? t * 2f : (t + 1f) * 0.5f;
            if (nextT <= t) break;
            t = nextT;
        }
        if (!found) return false;

        for (int iter = 0; iter < 3; iter++) {
            float mid = (lo + hi) * 0.5f;
            if (mid <= lo || mid >= hi) break;
            float qx = lerpClamped(hx, tx, mid);
            float qy = lerpClamped(hy, ty, mid);
            if (isHandleValid(px, py, outer, tx, ty, ax, ay, ox, oy, qx, qy, beforeAnchor)) {
                hi = mid;
                bestX = qx;
                bestY = qy;
            } else {
                lo = mid;
            }
        }
        replaceHandle(px, py, h, bestX, bestY);
        return true;
    }

    private static boolean isHandleValid(float[] px, float[] py, int outer,
                                         float tx, float ty, float ax, float ay,
                                         float ox, float oy, float qx, float qy,
                                         boolean beforeAnchor) {
        if ((qx == tx && qy == ty) || (qx == ax && qy == ay)) return false;
        if (beforeAnchor) {
            return (outer < 0 || isConvexTurn(px[outer], py[outer], tx, ty, qx, qy))
                    && isConvexTurn(tx, ty, qx, qy, ax, ay)
                    && isConvexTurn(qx, qy, ax, ay, ox, oy);
        }
        return isConvexTurn(ox, oy, ax, ay, qx, qy)
                && isConvexTurn(ax, ay, qx, qy, tx, ty)
                && (outer < 0 || isConvexTurn(qx, qy, tx, ty, px[outer], py[outer]));
    }

    private static void replaceHandle(float[] px, float[] py, int h, float newX, float newY) {
        float hx = px[h];
        float hy = py[h];
        int segStart = (h / 3) * 3;
        for (int idx = segStart + 1; idx <= segStart + 2; idx++) {
            if (px[idx] == hx && py[idx] == hy) {
                px[idx] = newX;
                py[idx] = newY;
            }
        }
    }

    private static boolean isConvexTurn(float ax, float ay, float bx, float by, float cx, float cy) {
        if ((ay == by && by == cy) || (ax == bx && bx == cx)) return true;
        float dx1 = bx - ax;
        float dy1 = by - ay;
        float dx2 = cx - bx;
        float dy2 = cy - by;
        return dx1 * dy2 - dy1 * dx2 > 0f;
    }

    private static float cornerInset(float q, float exponent, float otherExponent) {
        if (q <= 0f) return 0f;
        return (float) (-Math.expm1(Math.log1p(-Math.pow(q, exponent)) / otherExponent));
    }

    private static float cornerInsetSlope(float q, float inset, float exponent, float otherExponent) {
        if (q <= 0f) return 0f;
        return (float) (exponent * Math.pow(q, exponent - 1f)
                / (otherExponent * Math.pow(1f - inset, otherExponent - 1f)));
    }

    private static float lerpClamped(float a, float b, float t) {
        float v = a + (b - a) * t;
        return a <= b ? clamp(v, a, b) : clamp(v, b, a);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ------------------------------------------------------------------
    // Miuix Squircle Surface Drawable（卡片 / 按钮 / 胶囊 / 弹窗 / 抽屉）
    // ------------------------------------------------------------------

    /**
     * 基于精确 Miuix G2 超椭圆路径的通用表面 Drawable：
     * 支持纯色填充、可选超细描边、可选局部微光晕及仅顶部圆角（BottomSheet）。
     */
    public static final class SquircleDrawable extends Drawable {
        private final float radiusPx;
        private final boolean topOnly;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint;
        private final Paint auraPaint;
        private final int auraColor;
        private final float auraAlpha;
        private final float auraCx;
        private final float auraCy;
        private final float strokePx;
        private final Path fillPath = new Path();
        private final Path strokePath = new Path();
        private int cachedW = -1;
        private int cachedH = -1;

        public SquircleDrawable(Context context, int fillColor, float radiusDp) {
            this(context, fillColor, radiusDp, 0, 0f, false, 0, 0f, 0.5f, 0.5f);
        }

        public SquircleDrawable(Context context, int fillColor, float radiusDp,
                                int strokeColor, float strokeDp, boolean topOnly) {
            this(context, fillColor, radiusDp, strokeColor, strokeDp, topOnly, 0, 0f, 0.5f, 0.5f);
        }

        public SquircleDrawable(Context context, int fillColor, float radiusDp,
                                int strokeColor, float strokeDp, boolean topOnly,
                                int auraColor, float auraAlpha, float auraCx, float auraCy) {
            this.radiusPx = Ui.dpF(context, radiusDp);
            this.topOnly = topOnly;
            this.fillPaint.setStyle(Paint.Style.FILL);
            this.fillPaint.setColor(fillColor);
            if (strokeColor != 0 && strokeDp > 0f) {
                this.strokePx = Math.max(1f, Ui.dpF(context, strokeDp));
                this.strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                this.strokePaint.setStyle(Paint.Style.STROKE);
                this.strokePaint.setStrokeWidth(strokePx);
                this.strokePaint.setColor(strokeColor);
            } else {
                this.strokePx = 0f;
                this.strokePaint = null;
            }
            this.auraColor = auraColor;
            this.auraAlpha = auraAlpha;
            this.auraCx = auraCx;
            this.auraCy = auraCy;
            this.auraPaint = (auraColor != 0 && auraAlpha > 0.005f)
                    ? new Paint(Paint.ANTI_ALIAS_FLAG)
                    : null;
        }

        private void ensureGeometry(int w, int h) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return;
            cachedW = w;
            cachedH = h;
            float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
            float br = topOnly ? 0f : r;
            buildPath(fillPath, w, h, r, r, br, br, DEFAULT_EXTENSION);
            if (strokePaint != null) {
                float half = strokePx * 0.5f;
                float sw = Math.max(1f, w - strokePx);
                float sh = topOnly ? (h + strokePx) : Math.max(1f, h - strokePx);
                float sr = Math.max(0f, r - half);
                float sbr = topOnly ? 0f : sr;
                buildPath(strokePath, sw, sh, sr, sr, sbr, sbr, DEFAULT_EXTENSION);
                strokePath.offset(half, half);
            }
            if (auraPaint != null) {
                float rad = Math.max(1f, Math.max(w, h) * 0.65f);
                auraPaint.setShader(new RadialGradient(
                        w * auraCx, h * auraCy, rad,
                        new int[]{
                                Theme.alpha(auraColor, auraAlpha),
                                Theme.alpha(auraColor, auraAlpha * 0.30f),
                                Color.TRANSPARENT
                        },
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            ensureGeometry(w, h);
            canvas.save();
            canvas.translate(b.left, b.top);
            canvas.drawPath(fillPath, fillPaint);
            if (auraPaint != null) {
                canvas.drawPath(fillPath, auraPaint);
            }
            if (strokePaint != null) {
                canvas.drawPath(strokePath, strokePaint);
            }
            canvas.restore();
        }

        @Override
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) {
                outline.setEmpty();
                return;
            }
            float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
            if (topOnly) {
                outline.setRoundRect(b.left, b.top, b.right, b.bottom + Math.round(r), r);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ensureGeometry(w, h);
                if (b.left == 0 && b.top == 0) {
                    outline.setPath(fillPath);
                } else {
                    Path shifted = new Path(fillPath);
                    shifted.offset(b.left, b.top);
                    outline.setPath(shifted);
                }
            } else {
                outline.setRoundRect(b, r);
            }
            outline.setAlpha(Color.alpha(fillPaint.getColor()) / 255f);
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            if (strokePaint != null) strokePaint.setAlpha(alpha);
            if (auraPaint != null) auraPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            fillPaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return Color.alpha(fillPaint.getColor()) == 255 && !topOnly
                    ? PixelFormat.TRANSLUCENT
                    : PixelFormat.TRANSLUCENT;
        }
    }
}
