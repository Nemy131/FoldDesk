package com.limelight.folddesk.front;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;

/**
 * 원격 화면이 나올 때까지 덮는 화면. 누른 뒤 1초 동안은 PC에 아무것도 보내지 않아 그냥 취소할 수 있다.
 * 취소하면 화면을 끝내고, 이미 보낸 요청은 원격 화면이 원래 하던 대로 정리한다.
 */
public final class ConnectingScreen {
    /** 아무것도 보내지 않고 기다리는 시간 */
    public static final long GRACE_MS = 1000;
    private static final float[] PROGRESS = {.04f, .2f, .55f, .85f};

    private final Activity activity;
    private final String pcName;
    private final String uuid;
    private final Dialog dialog;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TextView[] states = new TextView[3];
    private final TextView[] names = new TextView[3];
    private TextView hint;
    private Bar bar;
    private DeviceShape builtShape;
    private boolean waiting;
    private int step;
    /** 취소 단추를 받기 시작하는 때. 여는 단추를 두 번 누른 것이 취소가 되지 않게 화면이 나온 뒤부터 센다. */
    private long cancelFrom = Long.MAX_VALUE;

    private ConnectingScreen(Activity activity, String pcName, String uuid) {
        this.activity = activity;
        this.pcName = pcName == null ? activity.getString(R.string.ff_app_name) : pcName;
        this.uuid = uuid;
        dialog = new Dialog(activity, R.style.FfConnecting);
        dialog.setTitle(heading());
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnShowListener(d -> cancelFrom = SystemClock.uptimeMillis() + FdUi.GUARD_MS);
        dialog.setOnCancelListener(d -> {
            handler.removeCallbacksAndMessages(null);
            activity.finish();
        });
        dialog.getWindow().setLayout(FrontUi.MATCH, FrontUi.MATCH);
        dialog.getWindow().setDecorFitsSystemWindows(false);
        dialog.getWindow().setNavigationBarContrastEnforced(false);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dialog.getWindow().getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        build();
    }

    /** 처음 맺는 연결에만 쓴다. 이어받는 재접속은 이전 화면을 그대로 두어야 하므로 부르지 않는다. */
    public static ConnectingScreen show(Activity activity, String pcName, String uuid) {
        ConnectingScreen screen = new ConnectingScreen(activity, pcName, uuid);
        if (!activity.isFinishing()) {
            screen.dialog.show();
        }
        return screen;
    }

    /** 1초를 기다린 뒤 연결을 시작한다. 그 사이에 이 화면이 닫히면 시작하지 않는다. */
    public void startAfterGrace(Runnable connect) {
        if (step > 0) {
            connect.run();
            return;
        }
        if (waiting) {
            return;
        }
        waiting = true;
        handler.postDelayed(() -> {
            waiting = false;
            setStep(1);
            connect.run();
        }, GRACE_MS);
    }

    /** 연결 단계의 이름(moonlight-common-c의 stageNames)으로 표시를 바꾼다. */
    public void stage(String stage) {
        setStep(stepOf(stage));
    }

    static int stepOf(String stage) {
        switch (stage) {
            case "video stream establishment":
            case "audio stream establishment":
            case "input stream establishment":
                return 3;
            case "platform initialization":
            case "name resolution":
            case "audio stream initialization":
            case "RTSP handshake":
            case "control stream initialization":
            case "video stream initialization":
            case "input stream initialization":
            case "control stream establishment":
                return 2;
            default:
                // 앱 이름으로 오는 첫 단계: PC에 실행을 요청하는 중
                return 1;
        }
    }

    public void dismiss() {
        handler.removeCallbacksAndMessages(null);
        if (dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    void setStep(int next) {
        // 이미 지난 단계로 돌아가지 않는다
        step = Math.max(step, next);
        update();
    }

    private void update() {
        for (int i = 0; i < 3; i++) {
            boolean done = i + 1 < step, now = i + 1 == step, waiting = step == 0 && i == 0;
            FrontUi.setPill(states[i], done ? FrontUi.Tone.OK : now ? FrontUi.Tone.BUSY : FrontUi.Tone.PLAIN,
                    activity.getString(done ? R.string.ff_step_done : now ? R.string.ff_step_now
                            : waiting ? R.string.ff_step_soon : R.string.ff_step_wait));
            names[i].setTextColor(activity.getColor(now || waiting ? R.color.fd_text : R.color.fd_text_muted));
        }
        hint.setText(step == 0 ? R.string.ff_connect_nothing_sent : R.string.ff_connect_cancel_closes);
        bar.set(PROGRESS[step]);
    }

    /** 무엇을 여는 중인지. 앱 이름은 원격 화면을 연 Intent에서 읽고, 모르면 화면이라고만 한다. */
    private String heading() {
        String app = activity.getIntent().getStringExtra(Game.EXTRA_APP_NAME);
        if (HomeRules.isDesktop(app)) {
            return activity.getString(R.string.ff_connecting);
        }
        return app == null || app.trim().isEmpty() || app.equals(HomeRules.UNKNOWN_APP)
                ? activity.getString(R.string.ff_connecting_screen)
                : activity.getString(R.string.ff_connecting_app, app.trim());
    }

    private void build() {
        Context c = activity;
        builtShape = DeviceShape.layout(c);
        LinearLayout page = FrontUi.column(c);
        TextView title = FrontUi.title(c, pcName, 18);
        LinearLayout top = FrontUi.line(c);
        top.setMinimumHeight(FdUi.dp(c, 56));
        top.setPadding(FdUi.dp(c, 20), FdUi.dp(c, 2), FdUi.dp(c, 20), FdUi.dp(c, 8));
        View brand = FrontUi.icon(c, R.drawable.fdi_fold, android.R.color.white, 22);
        brand.setBackgroundResource(R.drawable.ff_brand);
        int size = FdUi.dp(c, FrontUi.isBig(c) ? 44 : 36);
        top.addView(brand, new LinearLayout.LayoutParams(size, size));
        LinearLayout.LayoutParams params = FrontUi.lp(0, FrontUi.WRAP, 1);
        params.setMarginStart(FdUi.dp(c, 12));
        top.addView(title, params);
        page.addView(top);

        LinearLayout card = FrontUi.card(c);
        TextView heading = FrontUi.title(c, heading(), 20);
        heading.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(heading);
        bar = new Bar(c);
        card.addView(bar, FrontUi.lp(c, FrontUi.MATCH, FdUi.dp(c, 6), 16));
        int[] steps = {R.string.ff_step_screen, R.string.ff_step_video, R.string.ff_step_first};
        for (int i = 0; i < 3; i++) {
            if (i > 0) {
                card.addView(FrontUi.divider(c), new LinearLayout.LayoutParams(FrontUi.MATCH, FdUi.dp(c, 1)));
            }
            boolean big = FrontUi.isBig(c);
            LinearLayout line = big ? FrontUi.column(c) : FrontUi.line(c);
            line.setPadding(0, FdUi.dp(c, 12), 0, i == 2 ? 0 : FdUi.dp(c, 12));
            names[i] = FrontUi.label(c, c.getString(steps[i]), 15, R.color.fd_text_muted);
            states[i] = FrontUi.pill(c, FrontUi.Tone.PLAIN, "");
            line.addView(names[i], big ? FrontUi.lp(c, FrontUi.MATCH, FrontUi.WRAP, 0) : FrontUi.lp(0, FrontUi.WRAP, 1));
            line.addView(states[i], FrontUi.lp(c, FrontUi.WRAP, FrontUi.WRAP, big ? 6 : 0));
            card.addView(line);
        }
        hint = FrontUi.muted(c, "");
        hint.setPadding(FdUi.dp(c, 6), 0, FdUi.dp(c, 6), 0);

        DesktopPreview preview = null;
        if (!FrontUi.isBig(c)) {
            preview = new DesktopPreview(c, 140, 18);
            if (uuid != null && LastScreen.time(c, uuid) != 0) {
                preview.setPicture(LastScreen.load(c, uuid), c.getString(R.string.ff_last_screen,
                        StatusActivity.dayAndTime(c, LastScreen.time(c, uuid))));
            }
        }
        View cancel = FrontUi.button(c, R.drawable.ff_btn_line, R.drawable.fdi_close,
                c.getString(R.string.ff_cancel), v -> {
                    if (SystemClock.uptimeMillis() >= cancelFrom) {
                        dialog.cancel();
                    }
                });
        cancel.setId(R.id.ff_primary);
        page.addView(FrontActivity.pageScroll(c, preview, new FrontUi.Cards(c).add(card, true).add(hint, true),
                FrontActivity.actions(c, cancel)), FrontUi.lp(FrontUi.MATCH, 0, 1));

        FrameLayout root = new FrameLayout(c) {
            @Override
            protected void onConfigurationChanged(android.content.res.Configuration config) {
                super.onConfigurationChanged(config);
                if (builtShape != DeviceShape.layout(config.screenWidthDp)) {
                    post(ConnectingScreen.this::build);
                }
            }
        };
        root.setBackground(FrontUi.background(c));
        root.addView(page, new FrameLayout.LayoutParams(FrontUi.MATCH, FrontUi.MATCH));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        dialog.setContentView(root, new ViewGroup.LayoutParams(FrontUi.MATCH, FrontUi.MATCH));
        root.requestApplyInsets();
        update();
    }

    View root() {
        return dialog.getWindow().getDecorView();
    }

    private static final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float value;

        Bar(Context c) {
            super(c);
        }

        void set(float next) {
            value = next;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setShader(null);
            paint.setColor(0x17FFFFFF);
            canvas.drawRoundRect(0, 0, w, h, h / 2, h / 2, paint);
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(0, 0, Math.max(1, w * value), 0, 0xFF6688FF, 0xFF8A6CF7,
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(0, 0, w * value, h, h / 2, h / 2, paint);
        }
    }
}
