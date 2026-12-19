package com.codelinecore.forgesentinel;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Lays out the browser panel and the page together so their edges always meet. */
final class BrowserViewportLayout extends ViewGroup {
    private final View panel;
    private final View page;
    private float hiddenFraction;
    private int visiblePanelHeight;

    BrowserViewportLayout(Context context, View panel, View page) {
        super(context);
        this.panel = panel;
        this.page = page;
        setClipToPadding(true);
        addView(panel, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    float getHiddenFraction() {
        return hiddenFraction;
    }

    void setHiddenFraction(float fraction) {
        if (hiddenFraction == fraction) return;
        hiddenFraction = fraction;
        panel.setVisibility(fraction == 1f ? INVISIBLE : VISIBLE);
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = getDefaultSize(getSuggestedMinimumWidth(), widthSpec);
        int height = getDefaultSize(getSuggestedMinimumHeight(), heightSpec);
        int availableWidth = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        int availableHeight = Math.max(0, height - getPaddingTop() - getPaddingBottom());

        int childWidthSpec = MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.EXACTLY);
        panel.measure(childWidthSpec, MeasureSpec.makeMeasureSpec(availableHeight, MeasureSpec.AT_MOST));
        visiblePanelHeight = Math.round(panel.getMeasuredHeight() * (1f - hiddenFraction));
        page.measure(childWidthSpec, MeasureSpec.makeMeasureSpec(
                availableHeight - visiblePanelHeight, MeasureSpec.EXACTLY));
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int contentLeft = getPaddingLeft();
        int contentRight = contentLeft + page.getMeasuredWidth();
        int pageTop = getPaddingTop() + visiblePanelHeight;

        panel.layout(contentLeft, pageTop - panel.getMeasuredHeight(), contentRight, pageTop);
        page.layout(contentLeft, pageTop, contentRight, pageTop + page.getMeasuredHeight());
    }
}
