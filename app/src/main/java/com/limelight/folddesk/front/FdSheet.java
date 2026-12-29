package com.limelight.folddesk.front;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Insets;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;

import java.util.List;

/**
 * 아래쪽에서 올라오는 판. 고르기, 안내, 확인에 쓴다.
 * 창을 따로 써서 뒤로 가기, 키보드 초점, 화면 읽기가 판 안에 머문다.
 */
public final class FdSheet {
    private final Activity activity;
    private final Dialog dialog;
    private final LinearLayout content;
    private final View scrim;
    private final View card;
    private Runnable onClose;

    public FdSheet(Activity activity, CharSequence title) {
        this.activity = activity;
        dialog = new Dialog(activity, R.style.FfSheet);
        dialog.setTitle(title);
        content = FrontUi.column(activity);
        content.setPadding(dp(20), dp(20), dp(20), dp(18));
        TextView heading = FrontUi.title(activity, title, 20);
        content.addView(heading);

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundResource(R.drawable.fd_sheet);
        scroll.setClipToOutline(true);
        scroll.addView(content);
        // 판의 빈 곳을 눌러도 뒤의 어두운 곳을 누른 것이 되지 않게 한다
        content.setClickable(true);
        content.setFocusable(false);
        card = scroll;

        FrameLayout frame = new SheetFrame(activity);
        scrim = new View(activity);
        scrim.setBackgroundColor(activity.getColor(R.color.fd_scrim));
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        scrim.setOnClickListener(v -> dismiss());
        frame.addView(scrim, new FrameLayout.LayoutParams(FrontUi.MATCH, FrontUi.MATCH));
        frame.addView(card, new FrameLayout.LayoutParams(FrontUi.WRAP, FrontUi.WRAP));
        frame.setAccessibilityPaneTitle(title);
        dialog.setContentView(frame, new ViewGroup.LayoutParams(FrontUi.MATCH, FrontUi.MATCH));
        dialog.getWindow().setLayout(FrontUi.MATCH, FrontUi.MATCH);
        dialog.getWindow().setDecorFitsSystemWindows(false);
        dialog.getWindow().setNavigationBarContrastEnforced(false);
        dialog.getWindow().getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        dialog.setOnDismissListener(d -> {
            if (activity instanceof FrontActivity) {
                ((FrontActivity) activity).sheetClosed(this);
            }
            if (onClose != null) {
                onClose.run();
            }
        });
    }

    private int dp(float v) {
        return FdUi.dp(activity, v);
    }

    public FdSheet text(CharSequence text) {
        content.addView(FrontUi.label(activity, text, 15, R.color.fd_text_muted),
                FrontUi.lp(activity, FrontUi.MATCH, FrontUi.WRAP, 8));
        return this;
    }

    public FdSheet small(CharSequence text) {
        content.addView(FrontUi.muted(activity, text), FrontUi.lp(activity, FrontUi.MATCH, FrontUi.WRAP, 6));
        return this;
    }

    public FdSheet section(CharSequence text) {
        content.addView(FrontUi.section(activity, text), FrontUi.lp(activity, FrontUi.MATCH, FrontUi.WRAP, 16));
        return this;
    }

    public FdSheet steps(List<String> steps) {
        content.addView(FrontUi.numbered(activity, steps), FrontUi.lp(activity, FrontUi.MATCH, FrontUi.WRAP, 16));
        return this;
    }

    public FdSheet add(View view, float topDp) {
        content.addView(view, FrontUi.lp(activity, FrontUi.MATCH, FrontUi.WRAP, topDp));
        return this;
    }

    /** 그림과 이름이 있는 줄. 누르면 판을 닫고 실행한다. */
    public FdSheet row(int icon, CharSequence name, CharSequence detail, Runnable action) {
        int count = content.getChildCount();
        if (count > 0 && Boolean.TRUE.equals(content.getChildAt(count - 1).getTag())) {
            content.addView(FrontUi.divider(activity), new LinearLayout.LayoutParams(FrontUi.MATCH, dp(1)));
        }
        View row = FrontUi.row(activity, FrontUi.iconWell(activity, icon), name, detail, 54, v -> {
            dismiss();
            action.run();
        });
        row.setTag(true);
        content.addView(row, FrontUi.lp(activity, FrontUi.MATCH, FrontUi.WRAP,
                count > 0 && Boolean.TRUE.equals(content.getChildAt(count - 1).getTag()) ? 0 : 8));
        return this;
    }

    /** 하나만 고르는 줄 */
    public FdSheet choice(CharSequence name, boolean checked, Runnable action) {
        View mark = FrontUi.icon(activity, checked ? R.drawable.fdi_radio_on : R.drawable.fdi_radio_off,
                checked ? R.color.fd_accent : R.color.fd_text_muted, 22);
        View row = FrontUi.row(activity, mark, name, null, 54, v -> {
            dismiss();
            action.run();
        });
        row.setAccessibilityDelegate(FrontUi.role("android.widget.RadioButton", checked));
        content.addView(row);
        return this;
    }

    /** 안내와 목록을 닫는 단추 */
    public FdSheet closeButton() {
        return add(FrontUi.button(activity, R.drawable.fd_btn, R.drawable.fdi_close,
                activity.getString(R.string.ff_close), v -> dismiss()), 16);
    }

    public FdSheet backButton(Runnable action) {
        return add(FrontUi.button(activity, R.drawable.fd_btn, R.drawable.fdi_left,
                activity.getString(R.string.ff_back), v -> {
                    dismiss();
                    action.run();
                }), 16);
    }

    /** 확인 판의 단추 둘: 왼쪽은 아무것도 하지 않고 돌아가고, 오른쪽 빨강은 실행한다. */
    public FdSheet confirm(CharSequence backName, Runnable back, CharSequence yesName, int yesIcon, Runnable yes) {
        LinearLayout two = FrontUi.line(activity);
        two.addView(FrontUi.button(activity, R.drawable.fd_btn, R.drawable.fdi_left, backName, v -> {
            dismiss();
            if (back != null) {
                back.run();
            }
        }), FrontUi.lp(0, FrontUi.WRAP, 1));
        LinearLayout.LayoutParams params = FrontUi.lp(0, FrontUi.WRAP, 1);
        params.setMarginStart(dp(10));
        View run = FrontUi.button(activity, R.drawable.fd_btn_stop, yesIcon, yesName, FdUi.guarded(v -> {
            dismiss();
            yes.run();
        }));
        run.setId(R.id.ff_primary);
        two.addView(run, params);
        return add(two, 16);
    }

    public FdSheet onClose(Runnable action) {
        onClose = action;
        return this;
    }

    public FdSheet show() {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return this;
        }
        if (activity instanceof FrontActivity) {
            ((FrontActivity) activity).sheetShown(this);
        }
        dialog.show();
        if (ValueAnimator.areAnimatorsEnabled()) {
            scrim.setAlpha(0);
            scrim.animate().alpha(1).setDuration(200);
            card.setAlpha(0);
            card.setTranslationY(dp(16));
            card.animate().alpha(1).translationY(0).setDuration(200)
                    .setInterpolator(new PathInterpolator(.2f, .8f, .3f, 1f));
        }
        return this;
    }

    public void dismiss() {
        if (dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    View root() {
        return dialog.getWindow().getDecorView();
    }

    /** 판의 폭, 높이, 자리를 창의 크기에 맞춘다. */
    private static final class SheetFrame extends FrameLayout {
        private Insets safe = Insets.NONE;

        SheetFrame(Context context) {
            super(context);
        }

        @Override
        public WindowInsets onApplyWindowInsets(WindowInsets insets) {
            safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                    | WindowInsets.Type.ime());
            requestLayout();
            return insets;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
            Context c = getContext();
            DeviceShape shape = DeviceShape.layout((int) (width / getResources().getDisplayMetrics().density));
            int side = FdUi.dp(c, shape == DeviceShape.COVER ? 10 : 14);
            int bottom = FdUi.dp(c, shape == DeviceShape.COVER ? 10 : shape == DeviceShape.FOLD ? 24 : 60);
            int free = width - safe.left - safe.right - side * 2;
            int wanted = shape == DeviceShape.COVER ? free
                    : FdUi.dp(c, FrontUi.isBig(c) ? 600 : shape == DeviceShape.FOLD ? 370 : 420);
            View card = getChildAt(1);
            LayoutParams params = (LayoutParams) card.getLayoutParams();
            params.width = Math.min(free, wanted);
            params.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.START;
            params.setMargins(safe.left + side, safe.top + side, safe.right + side, safe.bottom + bottom);
            int room = Math.min(height * 88 / 100, height - params.topMargin - params.bottomMargin);
            super.onMeasure(widthSpec, heightSpec);
            card.measure(MeasureSpec.makeMeasureSpec(params.width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.max(0, room), MeasureSpec.AT_MOST));
        }
    }
}
