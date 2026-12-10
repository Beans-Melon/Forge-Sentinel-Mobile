package com.codelinecore.forgesentinel;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Forge Sentinel progress view with stacked color-coded bars
 * (idle slate, pulsing Forge Orange active segments, emerald completed segments)
 * and smooth 60fps shimmer animation.
 */
public class SegmentProgressView extends View {
    static final int SEGMENT_COUNT = 32;

    static final int STATE_IDLE = 0;
    static final int STATE_ACTIVE = 1;
    static final int STATE_DONE = 2;
    static final int STATE_ERROR = 3;

    private final float[] progress = new float[SEGMENT_COUNT];
    private final int[] states = new int[SEGMENT_COUNT];

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pulsePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint donePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint errorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int visibleSegments = SEGMENT_COUNT;
    private float animPhase = 0f;
    private ValueAnimator animator;
    private boolean animationPaused;

    void setAnimationPaused(boolean paused) {
        animationPaused = paused;
        if (paused) stopAnimation();
    }

    public SegmentProgressView(Context context) {
        super(context);
        trackPaint.setColor(UiTheme.BORDER);
        activePaint.setColor(UiTheme.ORANGE);
        pulsePaint.setColor(UiTheme.AMBER);
        donePaint.setColor(UiTheme.GREEN);
        errorPaint.setColor(UiTheme.RED);
    }

    public void reset() {
        visibleSegments = SEGMENT_COUNT;
        setContentDescription(null);
        for (int i = 0; i < SEGMENT_COUNT; i++) {
            progress[i] = 0f;
            states[i] = STATE_IDLE;
        }
        stopAnimation();
        invalidate();
    }

    void updateTorrent(TorrentPieceProgress pieces) {
        visibleSegments = pieces.groupCount();
        boolean anyActive = false;
        for (int i = 0; i < visibleSegments; i++) {
            progress[i] = pieces.fraction(i);
            states[i] = progress[i] == 1f ? STATE_DONE : pieces.isActive(i) ? STATE_ACTIVE : STATE_IDLE;
            anyActive |= states[i] == STATE_ACTIVE;
        }
        if (anyActive) startAnimation();
        else stopAnimation();
        invalidate();
    }

    public void updateSegments(float[] segProgress, int[] segStates) {
        visibleSegments = SEGMENT_COUNT;
        boolean anyActive = false;
        for (int i = 0; i < SEGMENT_COUNT; i++) {
            if (segProgress != null && i < segProgress.length) {
                progress[i] = Math.max(0f, Math.min(1f, segProgress[i]));
            }
            if (segStates != null && i < segStates.length) {
                states[i] = segStates[i];
                if (segStates[i] == STATE_ACTIVE) {
                    anyActive = true;
                }
            }
        }
        if (anyActive) {
            startAnimation();
        } else {
            stopAnimation();
        }
        invalidate();
    }

    public void setOverallPercent(int percent) {
        visibleSegments = SEGMENT_COUNT;
        float scaled = (Math.max(0, Math.min(100, percent)) / 100f) * SEGMENT_COUNT;
        boolean anyActive = percent > 0 && percent < 100;
        for (int i = 0; i < SEGMENT_COUNT; i++) {
            if (scaled >= i + 1) {
                progress[i] = 1f;
                states[i] = STATE_DONE;
            } else if (scaled > i) {
                progress[i] = scaled - i;
                states[i] = STATE_ACTIVE;
                anyActive = true;
            } else {
                progress[i] = 0f;
                states[i] = STATE_IDLE;
            }
        }
        if (anyActive) {
            startAnimation();
        } else {
            stopAnimation();
        }
        invalidate();
    }

    void finishTransfer(boolean success, boolean cancelled) {
        if (cancelled) {
            reset();
            return;
        }
        if (!success) {
            boolean marked = false;
            for (int i = 0; i < SEGMENT_COUNT; i++) {
                if (states[i] == STATE_ACTIVE || states[i] == STATE_ERROR) {
                    states[i] = STATE_ERROR;
                    marked = true;
                }
            }
            if (!marked) states[SEGMENT_COUNT - 1] = STATE_ERROR;
        }
        stopAnimation();
        invalidate();
    }

    private void startAnimation() {
        if (animationPaused || (animator != null && animator.isRunning())) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(900);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            animPhase = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopAnimation() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimation();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredH = UiTheme.dp(getContext(), 44);
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0 || visibleSegments == 0) return;

        int cols = Math.min(16, visibleSegments);
        int rows = (visibleSegments + cols - 1) / cols;
        float gapX = Math.min(UiTheme.dp(getContext(), 3), w / (2 * cols));
        float gapY = UiTheme.dp(getContext(), 4);
        float cellW = (w - gapX * (cols - 1)) / cols;
        float cellH = (h - gapY * (rows - 1)) / rows;
        float radius = UiTheme.dp(getContext(), 3);

        for (int i = 0; i < visibleSegments; i++) {
            int row = i / cols;
            int col = i % cols;
            float left = col * (cellW + gapX);
            float top = row * (cellH + gapY);
            float right = left + cellW;
            float bottom = top + cellH;

            rect.set(left, top, right, bottom);
            canvas.drawRoundRect(rect, radius, radius, trackPaint);

            int state = states[i];
            float p = progress[i];
            if (state == STATE_DONE) {
                canvas.drawRoundRect(rect, radius, radius, donePaint);
            } else if (state == STATE_ERROR) {
                canvas.drawRoundRect(rect, radius, radius, errorPaint);
            } else if (state == STATE_ACTIVE || p > 0f) {
                if (state == STATE_ACTIVE) {
                    pulsePaint.setAlpha(55 + (int) (70 * Math.sin(Math.PI * animPhase)));
                    canvas.drawRoundRect(rect, radius, radius, pulsePaint);
                }
                float fillH = cellH * p;
                rect.set(left, bottom - fillH, right, bottom);
                float wave = (float) (0.5 + 0.5 * Math.sin((animPhase * 2.0 * Math.PI) + (i * 0.45)));
                activePaint.setAlpha(state == STATE_ACTIVE && wave <= 0.55f ? 205 : 255);
                if (fillH > 0) canvas.drawRoundRect(rect, radius, radius, activePaint);
            }
        }
    }
}
