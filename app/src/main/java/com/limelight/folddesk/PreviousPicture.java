package com.limelight.folddesk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;

/**
 * 새 첫 장면이 올 때까지 영상 자리에 놓는 이전 화면. 글자 크기를 바꾸지 않고 마지막으로 누른 곳이 보이게 놓는다.
 * 이 그림을 누른 자리는 새 화면과 맞지 않으므로 터치와 호버는 여기서 소비한다.
 */
@SuppressLint("ViewConstructor")
public final class PreviousPicture extends FrameLayout {
    private final StreamState state;
    private final Matrix matrix = new Matrix();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final TextView label;
    private float bottomInset;

    public PreviousPicture(Context context, StreamState state) {
        super(context);
        this.state = state;
        setWillNotDraw(false);
        setClickable(true);
        setFocusable(NOT_FOCUSABLE);
        setBackgroundColor(Color.BLACK);
        label = new TextView(context);
        FdUi.text(label, 13f, R.color.fd_text);
        label.setBackgroundResource(R.drawable.fd_notice);
        label.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        label.setText(R.string.fd_st_old_new);
        LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.LEFT);
        int margin = FdUi.dp(context, 12);
        params.setMargins(margin, margin, margin, margin);
        addView(label, params);
    }

    /** 여백은 이 틀 안에서 카메라 구멍과 시스템 막대가 가린 폭(px). */
    public void setShape(ToolLayout.Shape shape, int leftInset, int topInset, int rightInset) {
        boolean unfolded = shape == ToolLayout.Shape.FOLD && state.shape != ToolLayout.Shape.FOLD;
        boolean folded = shape != ToolLayout.Shape.FOLD && state.shape == ToolLayout.Shape.FOLD;
        label.setText(unfolded ? R.string.fd_st_old_unfolded : folded ? R.string.fd_st_old_folded
                : R.string.fd_st_old_new);
        LayoutParams params = (LayoutParams) label.getLayoutParams();
        int margin = FdUi.dp(getContext(), 12);
        params.setMargins(leftInset + margin, topInset + margin, rightInset + margin, margin);
        label.setLayoutParams(params);
    }

    /** 키보드나 도구가 가린 아래쪽 높이. */
    public void setBottomInset(float px) {
        bottomInset = px;
        invalidate();
    }

    /** 한 축에서 그림의 시작 위치. 그림이 작으면 가운데, 크면 focus가 at에 오되 빈 곳이 생기지 않게 한다. */
    static float place(float size, float room, float focus, float at) {
        return size <= room ? (room - size) / 2f
                : Math.max(room - size, Math.min(0f, at - focus * size));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (state.picture == null) {
            return;
        }
        float scale = state.pictureScale;
        float width = state.picture.getWidth() * scale;
        float height = state.picture.getHeight() * scale;
        float visible = Math.max(1f, getHeight() - bottomInset);
        float left;
        float top;
        if (getWidth() == state.frameWidth && getHeight() == state.frameHeight && bottomInset == 0f) {
            left = state.pictureLeft;
            top = state.pictureTop;
        } else {
            left = place(width, getWidth(), state.focusX, getWidth() / 2f);
            top = place(height, visible, state.focusY, visible * 0.6f);
        }
        matrix.setScale(scale, scale);
        matrix.postTranslate(left, top);
        canvas.drawBitmap(state.picture, matrix, paint);
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        return true;
    }

    @Override
    public boolean onHoverEvent(MotionEvent event) {
        return true;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return true;
    }
}
