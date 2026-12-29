package com.limelight.folddesk.front;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.format.Formatter;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.folddesk.update.Updater;

/** 첫 화면의 새 버전 한 줄: 버전, 상태, 받기나 설치 단추. 새 버전이 없으면 보이지 않는다. */
final class UpdateCard extends LinearLayout {
    private final OnClickListener action;
    private String shown = "";
    private TextView status;
    private Meter meter;
    private ImageView button;

    UpdateCard(Context c, OnClickListener action) {
        super(c);
        this.action = action;
        setGravity(android.view.Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        setBackgroundResource(R.drawable.fd_card);
        setPadding(FrontUi.dp(c, 16), FrontUi.dp(c, 10), FrontUi.dp(c, 10), FrontUi.dp(c, 10));
        LayoutParams params = new LayoutParams(FrontUi.MATCH, FrontUi.WRAP);
        params.bottomMargin = FrontUi.dp(c, 12);
        setLayoutParams(params);
        setVisibility(GONE);
    }

    void show(Updater.State state) {
        setVisibility(state.phase == Updater.Phase.NONE ? GONE : VISIBLE);
        if (state.phase == Updater.Phase.NONE) {
            return;
        }
        String now = state.phase + " " + state.version + " " + state.installs + " " + isAgain(state);
        if (!now.equals(shown)) {
            shown = now;
            fill(state);
        }
        String text = text(state);
        if (!text.contentEquals(status.getText())) {
            status.setText(text);
        }
        if (meter != null) {
            meter.set(state.percent);
        }
    }

    /** 단추가 같은 일을 다시 하는 것인지 */
    private static boolean isAgain(Updater.State state) {
        return state.phase == Updater.Phase.FAILED || state.note == R.string.ff_update_waiting;
    }

    private void fill(Updater.State state) {
        Context c = getContext();
        boolean focused = button != null && button.isFocused();
        removeAllViews();
        meter = null;
        button = null;
        if (!FrontUi.isBig(c)) {
            View brand = FrontUi.icon(c, R.drawable.fdi_fold, android.R.color.white, 22);
            brand.setBackgroundResource(R.drawable.ff_brand);
            LayoutParams params = new LayoutParams(FrontUi.dp(c, 36), FrontUi.dp(c, 36));
            params.setMarginEnd(FrontUi.dp(c, 12));
            addView(brand, params);
        }
        LinearLayout words = FrontUi.column(c);
        words.addView(FrontUi.label(c, c.getString(R.string.ff_update_title, state.version), 15, R.color.fd_text));
        status = FrontUi.label(c, "", 12.5f,
                state.phase == Updater.Phase.FAILED ? R.color.fd_warn : R.color.fd_text_muted);
        // 받는 중에는 숫자가 계속 바뀌므로 읽어 주지 않는다
        status.setAccessibilityLiveRegion(state.phase == Updater.Phase.DOWNLOADING
                ? ACCESSIBILITY_LIVE_REGION_NONE : ACCESSIBILITY_LIVE_REGION_POLITE);
        words.addView(status, FrontUi.lp(c, FrontUi.MATCH, FrontUi.WRAP, 4));
        if (state.phase == Updater.Phase.DOWNLOADING) {
            meter = new Meter(c);
            words.addView(meter, FrontUi.lp(c, FrontUi.MATCH, FrontUi.dp(c, 4), 8));
        }
        LayoutParams params = FrontUi.lp(0, FrontUi.WRAP, 1);
        params.setMarginEnd(FrontUi.dp(c, 6));
        addView(words, params);
        if (state.phase == Updater.Phase.DOWNLOADING || state.phase == Updater.Phase.INSTALLING) {
            return;
        }
        boolean again = isAgain(state);
        button = FrontUi.iconButton(c, again ? R.drawable.fdi_again
                        : state.installs ? R.drawable.fdi_install : R.drawable.fdi_get,
                c.getString(again ? R.string.ff_retry : state.installs ? R.string.ff_update_install
                        : R.string.ff_update_get), R.drawable.ff_tile_btn, R.color.fd_accent, 24, action);
        button.setMinimumWidth(FrontUi.dp(c, 64));
        button.setMinimumHeight(FrontUi.dp(c, 52));
        addView(button, new LayoutParams(FrontUi.WRAP, FrontUi.WRAP));
        if (focused) {
            button.requestFocus();
        }
    }

    private String text(Updater.State state) {
        Context c = getContext();
        if (state.note != 0) {
            return c.getString(state.note, state.code);
        }
        switch (state.phase) {
            case AVAILABLE:
                return c.getString(R.string.ff_update_available, Formatter.formatShortFileSize(c, state.size));
            case DOWNLOADING:
                return c.getString(R.string.ff_update_downloading, state.percent);
            case READY:
                return c.getString(R.string.ff_update_ready);
            case INSTALLING:
                return c.getString(R.string.ff_update_installing);
            case CONFIRM:
                return c.getString(R.string.ff_update_confirm);
            default:
                return "";
        }
    }

    /** 얼마나 받았는지 보이는 가는 막대. 같은 뜻의 글이 위에 있어 읽어 주지 않는다. */
    private static final class Meter extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int percent;

        Meter(Context c) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void set(int percent) {
            this.percent = percent;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2, done = Math.max(h, w * percent / 100);
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            paint.setColor(getContext().getColor(R.color.fd_well));
            canvas.drawRoundRect(0, 0, w, h, r, r, paint);
            paint.setColor(getContext().getColor(R.color.fd_accent));
            canvas.drawRoundRect(rtl ? w - done : 0, 0, rtl ? w : done, h, r, r, paint);
        }
    }
}
