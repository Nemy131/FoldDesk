package com.limelight.folddesk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.MotionEvent;
import android.view.View;

import com.limelight.R;

import java.util.Objects;

/**
 * 도구 칸 하나. 그림이 있으면 글자를 쓰지 않는다. 한 번 만들어 자리와 모습만 바꾸므로
 * 다시 배치해도 누르던 것이 사라지지 않는다.
 */
@SuppressLint("ViewConstructor")
final class SlotView extends View {
    /** 길게 누르면 되풀이하는 칸. */
    interface Repeat {
        void tick();

        void end();
    }

    /** 누르고 있는 동안을 그대로 알리는 칸(왼쪽·오른쪽 클릭). */
    interface Hold {
        void down();

        void up(boolean canceled);
    }

    private static final long REPEAT_MS = 60;

    final ToolLayout.Key key;
    private final ToolPaint paint;
    private final float density;

    private int background;
    private int icon;
    private String label = "";
    private float size;
    private int tint = Color.WHITE;
    private boolean lit;
    private boolean composing;
    private int bars = -1;
    private boolean barsInCorner;

    private Repeat repeat;
    private Hold hold;
    private boolean touching;
    /** 이 칸을 누른 손가락. 나중에 닿은 손가락은 보지 않는다. */
    private int activeId;
    private boolean repeating;
    private final Runnable repeater = new Runnable() {
        @Override
        public void run() {
            repeat.tick();
            postDelayed(this, REPEAT_MS);
        }
    };

    SlotView(Context context, ToolLayout.Key key, ToolPaint paint) {
        super(context);
        this.key = key;
        this.paint = paint;
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(NOT_FOCUSABLE);
        style(R.drawable.fd_slot);
    }

    void style(int backgroundRes) {
        if (background != backgroundRes) {
            background = backgroundRes;
            setBackgroundResource(backgroundRes);
        }
    }

    void showIcon(int res, float sizeDp, int color) {
        if (icon != res || size != sizeDp || tint != color || composing) {
            icon = res;
            size = sizeDp;
            tint = color;
            composing = false;
            invalidate();
        }
    }

    void showText(String text, float sizeDp, int color) {
        if (icon != 0 || !label.equals(text) || size != sizeDp || tint != color || composing) {
            icon = 0;
            label = text;
            size = sizeDp;
            tint = color;
            composing = false;
            invalidate();
        }
    }

    /** 조합 중인 글자와 밑줄. */
    void showComposing(String text, float sizeDp) {
        showText(text, sizeDp, Color.WHITE);
        composing = true;
        invalidate();
    }

    void setLit(boolean on) {
        if (lit != on) {
            lit = on;
            invalidate();
        }
    }

    /** 연결 막대. level이 음수면 없다. */
    void setBars(int level, boolean corner) {
        if (bars != level || barsInCorner != corner) {
            bars = level;
            barsInCorner = corner;
            invalidate();
        }
    }

    void name(CharSequence description, CharSequence tooltip) {
        if (!Objects.equals(getContentDescription(), description)) {
            setContentDescription(description);
        }
        if (!Objects.equals(getTooltipText(), tooltip)) {
            setTooltipText(tooltip);
        }
    }

    void setRepeat(Repeat repeat) {
        this.repeat = repeat;
        setOnLongClickListener(v -> {
            if (touching) {
                repeating = true;
                repeater.run();
            } else {
                // 화면 읽기의 길게 누르기는 뗌을 알려 주지 않으므로 한 번만 한다.
                repeat.tick();
                repeat.end();
            }
            return true;
        });
    }

    void setHold(Hold hold) {
        this.hold = hold;
        setOnClickListener(v -> {
            hold.down();
            hold.up(false);
        });
    }

    private void stopRepeat() {
        if (repeating) {
            repeating = false;
            removeCallbacks(repeater);
            repeat.end();
        }
    }

    /** 누르고 있던 것을 취소로 끝낸다. 그 손가락은 다시 누를 때까지 무시한다. */
    void cancelTouch() {
        if (!touching) {
            return;
        }
        touching = false;
        cancelLongPress();
        setPressed(false);
        stopRepeat();
        if (hold != null) {
            hold.up(true);
        }
    }

    boolean isTouched() {
        return touching;
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelTouch();
        super.onDetachedFromWindow();
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touching = true;
            activeId = event.getPointerId(0);
            if (hold == null) {
                return super.onTouchEvent(event);
            }
            drawableHotspotChanged(event.getX(), event.getY());
            setPressed(true);
            hold.down();
            return true;
        }
        if (!touching) {
            return true;
        }
        int index = event.findPointerIndex(activeId);
        boolean up = action == MotionEvent.ACTION_UP
                || (action == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() == index);
        if (action == MotionEvent.ACTION_CANCEL || index < 0
                || (up && (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0)) {
            cancelTouch();
            return true;
        }
        if (hold != null) {
            if (up) {
                touching = false;
                setPressed(false);
                hold.up(false);
            }
            return true;
        }
        float x = event.getX(index);
        float y = event.getY(index);
        if (event.getPointerCount() == 1) {
            super.onTouchEvent(event);
        } else {
            MotionEvent own = MotionEvent.obtain(event.getDownTime(), event.getEventTime(),
                    up ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE, x, y, event.getMetaState());
            own.setSource(event.getSource());
            super.onTouchEvent(own);
            own.recycle();
        }
        if (up) {
            touching = false;
        }
        if (up || x < 0 || y < 0 || x > getWidth() || y > getHeight()) {
            stopRepeat();
        }
        return true;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.Button";
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float shift = 0f;
        if (bars >= 0) {
            if (barsInCorner) {
                paint.bars(canvas, bars, getWidth() - 19f * density, 18f * density, 18f);
            } else {
                shift = 9.5f * density;
                paint.bars(canvas, bars, cx - 14.5f * density, cy, 13f);
            }
        }
        if (composing) {
            float line = 3f * density;
            float width = paint.textWidth(label, size);
            paint.text(canvas, label, cx, cy - line, size, getWidth() - 6f * density, tint);
            float y = cy - line + size * density * 0.62f;
            paint.round(canvas, cx - width / 2f, y, cx + width / 2f, y + line, 0f, paint.color(R.color.fd_accent));
        } else if (icon != 0) {
            paint.icon(canvas, icon, cx + shift, cy, size, tint);
        } else {
            paint.text(canvas, label, cx, cy, size, getWidth() - 10f * density, tint);
        }
        if (lit) {
            float bottom = getHeight() - 7f * density;
            paint.round(canvas, cx - 7f * density, bottom - 3f * density, cx + 7f * density, bottom, 1.5f, Color.WHITE);
        }
    }
}
