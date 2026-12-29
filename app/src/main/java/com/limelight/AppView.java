package com.limelight;

import com.limelight.folddesk.front.AppListActivity;
import com.limelight.nvstream.http.NvApp;

/** 앱 목록. 바로가기가 이 이름으로 열므로 이름은 그대로 두고, 내용은 AppListActivity에 있다. */
public class AppView extends AppListActivity {
    public static class AppObject {
        public final NvApp app;
        public boolean isRunning;
        public boolean isHidden;

        public AppObject(NvApp app) {
            if (app == null) {
                throw new IllegalArgumentException("app must not be null");
            }
            this.app = app;
        }

        @Override
        public String toString() {
            return app.getAppName();
        }
    }
}
