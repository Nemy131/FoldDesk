package com.limelight.folddesk.front;

import com.limelight.nvstream.http.NvApp;

import java.util.List;

/** 첫 화면의 판단. 화면 없이 시험한다. */
public final class HomeRules {
    /** Sunshine이 바탕화면에 붙이는 이름 (NvConnection의 DESKTOP_APP_NAME과 같음) */
    static final String DESKTOP = "Desktop";
    /** 번호만 알고 이름을 모르는 앱 */
    static final String UNKNOWN_APP = "app";

    private HomeRules() { }

    public enum Open {
        /** 바로 연다. 이미 바탕화면이 실행 중이면 이어서 연다. */
        START,
        /** 다른 앱이 실행 중이라 끝내도 되는지 묻는다. */
        ASK_QUIT,
        /** 바탕화면이 목록에 없어 앱 목록에서 고르게 한다. */
        APP_LIST
    }

    public static NvApp findDesktop(List<NvApp> apps) {
        if (apps != null) {
            for (NvApp app : apps) {
                if (isDesktop(app.getAppName())) {
                    return app;
                }
            }
        }
        return null;
    }

    static boolean isDesktop(String name) {
        return name != null && DESKTOP.equalsIgnoreCase(name.trim());
    }

    public static Open decide(NvApp desktop, int runningGameId) {
        if (desktop == null) {
            return Open.APP_LIST;
        }
        return runningGameId == 0 || runningGameId == desktop.getAppId() ? Open.START : Open.ASK_QUIT;
    }

    /** 등록된 PC 가운데 마지막에 쓴 것, 없으면 첫 번째. 등록된 PC가 없으면 null. */
    public static String pickPc(List<String> registered, String last) {
        if (registered.isEmpty()) {
            return null;
        }
        return last != null && registered.contains(last) ? last : registered.get(0);
    }

    /**
     * 앱을 열면 바로 연결할지. 런처에서 새로 연 첫 화면에서만 참이다.
     * 연결을 끊고 돌아오거나, 화면이 다시 만들어지거나, 바로가기로 들어오면 연결하지 않는다.
     */
    public static boolean autoConnect(boolean enabled, boolean fromLauncher, boolean restored,
                                      boolean crashedLastTime) {
        return enabled && fromLauncher && !restored && !crashedLastTime;
    }
}
