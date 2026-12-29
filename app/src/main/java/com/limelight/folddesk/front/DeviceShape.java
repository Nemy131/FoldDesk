package com.limelight.folddesk.front;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.WindowManager;

/** 화면 모양. 배치는 창의 폭으로, 기기마다 따로 기억하는 설정은 기기 모양으로 고른다. */
public enum DeviceShape {
    COVER("cover"), FOLD("fold"), TAB("tab");

    /** 저장값 이름의 뒷부분 (side_cover, height_tab 등) */
    public final String key;

    DeviceShape(String key) {
        this.key = key;
    }

    /** 창의 폭으로 고르는 배치 */
    public static DeviceShape layout(int widthDp) {
        return widthDp < 600 ? COVER : widthDp < 1000 ? FOLD : TAB;
    }

    /** 지금 쓰는 화면의 모양. 분할 화면이어도 화면 전체의 짧은 변으로 본다. */
    static DeviceShape device(int smallestDp, boolean foldable) {
        return smallestDp < 600 ? COVER : foldable ? FOLD : TAB;
    }

    public static DeviceShape device(Context context) {
        Rect bounds = context.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        float density = context.getResources().getDisplayMetrics().density;
        return device((int) (Math.min(bounds.width(), bounds.height()) / density), isFoldable(context));
    }

    public static DeviceShape layout(Context context) {
        Configuration config = context.getResources().getConfiguration();
        return layout(config.screenWidthDp);
    }

    public static boolean isFoldable(Context context) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE);
    }
}
