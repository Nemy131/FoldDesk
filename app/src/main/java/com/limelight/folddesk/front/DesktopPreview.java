package com.limelight.folddesk.front;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;

/**
 * 첫 화면의 PC 그림. 마지막 화면을 저장해 두었으면 그것을, 아니면 창 모양만 있는 빈 바탕화면을 그린다.
 * 빈 바탕화면은 PC에서 받은 것이 아니라 앱이 그린 그림이다.
 */
final class DesktopPreview extends FrameLayout {
    /** 창의 왼쪽, 위, 폭, 높이 (%) */
    private static final float[][] COVER = {{9, 9, 66, 44}, {25, 36, 66, 44}};
    private static final float[][] FOLD = {{4, 8, 44, 74}, {51, 8, 45, 42}, {58, 56, 34, 26}};
    private static final float[][] TAB = {{4, 8, 44, 74}, {51, 8, 45, 74}};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final DeviceShape shape;
    private final int minHeight;
    private final TextView time;
    private Bitmap picture;

    DesktopPreview(Context context, float minHeightDp, float radiusDp) {
        super(context);
        shape = DeviceShape.layout(context);
        minHeight = FdUi.dp(context, minHeightDp);
        setWillNotDraw(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int radius = FdUi.dp(context, radiusDp);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        setClipToOutline(true);
        time = FrontUi.pill(context, FrontUi.Tone.PLAIN, "");
        time.getBackground().setTint(0xD10E1016);
        time.setTextColor(0xFFD6DBE8);
        LayoutParams params = new LayoutParams(FrontUi.WRAP, FrontUi.WRAP, Gravity.BOTTOM | Gravity.START);
        params.setMargins(FdUi.dp(context, 10), 0, FdUi.dp(context, 10), FdUi.dp(context, 10));
        addView(time, params);
        setPicture(null, null);
    }

    void setPicture(Bitmap bitmap, CharSequence when) {
        picture = bitmap;
        time.setText(when);
        time.setVisibility(bitmap == null ? GONE : VISIBLE);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int mode = MeasureSpec.getMode(heightSpec);
        int height = mode == MeasureSpec.EXACTLY ? Math.max(minHeight, MeasureSpec.getSize(heightSpec)) : minHeight;
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        paint.setStyle(Paint.Style.FILL);
        if (picture != null) {
            // 위쪽에 맞춰 폭을 채운다
            float scale = Math.max(w / (float) picture.getWidth(), h / (float) picture.getHeight());
            int seenW = Math.round(w / scale), seenH = Math.round(h / scale);
            int x = (picture.getWidth() - seenW) / 2;
            canvas.drawBitmap(picture, new Rect(x, 0, x + seenW, seenH), new Rect(0, 0, w, h), paint);
            paint.setShader(new LinearGradient(0, h * .45f, 0, h, 0x1F0E1016, 0xD10E1016, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            return;
        }
        canvas.drawColor(0xFF0F121A);
        paint.setShader(new RadialGradient(w / 2f, h, Math.max(1, Math.max(w * .6f, h * .5f)),
                0x295B7CFA, 0x005B7CFA, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        float one = getResources().getDisplayMetrics().density;
        for (float[] window : shape == DeviceShape.COVER ? COVER : shape == DeviceShape.FOLD ? FOLD : TAB) {
            RectF r = new RectF(w * window[0] / 100, h * window[1] / 100,
                    w * (window[0] + window[2]) / 100, h * (window[1] + window[3]) / 100);
            paint.setColor(0xE6141823);
            canvas.drawRoundRect(r, 10 * one, 10 * one, paint);
            canvas.save();
            canvas.clipRect(r.left, r.top, r.right, Math.min(r.bottom, r.top + 26 * one));
            paint.setColor(0x218EA6FF);
            canvas.drawRoundRect(r, 10 * one, 10 * one, paint);
            canvas.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * one);
            paint.setColor(0x578EA6FF);
            canvas.drawRoundRect(r, 10 * one, 10 * one, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 3; i++) {
                paint.setColor(i == 0 ? 0x998EA6FF : 0x5C8EA6FF);
                canvas.drawCircle(r.right - (14 + 13 * i) * one, r.top + 13 * one, 3 * one, paint);
            }
        }
        for (int i = 0; i < 3; i++) {
            paint.setColor(i == 0 ? 0x808EA6FF : 0x3D8EA6FF);
            float x = w / 2f + (-49 + 36 * i) * one, y = h * .955f - 8 * one;
            canvas.drawRoundRect(x, y, x + 26 * one, y + 8 * one, 3 * one, 3 * one, paint);
        }
    }
}
