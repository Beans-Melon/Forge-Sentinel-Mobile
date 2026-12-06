package com.codelinecore.forgesentinel;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;

/**
 * Pure-Android document edge detector, 4-corner perspective warp (via Matrix.setPolyToPoly),
 * and adaptive B&W thresholding — inspired by OpenCV CamScanner without native .so bloat.
 */
final class DocumentPerspective {

    static final float RATIO_NONE = 0f;
    static final float RATIO_DIN = 1.4142f;   // A4 / A5 (1 / sqrt(2) portrait: h/w = 1.4142)
    static final float RATIO_ANSI = 1.2941f;  // US Letter (11 / 8.5)

    private DocumentPerspective() {}

    /**
     * Detects approximate document corners in normalized [0..1] coordinates from a YUV_420_888 Y-plane.
     * Samples onto a fast 120x160 grid and finds high-gradient boundary points per quadrant.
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

        // Compute Sobel-like gradient magnitude and find extreme corner candidates in 4 quadrants
        int edgeCount = 0;
        int midX = sw / 2;
        int midY = sh / 2;

        float tlScore = -1f, trScore = -1f, brScore = -1f, blScore = -1f;
        PointF tl = null, tr = null, br = null, bl = null;

        int margin = 4;
        for (int y = margin; y < sh - margin; y++) {
            for (int x = margin; x < sw - margin; x++) {
                int gx = Math.abs(lum[y][x + 1] - lum[y][x - 1]);
                int gy = Math.abs(lum[y + 1][x] - lum[y - 1][x]);
                int grad = gx + gy;
                if (grad < 48) continue;
                edgeCount++;

                float nx = (float) x / sw;
                float ny = (float) y / sh;

                if (x < midX && y < midY) {
                    float s = (1f - nx) + (1f - ny) + grad * 0.002f;
                    if (s > tlScore) { tlScore = s; tl = new PointF(nx, ny); }
                } else if (x >= midX && y < midY) {
                    float s = nx + (1f - ny) + grad * 0.002f;
                    if (s > trScore) { trScore = s; tr = new PointF(nx, ny); }
                } else if (x >= midX && y >= midY) {
                    float s = nx + ny + grad * 0.002f;
                    if (s > brScore) { brScore = s; br = new PointF(nx, ny); }
                } else {
                    float s = (1f - nx) + ny + grad * 0.002f;
                    if (s > blScore) { blScore = s; bl = new PointF(nx, ny); }
                }
            }
        }

        if (edgeCount < 45 || tl == null || tr == null || br == null || bl == null) {
            return null;
        }

        // Reject degenerate or tiny quads
        float topW = dist(tl, tr);
        float botW = dist(bl, br);
        float leftH = dist(tl, bl);
        float rightH = dist(tr, br);
        if (Math.min(topW, botW) < 0.25f || Math.min(leftH, rightH) < 0.25f) {
            return null;
        }

        return new PointF[]{tl, tr, br, bl};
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

    private static float dist(PointF a, PointF b) {
        float dx = b.x - a.x;
        float dy = b.y - a.y;
        return (float) Math.hypot(dx, dy);
    }
}
