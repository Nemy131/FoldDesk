package com.limelight.folddesk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

import java.util.Collection;

/** 자식을 정해진 네모에 놓는 뷰. 자리만 바꾸고 자식은 다시 만들지 않는다. */
@SuppressLint("ViewConstructor")
class BoxLayer extends ViewGroup {
    private static final class Params extends LayoutParams {
        final Rect box = new Rect();

        Params() {
            super(0, 0);
        }
    }

    private int contentHeight;

    BoxLayer(Context context) {
        super(context);
        setFocusable(NOT_FOCUSABLE);
    }

    /** 0이 아니면 부모가 준 높이 대신 쓴다(스크롤하는 내용). */
    void setContentHeight(int px) {
        if (contentHeight != px) {
            contentHeight = px;
            requestLayout();
        }
    }

    /** @return 이 뷰에 새로 들어왔는가 */
    boolean place(View child, Rect box) {
        boolean added = child.getParent() != this;
        if (added) {
            if (child.getParent() != null) {
                ((ViewGroup) child.getParent()).removeView(child);
            }
            addView(child, new Params());
        }
        Params params = (Params) child.getLayoutParams();
        if (!params.box.equals(box)) {
            params.box.set(box);
            child.requestLayout();
        }
        return added;
    }

    void retain(Collection<? extends View> views) {
        for (int i = getChildCount() - 1; i >= 0; i--) {
            if (!views.contains(getChildAt(i))) {
                removeViewAt(i);
            }
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        for (int i = 0; i < getChildCount(); i++) {
            Rect box = ((Params) getChildAt(i).getLayoutParams()).box;
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(box.width(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(box.height(), MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec),
                contentHeight > 0 ? contentHeight : MeasureSpec.getSize(heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) {
            Rect box = ((Params) getChildAt(i).getLayoutParams()).box;
            getChildAt(i).layout(box.left, box.top, box.right, box.bottom);
        }
    }

    @Override
    public boolean shouldDelayChildPressedState() {
        return contentHeight > 0;
    }
}
