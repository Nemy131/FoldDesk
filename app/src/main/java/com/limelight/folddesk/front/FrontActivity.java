package com.limelight.folddesk.front;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;
import com.limelight.utils.UiHelper;

/** 원격 화면을 뺀 FoldDesk 화면의 틀: 바탕, 시스템 막대 피하기, 뒤로 가기, 판, 알림. */
public abstract class FrontActivity extends Activity {
    private static final int TV_PADDING_DP = 15;

    protected final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout body;
    private TextView notice;
    private Object backCallback;
    private Runnable backAction;
    private FdSheet sheet;
    private DeviceShape builtShape;
    private float builtScale;
    private long quietUntil;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiHelper.setLocale(this);
        UiHelper.notifyStreamEnded(this);

        // PiP로 줄어든 원격 화면이 이 화면을 밀지 않고 위에 떠 있게 한다
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setShouldDockBigOverlays(false);
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackground(FrontUi.background(this));
        body = new FrameLayout(this);
        root.addView(body, new FrameLayout.LayoutParams(FrontUi.MATCH, FrontUi.MATCH));

        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setNavigationBarContrastEnforced(false);
        getWindow().getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        boolean tv = getSystemService(UiModeManager.class).getCurrentModeType()
                == Configuration.UI_MODE_TYPE_TELEVISION;
        int extra = tv ? FdUi.dp(this, TV_PADDING_DP) : 0;
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(safe.left + extra, safe.top + extra, safe.right + extra, safe.bottom + extra);
            return insets;
        });
        super.setContentView(root);
    }

    /** 화면을 처음부터 그린다. 접거나 펴서 배치가 바뀔 때만 다시 불린다. */
    protected abstract void build();

    protected final void rebuild() {
        View old = findViewById(R.id.ff_scroll);
        int scrollY = old == null ? 0 : old.getScrollY();
        builtShape = DeviceShape.layout(this);
        builtScale = getResources().getConfiguration().fontScale;
        build();
        View scroll = findViewById(R.id.ff_scroll);
        if (scroll != null && scrollY > 0) {
            scroll.post(() -> scroll.scrollTo(0, scrollY));
        }
    }

    protected final void setBody(View view) {
        body.removeAllViews();
        body.addView(view, new FrameLayout.LayoutParams(FrontUi.MATCH, FrontUi.MATCH));
        quiet();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (builtShape != null && (builtShape != DeviceShape.layout(newConfig.screenWidthDp)
                || builtScale != newConfig.fontScale)) {
            closeSheet();
            rebuild();
        }
    }

    // ---- 뒤로 가기 ----

    /** 뒤로 가기를 직접 처리할 때만 등록한다. null이면 시스템이 하던 대로 둔다. */
    protected final void setBackAction(Runnable action) {
        backAction = action;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (action != null && backCallback == null) {
                OnBackInvokedCallback callback = () -> {
                    if (backAction != null) {
                        backAction.run();
                    }
                };
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
                backCallback = callback;
            } else if (action == null && backCallback != null) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
                backCallback = null;
            }
        }
    }

    // Android 13부터는 위의 콜백이 대신 불린다
    @Override
    public void onBackPressed() {
        if (backAction != null) {
            backAction.run();
        } else {
            super.onBackPressed();
        }
    }

    protected final void goBack() {
        if (backAction != null) {
            backAction.run();
        } else {
            finish();
        }
    }

    // ---- 판과 알림 ----

    /** 화면이 막 나왔거나 판이 막 닫힌 때의 누름은 앞의 것을 두 번 누른 것으로 본다. */
    protected final void quiet() {
        quietUntil = SystemClock.uptimeMillis() + FdUi.GUARD_MS;
    }

    protected final View.OnClickListener calm(Runnable action) {
        return v -> {
            if (SystemClock.uptimeMillis() >= quietUntil) {
                action.run();
            }
        };
    }

    void sheetShown(FdSheet shown) {
        FdSheet old = sheet;
        sheet = shown;
        if (old != null && old != shown) {
            old.dismiss();
        }
    }

    void sheetClosed(FdSheet closed) {
        if (sheet == closed) {
            sheet = null;
            quiet();
        }
    }

    protected final void closeSheet() {
        if (sheet != null) {
            sheet.dismiss();
        }
    }

    protected final FdSheet currentSheet() {
        return sheet;
    }

    /** 알림. 4초 이상, 글자가 길면 더 오래 보인다. */
    protected final void say(CharSequence text) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        hideNotice();
        notice = FrontUi.label(this, text, 14, R.color.fd_text);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(FdUi.dp(this, 13));
        shape.setColor(0xF51A1E28);
        shape.setStroke(FdUi.dp(this, 1), getColor(R.color.fd_edge));
        notice.setBackground(shape);
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(FdUi.dp(this, 16), FdUi.dp(this, 10), FdUi.dp(this, 16), FdUi.dp(this, 10));
        notice.setMaxWidth(Math.min(getResources().getDisplayMetrics().widthPixels * 86 / 100, FdUi.dp(this, 560)));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(FrontUi.WRAP, FrontUi.WRAP,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.topMargin = FdUi.dp(this, 20);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ((FrameLayout) body.getParent()).addView(notice, params);
        int time = Math.max(4000, text.length() * 110);
        AccessibilityManager manager = getSystemService(AccessibilityManager.class);
        handler.postDelayed(noticeTimeout, manager.getRecommendedTimeoutMillis(time, AccessibilityManager.FLAG_CONTENT_TEXT));
    }

    private final Runnable noticeTimeout = this::hideNotice;

    protected final void hideNotice() {
        handler.removeCallbacks(noticeTimeout);
        if (notice != null) {
            ((FrameLayout) body.getParent()).removeView(notice);
            notice = null;
        }
    }

    @Override
    protected void onDestroy() {
        setBackAction(null);
        closeSheet();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ---- 틀 ----

    /** 제목 줄. 뒤로 갈 곳이 없으면 앱 표시를 놓는다. */
    protected final LinearLayout topBar(CharSequence title, boolean back) {
        LinearLayout bar = FrontUi.line(this);
        boolean wide = DeviceShape.layout(this) == DeviceShape.TAB;
        bar.setMinimumHeight(FdUi.dp(this, 56));
        bar.setPadding(FdUi.dp(this, wide ? 28 : 20), FdUi.dp(this, wide ? 8 : 2),
                FdUi.dp(this, wide ? 28 : 20), FdUi.dp(this, 8));
        // 뒤로 단추의 누르는 칸은 여백으로 조금 나간다
        bar.setClipToPadding(false);
        LinearLayout.LayoutParams params;
        if (back) {
            View button = FrontUi.iconButton(this, R.drawable.fdi_left, getString(R.string.ff_back),
                    R.drawable.ff_back_btn, R.color.fd_text, 21, v -> goBack());
            params = new LinearLayout.LayoutParams(FdUi.dp(this, 48), FdUi.dp(this, 48));
            params.setMarginStart(-FdUi.dp(this, 6));
            bar.addView(button, params);
        } else {
            View brand = FrontUi.icon(this, R.drawable.fdi_fold, android.R.color.white, 22);
            brand.setBackgroundResource(R.drawable.ff_brand);
            int size = FdUi.dp(this, FrontUi.isBig(this) ? 44 : 36);
            bar.addView(brand, new LinearLayout.LayoutParams(size, size));
        }
        TextView label = FrontUi.title(this, title, 18);
        label.setId(R.id.ff_title);
        params = FrontUi.lp(0, FrontUi.WRAP, 1);
        params.setMarginStart(FdUi.dp(this, back ? 6 : 12));
        bar.addView(label, params);
        return bar;
    }

    /** 등록, 연결, 실패가 함께 쓰는 틀: 제목 줄, 카드, 아래쪽 단추. preview가 있으면 남는 높이를 채운다. */
    protected final void setPage(CharSequence title, boolean back, View preview, View cards, View actions) {
        LinearLayout page = FrontUi.column(this);
        page.addView(topBar(title, back), FrontUi.lp(FrontUi.MATCH, FrontUi.WRAP, 0));
        page.addView(pageScroll(this, preview, cards, actions), FrontUi.lp(FrontUi.MATCH, 0, 1));
        setBody(page);
    }

    static ScrollView pageScroll(android.content.Context c, View preview, View cards, View actions) {
        DeviceShape shape = DeviceShape.layout(c);
        LinearLayout in = FrontUi.column(c);
        int width = c.getResources().getConfiguration().screenWidthDp;
        int side = shape == DeviceShape.COVER ? 16 : shape == DeviceShape.FOLD ? 24 : Math.max(28, (width - 1080) / 2);
        in.setPadding(FdUi.dp(c, side), FdUi.dp(c, shape == DeviceShape.TAB ? 8 : 4), FdUi.dp(c, side),
                FdUi.dp(c, shape == DeviceShape.TAB ? 36 : shape == DeviceShape.FOLD ? 24 : 20));
        int gap = shape == DeviceShape.TAB ? 16 : 12;
        if (preview != null) {
            in.addView(preview, FrontUi.lp(FrontUi.MATCH, 0, 1));
        } else {
            in.setGravity(Gravity.CENTER_VERTICAL);
        }
        in.addView(cards, FrontUi.lp(c, FrontUi.MATCH, FrontUi.WRAP, preview == null ? 0 : gap));
        if (actions != null) {
            in.addView(actions, FrontUi.lp(c, FrontUi.MATCH, FrontUi.WRAP, gap));
        }
        return FrontUi.scroll(c, in);
    }

    /** 아래쪽 단추 줄. 커버는 폭을 나눠 쓰고, 넓은 화면은 오른쪽에 모은다. 마지막이 주 단추다. */
    protected static LinearLayout actions(android.content.Context c, View... buttons) {
        boolean cover = DeviceShape.layout(c) == DeviceShape.COVER;
        LinearLayout row = FrontUi.line(c);
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.setPadding(0, FdUi.dp(c, 4), 0, 0);
        for (int i = 0; i < buttons.length; i++) {
            boolean main = buttons.length > 1 && i == buttons.length - 1;
            LinearLayout.LayoutParams params = cover ? FrontUi.lp(0, FrontUi.WRAP, main ? 1.6f : 1f)
                    : FrontUi.lp(FdUi.dp(c, main ? 220 : buttons.length == 1 ? 200 : 132), FrontUi.WRAP, 0);
            params.setMarginStart(i == 0 ? 0 : FdUi.dp(c, 10));
            row.addView(buttons[i], params);
        }
        return row;
    }
}
