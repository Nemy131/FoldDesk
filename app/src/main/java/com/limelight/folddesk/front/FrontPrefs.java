package com.limelight.folddesk.front;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

/** 새 화면들이 쓰는 저장값. */
public final class FrontPrefs {
    /** 기본 저장소에 두는 설정 */
    public static final String FOLD_SIZE = "folddesk_fold_size";
    public static final String NOW_SLOT = "folddesk_now_slot";
    public static final String AUTO_CONNECT = "folddesk_auto_connect";
    public static final String LAST_SCREEN = "folddesk_last_screen";
    public static final String AUTO_UPDATE = "folddesk_auto_update";
    public static final String FOLD_TIP_SEEN = "folddesk_fold_tip_seen";
    /** Game.java의 PREF_QUALITY와 같은 이름과 값 (0 자동, 1 고화질, 2 데이터 절약) */
    public static final String QUALITY = "folddesk_quality";

    /** 도구 막대와 함께 쓰는 저장소 */
    public static final String TOOLBAR_FILE = "folddesk_toolbar";

    private static final String HEIGHT = "height_";
    private static final String DRAG = "drag_";

    private static final String FILE = "folddesk_front";
    private static final String LAST_PC = "last_pc";
    private static final String SEEN = "seen_";
    private static final long SEEN_STEP_MS = 30_000;

    private FrontPrefs() { }

    public static SharedPreferences main(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    public static SharedPreferences toolbar(Context context) {
        return context.getSharedPreferences(TOOLBAR_FILE, Context.MODE_PRIVATE);
    }

    private static SharedPreferences front(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String defaultSide(DeviceShape shape) {
        return shape == DeviceShape.TAB ? "left" : "right";
    }

    public static String side(Context context, DeviceShape shape) {
        return "left".equals(toolbar(context).getString("side_" + shape.key, defaultSide(shape))) ? "left" : "right";
    }

    public static String height(Context context, DeviceShape shape) {
        String height = toolbar(context).getString(HEIGHT + shape.key, "mid");
        return "top".equals(height) || "bottom".equals(height) ? height : "mid";
    }

    /** 원격 화면에서 손잡이를 끌어 높이를 옮겼는지. 도구 막대가 읽는 것과 같은 규칙("높이:거리")이다. */
    public static boolean isHeightMoved(Context context, DeviceShape shape) {
        String saved = toolbar(context).getString(DRAG + shape.key, "");
        String height = toolbar(context).getString(HEIGHT + shape.key, "mid");
        if (!saved.startsWith(height + ":")) {
            return false;
        }
        try {
            Float.parseFloat(saved.substring(height.length() + 1));
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static void setSide(Context context, DeviceShape shape, String side) {
        toolbar(context).edit().putString("side_" + shape.key, side).apply();
    }

    /** 끌어 옮긴 자리가 높이보다 우선하므로, 높이를 고르면(같은 값이라도) 옮긴 자리는 지운다. */
    public static void setHeight(Context context, DeviceShape shape, String height) {
        toolbar(context).edit().putString(HEIGHT + shape.key, height).remove(DRAG + shape.key).apply();
    }

    public static String lastPc(Context context) {
        return front(context).getString(LAST_PC, null);
    }

    public static void setLastPc(Context context, String uuid) {
        if (uuid != null && !uuid.equals(lastPc(context))) {
            front(context).edit().putString(LAST_PC, uuid).apply();
        }
    }

    /** PC가 마지막으로 응답한 시각. 모르면 0. */
    public static long lastSeen(Context context, String uuid) {
        return front(context).getLong(SEEN + uuid, 0);
    }

    public static void seen(Context context, String uuid, long now) {
        if (Math.abs(now - lastSeen(context, uuid)) >= SEEN_STEP_MS) {
            front(context).edit().putLong(SEEN + uuid, now).apply();
        }
    }

    public static void forgetPc(Context context, String uuid) {
        SharedPreferences.Editor editor = front(context).edit().remove(SEEN + uuid);
        if (uuid.equals(lastPc(context))) {
            editor.remove(LAST_PC);
        }
        editor.apply();
    }
}
