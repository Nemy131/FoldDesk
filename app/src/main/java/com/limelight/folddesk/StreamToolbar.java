package com.limelight.folddesk;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.text.TextUtils;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/**
 * 원격 화면 옆의 도구. 창을 꽉 채우지만 도구가 놓이지 않은 자리의 터치는 뒤로 흘린다. 자리는
 * {@link ToolLayout}이 정하고, 영상이 놓일 자리는 {@link Listener#onVideoLayout}으로 알린다.
 * 포커스를 가져가면 키보드가 닫히므로 모든 자식은 포커스를 받지 않는다.
 */
public final class StreamToolbar extends FrameLayout {
    public enum Action {
        KEYBOARD, ESC, TAB, DEL, HANGUL, UP, DOWN, LEFT, RIGHT, COPY, PASTE, UNDO,
        ALT_TAB, TASK_VIEW, TOUCH_MODE, ZOOM_RESET, QUALITY, REFIT, DISCONNECT
    }

    public enum Modifier { CTRL, ALT, SHIFT, WIN }

    public enum Quality { AUTO, HIGH, SAVER }

    public enum Link { BUSY, WEAK, OK }

    public interface Listener {
        void onAction(Action action);

        void onModifierChanged(Modifier modifier, boolean active);

        /** 길게 눌러 되풀이하던 키를 뗐다. 그동안의 누름은 onAction으로 온다. */
        void onRepeat(boolean active);

        /**
         * 영상 틀의 자리(px)가 정해졌다.
         *
         * @param bottomInset 틀 안에서 키보드나 도구가 가린 아래쪽 높이
         * @param leftInset   틀 안에서 띠가 가린 왼쪽 폭. 글을 쓰는 동안에만 0이 아니다
         */
        void onVideoLayout(Rect frame, int bottomInset, int leftInset);

        void onPadTouch(MotionEvent event);

        void onPadButton(boolean right, boolean down, boolean canceled);

        void onHideKeyboard();
    }

    private enum Sheet { PLACE, DISCONNECT, UNSENT }

    private static final String PREFS_NAME = "folddesk_toolbar";
    private static final String PREF_HINT_SHOWN = "hint_shown";
    private static final float OVERDRAG = 0.2f;
    private static final int ANIMATION_MS = 200;
    private static final long NOTICE_MIN_MS = 4000;
    private static final long NOTICE_CHAR_MS = 110;
    private static final Interpolator EASE = new PathInterpolator(0.2f, 0.8f, 0.3f, 1f);

    private final Listener listener;
    private final SharedPreferences prefs;
    private final EnumSet<Modifier> active = EnumSet.noneOf(Modifier.class);

    // 화면을 이루는 뷰. 글자 크기나 화면 밀도가 바뀔 때만 다시 만든다.
    private final Map<ToolLayout.Key, SlotView> slots = new EnumMap<>(ToolLayout.Key.class);
    private ToolPaint paint;
    private ToolsLayer tools;
    private HandleView handle;
    private StatusView status;
    private TextView pad;
    private ScrollView scroll;
    private BoxLayer scrollContent;
    private TextView notice;
    private FrameLayout sheet;
    private ScrollView sheetCard;
    private Sheet sheetKind;
    private float density;
    private float builtFontScale;
    private int builtDensityDpi;
    private boolean padTouched;

    private ToolLayout layout;
    /** 배치하는 중인가, 그동안 다시 배치할 일이 생겼는가. */
    private boolean arranging, arrangeAgain;
    private boolean open;
    private boolean front = true;
    private float offset;
    private boolean dragged;
    private String device = "";
    private ToolLayout.Shape shape;

    private boolean trackpadMode;
    private Quality quality = Quality.AUTO;
    private boolean qualityFixed;
    private String preview = "";
    private Link link = Link.BUSY;
    private float zoom = 1f;

    private String nowMode = "swap";
    private boolean selected;
    private boolean copied;
    private NowSlotRule.Tool nowTool;
    private long nowChangedAt;

    private Insets safeInsets = Insets.NONE;
    private int keyboardInset;

    private float dragFromBottom;
    private float dragFromOffset;
    private boolean dragging;
    private float overdrag;
    private ValueAnimator settle;

    private final Runnable hideNotice = () -> notice.setVisibility(GONE);
    private final Runnable notifyVideo = this::notifyVideoLayout;

    public StreamToolbar(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        setClickable(false);
        setFocusable(NOT_FOCUSABLE);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        // 방향키 순서와 도구를 놓는 쪽이 언어에 따라 뒤집히지 않게 한다.
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        build();
        reloadSettings();
    }

    // ---- 공개 상태 ----

    public boolean isActive(Modifier m) {
        return active.contains(m);
    }

    public boolean hasActiveModifiers() {
        return !active.isEmpty();
    }

    public EnumSet<Modifier> getActiveModifiers() {
        return EnumSet.copyOf(active);
    }

    /** 켜진 조합키를 모두 끄고, 끈 것마다 알린다. */
    public void clearModifiers() {
        for (Modifier m : EnumSet.copyOf(active)) {
            setModifier(m, false);
        }
    }

    /** 알리지 않고 표시만 켠다. 화면을 다시 만든 뒤에 쓴다. */
    public void restoreModifiers(Collection<Modifier> modifiers) {
        active.addAll(modifiers);
        relayout();
    }

    public void setTrackpadMode(boolean trackpad) {
        trackpadMode = trackpad;
        refresh();
    }

    public void setQuality(Quality quality) {
        this.quality = quality;
        refresh();
    }

    /** 해상도를 직접 정했으면 화질도 설정의 전송률을 따르므로 여기서 바꾸지 않는다. */
    public void setQualityFixed(boolean fixed) {
        qualityFixed = fixed;
        refresh();
    }

    /** 조합 중인 글자를 키보드 칸에 보여 준다. 비어 있으면 그림으로 돌아간다. */
    public void setPreview(String held) {
        String value = held == null ? "" : held;
        if (!preview.equals(value)) {
            preview = value;
            refresh();
        }
    }

    public void setLink(Link link) {
        if (this.link != link) {
            this.link = link;
            refresh();
        }
    }

    public void setZoom(float scale) {
        float rounded = Math.round(scale * 10f) / 10f;
        if (rounded != zoom) {
            zoom = rounded;
            refresh();
        }
    }

    /** 키보드 옆 칸을 고르는 신호. */
    public void setSelectionSignal(boolean selected) {
        if (this.selected != selected || (selected && copied)) {
            this.selected = selected;
            if (selected) {
                copied = false;
            }
            refresh();
        }
    }

    public ToolLayout.Shape getShape() {
        return shape;
    }

    public ToolLayout getToolLayout() {
        return layout;
    }

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        if (this.open != open) {
            this.open = open;
            front = true;
            relayout();
        }
    }

    /** 카메라 구멍, 시스템 막대, 홈 동작이 가린 폭(px). */
    public Insets getSafeInsets() {
        return safeInsets;
    }

    /** 창의 이 자리(px)에 닿은 손가락이 도구 몫인가. 판이 떠 있으면 어디든 도구 몫이다. */
    public boolean covers(float x, float y) {
        return getVisibility() == VISIBLE
                && (sheet != null || (layout != null && layout.covers(x / density, y / density)));
    }

    /** 영상에 닿은 손가락은 여기도 거쳐 간다. 그 손가락 때문에 누르고 있던 칸이 취소되지 않게 바로 흘린다. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        return (event.getActionMasked() != MotionEvent.ACTION_DOWN || covers(event.getX(), event.getY()))
                && super.dispatchTouchEvent(event);
    }

    /** 도구 자리와 키보드 옆 칸 설정을 다시 읽는다. */
    public void reloadSettings() {
        nowMode = PreferenceManager.getDefaultSharedPreferences(getContext())
                .getString(NowSlotRule.PREF_KEY, "swap");
        loadOffset();
        relayout();
    }

    /** 뒤로 가기로 닫을 것(판이나 펼친 도구)이 있는가. */
    public boolean canGoBack() {
        return sheet != null || (open && shape != ToolLayout.Shape.FOLD);
    }

    /** @return 닫은 것이 있는가 */
    public boolean goBack() {
        if (sheet != null) {
            closeSheet();
            return true;
        }
        if (canGoBack()) {
            setOpen(false);
            return true;
        }
        return false;
    }

    /** 아직 보여 준 적이 없으면 단추 이름을 보는 법을 알린다. */
    public void showHintOnce() {
        if (!prefs.getBoolean(PREF_HINT_SHOWN, false)) {
            prefs.edit().putBoolean(PREF_HINT_SHOWN, true).apply();
            showNotice(getContext().getString(R.string.fd_st_hint));
        }
    }

    public void showNotice(CharSequence text) {
        notice.removeCallbacks(hideNotice);
        boolean wasShown = notice.getVisibility() == VISIBLE;
        notice.setText(text);
        placeNotice();
        notice.setVisibility(VISIBLE);
        if (!wasShown) {
            notice.setAlpha(0f);
            notice.setTranslationY(-8f * density);
            notice.animate().alpha(1f).translationY(0f).setDuration(ANIMATION_MS).setInterpolator(EASE);
        }
        notice.postDelayed(hideNotice, Math.max(NOTICE_MIN_MS, text.length() * NOTICE_CHAR_MS));
    }

    // ---- 화면 구성 ----

    @SuppressLint("ClickableViewAccessibility")
    private void build() {
        Configuration config = getResources().getConfiguration();
        builtFontScale = config.fontScale;
        builtDensityDpi = config.densityDpi;
        density = getResources().getDisplayMetrics().density;
        Context context = getContext();

        removeAllViews();
        slots.clear();
        sheet = null;
        paint = new ToolPaint(context);

        tools = new ToolsLayer(context);
        addView(tools, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        handle = new HandleView(context, paint, new HandleView.Listener() {
            @Override
            public void onToggle() {
                setOpen(!open);
            }

            @Override
            public void onPlace() {
                showPlaceSheet();
            }

            @Override
            public void onDragStart() {
                startDrag();
            }

            @Override
            public void onDrag(float dy) {
                drag(dy / density);
            }

            @Override
            public void onDragEnd(boolean canceled) {
                endDrag(canceled);
            }
        });
        status = new StatusView(context, paint);

        pad = new TextView(context);
        FdUi.text(pad, 12.5f, R.color.fd_text_muted);
        pad.setGravity(Gravity.CENTER);
        pad.setPadding(dp(16), dp(12), dp(16), dp(12));
        pad.setBackgroundResource(R.drawable.fd_well_bg);
        Drawable icon = context.getDrawable(R.drawable.fdi_pad).mutate();
        icon.setTint(context.getColor(R.color.fd_accent));
        icon.setBounds(0, 0, dp(34), dp(34));
        // 그림과 글이 한 덩어리로 가운데에 오도록 그림도 글 안에 넣는다.
        SpannableStringBuilder hint = new SpannableStringBuilder("\uFFFC\n")
                .append(context.getString(R.string.fd_st_pad_hint));
        hint.setSpan(new ImageSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        pad.setText(hint);
        pad.setContentDescription(context.getString(R.string.fd_st_pad));
        pad.setFocusable(NOT_FOCUSABLE);
        pad.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.requestUnbufferedDispatch(event);
                padTouched = true;
            }
            if (padTouched) {
                padTouched = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
                listener.onPadTouch(event);
            }
            return true;
        });

        scroll = new ScrollView(context);
        scroll.setFocusable(NOT_FOCUSABLE);
        scroll.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        scroll.setScrollbarFadingEnabled(false);
        scrollContent = new BoxLayer(context);
        scroll.addView(scrollContent, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        notice = new TextView(context);
        FdUi.text(notice, 14f, R.color.fd_text);
        notice.setGravity(Gravity.CENTER);
        notice.setBackgroundResource(R.drawable.fd_notice);
        notice.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        notice.setVisibility(GONE);
        addView(notice, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
    }

    private SlotView slot(ToolLayout.Key key) {
        SlotView view = slots.get(key);
        if (view == null) {
            view = new SlotView(getContext(), key, paint);
            slots.put(key, view);
            connect(view);
        }
        return view;
    }

    private void connect(SlotView view) {
        ToolLayout.Key key = view.key;
        switch (key) {
            case LEFT_CLICK:
            case RIGHT_CLICK:
                boolean right = key == ToolLayout.Key.RIGHT_CLICK;
                view.setHold(new SlotView.Hold() {
                    @Override
                    public void down() {
                        listener.onPadButton(right, true, false);
                    }

                    @Override
                    public void up(boolean canceled) {
                        listener.onPadButton(right, false, canceled);
                    }
                });
                return;
            case FLIP:
                view.setOnClickListener(v -> {
                    front = !front;
                    relayout();
                });
                return;
            case PLACE:
                view.setOnClickListener(v -> showPlaceSheet());
                return;
            case OFF:
                view.setOnClickListener(v -> showDisconnectSheet());
                return;
            case NOW:
                view.setOnClickListener(v -> {
                    if (SystemClock.uptimeMillis() - nowChangedAt >= NowSlotRule.SETTLE_MS) {
                        act(nowAction());
                    }
                });
                return;
            default:
                break;
        }
        Modifier modifier = modifierOf(key);
        if (modifier != null) {
            view.setOnClickListener(v -> setModifier(modifier, !isActive(modifier)));
            return;
        }
        Action action = actionOf(key);
        view.setOnClickListener(v -> act(action));
        if (isRepeating(key)) {
            view.setRepeat(new SlotView.Repeat() {
                @Override
                public void tick() {
                    listener.onRepeat(true);
                    act(action);
                }

                @Override
                public void end() {
                    listener.onRepeat(false);
                }
            });
        }
    }

    private void act(Action action) {
        if (action == Action.COPY) {
            copied = true;
            selected = false;
        } else if (action == Action.PASTE) {
            copied = false;
        } else if (action == Action.ALT_TAB) {
            selected = false;
        }
        listener.onAction(action);
        refresh();
    }

    private static boolean isRepeating(ToolLayout.Key key) {
        switch (key) {
            case LEFT:
            case RIGHT:
            case UP:
            case DOWN:
            case DEL:
                return true;
            default:
                return false;
        }
    }

    private static Modifier modifierOf(ToolLayout.Key key) {
        switch (key) {
            case CTRL: return Modifier.CTRL;
            case ALT: return Modifier.ALT;
            case SHIFT: return Modifier.SHIFT;
            case WIN: return Modifier.WIN;
            default: return null;
        }
    }

    private static Action actionOf(ToolLayout.Key key) {
        switch (key) {
            case KEYBOARD: return Action.KEYBOARD;
            case UNDO: return Action.UNDO;
            case COPY: return Action.COPY;
            case PASTE: return Action.PASTE;
            case TASK: return Action.TASK_VIEW;
            case ESC: return Action.ESC;
            case TAB: return Action.TAB;
            case DEL: return Action.DEL;
            case HANGUL: return Action.HANGUL;
            case LEFT: return Action.LEFT;
            case RIGHT: return Action.RIGHT;
            case UP: return Action.UP;
            case DOWN: return Action.DOWN;
            case TOUCH: return Action.TOUCH_MODE;
            case ZOOM: return Action.ZOOM_RESET;
            case QUALITY: return Action.QUALITY;
            case REFIT: return Action.REFIT;
            default: throw new IllegalArgumentException(key.name());
        }
    }

    private Action nowAction() {
        switch (nowTool) {
            case UNDO: return Action.UNDO;
            case COPY: return Action.COPY;
            case PASTE: return Action.PASTE;
            case ZOOM: return Action.ZOOM_RESET;
            case TASK: return Action.TASK_VIEW;
            default: return Action.ALT_TAB;
        }
    }

    private void setModifier(Modifier modifier, boolean on) {
        boolean changed = on ? active.add(modifier) : active.remove(modifier);
        if (changed) {
            // 큰 글자에서는 켜진 개수에 따라 손잡이 높이가 달라진다.
            relayout();
            listener.onModifierChanged(modifier, on);
        }
    }

    // ---- 모습 ----

    /** 자리는 그대로 두고 그림, 색, 이름만 맞춘다. */
    private void refresh() {
        if (layout == null) {
            return;
        }
        updateNowTool();
        for (ToolLayout.Cell cell : layout.cells) {
            if (cell.key != ToolLayout.Key.HANDLE) {
                show(slot(cell.key), cell.box);
            }
        }
        for (ToolLayout.Cell cell : layout.scrollCells) {
            show(slot(cell.key), cell.box);
        }
        showHandle();
        showStatus();
    }

    private void updateNowTool() {
        NowSlotRule.Tool tool = NowSlotRule.choose(nowMode, shape, open || shape == ToolLayout.Shape.FOLD,
                selected, copied, zoom > 1f, layout.keyboardShown);
        if (tool != nowTool) {
            if (nowTool != null) {
                nowChangedAt = SystemClock.uptimeMillis();
                SlotView view = slots.get(ToolLayout.Key.NOW);
                if (view != null) {
                    appear(view, 0.92f, 0.3f);
                }
            }
            nowTool = tool;
        }
    }

    private int bars() {
        return link == Link.OK ? 3 : link == Link.WEAK ? 1 : 0;
    }

    private String linkText() {
        return string(link == Link.OK ? R.string.fd_st_connected
                : link == Link.WEAK ? R.string.fd_st_weak : R.string.fd_st_busy);
    }

    private int touchIcon() {
        return trackpadMode ? R.drawable.fdi_pad : R.drawable.fdi_tap;
    }

    private String touchText() {
        return string(trackpadMode ? R.string.fd_mode_trackpad : R.string.fd_mode_touch);
    }

    private int qualityIcon() {
        return quality == Quality.HIGH ? R.drawable.fdi_gem
                : quality == Quality.SAVER ? R.drawable.fdi_leaf : R.drawable.fdi_gauge;
    }

    private String qualityText() {
        return qualityFixed ? string(R.string.fd_st_quality_fixed)
                : string(R.string.fd_tb_quality_value, string(quality == Quality.HIGH ? R.string.fd_quality_high
                : quality == Quality.SAVER ? R.string.fd_quality_saver : R.string.fd_quality_auto));
    }

    private void show(SlotView view, ToolLayout.Box box) {
        boolean big = layout.big;
        float size = big ? 34f : box.h < 62f ? 24f : 30f;
        float arrow = big ? 32f : 22f;
        int accent = paint.color(R.color.fd_accent);
        int text = paint.color(R.color.fd_text);
        Modifier modifier = modifierOf(view.key);
        if (modifier != null) {
            boolean on = isActive(modifier);
            view.style(on ? R.drawable.fd_slot_on : R.drawable.fd_slot);
            view.setLit(on);
            view.setSelected(on);
            view.setStateDescription(string(on ? R.string.fd_tb_on : R.string.fd_tb_off));
        }
        switch (view.key) {
            case NOW: {
                boolean auto = NowSlotRule.AUTO.equals(nowMode) && !open && shape != ToolLayout.Shape.FOLD;
                view.style(auto ? R.drawable.fd_slot_now : R.drawable.fd_slot);
                switch (nowTool) {
                    case UNDO:
                        icon(view, R.drawable.fdi_undo, size, accent, R.string.fd_tb_undo_desc, R.string.fd_tb_undo);
                        break;
                    case COPY:
                        icon(view, R.drawable.fdi_copy, size, accent, R.string.fd_tb_copy_desc, R.string.fd_tb_copy);
                        break;
                    case PASTE:
                        icon(view, R.drawable.fdi_paste, size, accent, R.string.fd_tb_paste_desc, R.string.fd_tb_paste);
                        break;
                    case ZOOM:
                        icon(view, R.drawable.fdi_zoom, size, accent, R.string.fd_st_zoom, R.string.fd_st_zoom);
                        break;
                    case TASK:
                        icon(view, R.drawable.fdi_task, size, accent, R.string.fd_tb_task_view, R.string.fd_tb_task_view);
                        break;
                    default:
                        icon(view, R.drawable.fdi_swap, size, accent, R.string.fd_tb_alt_tab_desc, R.string.fd_tb_alt_tab_desc);
                        break;
                }
                break;
            }
            case KEYBOARD: {
                String name = string(layout.keyboardShown ? R.string.fd_st_kb_close : R.string.fd_st_kb_open);
                if (preview.isEmpty()) {
                    view.showIcon(layout.keyboardShown ? R.drawable.fdi_kbdx : R.drawable.fdi_kbd,
                            big ? 34f : 26f, accent);
                    view.name(foldBand() && big ? name + ", " + linkText() : name, name);
                } else {
                    view.showComposing(preview, big ? 36f : 28f);
                    view.name(string(R.string.fd_st_composing, name, preview), name);
                }
                view.setBars(foldBand() && big ? bars() : -1, true);
                break;
            }
            case FLIP:
                view.style(R.drawable.fd_slot_flip);
                view.showIcon(front ? R.drawable.fdi_dots : R.drawable.fdi_key, size, paint.color(R.color.fd_busy));
                view.name(string(front ? R.string.fd_st_more_desc : R.string.fd_st_keys),
                        string(front ? R.string.fd_st_more : R.string.fd_st_keys));
                break;
            case UNDO:
                icon(view, R.drawable.fdi_undo, size, accent, R.string.fd_tb_undo_desc, R.string.fd_tb_undo);
                break;
            case COPY:
                icon(view, R.drawable.fdi_copy, size, accent, R.string.fd_tb_copy_desc, R.string.fd_tb_copy);
                break;
            case PASTE:
                icon(view, R.drawable.fdi_paste, size, accent, R.string.fd_tb_paste_desc, R.string.fd_tb_paste);
                break;
            case TAB:
                icon(view, R.drawable.fdi_tab, size, accent, R.string.fd_tb_tab, R.string.fd_tb_tab);
                break;
            case HANGUL:
                icon(view, R.drawable.fdi_lang, size, accent, R.string.fd_tb_hangul_desc, R.string.fd_tb_hangul);
                break;
            case DEL:
                icon(view, R.drawable.fdi_del, size, accent, R.string.fd_tb_del_desc, 0);
                break;
            case LEFT:
                icon(view, R.drawable.fdi_left, arrow, text, R.string.fd_tb_left, 0);
                break;
            case RIGHT:
                icon(view, R.drawable.fdi_right, arrow, text, R.string.fd_tb_right, 0);
                break;
            case UP:
                icon(view, R.drawable.fdi_up, arrow, text, R.string.fd_tb_up, 0);
                break;
            case DOWN:
                icon(view, R.drawable.fdi_down, arrow, text, R.string.fd_tb_down, 0);
                break;
            case SHIFT:
                icon(view, R.drawable.fdi_shift, size, view.isSelected() ? Color.WHITE : accent,
                        R.string.fd_tb_shift, R.string.fd_tb_shift);
                break;
            case WIN:
                icon(view, R.drawable.fdi_win, size, view.isSelected() ? Color.WHITE : accent,
                        R.string.fd_tb_win, R.string.fd_tb_win);
                break;
            case CTRL:
                cap(view, R.string.fd_tb_ctrl);
                break;
            case ALT:
                cap(view, R.string.fd_tb_alt);
                break;
            case ESC:
                cap(view, R.string.fd_tb_esc);
                break;
            case TASK:
                view.style(R.drawable.fd_slot_view);
                icon(view, R.drawable.fdi_task, size, ToolPaint.VIEW_ICON, R.string.fd_tb_task_view, R.string.fd_tb_task_view);
                break;
            case PLACE:
                view.style(R.drawable.fd_slot_view);
                icon(view, R.drawable.fdi_move, size, ToolPaint.VIEW_ICON, R.string.fd_st_place, R.string.fd_st_place);
                break;
            case REFIT:
                view.style(R.drawable.fd_slot_view);
                icon(view, R.drawable.fdi_fit, size, ToolPaint.VIEW_ICON, R.string.fd_tb_refit_desc, R.string.fd_st_refit);
                break;
            case TOUCH: {
                view.style(R.drawable.fd_slot_view);
                view.showIcon(touchIcon(), size, ToolPaint.VIEW_ICON);
                String name = string(R.string.fd_st_touch, touchText());
                view.name(name, name);
                break;
            }
            case QUALITY:
                view.style(R.drawable.fd_slot_view);
                view.showIcon(qualityIcon(), size,
                        qualityFixed ? paint.color(R.color.fd_slot_disabled) : ToolPaint.VIEW_ICON);
                view.name(qualityText(), qualityText());
                break;
            case ZOOM: {
                boolean zoomed = zoom > 1f;
                view.style(R.drawable.fd_slot_view);
                view.showIcon(R.drawable.fdi_zoom, size,
                        zoomed ? ToolPaint.VIEW_ICON : paint.color(R.color.fd_slot_disabled));
                view.name(zoomed ? string(R.string.fd_st_zoom_now, zoom) : string(R.string.fd_st_zoom_none),
                        string(R.string.fd_st_zoom));
                break;
            }
            case OFF: {
                boolean showLink = foldBand() && !big;
                view.style(R.drawable.fd_slot_stop);
                view.showIcon(R.drawable.fdi_exit, 24f == size || showLink ? 24f : size, paint.color(R.color.fd_bad));
                view.setBars(showLink ? bars() : -1, false);
                String name = string(R.string.fd_tb_disconnect);
                view.name(showLink ? name + ", " + linkText() : name, name);
                break;
            }
            case LEFT_CLICK:
                icon(view, R.drawable.fdi_mouse_left, size, accent, R.string.fd_st_left_click, 0);
                break;
            case RIGHT_CLICK:
                icon(view, R.drawable.fdi_mouse_right, size, accent, R.string.fd_st_right_click, 0);
                break;
            default:
                break;
        }
    }

    /** 펼친 폴드에서 키보드 위 한 띠로 모인 상태. */
    private boolean foldBand() {
        return shape == ToolLayout.Shape.FOLD && layout.keyboardShown;
    }

    private void icon(SlotView view, int icon, float size, int color, int description, int tooltip) {
        view.showIcon(icon, size, color);
        view.name(string(description), tooltip == 0 ? null : string(tooltip));
    }

    private void cap(SlotView view, int text) {
        float size = layout.big ? 23f : shape != ToolLayout.Shape.FOLD ? 14f : layout.keyboardShown ? 15f : 17f;
        view.showText(string(text), size, view.isSelected() ? Color.WHITE : paint.color(R.color.fd_text));
        view.name(string(text), null);
    }

    private List<String> modifierNames() {
        List<String> names = new ArrayList<>();
        for (Modifier m : active) {
            names.add(string(m == Modifier.CTRL ? R.string.fd_tb_ctrl : m == Modifier.ALT ? R.string.fd_tb_alt
                    : m == Modifier.SHIFT ? R.string.fd_tb_shift : R.string.fd_tb_win));
        }
        return names;
    }

    private void showHandle() {
        List<String> names = modifierNames();
        handle.show(open != layout.right, layout.right, layout.big, bars(), touchIcon(), qualityIcon(), names);
        String description = string(R.string.fd_st_handle_desc,
                string(open ? R.string.fd_st_close : R.string.fd_st_open), linkText(), qualityText(), touchText());
        if (!names.isEmpty()) {
            description += ", " + string(R.string.fd_st_mods_on, TextUtils.join(", ", names));
        }
        if (!description.contentEquals(handle.getContentDescription() == null ? "" : handle.getContentDescription())) {
            handle.setContentDescription(description);
        }
    }

    private void showStatus() {
        List<String> names = modifierNames();
        String extra = !names.isEmpty() ? string(R.string.fd_st_mods_on, TextUtils.join("+", names))
                : zoom > 1f ? string(R.string.fd_st_zoomed, zoom) : "";
        status.show(layout.statusRow, layout.big, builtFontScale, linkText(),
                paint.color(link == Link.OK ? R.color.fd_ok : link == Link.WEAK ? R.color.fd_warn : R.color.fd_busy),
                paint.color(link == Link.OK ? R.color.fd_ok_bg : link == Link.WEAK ? R.color.fd_warn_bg : R.color.fd_busy_bg),
                touchIcon(), qualityIcon(), extra);
    }

    private String string(int res, Object... args) {
        return args.length == 0 ? getContext().getString(res) : getContext().getString(res, args);
    }

    private void appear(View view, float scale, float alpha) {
        view.setAlpha(alpha);
        view.setScaleX(scale);
        view.setScaleY(scale);
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(ANIMATION_MS).setInterpolator(EASE);
    }

    // ---- 배치 ----

    private void relayout() {
        relayout(getWidth(), getHeight(), true);
    }

    private void relayout(int width, int height, boolean notify) {
        if (width <= 0 || height <= 0) {
            return;
        }
        if (arranging) {
            arrangeAgain = true;
            return;
        }
        arranging = true;
        try {
            do {
                arrangeAgain = false;
                arrange(width, height);
            } while (arrangeAgain);
        } finally {
            arranging = false;
        }
        if (notify) {
            notifyVideoLayout();
        }
    }

    /** 누르고 있던 트랙패드를 취소로 끝낸다. 그 손가락은 다시 누를 때까지 무시한다. */
    private void cancelPad() {
        if (padTouched) {
            padTouched = false;
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
            listener.onPadTouch(cancel);
            cancel.recycle();
        }
    }

    /**
     * 누르고 있는데 사라지거나 다른 층으로 옮겨 갈 것을 취소로 끝낸다. 취소는 조합키를 풀어 배치를 다시
     * 부를 수 있으므로 뷰를 빼기 전에 모두 끝낸다.
     */
    private void cancelLeaving(ToolLayout next) {
        Map<ToolLayout.Key, ViewGroup> parents = new EnumMap<>(ToolLayout.Key.class);
        for (ToolLayout.Cell cell : next.cells) {
            parents.put(cell.key, tools);
        }
        for (ToolLayout.Cell cell : next.scrollCells) {
            parents.put(cell.key, scrollContent);
        }
        for (SlotView view : new ArrayList<>(slots.values())) {
            if (view.isTouched() && view.getParent() != parents.get(view.key)) {
                view.cancelTouch();
            }
        }
        if (next.pad == null) {
            cancelPad();
        }
    }

    private void arrange(int width, int height) {
        ToolLayout.Shape newShape = ToolLayout.shapeOf(width / density, height / density);
        if (newShape != shape) {
            // 끌던 위치는 이전 모양의 것이므로 새 모양의 위치를 읽기 전에 끝낸다.
            handle.cancelTouch();
            shape = newShape;
            open = false;
            front = true;
            loadOffset();
            if (isPlaceSheetShown()) {
                closeSheet();
            }
        }

        ToolLayout.Input in = new ToolLayout.Input();
        in.width = width / density;
        in.height = height / density;
        in.safeLeft = safeInsets.left / density;
        in.safeTop = safeInsets.top / density;
        in.safeRight = safeInsets.right / density;
        in.safeBottom = safeInsets.bottom / density;
        in.keyboard = keyboardInset / density;
        in.right = isRight();
        in.offset = offset;
        in.fontScale = builtFontScale;
        in.modifiers = active.size();
        in.open = open;
        in.front = front;
        ToolLayout next = ToolLayout.compute(in);
        cancelLeaving(next);
        if (arrangeAgain) {
            return;
        }
        boolean first = layout == null;
        layout = next;

        List<View> kept = new ArrayList<>();
        kept.add(tools.ground);
        tools.place(tools.ground, new Rect(0, 0, width, height));
        for (ToolLayout.Cell cell : layout.cells) {
            View view = cell.key == ToolLayout.Key.HANDLE ? handle : slot(cell.key);
            kept.add(view);
            if (tools.place(view, px(cell.box)) && !first) {
                appear(view, 0.95f, 0f);
            }
        }
        List<View> scrolled = new ArrayList<>();
        for (ToolLayout.Cell cell : layout.scrollCells) {
            View view = slot(cell.key);
            scrolled.add(view);
            scrollContent.place(view, px(cell.box));
        }
        scrollContent.setContentHeight(Math.round(layout.scrollContentHeight * density));
        scrollContent.retain(scrolled);
        if (layout.scroll != null) {
            kept.add(scroll);
            if (tools.place(scroll, px(layout.scroll))) {
                scroll.scrollTo(0, 0);
            }
        }
        if (layout.pad != null) {
            kept.add(pad);
            Rect box = px(layout.pad);
            box.inset(dp(3), dp(3));
            tools.place(pad, box);
        }
        if (layout.status != null) {
            kept.add(status);
            tools.place(status, px(layout.status));
        }
        tools.retain(kept);
        handle.setExcludeGestures(layout.strip != null);
        refresh();
        applyOverdrag();
        tools.invalidate();
        placeNotice();
        if (sheet != null) {
            sheet.requestLayout();
        }
    }

    /** 확대하지 않은 영상(px)의 윗변을 영상 틀에서 잰 자리. */
    public int getVideoTop(int videoWidth, int videoHeight) {
        return layout == null ? 0 : Math.round(layout.videoTop(videoWidth / density, videoHeight / density) * density);
    }

    private void notifyVideoLayout() {
        if (layout == null || dragging) {
            return; // 끄는 동안에는 띠만 따라 움직이고 영상은 놓을 때 한 번 맞춘다.
        }
        boolean typingBehindStrip = layout.keyboardShown && layout.strip != null && !layout.right;
        listener.onVideoLayout(px(layout.view), Math.round(layout.bottomInset * density),
                typingBehindStrip ? Math.round(layout.strip.right() * density) : 0);
    }

    private Rect px(ToolLayout.Box box) {
        return new Rect(Math.round(box.x * density), Math.round(box.y * density),
                Math.round(box.right() * density), Math.round(box.bottom() * density));
    }

    private int dp(float value) {
        return Math.round(value * density);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        relayout(w, h, false);
        // 배치 도중에는 영상 틀을 다시 배치할 수 없다.
        removeCallbacks(notifyVideo);
        post(notifyVideo);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (changed) {
            // onSizeChanged는 자식을 잰 뒤에 불리므로 새 자리로 한 번 더 잰다.
            int width = MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.EXACTLY);
            int height = MeasureSpec.makeMeasureSpec(bottom - top, MeasureSpec.EXACTLY);
            tools.forceLayout();
            tools.measure(width, height);
            tools.layout(0, 0, right - left, bottom - top);
        }
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 스트림 액티비티는 글자 크기나 화면이 바뀌어도 다시 만들어지지 않으므로 여기서 다시 만든다.
        if (newConfig.fontScale != builtFontScale || newConfig.densityDpi != builtDensityDpi) {
            arranging = true;
            handle.cancelTouch();
            for (SlotView view : new ArrayList<>(slots.values())) {
                view.cancelTouch();
            }
            cancelPad();
            arranging = false;
            build();
            layout = null;
            relayout();
        }
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        // 막대를 숨겨도 맨 아래는 홈 동작이 먼저 잡는다.
        int home = insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom;
        Insets safe = Insets.of(bars.left, bars.top, bars.right, Math.max(bars.bottom, home));
        setInsets(safe, insets.getInsets(WindowInsets.Type.ime()).bottom);
        return insets;
    }

    void setInsets(Insets safe, int keyboard) {
        if (!safe.equals(safeInsets) || keyboard != keyboardInset) {
            safeInsets = safe;
            keyboardInset = keyboard;
            relayout();
        }
    }

    // ---- 도구 자리 ----

    private static String deviceOf(ToolLayout.Shape shape) {
        return shape == ToolLayout.Shape.FOLD ? "fold" : shape == ToolLayout.Shape.TAB ? "tab" : "cover";
    }

    private boolean isRight() {
        return "right".equals(prefs.getString("side_" + device, "tab".equals(device) ? "left" : "right"));
    }

    private String level() {
        return prefs.getString("height_" + device, "mid");
    }

    /** 끈 위치는 그때의 높이 설정과 함께 저장한다. 설정에서 높이를 바꾸면 끈 위치는 버린다. */
    private void loadOffset() {
        if (shape == null) {
            return;
        }
        device = deviceOf(shape);
        String level = level();
        float step = ToolLayout.levelStep(shape);
        offset = "top".equals(level) ? -step : "bottom".equals(level) ? step : 0f;
        dragged = false;
        String saved = prefs.getString("drag_" + device, "");
        if (saved.startsWith(level + ":")) {
            try {
                offset = Float.parseFloat(saved.substring(level.length() + 1));
                dragged = true;
            } catch (NumberFormatException ignored) {
                // 읽을 수 없으면 높이 설정을 따른다.
            }
        }
    }

    private void setPlace(String key, String value) {
        SharedPreferences.Editor editor = prefs.edit().putString(key + device, value);
        if (key.startsWith("height")) {
            editor.remove("drag_" + device);
        }
        editor.apply();
        loadOffset();
        relayout();
    }

    private void startDrag() {
        if (settle != null) {
            settle.cancel();
        }
        dragging = true;
        dragFromBottom = layout.stripBottom;
        dragFromOffset = offset;
    }

    private void drag(float dy) {
        if (!dragging || layout.stripMin >= layout.stripMax) {
            return; // 키보드 위 띠와 낮은 창에서는 옮길 자리가 없다.
        }
        float wanted = dragFromBottom + dy;
        float bottom = Math.max(layout.stripMin, Math.min(layout.stripMax, wanted));
        offset = bottom - layout.stripBase;
        overdrag = layout.strip != null ? (wanted - bottom) * OVERDRAG : 0f;
        relayout();
    }

    private void endDrag(boolean canceled) {
        if (!dragging) {
            return;
        }
        dragging = false;
        if (canceled) {
            offset = dragFromOffset;
        } else if (offset != dragFromOffset) {
            dragged = true;
            prefs.edit().putString("drag_" + device, level() + ":" + offset).apply();
        }
        relayout();
        if (overdrag != 0f) {
            settle = ValueAnimator.ofFloat(overdrag, 0f).setDuration(ANIMATION_MS);
            settle.setInterpolator(EASE);
            settle.addUpdateListener(a -> {
                overdrag = (float) a.getAnimatedValue();
                applyOverdrag();
            });
            settle.start();
        }
    }

    private void applyOverdrag() {
        if (layout.strip == null) {
            overdrag = 0f;
        }
        float y = overdrag * density;
        for (ToolLayout.Cell cell : layout.cells) {
            (cell.key == ToolLayout.Key.HANDLE ? handle : slot(cell.key)).setTranslationY(y);
        }
        tools.invalidate();
    }

    // ---- 알림과 판 ----

    private void placeNotice() {
        if (layout == null) {
            return;
        }
        float top = layout.shape != ToolLayout.Shape.FOLD ? safeInsets.top / density + 20f
                : layout.view.bottom() + (layout.keyboardShown ? 8f : 76f);
        LayoutParams params = (LayoutParams) notice.getLayoutParams();
        params.topMargin = dp(top);
        notice.setMaxWidth(Math.round(getWidth() * 0.86f));
        notice.setLayoutParams(params);
    }

    public void showDisconnectSheet() {
        Context context = getContext();
        LinearLayout content = sheetContent(R.string.fd_st_off_title);
        TextView message = new TextView(context);
        FdUi.text(message, 15f, R.color.fd_text_muted);
        message.setText(R.string.fd_st_off_msg);
        content.addView(message, sheetRow(6));

        LinearLayout buttons = new LinearLayout(context);
        View stay = FdUi.iconButton(context, R.drawable.fdi_left, string(R.string.fd_st_off_stay),
                R.drawable.fd_btn, R.color.fd_text, 26);
        stay.setOnClickListener(v -> closeSheet());
        View off = FdUi.iconButton(context, R.drawable.fdi_exit, string(R.string.fd_tb_disconnect),
                R.drawable.fd_btn_stop, R.color.fd_bad, 26);
        off.setOnClickListener(FdUi.guarded(v -> {
            closeSheet();
            listener.onAction(Action.DISCONNECT);
        }));
        buttons.addView(stay, new LinearLayout.LayoutParams(0, dp(52), 1f));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, dp(52), 1f);
        second.leftMargin = dp(10);
        buttons.addView(off, second);
        content.addView(buttons, sheetRow(16));
        showSheet(content, R.string.fd_st_off_title, Sheet.DISCONNECT);
    }

    /** 저절로 보내지 않은 글을 보여 주고 묻는다. 밖을 누르거나 뒤로 가면 아무것도 부르지 않는다. */
    public void showUnsentSheet(String text, Runnable send, Runnable discard) {
        Context context = getContext();
        LinearLayout content = sheetContent(R.string.fd_st_unsent_title);
        TextView message = new TextView(context);
        FdUi.text(message, 15f, R.color.fd_text_muted);
        message.setText(R.string.fd_st_unsent_msg);
        content.addView(message, sheetRow(6));
        TextView body = new TextView(context);
        FdUi.text(body, 16f, R.color.fd_text);
        body.setBackgroundResource(R.drawable.fd_well_bg);
        body.setPadding(dp(14), dp(12), dp(14), dp(12));
        body.setText(text);
        content.addView(body, sheetRow(12));

        LinearLayout buttons = new LinearLayout(context);
        buttons.addView(textButton(R.string.fd_st_unsent_discard, R.drawable.fd_btn, R.color.fd_text, discard),
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        second.leftMargin = dp(10);
        buttons.addView(textButton(R.string.fd_st_unsent_send, R.drawable.fd_btn_primary, android.R.color.white, send),
                second);
        content.addView(buttons, sheetRow(16));
        showSheet(content, R.string.fd_st_unsent_title, Sheet.UNSENT);
    }

    /** 판을 닫고 action을 하는 단추. 판이 뜨는 순간의 누름은 받지 않는다. */
    private TextView textButton(int text, int background, int color, Runnable action) {
        TextView button = new TextView(getContext());
        FdUi.text(button, 16f, color);
        button.setText(text);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(52));
        button.setPadding(dp(8), dp(8), dp(8), dp(8));
        button.setBackgroundResource(background);
        button.setFocusable(NOT_FOCUSABLE);
        button.setOnClickListener(FdUi.guarded(v -> {
            closeSheet();
            action.run();
        }));
        return button;
    }

    private void showPlaceSheet() {
        boolean tab = shape == ToolLayout.Shape.TAB;
        boolean fold = shape == ToolLayout.Shape.FOLD;
        LinearLayout content = sheetContent(R.string.fd_st_place);
        TextView scope = new TextView(getContext());
        FdUi.text(scope, 13f, R.color.fd_text_muted);
        scope.setText(tab ? R.string.fd_st_place_tab : fold ? R.string.fd_st_place_fold : R.string.fd_st_place_phone);
        content.addView(scope, sheetRow(4));

        content.addView(heading(tab ? R.string.fd_st_side_tab : fold ? R.string.fd_st_side_fold
                : R.string.fd_st_side), sheetRow(12));
        boolean right = isRight();
        content.addView(segment(new int[]{R.drawable.fdi_side_left, R.drawable.fdi_side_right},
                new int[]{R.string.fd_st_side_left, R.string.fd_st_side_right}, right ? 1 : 0,
                index -> setPlace("side_", index == 1 ? "right" : "left")), sheetRow(4));
        if (!fold) {
            content.addView(heading(R.string.fd_st_level), sheetRow(16));
            String level = level();
            int current = dragged ? -1 : "top".equals(level) ? 0 : "bottom".equals(level) ? 2 : 1;
            content.addView(segment(
                    new int[]{R.drawable.fdi_top, R.drawable.fdi_mid, R.drawable.fdi_bot},
                    new int[]{R.string.fd_st_level_top, R.string.fd_st_level_mid, R.string.fd_st_level_bottom}, current,
                    index -> setPlace("height_", index == 0 ? "top" : index == 1 ? "mid" : "bottom")), sheetRow(4));
        }
        View done = FdUi.iconButton(getContext(), R.drawable.fdi_check, string(R.string.fd_st_done),
                R.drawable.fd_btn_primary, android.R.color.white, 26);
        done.setOnClickListener(v -> closeSheet());
        LinearLayout.LayoutParams params = sheetRow(16);
        params.height = dp(52);
        content.addView(done, params);
        showSheet(content, R.string.fd_st_place, Sheet.PLACE);
    }

    private interface Choice {
        void onChosen(int index);
    }

    /** 누르면 바로 적용하고 고른 표시만 옮긴다. */
    private View segment(int[] icons, int[] names, int current, Choice choice) {
        LinearLayout group = new LinearLayout(getContext());
        group.setBackgroundResource(R.drawable.fd_seg);
        group.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < icons.length; i++) {
            int index = i;
            ImageView item = FdUi.iconButton(getContext(), icons[i], string(names[i]), R.drawable.fd_seg_item,
                    R.color.fd_text, 26);
            item.setSelected(i == current);
            item.setStateDescription(string(i == current ? R.string.fd_st_selected : R.string.fd_st_not_selected));
            item.setOnClickListener(v -> {
                for (int j = 0; j < group.getChildCount(); j++) {
                    View other = group.getChildAt(j);
                    other.setSelected(j == index);
                    other.setStateDescription(string(j == index
                            ? R.string.fd_st_selected : R.string.fd_st_not_selected));
                }
                choice.onChosen(index);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1f);
            params.leftMargin = i == 0 ? 0 : dp(4);
            group.addView(item, params);
        }
        return group;
    }

    private TextView heading(int text) {
        TextView view = new TextView(getContext());
        FdUi.text(view, 13f, R.color.fd_accent);
        view.setText(text);
        view.setAccessibilityHeading(true);
        return view;
    }

    private LinearLayout sheetContent(int title) {
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(20), dp(20), dp(18));
        TextView view = new TextView(getContext());
        FdUi.text(view, 19f, R.color.fd_text);
        view.setText(title);
        view.setAccessibilityHeading(true);
        content.addView(view);
        return content;
    }

    private LinearLayout.LayoutParams sheetRow(float topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMargin);
        return params;
    }

    private void showSheet(View content, int title, Sheet kind) {
        if (sheet != null) {
            removeView(sheet);
        }
        // 키보드는 판을 가린다.
        listener.onHideKeyboard();
        sheetKind = kind;
        sheetCard = new ScrollView(getContext());
        sheetCard.setBackgroundResource(R.drawable.fd_sheet);
        sheetCard.setClickable(true);
        sheetCard.setFocusable(NOT_FOCUSABLE);
        sheetCard.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        sheetCard.addView(content);
        sheetCard.setAccessibilityPaneTitle(string(title));

        sheet = new SheetLayer(getContext());
        sheet.addView(sheetCard);
        addView(sheet, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        tools.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        sheet.setAlpha(0f);
        sheet.animate().alpha(1f).setDuration(ANIMATION_MS);
        sheetCard.setTranslationY(16f * density);
        sheetCard.animate().translationY(0f).setDuration(ANIMATION_MS).setInterpolator(EASE);
    }

    private void closeSheet() {
        if (sheet != null) {
            removeView(sheet);
            sheet = null;
            sheetCard = null;
            tools.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
    }

    boolean isPlaceSheetShown() {
        return sheet != null && sheetKind == Sheet.PLACE;
    }

    boolean isDisconnectSheetShown() {
        return sheet != null && sheetKind == Sheet.DISCONNECT;
    }

    boolean isUnsentSheetShown() {
        return sheet != null && sheetKind == Sheet.UNSENT;
    }

    /** 뒤를 어둡게 덮고, 판을 도구 가까이에 놓는다. 밖을 누르면 닫힌다. */
    private final class SheetLayer extends FrameLayout {
        SheetLayer(Context context) {
            super(context);
            setBackgroundColor(context.getColor(R.color.fd_scrim));
            setFocusable(NOT_FOCUSABLE);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setOnClickListener(v -> closeSheet());
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = MeasureSpec.getSize(heightMeasureSpec);
            boolean fold = shape == ToolLayout.Shape.FOLD;
            float limit = shape == ToolLayout.Shape.PHONE ? 460f : shape == ToolLayout.Shape.TAB ? 420f : 370f;
            if (layout.big && shape != ToolLayout.Shape.PHONE) {
                limit = 600f;
            }
            int bottom = Math.max(safeInsets.bottom, keyboardInset);
            LayoutParams params = (LayoutParams) sheetCard.getLayoutParams();
            params.gravity = (fold ? Gravity.TOP : Gravity.BOTTOM) | (shape == ToolLayout.Shape.PHONE
                    ? Gravity.CENTER_HORIZONTAL : layout.right ? Gravity.RIGHT : Gravity.LEFT);
            int side = dp(shape == ToolLayout.Shape.PHONE ? 10 : 14);
            params.leftMargin = safeInsets.left + side;
            params.rightMargin = safeInsets.right + side;
            // 펼침에서는 PC 화면을 가리지 않게 아래쪽에 놓는다.
            params.topMargin = fold ? dp(layout.view.bottom() + 12f) : safeInsets.top + dp(10);
            params.bottomMargin = bottom + dp(10);
            params.width = Math.min(width - params.leftMargin - params.rightMargin, dp(limit));
            int room = height - params.topMargin - params.bottomMargin;
            if (room < dp(140)) {
                params.gravity = params.gravity & ~Gravity.TOP | Gravity.BOTTOM;
                params.topMargin = safeInsets.top;
                room = height - params.topMargin - params.bottomMargin;
            }
            params.height = LayoutParams.WRAP_CONTENT;
            sheetCard.measure(MeasureSpec.makeMeasureSpec(params.width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.max(0, room), MeasureSpec.AT_MOST));
            params.height = sheetCard.getMeasuredHeight();
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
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

    /** 도구가 놓이는 층. 도구 바탕을 그리고, 바탕을 누르면 PC로 새지 않게 여기서 소비한다. */
    private final class ToolsLayer extends BoxLayer {
        private final Paint fill = new Paint();
        private final Drawable stripBackground;
        /**
         * 맨 아래에서 도구 바탕의 터치를 받는 자식. 바탕을 이 층이 직접 받으면 엄지가 바탕에 닿아 있는 동안
         * 다른 손가락이 칸에 닿지 못한다.
         */
        final View ground;

        ToolsLayer(Context context) {
            super(context);
            ground = new View(context) {
                @Override
                @SuppressLint("ClickableViewAccessibility")
                public boolean onTouchEvent(MotionEvent event) {
                    return event.getActionMasked() != MotionEvent.ACTION_DOWN || covers(event);
                }
            };
            ground.setFocusable(NOT_FOCUSABLE);
            ground.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            stripBackground = context.getDrawable(R.drawable.fd_strip);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (layout == null) {
                return;
            }
            fill.setColor(getContext().getColor(R.color.fd_bg));
            fill.setStyle(Paint.Style.FILL);
            if (layout.opaque) {
                Rect view = px(layout.view);
                canvas.drawRect(0, 0, getWidth(), view.top, fill);
                canvas.drawRect(0, view.bottom, getWidth(), getHeight(), fill);
                canvas.drawRect(0, view.top, view.left, view.bottom, fill);
                canvas.drawRect(view.right, view.top, getWidth(), view.bottom, fill);
            }
            for (ToolLayout.Box plate : layout.plates) {
                canvas.drawRect(px(plate), fill);
            }
            if (layout.opaque) {
                // PC 화면과 도구의 경계.
                fill.setColor(getContext().getColor(R.color.fd_edge));
                Rect view = px(layout.view);
                int line = Math.max(1, dp(1));
                canvas.drawRect(view.left - line, view.bottom, view.right + line, view.bottom + line, fill);
                canvas.drawRect(view.left - line, view.top, view.left, view.bottom, fill);
                canvas.drawRect(view.right, view.top, view.right + line, view.bottom, fill);
            }
            if (layout.strip != null) {
                Rect box = px(layout.strip);
                box.offset(0, Math.round(overdrag * density));
                stripBackground.setBounds(box);
                stripBackground.draw(canvas);
            }
        }

        private boolean covers(MotionEvent event) {
            return layout != null && layout.covers(event.getX() / density, event.getY() / density);
        }

        @Override
        public boolean onHoverEvent(MotionEvent event) {
            return covers(event);
        }

        @Override
        public boolean onGenericMotionEvent(MotionEvent event) {
            return covers(event);
        }
    }
}
