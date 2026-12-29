package com.limelight.folddesk.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Looper;

import org.robolectric.Shadows;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowSigningInfo;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

/** 127.0.0.1에만 여는 가짜 GitHub. 배포 정보 하나와 파일 하나를 내준다. */
public final class FakeGitHub implements AutoCloseable {
    public static final String INSTALLED = "0.4.0";

    private final ServerSocket server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
    private final Context context;
    public final List<String> requests = new CopyOnWriteArrayList<>();
    public final byte[] apk = new byte[300_000];
    public final String sha;
    /** 배포 정보. null이면 404 */
    public volatile String release;
    public volatile int fileStatus = 200;
    /** 파일을 이만큼만 보내고 끊는다. */
    volatile int cutAt = Integer.MAX_VALUE;
    /** 있으면 파일을 반쯤 보내고 기다린다. */
    volatile CountDownLatch gate;

    public FakeGitHub(Context context) throws Exception {
        this.context = context;
        new Random(1).nextBytes(apk);
        apk[0] = 'P';
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) {
            hex.append(String.format("%02x", b));
        }
        sha = hex.toString();
        reset(context);
        Updater.api = Updater.site = "http://127.0.0.1:" + server.getLocalPort();
        PackageInfo installed = Shadows.shadowOf(context.getPackageManager())
                .getInternalMutablePackageInfo(context.getPackageName());
        installed.versionName = INSTALLED;
        installed.setLongVersionCode(4);
        installed.signingInfo = signedBy(1);
        file(context.getPackageName(), 5, 1);
        release = json("v0.5.0", "");
        Thread thread = new Thread(this::serve, "Fake GitHub");
        thread.setDaemon(true);
        thread.start();
    }

    /** 앞 시험이 남긴 것을 지우고, 진짜 GitHub 대신 닫힌 포트를 보게 한다. */
    public static void reset(Context context) {
        Updater.holders.clear();
        Updater.hold(context, false);
        Updater.api = Updater.site = "http://127.0.0.1:9";
        Updater.clean(context);
        Updater.prefs(context).edit().putLong(Updater.CHECKED, System.currentTimeMillis()).commit();
    }

    /** 확인한 지 오래된 것으로 만든다. */
    public static void makeDue(Context context) {
        Updater.prefs(context).edit().remove(Updater.CHECKED).commit();
    }

    public static boolean isHeld() {
        return Updater.held;
    }

    public static Updater.State state(Updater.Phase phase, int percent, int note, int code, boolean installs) {
        return new Updater.State(phase, new Release("0.5.0", "", "", 24_600_000), percent, note, code, installs);
    }

    static SigningInfo signedBy(int key) {
        SigningInfo info = Shadow.newInstanceOf(SigningInfo.class);
        Shadow.<ShadowSigningInfo>extract(info).setSignatures(new Signature[]{new Signature(new byte[]{(byte) key})});
        return info;
    }

    /** 받은 파일을 안드로이드가 읽었을 때 나올 내용 */
    void file(String name, int code, int key) {
        PackageInfo info = new PackageInfo();
        info.packageName = name;
        info.setLongVersionCode(code);
        info.signingInfo = signedBy(key);
        Shadows.shadowOf(context.getPackageManager()).setPackageArchiveInfo(Updater.file(context).getPath(), info);
    }

    String files() {
        return Updater.site + "/Nemy131/FoldDesk/releases/download/";
    }

    String json(String tag, String more) {
        return json(tag, more, asset("FoldDesk-0.5.0.apk", files() + tag + "/FoldDesk-0.5.0.apk", "sha256:" + sha,
                apk.length));
    }

    static String json(String tag, String more, String assets) {
        return "{\"tag_name\":\"" + tag + "\"," + more + "\"assets\":[" + assets + "]}";
    }

    static String asset(String name, String url, String digest, long size) {
        return "{\"name\":\"" + name + "\",\"browser_download_url\":\"" + url + "\",\"digest\":"
                + (digest == null ? "null" : "\"" + digest + "\"") + ",\"size\":" + size + "}";
    }

    public int checks() {
        return count("/releases/latest");
    }

    public int downloads() {
        return count(".apk");
    }

    private int count(String end) {
        int count = 0;
        for (String path : requests) {
            count += path.endsWith(end) ? 1 : 0;
        }
        return count;
    }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket socket = server.accept()) {
                answer(socket);
            } catch (IOException | InterruptedException ignored) {
                // 앱이 먼저 끊었거나 시험이 끝났다
            }
        }
    }

    private void answer(Socket socket) throws IOException, InterruptedException {
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        String first = in.readLine();
        if (first == null) {
            return;
        }
        String path = first.split(" ")[1];
        for (String line; (line = in.readLine()) != null && !line.isEmpty(); ) { }
        requests.add(path);
        OutputStream out = socket.getOutputStream();
        if (path.endsWith(".apk")) {
            head(out, fileStatus, "application/octet-stream", fileStatus == 200 ? apk.length : 0);
            if (fileStatus == 200) {
                int half = apk.length / 2, end = Math.min(cutAt, apk.length);
                out.write(apk, 0, Math.min(half, end));
                out.flush();
                if (gate != null) {
                    gate.await();
                }
                if (end > half) {
                    out.write(apk, half, end - half);
                }
            }
        } else {
            byte[] body = release == null ? new byte[0] : release.getBytes(StandardCharsets.UTF_8);
            head(out, release != null && path.equals("/repos/Nemy131/FoldDesk/releases/latest") ? 200 : 404,
                    "application/json; charset=utf-8", body.length);
            out.write(body);
        }
        out.flush();
        if (cutAt < apk.length) {
            Thread.sleep(300);
            return;
        }
        // 여기서 먼저 닫으면 PC의 광고 차단 프로그램이 전하던 내용을 잃는 일이 있어, 받는 쪽이 닫기를 기다린다
        socket.setSoTimeout(5000);
        in.read();
    }

    private static void head(OutputStream out, int status, String type, int length) throws IOException {
        out.write(("HTTP/1.1 " + status + " X\r\nContent-Type: " + type + "\r\nContent-Length: " + length + "\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
    }

    public static void waitUntil(String what, BooleanSupplier done) throws Exception {
        for (int i = 0; i < 1000; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("기다려도 안 됨: " + what);
    }

    @Override
    public void close() throws IOException {
        if (gate != null) {
            gate.countDown();
        }
        server.close();
        reset(context);
        File file = Updater.file(context);
        if (file.exists()) {
            throw new IOException("남은 파일 " + file);
        }
    }
}
