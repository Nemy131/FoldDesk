package com.limelight.folddesk.front;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;

import com.limelight.computers.ComputerManagerService;
import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;

/** PC 목록을 맡은 서비스와의 연결. 준비가 끝나면 화면 스레드에서 알린다. */
public final class ManagerLink implements ServiceConnection {
    private final Activity activity;
    private final Runnable onReady;
    private volatile ComputerManagerBinder binder;
    private boolean bound;

    public ManagerLink(Activity activity, Runnable onReady) {
        this.activity = activity;
        this.onReady = onReady;
    }

    public void bind() {
        bound = activity.bindService(new Intent(activity, ComputerManagerService.class), this,
                Context.BIND_AUTO_CREATE);
    }

    public void unbind() {
        if (bound) {
            bound = false;
            activity.unbindService(this);
        }
    }

    /** 아직 준비되지 않았으면 null */
    public ComputerManagerBinder get() {
        return binder;
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        if (!(service instanceof ComputerManagerBinder)) {
            return;
        }
        ComputerManagerBinder ready = (ComputerManagerBinder) service;
        // 기다리는 동안 화면이 멈추지 않게 따로 기다린다
        new Thread(() -> {
            ready.waitForReady();
            binder = ready;
            activity.runOnUiThread(() -> {
                if (!activity.isDestroyed()) {
                    onReady.run();
                }
            });
        }, "Computer manager wait").start();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        binder = null;
    }
}
