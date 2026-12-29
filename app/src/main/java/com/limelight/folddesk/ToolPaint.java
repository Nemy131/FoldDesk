package com.limelight.folddesk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;

/** 도구 칸, 손잡이, 상태 표시가 함께 쓰는 그리기. */
final class ToolPaint {
    /** 화면을 다루는 칸의 그림 색. */
    static final int VIEW_ICON = 0xFFCDBCFF;

    private final Context context;
    private final float density;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    ToolPaint(Context context) {
        this.context = context;
        density = context.getResources().getDisplayMetrics().density;
        text.setTypeface(FdUi.font(context));
        text.setTextAlign(Paint.Align.CENTER);
    }

    int color(int res) {
        return context.getColor(res);
    }

    /** 가운데가 (cx, cy)인 그림. 크기는 dp. */
    void icon(Canvas canvas, int res, float cx, float cy, float sizeDp, int color) {
        Drawable icon = context.getDrawable(res).mutate();
        int size = Math.round(sizeDp * density);
        int left = Math.round(cx - size / 2f);
        int top = Math.round(cy - size / 2f);
        icon.setTint(color);
        icon.setBounds(left, top, left + size, top + size);
        icon.draw(canvas);
    }

    float textWidth(String value, float sizeDp) {
        text.setTextSize(sizeDp * density);
        return text.measureText(value);
    }

    /** 가운데가 (cx, cy)인 한 줄 글자. maxWidth(px)를 넘으면 들어갈 만큼만 줄인다. */
    /** 글이 maxWidth(px)에 들어가는 가장 큰 크기(dp). sizeDp를 넘지 않는다. */
    float fit(String value, float sizeDp, float maxWidth) {
        text.setTextSize(sizeDp * density);
        float width = text.measureText(value);
        return width > maxWidth && maxWidth > 0f ? sizeDp * maxWidth / width : sizeDp;
    }

    void text(Canvas canvas, String value, float cx, float cy, float sizeDp, float maxWidth, int color) {
        text.setTextSize(fit(value, sizeDp, maxWidth) * density);
        text.setColor(color);
        canvas.drawText(value, cx, cy - (text.ascent() + text.descent()) / 2f, text);
    }

    void round(Canvas canvas, float left, float top, float right, float bottom, float radiusDp, int color) {
        fill.setColor(color);
        fill.setStyle(Paint.Style.FILL);
        rect.set(left, top, right, bottom);
        canvas.drawRoundRect(rect, radiusDp * density, radiusDp * density, fill);
    }

    /** 연결 막대 세 칸. (cx, cy)가 가운데이고 높이는 dp. */
    void bars(Canvas canvas, int level, float cx, float cy, float heightDp) {
        int color = color(level >= 3 ? R.color.fd_ok : level > 0 ? R.color.fd_warn : R.color.fd_text_muted);
        float unit = heightDp * density / 12f;
        float left = cx - 6.35f * unit;
        float bottom = cy + 6f * unit;
        fill.setColor(color);
        fill.setStrokeWidth(unit);
        for (int i = 0; i < 3; i++) {
            float h = 4f + i * 4f;
            float x = left + i * 4.6f * unit;
            boolean filled = i < level;
            fill.setStyle(filled ? Paint.Style.FILL : Paint.Style.STROKE);
            float pad = filled ? 0f : unit / 2f;
            canvas.drawRect(x + pad, bottom - h * unit + pad, x + 3f * unit - pad, bottom - pad, fill);
        }
        fill.setStyle(Paint.Style.FILL);
    }
}
