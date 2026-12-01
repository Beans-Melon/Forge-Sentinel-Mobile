package com.codelinecore.forgesentinel;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * Converts images or plain text into paginated A4 PDF documents using Android's built-in PdfDocument API.
 */
final class PdfConverter {
    private static final int PAGE_W = 595; // A4 @ 72 dpi
    private static final int PAGE_H = 842;
    private static final int MARGIN = 36;

    private PdfConverter() {}

    static int imagesToPdf(Context ctx, List<Uri> imageUris, Uri outputPdfUri) throws Exception {
        PdfDocument doc = new PdfDocument();
        ContentResolver cr = ctx.getContentResolver();
        int pageCount = 0;

        try {
            for (Uri imgUri : imageUris) {
                Bitmap bmp = decodeScaledBitmap(cr, imgUri, 1600, 2200);
                if (bmp == null) continue;

                pageCount++;
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageCount).create();
                PdfDocument.Page page = doc.startPage(info);
                Canvas canvas = page.getCanvas();
                canvas.drawColor(Color.WHITE);

                int availW = PAGE_W - (MARGIN * 2);
                int availH = PAGE_H - (MARGIN * 2);
                float scale = Math.min((float) availW / bmp.getWidth(), (float) availH / bmp.getHeight());
                int drawW = Math.round(bmp.getWidth() * scale);
                int drawH = Math.round(bmp.getHeight() * scale);
                int left = (PAGE_W - drawW) / 2;
                int top = (PAGE_H - drawH) / 2;

                Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
                canvas.drawBitmap(bmp, null, new Rect(left, top, left + drawW, top + drawH), paint);
                doc.finishPage(page);
                bmp.recycle();
            }

            if (pageCount == 0) {
                throw new IllegalStateException("No readable images selected.");
            }

            try (OutputStream out = cr.openOutputStream(outputPdfUri)) {
                if (out == null) throw new IllegalStateException("Cannot write to output PDF.");
                doc.writeTo(out);
            }
            return pageCount;
        } finally {
            doc.close();
        }
    }

    static int textToPdf(Context ctx, String text, Uri outputPdfUri) throws Exception {
        PdfDocument doc = new PdfDocument();
        ContentResolver cr = ctx.getContentResolver();
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);
        paint.setTextSize(11f);
        paint.setTypeface(Typeface.MONOSPACE);

        int contentW = PAGE_W - (MARGIN * 2);
        int contentH = PAGE_H - (MARGIN * 2);

        StaticLayout layout = StaticLayout.Builder
                .obtain(text != null ? text : "", 0, text != null ? text.length() : 0, paint, contentW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.1f)
                .build();

        int totalLines = layout.getLineCount();
        int lineIdx = 0;
        int pageNum = 0;

        try {
            while (lineIdx < totalLines || pageNum == 0) {
                pageNum++;
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNum).create();
                PdfDocument.Page page = doc.startPage(info);
                Canvas canvas = page.getCanvas();
                canvas.drawColor(Color.WHITE);

                int startY = lineIdx < totalLines ? layout.getLineTop(lineIdx) : 0;
                int endLine = lineIdx;
                while (endLine < totalLines && (layout.getLineBottom(endLine) - startY) <= contentH) {
                    endLine++;
                }
                if (endLine == lineIdx && lineIdx < totalLines) {
                    endLine = lineIdx + 1;
                }

                canvas.save();
                canvas.translate(MARGIN, MARGIN - startY);
                canvas.clipRect(0, startY, contentW, startY + contentH);
                layout.draw(canvas);
                canvas.restore();

                doc.finishPage(page);
                lineIdx = endLine;
            }

            try (OutputStream out = cr.openOutputStream(outputPdfUri)) {
                if (out == null) throw new IllegalStateException("Cannot write to output PDF.");
                doc.writeTo(out);
            }
            return pageNum;
        } finally {
            doc.close();
        }
    }

    private static Bitmap decodeScaledBitmap(ContentResolver cr, Uri uri, int maxW, int maxH) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) return null;
            BitmapFactory.decodeStream(in, null, bounds);
        }

        int sample = 1;
        while ((bounds.outWidth / sample) > maxW || (bounds.outHeight / sample) > maxH) {
            sample *= 2;
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) return null;
            return BitmapFactory.decodeStream(in, null, opts);
        }
    }
}
