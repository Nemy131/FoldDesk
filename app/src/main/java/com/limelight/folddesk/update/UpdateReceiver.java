package com.limelight.folddesk.update;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 설치 결과와 "이 앱이 새 버전으로 바뀜"을 받는다. 밖에 열려 있지 않아 다른 앱은 보낼 수 없다. */
public final class UpdateReceiver extends BroadcastReceiver {
    static final String RESULT = "com.limelight.folddesk.update.RESULT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            Updater.clean(context);
        } else if (RESULT.equals(intent.getAction())) {
            Updater.get(context).onResult(intent);
        }
    }
}
