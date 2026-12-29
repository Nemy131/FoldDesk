package com.limelight.folddesk.front;

import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.utils.ServerHelper;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;

/** 넣은 주소로 PC를 찾아 더한다. 네트워크를 쓰므로 화면 스레드에서 부르지 않는다. (AddComputerManually의 규칙) */
final class PcAdder {
    enum Problem { BAD_ADDRESS, WRONG_NETWORK, BLOCKED, NO_ANSWER }

    static final class Result {
        final ComputerDetails computer;
        final Problem problem;

        private Result(ComputerDetails computer, Problem problem) {
            this.computer = computer;
            this.problem = problem;
        }
    }

    private PcAdder() { }

    /** 192.168.0.24, 192.168.0.24:47989, my-pc, [::1]:47989, ::1 을 모두 받는다. 읽을 수 없으면 null. */
    static ComputerDetails.AddressTuple parse(String input) {
        // 앞의 것은 IPv6가 아닌 주소와 괄호가 있는 IPv6, 뒤의 것은 괄호가 없는 IPv6
        for (String text : new String[]{"moonlight://" + input, "moonlight://[" + input + "]"}) {
            try {
                URI uri = new URI(text);
                if (uri.getHost() != null && !uri.getHost().isEmpty()) {
                    return new ComputerDetails.AddressTuple(uri.getHost(),
                            uri.getPort() == -1 ? NvHTTP.DEFAULT_HTTP_PORT : uri.getPort());
                }
            } catch (URISyntaxException | IllegalArgumentException ignored) {
                // 다음 방식으로 읽어 본다
            }
        }
        return null;
    }

    static Result add(ComputerManagerBinder binder, String input) throws InterruptedException {
        ComputerDetails.AddressTuple address = parse(input);
        if (address == null) {
            return new Result(null, Problem.BAD_ADDRESS);
        }
        ComputerDetails details = new ComputerDetails();
        details.manualAddress = address;
        try {
            if (binder.addComputerBlocking(details)) {
                return new Result(details, null);
            }
        } catch (IllegalArgumentException e) {
            // OkHttp가 이름을 받아들이지 않은 경우
            return new Result(null, Problem.BAD_ADDRESS);
        }
        if (isOtherLocalNetwork(address.address)) {
            return new Result(null, Problem.WRONG_NETWORK);
        }
        int blocked = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443,
                MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989);
        return new Result(null, blocked != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && blocked != 0
                ? Problem.BLOCKED : Problem.NO_ANSWER);
    }

    /** 집 안에서만 쓰는 주소인데 이 기기가 그 네트워크에 있지 않은지 */
    private static boolean isOtherLocalNetwork(String host) {
        try {
            InetAddress target = InetAddress.getByName(host);
            if (!(target instanceof Inet4Address) || !target.isSiteLocalAddress()) {
                return false;
            }
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (InterfaceAddress own : network.getInterfaceAddresses()) {
                    if (own.getAddress() instanceof Inet4Address && own.getAddress().isSiteLocalAddress()
                            && samePrefix(target.getAddress(), own.getAddress().getAddress(), own.getNetworkPrefixLength())) {
                        return false;
                    }
                }
            }
            return true;
        } catch (Exception e) {
            // 일부 기기는 getNetworkInterfaces()에서 NullPointerException을 낸다
            return false;
        }
    }

    static boolean samePrefix(byte[] a, byte[] b, int bits) {
        for (int i = 0; i < Math.min(bits, a.length * 8); i++) {
            int mask = 0x80 >> (i % 8);
            if ((a[i / 8] & mask) != (b[i / 8] & mask)) {
                return false;
            }
        }
        return true;
    }
}
