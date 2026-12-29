package com.limelight.folddesk.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.limelight.R;

/** FoldDesk 화면들이 함께 쓰는 치수, 글꼴, 단추 규칙. */
public final class FdUi {
    /** 판이나 화면이 막 나온 뒤 이 시간 안의 누름은 앞 화면을 두 번 누른 것으로 보고 무시한다. */
    public static final long GUARD_MS = 500;

    private FdUi() { }

    public static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }

    public static Typeface font(Context context) {
        return context.getResources().getFont(R.font.nanum_square_round);
    }

    public static void text(TextView view, float sp, int colorRes) {
        view.setTypeface(font(view.getContext()));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(view.getContext().getColor(colorRes));
    }

    /**
     * 그림만 있는 단추에 이름을 붙인다. 화면 읽기가 읽고, 길게 누르면 단추 옆에 나온다.
     * 길게 누르기에 다른 뜻이 있는 단추(화살표, Del, 클릭)에는 tooltip을 끈다.
     */
    public static void name(View button, CharSequence name, boolean tooltip) {
        button.setContentDescription(name);
        button.setTooltipText(tooltip ? name : null);
    }

    public static ImageView iconButton(Context context, int icon, CharSequence name, int background,
                                       int tintRes, float iconDp) {
        ImageView button = new ImageView(context);
        button.setBackgroundResource(background);
        button.setMinimumWidth(dp(context, 48));
        button.setMinimumHeight(dp(context, 48));
        setIcon(button, icon, tintRes, iconDp);
        name(button, name, true);
        button.setClickable(true);
        return button;
    }

    /** 단추 크기와 상관없이 그림을 iconDp 크기로 가운데에 놓는다. */
    public static void setIcon(ImageView button, int icon, int tintRes, float iconDp) {
        android.graphics.drawable.Drawable drawable = button.getContext().getDrawable(icon).mutate();
        int size = dp(button.getContext(), iconDp);
        android.graphics.drawable.LayerDrawable sized =
                new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{drawable});
        sized.setLayerSize(0, size, size);
        button.setImageDrawable(sized);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setImageTintList(ColorStateList.valueOf(button.getContext().getColor(tintRes)));
    }

    /** 만든 시각부터 {@link #GUARD_MS}가 지나야 누름을 받는 처리기. */
    public static View.OnClickListener guarded(View.OnClickListener action) {
        long shownAt = SystemClock.uptimeMillis();
        return v -> {
            if (SystemClock.uptimeMillis() - shownAt >= GUARD_MS) {
                action.onClick(v);
            }
        };
    }
}
