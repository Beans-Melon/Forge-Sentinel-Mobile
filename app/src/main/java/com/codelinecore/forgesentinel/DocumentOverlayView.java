package com.codelinecore.forgesentinel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Draws the real-time CamScanner green quadrilateral overlay and corner handles,
 * and supports touch-dragging the 4 corners when manual adjustment is active.
 */
final class DocumentOverlayView extends View {

    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private PointF[] normCorners;
    private boolean interactive = false;
    private int activeCorner = -1;

    DocumentOverlayView(Context context) {
        super(context);
        strokePaint.setColor(0xFF2ECC71);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(UiTheme.dp(context, 2.5f));

        fillPaint.setColor(0x332ECC71);
        fillPaint.setStyle(Paint.Style.FILL);

        cornerPaint.setColor(0xFF2ECC71);
        cornerPaint.setStyle(Paint.Style.FILL);
    }

    void setCorners(PointF[] corners) {
        this.normCorners = corners;
        invalidate();
    }

    PointF[] getCorners() {
        return normCorners;
    }

    void setInteractive(boolean interactive) {
        this.interactive = interactive;
        if (interactive && normCorners == null) {
            normCorners = new PointF[]{
                    new PointF(0.10f, 0.12f),
                    new PointF(0.90f, 0.12f),
                    new PointF(0.90f, 0.88f),
                    new PointF(0.10f, 0.88f)
            };
        }
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!interactive || normCorners == null || normCorners.length != 4) {
            return false;
        }
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return false;

        float x = event.getX();
        float y = event.getY();

        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            float bestDist = UiTheme.dp(getContext(), 44);
            activeCorner = -1;
            for (int i = 0; i < 4; i++) {
                float cx = normCorners[i].x * w;
                float cy = normCorners[i].y * h;
                float d = (float) Math.hypot(x - cx, y - cy);
                if (d < bestDist) {
                    bestDist = d;
                    activeCorner = i;
                }
            }
            return activeCorner != -1;
        } else if (event.getAction() == MotionEvent.ACTION_MOVE && activeCorner != -1) {
            normCorners[activeCorner].x = Math.max(0.02f, Math.min(0.98f, x / w));
            normCorners[activeCorner].y = Math.max(0.02f, Math.min(0.98f, y / h));
            invalidate();
            return true;
        } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
            activeCorner = -1;
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (normCorners == null || normCorners.length != 4) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        path.reset();
        path.moveTo(normCorners[0].x * w, normCorners[0].y * h);
        for (int i = 1; i < 4; i++) {
            path.lineTo(normCorners[i].x * w, normCorners[i].y * h);
        }
        path.close();

        canvas.drawPath(path, fillPaint);
        canvas.drawPath(path, strokePaint);

        float r = UiTheme.dp(getContext(), interactive ? 10 : 6);
        for (PointF p : normCorners) {
            canvas.drawCircle(p.x * w, p.y * h, r, cornerPaint);
        }
    }
}
