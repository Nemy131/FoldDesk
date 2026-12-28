package com.limelight.folddesk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

/**
 * 스트림 화면 위의 도구 막대. 부모를 꽉 채우지만 손잡이와 막대 밖의 터치는 뒤로 흘린다.
 * 포커스를 가져가면 키보드가 닫히므로 모든 자식은 포커스를 받지 않는다.
 */
public final class StreamToolbar extends FrameLayout {
    public enum Action {
        KEYBOARD, ESC, TAB, DEL, HANGUL, UP, DOWN, LEFT, RIGHT, COPY, PASTE, UNDO,
        ALT_TAB, TASK_VIEW, TOUCH_MODE, ZOOM_RESET, QUALITY, REFIT, DISCONNECT
    }

    public enum Modifier { CTRL, ALT, SHIFT, WIN }

    public interface Listener {
        void onAction(Action action);
        void onModifierChanged(Modifier modifier, boolean active);
    }

    private static final String PREFS_NAME = "folddesk_toolbar";
    private static final float DEFAULT_HANDLE_X = 1f;
    private static final float DEFAULT_HANDLE_Y = 0.6f;
    private static final int DANGER_TEXT_COLOR = 0xFFFF9A90;

    private final Listener listener;
    private final SharedPreferences prefs;
    private final EnumSet<Modifier> active = EnumSet.noneOf(Modifier.class);
    private final Map<Modifier, View> modifierButtons = new EnumMap<>(Modifier.class);

    private HandleView handle;
    private LinearLayout bottomArea;
    private LinearLayout panel;
    private LimitedScrollView scroll;
    private TextView previewView;
    private TextView touchModeButton;
    private TextView qualityButton;

    private boolean collapsed = true;
    private boolean trackpadMode;
    private String qualityLabel = "";
    private boolean qualityVisible = true;
    private String preview = "";
    private int keyboardInset;
    private Insets safeInsets = Insets.NONE;
    private float builtFontScale;
    private int builtDensityDpi;

    // 움직일 수 있는 범위 안에서의 위치(0~1).
    private float handleX = DEFAULT_HANDLE_X;
    private float handleY = DEFAULT_HANDLE_Y;
    private String loadedOrientation;

    public StreamToolbar(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        setClickable(false);
        setFocusable(View.NOT_FOCUSABLE);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        // 방향키 순서와 저장한 손잡이 위치가 언어에 따라 뒤집히지 않게 한다.
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        build();
    }

    // ---- 공개 상태 ----

    public boolean isActive(Modifier m) {
        return active.contains(m);
    }

    public boolean hasActiveModifiers() {
        return !active.isEmpty();
    }

    /** 켜진 조합키를 모두 끄고, 끈 것마다 알린다. */
    public void clearModifiers() {
        for (Modifier m : EnumSet.copyOf(active)) {
            setModifier(m, false);
        }
    }

    public void setTrackpadMode(boolean trackpad) {
        trackpadMode = trackpad;
        touchModeButton.setText(trackpad ? R.string.fd_tb_trackpad : R.string.fd_tb_direct);
        touchModeButton.setContentDescription(getContext().getString(
                trackpad ? R.string.fd_tb_trackpad_desc : R.string.fd_tb_direct_desc));
    }

    public void setQualityLabel(String label) {
        qualityLabel = label == null ? "" : label;
        String text = qualityLabel.isEmpty()
                ? getContext().getString(R.string.fd_tb_quality)
                : getContext().getString(R.string.fd_tb_quality_value, qualityLabel);
        qualityButton.setText(text);
        qualityButton.setContentDescription(text);
    }

    public void setQualityVisible(boolean visible) {
        qualityVisible = visible;
        qualityButton.setVisibility(visible ? VISIBLE : GONE);
    }

    /** 조합 중인 글자를 보여 준다. 비어 있으면 숨긴다. */
    public void setPreview(String held) {
        preview = held == null ? "" : held;
        previewView.setText(preview);
        previewView.setVisibility(preview.isEmpty() ? INVISIBLE : VISIBLE);
    }

    /** 키보드가 가린 높이. 막대와 손잡이를 그 위로 올린다. */
    public void setBottomInset(int px) {
        int inset = Math.max(0, px);
        if (inset != keyboardInset) {
            keyboardInset = inset;
            requestLayout();
        }
    }

    public void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
        handle.setVisibility(collapsed ? VISIBLE : GONE);
        panel.setVisibility(collapsed ? GONE : VISIBLE);
    }

    public boolean isCollapsed() {
        return collapsed;
    }

    // ---- 화면 구성 ----

    private void build() {
        Configuration config = getResources().getConfiguration();
        builtFontScale = config.fontScale;
        builtDensityDpi = config.densityDpi;

        removeAllViews();
        modifierButtons.clear();

        bottomArea = new LinearLayout(getContext());
        bottomArea.setOrientation(LinearLayout.VERTICAL);
        bottomArea.setGravity(Gravity.CENTER_HORIZONTAL);
        addView(bottomArea, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        buildPreview();
        buildPanel();

        handle = new HandleView(getContext());
        addView(handle, new LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.LEFT));

        for (Modifier m : Modifier.values()) {
            showModifier(m);
        }
        setTrackpadMode(trackpadMode);
        setQualityLabel(qualityLabel);
        setQualityVisible(qualityVisible);
        setPreview(preview);
        setCollapsed(collapsed);
    }

    private void buildPreview() {
        previewView = new TextView(getContext());
        previewView.setTextColor(Color.WHITE);
        previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        previewView.setGravity(Gravity.CENTER);
        previewView.setIncludeFontPadding(false);
        previewView.setMaxLines(1);
        previewView.setBackgroundResource(R.drawable.fd_preview_bg);
        previewView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        // 크기를 고정해 글자가 바뀔 때마다 스트림 화면 전체가 다시 배치되지 않게 한다.
        int size = Math.max(dp(56), Math.round(previewView.getTextSize() * 1.8f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.bottomMargin = dp(8);
        bottomArea.addView(previewView, lp);
    }

    private void buildPanel() {
        panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setBackgroundResource(R.drawable.fd_panel_bg);
        panel.setPadding(dp(6), dp(6), dp(6), dp(6));
        // 버튼 사이의 틈을 눌러도 PC에 클릭이 가지 않게 막대 안의 터치는 여기서 소비한다.
        panel.setClickable(true);
        panel.setFocusable(View.NOT_FOCUSABLE);

        scroll = new LimitedScrollView(getContext());
        scroll.setFocusable(View.NOT_FOCUSABLE);
        scroll.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        panel.addView(scroll, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        FlowLayout flow = new FlowLayout(getContext(), dp(4));
        scroll.addView(flow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        flow.addView(iconButton(R.drawable.fd_keyboard, R.string.fd_tb_keyboard, Action.KEYBOARD));
        flow.addView(modifierButton(Modifier.CTRL, R.string.fd_tb_ctrl));
        flow.addView(modifierButton(Modifier.ALT, R.string.fd_tb_alt));
        flow.addView(modifierButton(Modifier.SHIFT, R.string.fd_tb_shift));
        flow.addView(modifierButton(Modifier.WIN, R.string.fd_tb_win));
        flow.addView(textButton(R.string.fd_tb_hangul, R.string.fd_tb_hangul_desc, Action.HANGUL));
        flow.addView(textButton(R.string.fd_tb_esc, R.string.fd_tb_esc, Action.ESC));
        flow.addView(textButton(R.string.fd_tb_tab, R.string.fd_tb_tab, Action.TAB));
        flow.addView(textButton(R.string.fd_tb_del, R.string.fd_tb_del_desc, Action.DEL));
        flow.addView(iconButton(R.drawable.fd_arrow_left, R.string.fd_tb_left, Action.LEFT));
        flow.addView(iconButton(R.drawable.fd_arrow_down, R.string.fd_tb_down, Action.DOWN));
        flow.addView(iconButton(R.drawable.fd_arrow_up, R.string.fd_tb_up, Action.UP));
        flow.addView(iconButton(R.drawable.fd_arrow_right, R.string.fd_tb_right, Action.RIGHT));
        flow.addView(textButton(R.string.fd_tb_copy, R.string.fd_tb_copy_desc, Action.COPY));
        flow.addView(textButton(R.string.fd_tb_paste, R.string.fd_tb_paste_desc, Action.PASTE));
        flow.addView(textButton(R.string.fd_tb_undo, R.string.fd_tb_undo_desc, Action.UNDO));
        flow.addView(textButton(R.string.fd_tb_alt_tab, R.string.fd_tb_alt_tab_desc, Action.ALT_TAB));
        flow.addView(textButton(R.string.fd_tb_task_view, R.string.fd_tb_task_view, Action.TASK_VIEW));
        touchModeButton = textButton(R.string.fd_tb_direct, R.string.fd_tb_direct_desc, Action.TOUCH_MODE);
        flow.addView(touchModeButton);
        flow.addView(textButton(R.string.fd_tb_zoom_reset, R.string.fd_tb_zoom_reset_desc, Action.ZOOM_RESET));
        qualityButton = textButton(R.string.fd_tb_quality, R.string.fd_tb_quality, Action.QUALITY);
        flow.addView(qualityButton);
        flow.addView(textButton(R.string.fd_tb_refit, R.string.fd_tb_refit_desc, Action.REFIT));
        TextView disconnect = textButton(R.string.fd_tb_disconnect, R.string.fd_tb_disconnect, Action.DISCONNECT);
        disconnect.setTextColor(DANGER_TEXT_COLOR);
        flow.addView(disconnect);

        // 접기 버튼은 스크롤 밖에 두어 항상 누를 수 있게 한다.
        ImageView close = new ImageView(getContext());
        close.setImageResource(R.drawable.fd_collapse);
        close.setScaleType(ImageView.ScaleType.CENTER);
        prepareButton(close, R.string.fd_tb_collapse);
        close.setOnClickListener(v -> setCollapsed(true));
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        closeLp.leftMargin = dp(4);
        panel.addView(close, closeLp);

        bottomArea.addView(panel, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private TextView textButton(int text, int description, Action action) {
        TextView button = textKey(text, description);
        button.setOnClickListener(v -> listener.onAction(action));
        return button;
    }

    private View modifierButton(Modifier modifier, int text) {
        TextView button = textKey(text, text);
        button.setOnClickListener(v -> setModifier(modifier, !isActive(modifier)));
        modifierButtons.put(modifier, button);
        return button;
    }

    private TextView textKey(int text, int description) {
        TextView button = new TextView(getContext());
        button.setText(text);
        button.setTextColor(Color.WHITE);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setGravity(Gravity.CENTER);
        button.setMaxLines(1);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setPadding(dp(10), dp(6), dp(10), dp(6));
        prepareButton(button, description);
        return button;
    }

    private View iconButton(int icon, int description, Action action) {
        ImageView button = new ImageView(getContext());
        button.setImageResource(icon);
        button.setScaleType(ImageView.ScaleType.CENTER);
        prepareButton(button, description);
        button.setOnClickListener(v -> listener.onAction(action));
        return button;
    }

    private void prepareButton(View button, int description) {
        button.setMinimumWidth(dp(48));
        button.setMinimumHeight(dp(44));
        button.setBackgroundResource(R.drawable.fd_key_bg);
        button.setContentDescription(getContext().getString(description));
        button.setClickable(true);
        button.setFocusable(View.NOT_FOCUSABLE);
    }

    private void setModifier(Modifier modifier, boolean on) {
        boolean changed = on ? active.add(modifier) : active.remove(modifier);
        if (changed) {
            showModifier(modifier);
            listener.onModifierChanged(modifier, on);
        }
    }

    private void showModifier(Modifier modifier) {
        View button = modifierButtons.get(modifier);
        boolean on = isActive(modifier);
        button.setSelected(on);
        button.setStateDescription(getContext().getString(on ? R.string.fd_tb_on : R.string.fd_tb_off));
        // 막대를 접어도 조합키가 켜져 있음을 알 수 있게 손잡이 색도 바꾼다.
        handle.setSelected(hasActiveModifiers());
    }

    // ---- 배치 ----

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 스트림 액티비티는 글자 크기 변경에 다시 만들어지지 않으므로 여기서 크기를 새로 계산한다.
        if (newConfig.fontScale != builtFontScale || newConfig.densityDpi != builtDensityDpi) {
            build();
        }
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        Insets safe = insets.getInsets(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        if (!safe.equals(safeInsets)) {
            safeInsets = safe;
            requestLayout();
        }
        return insets;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int bottom = bottomObstruction();
        int visible = Math.max(0, MeasureSpec.getSize(heightMeasureSpec) - bottom - safeInsets.top);
        // 보통은 화면 절반까지. 키보드로 좁아졌으면 버튼 두 줄 높이는 확보한다.
        int panelLimit = Math.max(visible / 2, Math.min(visible, dp(104)));
        scroll.setMaxHeight(panelLimit - panel.getPaddingTop() - panel.getPaddingBottom());

        LayoutParams lp = (LayoutParams) bottomArea.getLayoutParams();
        lp.leftMargin = safeInsets.left;
        lp.rightMargin = safeInsets.right;
        lp.bottomMargin = bottom;
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        loadHandlePosition();
        placeHandle();
    }

    private int bottomObstruction() {
        return Math.max(keyboardInset, safeInsets.bottom);
    }

    private int handleRangeX() {
        return Math.max(0, getWidth() - safeInsets.left - safeInsets.right - handle.getLayoutParams().width);
    }

    private int handleRangeY() {
        return Math.max(0, getHeight() - safeInsets.top - bottomObstruction() - handle.getLayoutParams().height);
    }

    private void placeHandle() {
        handle.setTranslationX(safeInsets.left + handleX * handleRangeX());
        handle.setTranslationY(safeInsets.top + handleY * handleRangeY());
    }

    private void moveHandleTo(float x, float y) {
        int rangeX = handleRangeX();
        int rangeY = handleRangeY();
        handleX = rangeX == 0 ? 0 : clamp01((x - safeInsets.left) / rangeX);
        handleY = rangeY == 0 ? 0 : clamp01((y - safeInsets.top) / rangeY);
        placeHandle();
    }

    private void loadHandlePosition() {
        if (getWidth() == 0 || getHeight() == 0) {
            return;
        }
        String orientation = getWidth() > getHeight() ? "land" : "port";
        if (!orientation.equals(loadedOrientation)) {
            loadedOrientation = orientation;
            handleX = clamp01(prefs.getFloat(orientation + "_x", DEFAULT_HANDLE_X));
            handleY = clamp01(prefs.getFloat(orientation + "_y", DEFAULT_HANDLE_Y));
        }
    }

    private void saveHandlePosition() {
        if (loadedOrientation != null) {
            prefs.edit()
                    .putFloat(loadedOrientation + "_x", handleX)
                    .putFloat(loadedOrientation + "_y", handleY)
                    .apply();
        }
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    /** 끌면 옮겨지고 누르면 막대를 펼치는 손잡이. */
    @SuppressLint("AppCompatCustomView")
    private final class HandleView extends ImageView {
        private final int touchSlop;
        private float downRawX;
        private float downRawY;
        private float startX;
        private float startY;
        private boolean dragging;

        HandleView(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            setImageResource(R.drawable.fd_handle);
            setImageTintList(ColorStateList.valueOf(Color.WHITE));
            setScaleType(ScaleType.CENTER);
            setBackgroundResource(R.drawable.fd_handle_bg);
            setContentDescription(context.getString(R.string.fd_tb_expand));
            setClickable(true);
            setFocusable(View.NOT_FOCUSABLE);
            setOnClickListener(v -> setCollapsed(false));
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    startX = getTranslationX();
                    startY = getTranslationY();
                    dragging = false;
                    setPressed(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                        dragging = true;
                    }
                    if (dragging) {
                        moveHandleTo(startX + dx, startY + dy);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    setPressed(false);
                    if (dragging) {
                        saveHandlePosition();
                    } else {
                        performClick();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    setPressed(false);
                    if (dragging) {
                        saveHandlePosition();
                    }
                    return true;
                default:
                    return true;
            }
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }

    /** 정한 높이를 넘으면 안쪽이 스크롤되는 뷰. */
    private static final class LimitedScrollView extends ScrollView {
        private int maxHeight = Integer.MAX_VALUE;

        LimitedScrollView(Context context) {
            super(context);
        }

        /** 부모가 이 뷰를 재기 직전에 부른다. */
        void setMaxHeight(int px) {
            int limit = Math.max(0, px);
            if (limit != maxHeight) {
                maxHeight = limit;
                // 측정 중의 requestLayout은 부모로 올라가지 않아도 되며, 캐시된 측정값만 버리면 된다.
                forceLayout();
                ((View) getParent()).forceLayout();
                ((View) getParent().getParent()).forceLayout();
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int limit = maxHeight;
            if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                limit = Math.min(limit, MeasureSpec.getSize(heightMeasureSpec));
            }
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
        }
    }

    /** 폭이 모자라면 다음 줄로 감고, 남는 폭은 그 줄의 버튼에 고르게 나눈다. */
    private static final class FlowLayout extends ViewGroup {
        private final int gap;

        FlowLayout(Context context, int gap) {
            super(context);
            this.gap = gap;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int childWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
            int childHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            for (int i = 0; i < getChildCount(); i++) {
                getChildAt(i).measure(childWidth, childHeight);
            }

            int y = 0;
            for (int start = 0; start < getChildCount(); ) {
                int end = rowEnd(start, width);
                int rowHeight = rowHeight(start, end);
                boolean lastRow = end == getChildCount();
                int extra = lastRow ? 0 : (width - rowWidth(start, end)) / (end - start);
                for (int i = start; i < end; i++) {
                    View child = getChildAt(i);
                    child.measure(
                            MeasureSpec.makeMeasureSpec(child.getMeasuredWidth() + extra, MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(rowHeight, MeasureSpec.EXACTLY));
                }
                y += rowHeight + (lastRow ? 0 : gap);
                start = end;
            }
            setMeasuredDimension(width, y);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l;
            int y = 0;
            for (int start = 0; start < getChildCount(); ) {
                int end = rowEnd(start, width);
                int x = 0;
                for (int i = start; i < end; i++) {
                    View child = getChildAt(i);
                    child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
                    x += child.getMeasuredWidth() + gap;
                }
                y += rowHeight(start, end) + gap;
                start = end;
            }
        }

        /** start에서 시작하는 줄의 끝(포함하지 않음). 한 줄에 적어도 하나는 넣는다. */
        private int rowEnd(int start, int width) {
            int used = getChildAt(start).getMeasuredWidth();
            int end = start + 1;
            while (end < getChildCount()) {
                used += gap + getChildAt(end).getMeasuredWidth();
                if (used > width) {
                    break;
                }
                end++;
            }
            return end;
        }

        private int rowWidth(int start, int end) {
            int total = gap * (end - start - 1);
            for (int i = start; i < end; i++) {
                total += getChildAt(i).getMeasuredWidth();
            }
            return total;
        }

        private int rowHeight(int start, int end) {
            int height = 0;
            for (int i = start; i < end; i++) {
                height = Math.max(height, getChildAt(i).getMeasuredHeight());
            }
            return height;
        }

        @Override
        public boolean shouldDelayChildPressedState() {
            return true;
        }
    }
}
