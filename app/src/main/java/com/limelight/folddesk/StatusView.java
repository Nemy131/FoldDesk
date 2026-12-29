package com.limelight.folddesk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

import com.limelight.R;

/** 누르지 않는 상태 표시. 연결은 글자, 터치 방식과 화질은 그림, 조합키와 배율은 글자다. */
@SuppressLint("ViewConstructor")
final class StatusView extends View {
    private final ToolPaint paint;
    private final float density;
    private boolean row;
    private boolean onlyLink;
    private float textSize = 12.5f;
    private String link = "";
    private int linkColor, linkBackground;
    private int touchIcon = R.drawable.fdi_tap;
    private int qualityIcon = R.drawable.fdi_gauge;
    private String extra = "";

    StatusView(Context context, ToolPaint paint) {
        super(context);
        this.paint = paint;
        density = context.getResources().getDisplayMetrics().density;
        setFocusable(NOT_FOCUSABLE);
        // 연결이 바뀌면 화면 읽기가 알린다.
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    void show(boolean row, boolean onlyLink, float fontScale, String link, int linkColor, int linkBackground,
              int touchIcon, int qualityIcon, String extra) {
        this.row = row;
        this.onlyLink = onlyLink;
        textSize = 12.5f * Math.min(fontScale, 2f);
        this.link = link;
        this.linkColor = linkColor;
        this.linkBackground = linkBackground;
        this.touchIcon = touchIcon;
        this.qualityIcon = qualityIcon;
        this.extra = extra;
        if (!link.contentEquals(getContentDescription() == null ? "" : getContentDescription())) {
            setContentDescription(link);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = density;
        float pillHeight = Math.min(getHeight(), (textSize * 1.5f + 6f) * d);
        float x = row ? 0f : 8f * d;
        float y = row ? (getHeight() - pillHeight) / 2f
                : Math.max(0f, getHeight() / 2f - pillHeight - 1.5f * d);
        float linkWidth = Math.min(getWidth() - x, paint.textWidth(link, textSize) + 32f * d);
        paint.round(canvas, x, y, x + linkWidth, y + pillHeight, 99f, linkBackground);
        float dot = 3f * d;
        float dotX = x + 10f * d + dot;
        float cy = y + pillHeight / 2f;
        paint.round(canvas, dotX - dot, cy - dot, dotX + dot, cy + dot, 3f, linkColor);
        float textLeft = dotX + dot + 6f * d;
        float room = x + linkWidth - 10f * d - textLeft;
        paint.text(canvas, link, textLeft + room / 2f, cy, textSize, room, linkColor);
        if (onlyLink) {
            return;
        }

        int muted = paint.color(R.color.fd_accent);
        if (row) {
            x += linkWidth + 6f * d;
            float iconsWidth = 60f * d;
            if (x + iconsWidth > getWidth()) {
                return;
            }
            paint.round(canvas, x, y, x + iconsWidth, y + pillHeight, 99f, 0x12FFFFFF);
            paint.icon(canvas, touchIcon, x + 19f * d, cy, 18f, muted);
            paint.icon(canvas, qualityIcon, x + 41f * d, cy, 18f, muted);
            x += iconsWidth + 6f * d;
            float extraWidth = paint.textWidth(extra, textSize) + 20f * d;
            if (!extra.isEmpty() && x + extraWidth <= getWidth()) {
                paint.round(canvas, x, y, x + extraWidth, y + pillHeight, 99f, 0x12FFFFFF);
                paint.text(canvas, extra, x + extraWidth / 2f, cy, textSize, extraWidth, paint.color(R.color.fd_text));
            }
            return;
        }
        float iconY = y + pillHeight + 13f * d;
        paint.icon(canvas, touchIcon, x + 11f * d, iconY, 18f, muted);
        paint.icon(canvas, qualityIcon, x + 37f * d, iconY, 18f, muted);
        float extraY = iconY + 20f * d;
        if (!extra.isEmpty() && extraY + textSize * d <= getHeight()) {
            float max = getWidth() - x;
            float width = Math.min(max, paint.textWidth(extra, textSize));
            paint.text(canvas, extra, x + width / 2f, extraY, textSize, max, paint.color(R.color.fd_text));
        }
    }
}
