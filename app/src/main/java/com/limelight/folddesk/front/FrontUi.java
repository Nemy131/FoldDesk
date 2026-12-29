package com.limelight.folddesk.front;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.PaintDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.graphics.text.LineBreakConfig;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;

import java.util.List;

/** 첫 화면, 등록, 안내, 설정이 함께 쓰는 조각. 치수는 시안의 dp 값이다. */
public final class FrontUi {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    enum Tone { PLAIN, OK, WARN, BAD, BUSY }

    private FrontUi() { }

    static int dp(Context c, float v) {
        return FdUi.dp(c, v);
    }

    /** 글자를 크게 쓰는 사람에게는 한 줄로 늘어놓던 것을 위아래로 놓는다. */
    static boolean isBig(Context c) {
        return c.getResources().getConfiguration().fontScale >= 1.5f;
    }

    // ---- 글자 ----

    static TextView label(Context c, CharSequence text, float sp, int color) {
        TextView view = new TextView(c);
        FdUi.text(view, sp, color);
        view.setText(text);
        view.setLineSpacing(0, 1.12f);
        view.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            view.setLineBreakWordStyle(LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        }
        return view;
    }

    /** 제목. 글자를 200%로 해도 화면을 다 차지하지 않게 1.75배에서 멈춘다. */
    static TextView title(Context c, CharSequence text, float sp) {
        TextView view = label(c, text, sp, R.color.fd_text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(view.getTextSize(), dp(c, sp * 1.75f)));
        view.setAccessibilityHeading(true);
        return view;
    }

    static TextView muted(Context c, CharSequence text) {
        return label(c, text, 13, R.color.fd_text_muted);
    }

    /** 카드 안의 작은 제목 */
    static TextView section(Context c, CharSequence text) {
        TextView view = label(c, text, 13, R.color.fd_accent);
        view.setAccessibilityHeading(true);
        view.setPadding(0, 0, 0, dp(c, 6));
        return view;
    }

    static TextView pill(Context c, Tone tone, CharSequence text) {
        TextView view = label(c, "", 12.5f, R.color.fd_text);
        view.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        view.setCompoundDrawablePadding(dp(c, 6));
        setPill(view, tone, text);
        return view;
    }

    static void setPill(TextView view, Tone tone, CharSequence text) {
        Context c = view.getContext();
        int color, background;
        switch (tone) {
            case OK: color = R.color.fd_ok; background = R.color.fd_ok_bg; break;
            case WARN: color = R.color.fd_warn; background = R.color.fd_warn_bg; break;
            case BAD: color = R.color.fd_bad; background = R.color.fd_bad_bg; break;
            case BUSY: color = R.color.fd_busy; background = R.color.fd_busy_bg; break;
            default: color = R.color.fd_text_muted; background = R.color.fd_rim; break;
        }
        if (!TextUtils.equals(view.getText(), text)) {
            view.setText(text);
        }
        view.setTextColor(c.getColor(color));
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(c, 100));
        shape.setColor(c.getColor(background));
        view.setBackground(shape);
        if (tone == Tone.PLAIN) {
            view.setCompoundDrawablesRelative(null, null, null, null);
        } else {
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(c.getColor(color));
            dot.setBounds(0, 0, dp(c, 6), dp(c, 6));
            view.setCompoundDrawablesRelative(dot, null, null, null);
        }
    }

    // ---- 상자 ----

    static LinearLayout column(Context c) {
        LinearLayout view = new LinearLayout(c);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setClipToPadding(false);
        return view;
    }

    static LinearLayout line(Context c) {
        LinearLayout view = new LinearLayout(c);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setBaselineAligned(false);
        return view;
    }

    static LinearLayout.LayoutParams lp(int width, int height, float weight) {
        return new LinearLayout.LayoutParams(width, height, weight);
    }

    static LinearLayout.LayoutParams lp(Context c, int width, int height, float topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.topMargin = dp(c, topDp);
        return params;
    }

    static LinearLayout card(Context c, float horizontalDp, float topDp, float bottomDp) {
        LinearLayout view = column(c);
        view.setBackgroundResource(R.drawable.fd_card);
        view.setPadding(dp(c, horizontalDp), dp(c, topDp), dp(c, horizontalDp), dp(c, bottomDp));
        return view;
    }

    static LinearLayout card(Context c) {
        boolean wide = DeviceShape.layout(c) == DeviceShape.TAB;
        return card(c, wide ? 26 : 18, wide ? 24 : 18, wide ? 24 : 16);
    }

    static View divider(Context c) {
        View view = new View(c);
        view.setBackgroundColor(c.getColor(R.color.fd_rim));
        return view;
    }

    static ScrollView scroll(Context c, View content) {
        ScrollView view = new ScrollView(c);
        view.setId(R.id.ff_scroll);
        view.setFillViewport(true);
        view.setClipToPadding(false);
        view.setVerticalScrollBarEnabled(true);
        view.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        view.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
        return view;
    }

    /** 바탕색 위에 위쪽 모서리의 옅은 빛 */
    static Drawable background(Context c) {
        PaintDrawable base = new PaintDrawable(c.getColor(R.color.fd_bg));
        return new LayerDrawable(new Drawable[]{base, glow(0f, 0x335B7CFA), glow(1f, 0x24A78BFA)});
    }

    private static Drawable glow(float at, int color) {
        ShapeDrawable shape = new ShapeDrawable(new RectShape());
        shape.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override
            public Shader resize(int width, int height) {
                return new RadialGradient(width * at, 0, Math.max(1, Math.max(width * .7f, height * .4f)),
                        color, color & 0xFFFFFF, Shader.TileMode.CLAMP);
            }
        });
        return shape;
    }

    // ---- 누르는 것 ----

    static <T extends View> T focusable(T view) {
        view.setFocusable(true);
        view.setForeground(view.getContext().getDrawable(R.drawable.ff_focus));
        view.setDefaultFocusHighlightEnabled(false);
        return view;
    }

    static ImageView iconButton(Context c, int icon, CharSequence name, int background, int tint, float iconDp,
                                View.OnClickListener action) {
        ImageView view = FdUi.iconButton(c, icon, name, background, tint, isBig(c) ? iconDp * 1.35f : iconDp);
        view.setAccessibilityDelegate(BUTTON);
        view.setOnClickListener(action);
        return focusable(view);
    }

    /** 그림 하나만 있는 큰 단추 */
    static ImageView button(Context c, int background, int icon, CharSequence name, View.OnClickListener action) {
        int tint = background == R.drawable.fd_btn_stop ? R.color.fd_bad
                : background == R.drawable.fd_btn_primary ? android.R.color.white : R.color.fd_text;
        ImageView view = iconButton(c, icon, name, background, tint, 26, action);
        view.setMinimumHeight(dp(c, 54));
        return view;
    }

    static final View.AccessibilityDelegate BUTTON = new View.AccessibilityDelegate() {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName("android.widget.Button");
        }
    };

    static View.AccessibilityDelegate role(String className, boolean checked) {
        return new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(className);
                info.setCheckable(true);
                info.setChecked(checked);
            }
        };
    }

    static ImageView icon(Context c, int icon, int tint, float iconDp) {
        ImageView view = new ImageView(c);
        FdUi.setIcon(view, icon, tint, isBig(c) ? iconDp * 1.4f : iconDp);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    /** 목록 줄 앞의 그림 칸 */
    static ImageView iconWell(Context c, int icon) {
        ImageView view = icon(c, icon, R.color.fd_busy, 19);
        view.setBackgroundResource(R.drawable.ff_icon_well);
        int size = dp(c, isBig(c) ? 48 : 36);
        view.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return view;
    }

    /** 그림, 이름, 설명이 있는 목록 줄. 값이나 스위치는 {@link #addValue}로 뒤에 붙인다. */
    static LinearLayout row(Context c, View lead, CharSequence name, CharSequence detail, float minDp,
                            View.OnClickListener action) {
        LinearLayout row = line(c);
        row.setMinimumHeight(dp(c, minDp));
        row.setPadding(0, dp(c, 9), 0, dp(c, 9));
        row.setBackgroundResource(R.drawable.ff_row);
        if (lead != null) {
            row.addView(lead);
        }
        LinearLayout words = column(c);
        words.addView(label(c, name, 15, R.color.fd_text));
        if (!TextUtils.isEmpty(detail)) {
            words.addView(label(c, detail, 12.5f, R.color.fd_text_muted), lp(c, WRAP, WRAP, 3));
        }
        LinearLayout.LayoutParams params = lp(0, WRAP, 1);
        params.setMarginStart(lead == null ? 0 : dp(c, 14));
        row.addView(words, params);
        row.setAccessibilityDelegate(BUTTON);
        row.setOnClickListener(action);
        return focusable(row);
    }

    /** 줄의 값. 글자가 크면 이름 아래에 놓아 서로 밀지 않게 한다. */
    static void addValue(LinearLayout row, View value) {
        Context c = row.getContext();
        if (isBig(c)) {
            LinearLayout words = (LinearLayout) row.getChildAt(row.getChildCount() - 1);
            words.addView(value, lp(c, WRAP, WRAP, 6));
        } else {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, WRAP);
            params.setMarginStart(dp(c, 14));
            if (value instanceof TextView) {
                ((TextView) value).setMaxWidth(dp(c, 150));
                ((TextView) value).setGravity(Gravity.END);
            }
            row.addView(value, params);
        }
    }

    static void setEnabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setFocusable(enabled);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof ViewGroup) {
                    for (int j = 0; j < ((ViewGroup) child).getChildCount(); j++) {
                        dim(((ViewGroup) child).getChildAt(j), enabled);
                    }
                }
                dim(child, enabled);
            }
        }
    }

    private static void dim(View view, boolean enabled) {
        if (!enabled && view instanceof TextView) {
            ((TextView) view).setTextColor(view.getContext().getColor(R.color.fd_disabled));
        }
    }

    // ---- 목록 ----

    static LinearLayout numbered(Context c, List<? extends CharSequence> items) {
        LinearLayout list = column(c);
        for (int i = 0; i < items.size(); i++) {
            LinearLayout line = new LinearLayout(c);
            line.setBaselineAligned(false);
            TextView number = label(c, String.valueOf(i + 1), 12.5f, R.color.fd_busy);
            number.setGravity(Gravity.CENTER);
            GradientDrawable box = new GradientDrawable();
            box.setCornerRadius(dp(c, 8));
            box.setColor(c.getColor(R.color.fd_busy_bg));
            number.setBackground(box);
            int size = Math.max(dp(c, 24), Math.round(number.getTextSize() * 1.9f));
            line.addView(number, new LinearLayout.LayoutParams(size, size));
            TextView text = label(c, items.get(i), 15, R.color.fd_text);
            LinearLayout.LayoutParams params = lp(0, WRAP, 1);
            params.setMarginStart(dp(c, 12));
            params.topMargin = Math.max(0, Math.round((size - text.getTextSize() * 1.35f) / 2));
            line.addView(text, params);
            list.addView(line, lp(c, MATCH, WRAP, i == 0 ? 0 : 12));
        }
        return list;
    }

    static LinearLayout bullets(Context c, List<? extends CharSequence> items) {
        LinearLayout list = column(c);
        for (CharSequence item : items) {
            LinearLayout line = new LinearLayout(c);
            line.setBaselineAligned(false);
            TextView text = label(c, item, 15, R.color.fd_text);
            View dot = new View(c);
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(c.getColor(R.color.fd_text_muted));
            dot.setBackground(shape);
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(dp(c, 5), dp(c, 5));
            at.topMargin = Math.round(text.getTextSize() * .5f);
            at.setMarginStart(dp(c, 2));
            line.addView(dot, at);
            LinearLayout.LayoutParams params = lp(0, WRAP, 1);
            params.setMarginStart(dp(c, 9));
            line.addView(text, params);
            line.setPadding(0, dp(c, 4), 0, dp(c, 4));
            list.addView(line);
        }
        return list;
    }

    /** 노란 안내 칸 */
    static LinearLayout note(Context c, CharSequence bold, CharSequence text) {
        LinearLayout note = column(c);
        note.setBackgroundResource(R.drawable.ff_note);
        note.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
        if (bold != null) {
            note.addView(label(c, bold, 13.5f, R.color.fd_warn));
        }
        TextView body = label(c, text, 13.5f, R.color.fd_text);
        body.setTextColor(0xFFF3E2B3);
        note.addView(body, lp(c, MATCH, WRAP, bold == null ? 0 : 4));
        return note;
    }

    /** 켜짐/꺼짐 글자와 스위치 그림. 누르는 일은 줄 전체가 받는다. */
    static View switchView(Context c, boolean on, boolean enabled) {
        LinearLayout box = line(c);
        box.addView(label(c, c.getString(on ? R.string.ff_on : R.string.ff_off), 13.5f,
                !enabled ? R.color.fd_disabled : on ? R.color.fd_text : R.color.fd_text_muted));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(c, 42), dp(c, 24));
        params.setMarginStart(dp(c, 9));
        box.addView(new Track(c, on, enabled), params);
        return box;
    }

    private static final class Track extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean on;

        Track(Context c, boolean on, boolean enabled) {
            super(c);
            this.on = on;
            setAlpha(enabled ? 1f : .5f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Context c = getContext();
            float w = getWidth(), h = getHeight(), line = dp(c, 1), r = h / 2;
            paint.setStyle(Paint.Style.FILL);
            if (on) {
                paint.setShader(new LinearGradient(0, 0, w, h, c.getColor(R.color.fd_primary_start),
                        c.getColor(R.color.fd_primary_end), Shader.TileMode.CLAMP));
            } else {
                paint.setColor(c.getColor(R.color.fd_well));
            }
            canvas.drawRoundRect(0, 0, w, h, r, r, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(line);
            paint.setColor(on ? 0xFF8B9CFF : c.getColor(R.color.fd_edge));
            canvas.drawRoundRect(line / 2, line / 2, w - line / 2, h - line / 2, r, r, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(on ? 0xFFFFFFFF : c.getColor(R.color.fd_text_muted));
            boolean end = on != (getLayoutDirection() == LAYOUT_DIRECTION_RTL);
            canvas.drawCircle(end ? w - r : r, r, dp(c, 8), paint);
        }
    }

    static ColorStateList tint(Context c, int color) {
        return ColorStateList.valueOf(c.getColor(color));
    }

    /**
     * 카드를 한 줄(커버)이나 두 줄(펼침, 태블릿)로 놓는다. 넓은 화면에서도 한 줄을 다 쓸 카드는 one으로 넣는다.
     */
    static final class Cards extends ViewGroup {
        private final int gap;
        private final int columns;

        Cards(Context c) {
            super(c);
            DeviceShape shape = DeviceShape.layout(c);
            gap = dp(c, shape == DeviceShape.TAB ? 16 : 12);
            columns = shape == DeviceShape.COVER || isBig(c) && shape == DeviceShape.FOLD ? 1 : 2;
        }

        Cards add(View view, boolean one) {
            addView(view, new Params(one));
            return this;
        }

        private static final class Params extends LayoutParams {
            final boolean one;
            int x, y;

            Params(boolean one) {
                super(MATCH, WRAP);
                this.one = one;
            }
        }

        private int measureRow(int first, int count, int width, int top) {
            int each = count == 1 ? width : (width - gap) / 2;
            int height = 0;
            for (int i = first; i < first + count; i++) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(each, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                height = Math.max(height, getChildAt(i).getMeasuredHeight());
            }
            for (int i = first; i < first + count; i++) {
                View child = getChildAt(i);
                if (child.getMeasuredHeight() != height) {
                    child.measure(MeasureSpec.makeMeasureSpec(each, MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
                }
                Params params = (Params) child.getLayoutParams();
                params.x = (i - first) * (each + gap);
                params.y = top;
            }
            return height;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec), y = 0;
            for (int i = 0; i < getChildCount(); ) {
                boolean pair = columns == 2 && i + 1 < getChildCount()
                        && !((Params) getChildAt(i).getLayoutParams()).one
                        && !((Params) getChildAt(i + 1).getLayoutParams()).one;
                y += (i == 0 ? 0 : gap);
                y += measureRow(i, pair ? 2 : 1, width, y);
                i += pair ? 2 : 1;
            }
            setMeasuredDimension(width, y);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                Params params = (Params) child.getLayoutParams();
                int x = getLayoutDirection() == LAYOUT_DIRECTION_RTL
                        ? getWidth() - params.x - child.getMeasuredWidth() : params.x;
                child.layout(x, params.y, x + child.getMeasuredWidth(), params.y + child.getMeasuredHeight());
            }
        }

        @Override
        public boolean shouldDelayChildPressedState() {
            return false;
        }
    }
}
