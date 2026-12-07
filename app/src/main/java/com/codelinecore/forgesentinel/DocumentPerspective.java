package com.codelinecore.forgesentinel;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;

/**
 * Pure-Android Pro Document Vision Engine for FS Scanner:
 * - Gaussian-smoothed Sobel edge detection + 4-quadrant hull/corner fitting
 * - Temporal corner smoothing for jitter-free live overlay
 * - Auto-detection on both live YUV frames and imported/camera Bitmaps
 * - 4-corner perspective rectification (Matrix.setPolyToPoly)
 * - Illumination flattening / shadow removal (Magic Color Pro, Grayscale Pro, Lighten)
 * - Integral-image Adaptive B&W thresholding
 */
final class DocumentPerspective {

    static final float RATIO_NONE = 0f;
    static final float RATIO_DIN = 1.4142f;   // A4 / A5
    static final float RATIO_ANSI = 1.2941f;  // US Letter

    private DocumentPerspective() {}

    /**
     * Detects document corners in normalized [0..1] coordinates from any Bitmap
     * (used to auto-straighten angled imported photos and system camera shots).
     */
    static PointF[] detectCornersFromBitmap(Bitmap src) {
        if (src == null || src.getWidth() < 64 || src.getHeight() < 64) return null;
        final int sw = 96;
        final int sh = 128;
        Bitmap small = Bitmap.createScaledBitmap(src, sw, sh, true);
        int[] px = new int[sw * sh];
        small.getPixels(px, 0, sw, 0, 0, sw, sh);
        if (small != src) small.recycle();

        int[][] lum = new int[sh][sw];
        for (int y = 0; y < sh; y++) {
            int row = y * sw;
            for (int x = 0; x < sw; x++) {
                int c = px[row + x];
                lum[y][x] = (((c >> 16) & 0xFF) * 77 + ((c >> 8) & 0xFF) * 150 + (c & 0xFF) * 29) >> 8;
            }
        }
        return detectFromLuminanceGrid(lum, sw, sh);
    }

    /**
     * Detects document corners in normalized [0..1] coordinates from a YUV_420_888 Y-plane.
     */
    static PointF[] detectNormalizedCorners(byte[] yData, int width, int height, int rowStride) {
        if (yData == null || width < 32 || height < 32) return null;
        final int sw = 96;
        final int sh = 128;
        int[][] lum = new int[sh][sw];
        for (int sy = 0; sy < sh; sy++) {
            int iy = (sy * height) / sh;
            int rowOff = iy * rowStride;
            for (int sx = 0; sx < sw; sx++) {
                int ix = (sx * width) / sw;
                int idx = rowOff + ix;
                lum[sy][sx] = (idx >= 0 && idx < yData.length) ? (yData[idx] & 0xFF) : 0;
            }
        }
        return detectFromLuminanceGrid(lum, sw, sh);
    }

    private static PointF[] detectFromLuminanceGrid(int[][] lum, int sw, int sh) {
        // 3x3 Gaussian blur to suppress paper/desk grain noise
        int[][] blur = new int[sh][sw];
        for (int y = 1; y < sh - 1; y++) {
            for (int x = 1; x < sw - 1; x++) {
                int sum = lum[y - 1][x - 1] + 2 * lum[y - 1][x] + lum[y - 1][x + 1]
                        + 2 * lum[y][x - 1] + 4 * lum[y][x] + 2 * lum[y][x + 1]
                        + lum[y + 1][x - 1] + 2 * lum[y + 1][x] + lum[y + 1][x + 1];
                blur[y][x] = sum >> 4;
            }
        }

        // Compute Sobel gradient magnitude and adaptive threshold
        int[][] grad = new int[sh][sw];
        long gradSum = 0;
        int count = 0;
        int margin = 3;
        for (int y = margin; y < sh - margin; y++) {
            for (int x = margin; x < sw - margin; x++) {
                int gx = (blur[y - 1][x + 1] + 2 * blur[y][x + 1] + blur[y + 1][x + 1])
                        - (blur[y - 1][x - 1] + 2 * blur[y][x - 1] + blur[y + 1][x - 1]);
                int gy = (blur[y + 1][x - 1] + 2 * blur[y + 1][x] + blur[y + 1][x + 1])
                        - (blur[y - 1][x - 1] + 2 * blur[y - 1][x] + blur[y - 1][x + 1]);
                int mag = Math.abs(gx) + Math.abs(gy);
                grad[y][x] = mag;
                gradSum += mag;
                count++;
            }
        }
        int avgGrad = count > 0 ? (int) (gradSum / count) : 40;
        int thresh = Math.max(70, (avgGrad * 22) / 10);

        int midX = sw / 2;
        int midY = sh / 2;
        float tlScore = -1f, trScore = -1f, brScore = -1f, blScore = -1f;
        PointF tl = null, tr = null, br = null, bl = null;
        int edgeCount = 0;

        for (int y = margin; y < sh - margin; y++) {
            for (int x = margin; x < sw - margin; x++) {
                int g = grad[y][x];
                if (g < thresh) continue;
                edgeCount++;

                float nx = (float) x / sw;
                float ny = (float) y / sh;
                float gBoost = Math.min(0.35f, g * 0.0005f);

                if (x < midX && y < midY) {
                    float s = (1f - nx) + (1f - ny) + gBoost;
                    if (s > tlScore) { tlScore = s; tl = new PointF(nx, ny); }
                } else if (x >= midX && y < midY) {
                    float s = nx + (1f - ny) + gBoost;
                    if (s > trScore) { trScore = s; tr = new PointF(nx, ny); }
                } else if (x >= midX && y >= midY) {
                    float s = nx + ny + gBoost;
                    if (s > brScore) { brScore = s; br = new PointF(nx, ny); }
                } else {
                    float s = (1f - nx) + ny + gBoost;
                    if (s > blScore) { blScore = s; bl = new PointF(nx, ny); }
                }
            }
        }

        if (edgeCount < 35 || tl == null || tr == null || br == null || bl == null) {
            return null;
        }

        float topW = dist(tl, tr);
        float botW = dist(bl, br);
        float leftH = dist(tl, bl);
        float rightH = dist(tr, br);
        if (Math.min(topW, botW) < 0.28f || Math.min(leftH, rightH) < 0.28f) {
            return null;
        }
        return new PointF[]{tl, tr, br, bl};
    }

    /**
     * Smooths detected corners over consecutive camera frames to eliminate jitter.
     */
    static PointF[] smoothCorners(PointF[] prev, PointF[] next, float alpha) {
        if (next == null || next.length != 4) return null;
        if (prev == null || prev.length != 4) return next;
        PointF[] out = new PointF[4];
        for (int i = 0; i < 4; i++) {
            out[i] = new PointF(
                    prev[i].x * (1f - alpha) + next[i].x * alpha,
                    prev[i].y * (1f - alpha) + next[i].y * alpha
            );
        }
        return out;
    }

    static boolean areCornersStable(PointF[] a, PointF[] b, float maxDelta) {
        if (a == null || b == null || a.length != 4 || b.length != 4) return false;
        for (int i = 0; i < 4; i++) {
            if (dist(a[i], b[i]) > maxDelta) return false;
        }
        return true;
    }

    /**
     * Performs 4-corner perspective warp on src using normalized [0..1] corners
     * ordered [topLeft, topRight, bottomRight, bottomLeft].
     */
    static Bitmap warpPerspective(Bitmap src, PointF[] normCorners, float aspectRatio) {
        if (src == null || normCorners == null || normCorners.length != 4) return src;

        int sw = src.getWidth();
        int sh = src.getHeight();
        PointF tl = new PointF(normCorners[0].x * sw, normCorners[0].y * sh);
        PointF tr = new PointF(normCorners[1].x * sw, normCorners[1].y * sh);
        PointF br = new PointF(normCorners[2].x * sw, normCorners[2].y * sh);
        PointF bl = new PointF(normCorners[3].x * sw, normCorners[3].y * sh);

        float outW = Math.max(dist(tl, tr), dist(bl, br));
        float outH = Math.max(dist(tl, bl), dist(tr, br));
        if (outW < 40f || outH < 40f) return src;

        if (aspectRatio > 0f) {
            float cur = outW / outH;
            float target = (Math.abs(cur - aspectRatio) <= Math.abs(cur - (1f / aspectRatio)))
                    ? aspectRatio
                    : (1f / aspectRatio);
            if (cur > target) {
                outW = outH * target;
            } else {
                outH = outW / target;
            }
        }

        int dw = Math.max(40, Math.min(2200, Math.round(outW)));
        int dh = Math.max(40, Math.min(2200, Math.round(outH)));

        float[] srcPts = new float[]{
                tl.x, tl.y,
                tr.x, tr.y,
                br.x, br.y,
                bl.x, bl.y
        };
        float[] dstPts = new float[]{
                0f, 0f,
                dw, 0f,
                dw, dh,
                0f, dh
        };

        Matrix matrix = new Matrix();
        if (!matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) {
            return src;
        }

        Bitmap out = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(src, matrix, paint);
        return out;
    }

    /**
     * CamScanner-style Magic Color Pro: flattens uneven lighting/shadows using a
     * local illumination map and boosts contrast & color clarity.
     */
    static Bitmap toMagicColorPro(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();

        // Downscale to estimate smooth local background illumination
        int bgW = Math.max(24, w / 24);
        int bgH = Math.max(24, h / 24);
        Bitmap small = Bitmap.createScaledBitmap(src, bgW, bgH, true);
        Bitmap bgMap = Bitmap.createScaledBitmap(small, w, h, true);
        if (small != src) small.recycle();

        int[] px = new int[w * h];
        int[] bgPx = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        bgMap.getPixels(bgPx, 0, w, 0, 0, w, h);
        bgMap.recycle();

        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int b = bgPx[i];

            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int bl = c & 0xFF;

            int br = Math.max(85, ((b >> 16) & 0xFF));
            int bg = Math.max(85, ((b >> 8) & 0xFF));
            int bb = Math.max(85, (b & 0xFF));

            // Normalize against local paper brightness (removes shadows!) + contrast stretch
            int nr = clamp255(((r * 248) / br));
            int ng = clamp255(((g * 248) / bg));
            int nb = clamp255(((bl * 248) / bb));

            nr = clamp255(((nr - 128) * 125) / 100 + 132);
            ng = clamp255(((ng - 128) * 125) / 100 + 132);
            nb = clamp255(((nb - 128) * 125) / 100 + 132);

            px[i] = 0xFF000000 | (nr << 16) | (ng << 8) | nb;
        }

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    /**
     * Fast integral-image adaptive thresholding for crisp B&W scanned documents.
     */
    static Bitmap toAdaptiveBw(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] pixels = new int[w * h];
        src.getPixels(pixels, 0, w, 0, 0, w, h);

        int[] gray = new int[w * h];
        long[] integral = new long[(w + 1) * (h + 1)];
        int stride = w + 1;

        for (int y = 0; y < h; y++) {
            long rowSum = 0;
            int rowOff = y * w;
            int intOff = (y + 1) * stride;
            int prevOff = y * stride;
            for (int x = 0; x < w; x++) {
                int c = pixels[rowOff + x];
                int g = (((c >> 16) & 0xFF) * 77 + ((c >> 8) & 0xFF) * 150 + (c & 0xFF) * 29) >> 8;
                gray[rowOff + x] = g;
                rowSum += g;
                integral[intOff + x + 1] = integral[prevOff + x + 1] + rowSum;
            }
        }

        int r = Math.max(8, Math.min(w, h) / 36);
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int y1 = Math.max(0, y - r);
            int y2 = Math.min(h - 1, y + r);
            for (int x = 0; x < w; x++) {
                int x1 = Math.max(0, x - r);
                int x2 = Math.min(w - 1, x + r);
                int count = (x2 - x1 + 1) * (y2 - y1 + 1);
                long sum = integral[(y2 + 1) * stride + (x2 + 1)]
                        - integral[y1 * stride + (x2 + 1)]
                        - integral[(y2 + 1) * stride + x1]
                        + integral[y1 * stride + x1];
                int mean = (int) (sum / count);
                out[y * w + x] = (gray[y * w + x] < mean - 10) ? Color.BLACK : Color.WHITE;
            }
        }

        Bitmap bw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bw.setPixels(out, 0, w, 0, 0, w, h);
        return bw;
    }

    private static int clamp255(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    private static float dist(PointF a, PointF b) {
        float dx = b.x - a.x;
        float dy = b.y - a.y;
        return (float) Math.hypot(dx, dy);
    }
}
