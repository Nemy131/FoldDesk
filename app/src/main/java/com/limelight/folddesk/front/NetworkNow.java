package com.limelight.folddesk.front;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;

import com.limelight.R;
import com.limelight.utils.NetHelper;

/** 이 기기가 지금 쓰는 네트워크를 말로 적는다. */
public final class NetworkNow {
    private NetworkNow() { }

    /** 예: "Wi-Fi, VPN 켜짐". 연결이 없으면 "연결 없음". */
    public static String describe(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps = manager == null || manager.getActiveNetwork() == null ? null
                : manager.getNetworkCapabilities(manager.getActiveNetwork());
        if (caps == null) {
            return context.getString(R.string.ff_net_none);
        }
        // VPN은 밑에 깔린 네트워크의 종류도 함께 알려 준다
        int kind = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? R.string.ff_net_wifi
                : caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? R.string.ff_net_ethernet
                : caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? R.string.ff_net_mobile
                : R.string.ff_net_other;
        return context.getString(NetHelper.isActiveNetworkVpn(context) ? R.string.ff_net_vpn_on
                : R.string.ff_net_vpn_off, context.getString(kind));
    }
}
