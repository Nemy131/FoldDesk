package com.limelight.folddesk.front;

import android.app.ActivityManager;
import android.content.Context;

import com.limelight.AppView;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.nvstream.wol.WakeOnLanSender;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;

import java.io.IOException;

/** 첫 화면과 등록 화면이 함께 쓰는 PC 동작. */
final class PcActions {
    private PcActions() { }

    /** 지금 상태를 보여 주는 화면에서 깨운다. 응답하는 PC에는 보내지 않는다. */
    static void wake(FrontActivity activity, ComputerDetails computer) {
        if (computer != null && computer.state == ComputerDetails.State.ONLINE) {
            activity.say(activity.getString(R.string.ff_wake_already));
        } else {
            sendWake(activity, computer);
        }
    }

    /** 상태를 보지 않고 신호를 보낸다. 연결에 실패한 뒤에는 저장된 상태가 오래된 것일 수 있다. */
    static void sendWake(FrontActivity activity, ComputerDetails computer) {
        if (computer == null) {
            activity.say(activity.getString(R.string.error_manager_not_running));
        } else if (computer.macAddress == null) {
            activity.say(activity.getString(R.string.ff_wake_no_mac));
        } else {
            new Thread(() -> {
                int message;
                try {
                    WakeOnLanSender.sendWolPacket(computer);
                    message = R.string.ff_wake_sent;
                } catch (IOException e) {
                    message = R.string.ff_wake_failed;
                }
                int result = message;
                activity.runOnUiThread(() -> activity.say(activity.getString(result)));
            }, "Wake PC").start();
        }
    }

    static void details(FrontActivity activity, ComputerDetails computer) {
        new FdSheet(activity, activity.getString(R.string.ff_details)).small(computer.toString()).closeButton().show();
    }

    /** 필요한 포트가 막혔는지 외부 점검 서버로 알아본다. */
    static void testNetwork(FrontActivity activity) {
        FdSheet waiting = new FdSheet(activity, activity.getString(R.string.ff_nettest))
                .text(activity.getString(R.string.ff_nettest_wait)).closeButton().show();
        new Thread(() -> {
            int result = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443,
                    MoonBridge.ML_PORT_FLAG_ALL);
            String text;
            if (result == MoonBridge.ML_TEST_RESULT_INCONCLUSIVE) {
                text = activity.getString(R.string.nettest_text_inconclusive);
            } else if (result == 0) {
                text = activity.getString(R.string.nettest_text_success);
            } else {
                text = activity.getString(R.string.nettest_text_failure) + MoonBridge.stringifyPortFlags(result, "\n");
            }
            activity.runOnUiThread(() -> {
                // 기다리다 닫았으면 결과를 띄우지 않는다
                if (waiting.isShowing()) {
                    new FdSheet(activity, activity.getString(R.string.ff_nettest)).text(text).closeButton().show();
                }
            });
        }, "Network test").start();
    }

    static void confirmDelete(FrontActivity activity, ComputerManagerBinder binder, ComputerDetails computer,
                              Runnable back, Runnable done) {
        if (ActivityManager.isUserAMonkey()) {
            LimeLog.info("Ignoring delete PC request from monkey");
            return;
        }
        new FdSheet(activity, activity.getString(R.string.ff_delete_ask))
                .text(activity.getString(LastScreen.isEnabled(activity) ? R.string.ff_delete_text_picture
                        : R.string.ff_delete_text))
                .confirm(activity.getString(R.string.ff_back), back,
                        activity.getString(R.string.ff_delete), R.drawable.fdi_trash, () -> {
                            if (binder == null) {
                                activity.say(activity.getString(R.string.error_manager_not_running));
                                return;
                            }
                            delete(activity, binder, computer);
                            done.run();
                        })
                .show();
    }

    private static void delete(FrontActivity activity, ComputerManagerBinder binder, ComputerDetails computer) {
        binder.removeComputer(computer);
        forget(activity, computer.uuid);
        new ShortcutHelper(activity).disableComputerShortcut(computer, activity.getString(R.string.scut_deleted_pc));
    }

    /** 이 PC에 대해 이 기기에 남긴 것을 지운다. */
    static void forget(Context context, String uuid) {
        new DiskAssetLoader(context).deleteAssetsForComputer(uuid);
        context.getSharedPreferences(AppView.HIDDEN_APPS_PREF_FILENAME, Context.MODE_PRIVATE)
                .edit().remove(uuid).apply();
        LastScreen.delete(context, uuid);
        FrontPrefs.forgetPc(context, uuid);
    }

    static FdSheet foldTip(FrontActivity activity) {
        return new FdSheet(activity, activity.getString(R.string.ff_foldtip))
                .text(activity.getString(R.string.ff_foldtip_once))
                .steps(java.util.Arrays.asList(activity.getString(R.string.ff_foldtip_1),
                        activity.getString(R.string.ff_foldtip_2), activity.getString(R.string.ff_foldtip_3)))
                .closeButton().show();
    }
}
