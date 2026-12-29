package com.limelight.folddesk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import com.limelight.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 연결, 터치 방식, 화질, 켜진 조합키를 늘 보여 주는 손잡이. 짧게 누르기, 위아래 끌기, 길게 누르기만 받는다.
 * 안쪽으로 미는 동작은 모두 안드로이드 뒤로 가기 몫이다.
 */
@SuppressLint("ViewConstructor")
final class HandleView extends View {
    interface Listener {
        void onToggle();

        void onPlace();

        void onDragStart();

        /** 처음 닿은 곳에서 아래로 움직인 거리(px). */
        void onDrag(float dy);

        void onDragEnd(boolean canceled);
    }

    private static final long LONG_PRESS_MS = 600;

    private final ToolPaint paint;
    private final Listener listener;
    private final float density;
    private final int touchSlop;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path chevron = new Path();

    private boolean pointsLeft = true;
    private boolean gripOnLeft = true;
    private boolean big;
    private boolean excludeGestures;
    private int bars = 3;
    private int touchIcon = R.drawable.fdi_tap;
    private int qualityIcon = R.drawable.fdi_gauge;
    private List<String> modifiers = new ArrayList<>();

    private int activeId;
    private float downX, downY;
    private boolean tracking, dragging;
    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            tracking = false;
            setPressed(false);
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            listener.onPlace();
        }
    };

    HandleView(Context context, ToolPaint paint, Listener listener) {
        super(context);
        this.paint = paint;
        this.listener = listener;
        density = context.getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(NOT_FOCUSABLE);
        setOnClickListener(v -> listener.onToggle());
        // 손가락은 onTouchEvent가 맡고, 이것은 화면 읽기의 길게 누르기에 쓴다.
        setOnLongClickListener(v -> {
            listener.onPlace();
            return true;
        });
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(2f * density);
    }

    void show(boolean pointsLeft, boolean gripOnLeft, boolean big, int bars, int touchIcon, int qualityIcon,
              List<String> modifiers) {
        this.pointsLeft = pointsLeft;
        this.gripOnLeft = gripOnLeft;
        this.big = big;
        this.bars = bars;
        this.touchIcon = touchIcon;
        this.qualityIcon = qualityIcon;
        this.modifiers = modifiers;
        invalidate();
    }

    /** 닫힌 손잡이에서만 가장자리 뒤로 가기를 막는다. */
    void setExcludeGestures(boolean exclude) {
        excludeGestures = exclude;
        setSystemGestureExclusionRects(exclude && getWidth() > 0
                ? Collections.singletonList(new Rect(0, 0, getWidth(), getHeight())) : Collections.emptyList());
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        setExcludeGestures(excludeGestures);
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activeId = event.getPointerId(0);
                downX = event.getRawX();
                downY = event.getRawY();
                tracking = true;
                dragging = false;
                setPressed(true);
                postDelayed(longPress, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE: {
                int index = event.findPointerIndex(activeId);
                if (!tracking || index < 0) {
                    return true;
                }
                float dx = event.getRawX(index) - downX;
                float dy = event.getRawY(index) - downY;
                if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                    removeCallbacks(longPress);
                    if (Math.abs(dy) > touchSlop) {
                        dragging = true;
                        listener.onDragStart();
                    }
                }
                if (dragging) {
                    listener.onDrag(dy);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) == activeId) {
                    finish((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0, false);
                }
                return true;
            case MotionEvent.ACTION_UP: {
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    finish(true, false);
                    return true;
                }
                // 옆으로 밀고 나간 것은 누름이 아니다.
                boolean tap = Math.abs(event.getRawX() - downX) <= touchSlop * 2f;
                finish(false, tap);
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                finish(true, false);
                return true;
            default:
                return true;
        }
    }

    /** 끌던 것을 취소로 끝낸다. 그 손가락은 다시 누를 때까지 무시한다. */
    void cancelTouch() {
        finish(true, false);
    }

    private void finish(boolean canceled, boolean tap) {
        removeCallbacks(longPress);
        setPressed(false);
        if (!tracking) {
            return;
        }
        tracking = false;
        if (dragging) {
            dragging = false;
            listener.onDragEnd(canceled);
        } else if (tap) {
            // 터치를 나눠 주는 도중에 도구를 닫으면, 다른 손가락이 누르고 있던 칸이 사라져 ViewGroup이 죽는다
            post(this::performClick);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(longPress);
        super.onDetachedFromWindow();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.Button";
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = density;
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        if (isPressed()) {
            paint.round(canvas, 2f * d, 3f * d, w - 2f * d, h - 3f * d, 11f, 0x1AFFFFFF);
        }
        float gripX = gripOnLeft ? 3f * d : w - 6f * d;
        paint.round(canvas, gripX, 18f * d, gripX + 3f * d, h - 18f * d, 1.5f, paint.color(R.color.fd_accent));

        float icon = big ? 26f : 16f;
        paint.bars(canvas, bars, cx, 15f * d, 11f);
        float iconY = (24f + icon / 2f) * d;
        paint.icon(canvas, touchIcon, cx - (icon / 2f + 1.5f) * d, iconY, icon, Color.WHITE);
        paint.icon(canvas, qualityIcon, cx + (icon / 2f + 1.5f) * d, iconY, icon, Color.WHITE);

        float bodyTop = (26f + icon) * d;
        if (modifiers.isEmpty()) {
            float cy = big ? (bodyTop + h - 10f * d) / 2f : bodyTop + 11f * d;
            float half = (pointsLeft ? 2.8f : -2.8f) * d;
            chevron.rewind();
            chevron.moveTo(cx + half, cy - 4.5f * d);
            chevron.lineTo(cx - half, cy);
            chevron.lineTo(cx + half, cy + 4.5f * d);
            stroke.setColor(paint.color(R.color.fd_accent));
            canvas.drawPath(chevron, stroke);
            return;
        }
        float left = 7f * d;
        float right = w - left;
        int count = modifiers.size();
        // 둘까지는 위아래로 놓아야 글자가 작아지지 않는다.
        int columns = big || count <= 2 ? 1 : 2;
        int rows = (count + columns - 1) / columns;
        float bottom = Math.min(h - 2f * d, bodyTop + Math.max(22f, rows * (big ? 26f : 11.5f)) * d);
        paint.round(canvas, left, bodyTop, right, bottom, 7f, paint.color(R.color.fd_primary_end));
        float rowHeight = (bottom - bodyTop) / rows;
        float columnWidth = (right - left) / columns;
        float size = big ? 23f : count == 1 ? 13f : 10.5f;
        for (String modifier : modifiers) {
            size = paint.fit(modifier, size, columnWidth - 2f * d);
        }
        for (int i = 0; i < count; i++) {
            paint.text(canvas, modifiers.get(i), left + (i % columns + 0.5f) * columnWidth,
                    bodyTop + (i / columns + 0.5f) * rowHeight, size, columnWidth - 2f * d, Color.WHITE);
        }
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }
}
