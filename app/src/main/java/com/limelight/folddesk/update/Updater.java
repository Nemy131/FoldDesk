package com.limelight.folddesk.update;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.folddesk.front.FrontPrefs;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 공개 배포 저장소에서 새 버전을 찾아 받아 두고, 사용자가 누르면 설치한다.
 * 상태는 메인 스레드에서만 바꾸고, 통신과 파일 일은 스레드 하나가 차례로 한다.
 */
public final class Updater {
    /** 배포 저장소. 바꿀 때는 이 줄만 고친다. release.sh도 여기서 읽는다. */
    private static final String REPO = "Nemy131/FoldDesk";
    /** 시험에서 127.0.0.1의 가짜 서버로 바꾼다. */
    static String api = "https://api.github.com", site = "https://github.com";

    static final long CHECK_EVERY_MS = 6 * 3600_000L;
    /** 첫 화면이 앞에 있는데 이만큼 결과가 없으면 맡긴 설치가 아직 있는지 본다. */
    static final long NO_RESULT_MS = 15_000;
    /** 설치가 끝나지 않아도 이 시간이 지나면 PC 연결을 막지 않는다. 연결하면 맡긴 설치를 거둔다. */
    static final long BLOCK_MS = 120_000;

    static final String PREFS = "folddesk_update", CHECKED = "checked", BLOCKED = "blocked";
    private static final String VERSION = "version", URL_KEY = "url", SHA = "sha", SIZE = "size";

    public enum Phase {
        /** 새 버전이 없거나 아직 모른다. */
        NONE,
        /** 새 버전이 있고 아직 받지 않았다. */
        AVAILABLE,
        DOWNLOADING,
        /** 받아서 확인까지 마쳤다. */
        READY,
        INSTALLING,
        /** 시스템의 설치 확인 창을 띄워야 하거나, 띄웠는데 결과가 오지 않는다. */
        CONFIRM,
        FAILED
    }

    /** 화면에 보일 상태. 글은 화면이 자기 언어로 만든다. */
    public static final class State {
        public final Phase phase;
        public final String version;
        public final long size;
        public final int percent;
        /** 상태 대신 보일 글. 0이면 없다. */
        public final int note, code;
        /** 단추를 누르면 받기가 아니라 설치를 하는지 */
        public final boolean installs;

        State(Phase phase, Release release, int percent, int note, int code, boolean installs) {
            this.phase = phase;
            this.version = release == null ? null : release.version;
            this.size = release == null ? 0 : release.size;
            this.percent = percent;
            this.note = note;
            this.code = code;
            this.installs = installs;
        }
    }

    /** "지금 확인"의 결과 */
    public interface Answer {
        /** text에는 새 버전 이름이나 오류 번호 하나가 들어갈 수 있다. */
        void onAnswer(int text, Object value);
    }

    /** 까닭을 아는 실패. code는 받은 오류 번호다. */
    private static final class Problem extends Exception {
        final int text, code;

        Problem(int text, int code) {
            super("problem " + code);
            this.text = text;
            this.code = code;
        }

        /** 같은 파일을 다시 받아도 같은 실패인지 */
        boolean repeats() {
            return text == R.string.ff_update_fail_changed || text == R.string.ff_update_fail_other
                    || text == R.string.ff_update_fail_signer || text == R.string.ff_update_fail_refused;
        }
    }

    /** 원격 화면이 열려 받기나 설치 준비를 멈춘다. */
    private static final class Held extends Exception { }

    // ---- 방해하면 안 되는 일 ----

    static final Set<Object> holders = Collections.newSetFromMap(new WeakHashMap<>());
    static volatile boolean held;

    /** 원격 화면이나 등록이 시작되고 끝날 때 메인 스레드에서 부른다. 그동안은 확인하지도, 받지도, 설치하지도 않는다. */
    public static void hold(Object who, boolean on) {
        synchronized (holders) {
            if (on) {
                holders.add(who);
            } else {
                holders.remove(who);
            }
            held = !holders.isEmpty();
        }
        Updater updater = instance;
        if (updater == null) {
            return;
        }
        if (on) {
            updater.withdraw();
        } else if (!held) {
            updater.main.post(updater::freed);
        }
    }

    /**
     * 설치가 끝나면 앱이 닫혀 원격 화면도 끊기므로, 시스템에 맡긴 설치를 거둔다.
     * 시스템이 이미 파일을 바꾸기 시작했으면 거둬지지 않고, 그때는 연결이 끊길 수 있다.
     */
    private void withdraw() {
        if (session != -1) {
            abandon(session);
            forget();
            set(Phase.READY, R.string.ff_update_held);
        }
    }

    /** 원격 화면은 첫 화면이 앞에 나온 뒤에야 없어지므로, 미뤄 둔 일을 여기서도 이어 한다. */
    private void freed() {
        if (held) {
            return;
        }
        if (state.note == R.string.ff_update_held) {
            set(state.phase, 0);
        }
        next();
    }

    // ---- 상태 ----

    private static volatile Updater instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor work = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(task, "Updater"));
    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Answer> waiting = new ArrayList<>();
    private Release release;
    private State state = new State(Phase.NONE, null, 0, 0, 0, false);
    private boolean busy, checking;
    /** 스스로 받다가 실패했다. 다음 확인 때까지는 스스로 다시 받지 않는다. */
    private boolean gaveUp;
    /** 확인하는 동안 단추를 누른 버전과, 그 단추가 설치였는지 */
    private Release pressed;
    private boolean pressedInstall;
    /** 앞에 나와 있는 첫 화면 */
    private Activity front;
    /** 시스템이 보낸 설치 확인 창. 답이 올 때까지 둔다. */
    private Intent confirm;
    private boolean confirmShown;
    private long installingSince;
    /** 시스템에 맡긴 설치. 메인 스레드에서만 읽고 쓴다. 맡기기 전과 끝난 뒤에는 -1이다. */
    private int session = -1;
    private final Runnable noResult = this::noResult;

    public static Updater get(Context context) {
        if (instance == null || instance.app != context.getApplicationContext()) {
            instance = new Updater(context.getApplicationContext());
        }
        return instance;
    }

    private Updater(Context app) {
        this.app = app;
        work.allowCoreThreadTimeOut(true);
        restore();
    }

    /** 앱이 다시 시작돼도 6시간 안에는 다시 묻지 않으므로, 찾아 둔 새 버전을 기억해 둔다. */
    private void restore() {
        SharedPreferences saved = prefs(app);
        String version = saved.getString(VERSION, null);
        if (version == null) {
            return;
        }
        if (!Release.newer("v" + version, "v" + installedVersion(app))) {
            clean(app);
            return;
        }
        release = new Release(version, saved.getString(URL_KEY, ""), saved.getString(SHA, ""), saved.getLong(SIZE, 0));
        Release found = release;
        busy = true;
        work.execute(() -> {
            boolean have = have(found);
            main.post(() -> {
                busy = false;
                set(have ? Phase.READY : Phase.AVAILABLE, 0);
                next();
            });
        });
    }

    private void remember(Release found) {
        release = found;
        prefs(app).edit().putString(VERSION, found.version).putString(URL_KEY, found.url).putString(SHA, found.sha)
                .putLong(SIZE, found.size).apply();
    }

    /** 받은 파일과 기억해 둔 새 버전을 지운다. */
    static void clean(Context context) {
        prefs(context).edit().remove(VERSION).remove(URL_KEY).remove(SHA).remove(SIZE).apply();
        delete(file(context));
    }

    private static void delete(File file) {
        if (file.exists() && !file.delete()) {
            LimeLog.warning("Could not delete " + file.getName());
        }
    }

    static File file(Context context) {
        return new File(context.getCacheDir(), "folddesk-update.apk");
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String installedVersion(Context context) {
        try {
            String name = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            return name == null ? "" : name;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    public State state() {
        return state;
    }

    public boolean isChecking() {
        return checking;
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private void changed() {
        for (Runnable listener : new ArrayList<>(listeners)) {
            listener.run();
        }
    }

    private void set(Phase phase, int note) {
        set(new State(phase, release, 0, note, 0, phase == Phase.READY || phase == Phase.CONFIRM));
    }

    private void set(State next) {
        if (next.phase == Phase.INSTALLING && state.phase != Phase.INSTALLING) {
            installingSince = SystemClock.elapsedRealtime();
        }
        state = next;
        changed();
    }

    private void fail(Problem problem, boolean installs) {
        LimeLog.warning("Update failed: " + app.getResources().getResourceEntryName(problem.text) + " " + problem.code);
        set(new State(Phase.FAILED, release, 0, problem.text, problem.code, installs));
    }

    private void block(Release bad) {
        prefs(app).edit().putString(BLOCKED, bad.sha).apply();
    }

    // ---- 첫 화면 ----

    /** 첫 화면이 앞에 나왔다. */
    public void resume(Activity home) {
        front = home;
        if (state.note == R.string.ff_update_permission && app.getPackageManager().canRequestPackageInstalls()) {
            set(state.phase, 0);
        }
        if (confirm != null && !confirmShown) {
            showConfirm();
        } else if (session != -1) {
            if (confirmShown) {
                // 확인 창에 머문 시간은 세지 않는다
                installingSince = SystemClock.elapsedRealtime();
            }
            watch();
        }
        next();
    }

    public void pause(Activity home) {
        if (front == home) {
            front = null;
            // 확인 창이 떠 있는 동안 접고 펴면 첫 화면이 잠깐 나왔다가 다시 멈춘다. 그 시간은 세지 않는다
            main.removeCallbacks(noResult);
        }
    }

    /** 첫 화면이 앞에 있을 때 스스로 하는 일: 6시간에 한 번 확인하고, 종량제가 아니면 받아 둔다. */
    private void next() {
        if (front == null || busy || held || state.phase == Phase.INSTALLING || state.phase == Phase.CONFIRM
                || !FrontPrefs.main(app).getBoolean(FrontPrefs.AUTO_UPDATE, true) || network().getActiveNetwork() == null) {
            return;
        }
        long now = System.currentTimeMillis(), checked = prefs(app).getLong(CHECKED, 0);
        if (now - checked >= CHECK_EVERY_MS || now < checked) {
            check();
        } else if (state.phase == Phase.AVAILABLE && !gaveUp && mayFetch()) {
            download(false);
        }
    }

    /** 사용자가 누르지 않아도 받아 두어도 되는지 */
    private boolean mayFetch() {
        return !network().isActiveNetworkMetered() && !release.sha.equals(prefs(app).getString(BLOCKED, null));
    }

    private ConnectivityManager network() {
        return app.getSystemService(ConnectivityManager.class);
    }

    // ---- 확인 ----

    /** 사용자가 "지금 확인"을 눌렀다. */
    public void checkNow(Answer answer) {
        if (held) {
            answer.onAnswer(R.string.ff_update_check_held, null);
        } else if (busy && !checking || state.phase == Phase.INSTALLING || state.phase == Phase.CONFIRM) {
            // 이미 찾은 새 버전을 받거나 설치하는 중이다
            answer.onAnswer(R.string.ff_update_found, release.version);
        } else {
            waiting.add(answer);
            if (!busy) {
                check();
            }
        }
    }

    private void check() {
        busy = checking = true;
        prefs(app).edit().putLong(CHECKED, System.currentTimeMillis()).apply();
        changed();
        String installed = installedVersion(app);
        work.execute(() -> {
            Release found = null;
            boolean have = false;
            int text;
            Object value = null;
            boolean known = true;
            try {
                JSONObject json = new JSONObject(ask(api + "/repos/" + REPO + "/releases/latest"));
                if (!Release.isNew(json, installed)) {
                    text = R.string.ff_update_none;
                    value = installed;
                } else {
                    found = Release.pick(json, site + "/" + REPO + "/releases/download/");
                    if (found == null) {
                        text = R.string.ff_update_no_file;
                        value = json.getString("tag_name").substring(1);
                    } else {
                        text = R.string.ff_update_found;
                        value = found.version;
                        have = have(found);
                    }
                }
            } catch (Problem e) {
                known = false;
                text = e.text;
                value = e.code;
            } catch (JSONException e) {
                known = false;
                text = R.string.ff_update_check_unreadable;
            } catch (IOException e) {
                LimeLog.warning("Update check failed: " + e);
                known = false;
                text = R.string.ff_update_check_offline;
            } catch (RuntimeException e) {
                LimeLog.warning("Update check failed: " + e);
                known = false;
                text = R.string.ff_update_check_failed;
            }
            Release next = found;
            boolean ready = have, answered = known;
            int result = text;
            Object detail = value;
            main.post(() -> checked(answered, next, ready, result, detail));
        });
    }

    private void checked(boolean answered, Release found, boolean have, int text, Object value) {
        busy = checking = false;
        Release wanted = pressed;
        pressed = null;
        if (!answered) {
            changed();
            if (wanted != null) {
                act();
            }
        } else if (found == null) {
            gaveUp = false;
            release = null;
            clean(app);
            set(Phase.NONE, 0);
        } else {
            gaveUp = false;
            remember(found);
            set(have ? Phase.READY : Phase.AVAILABLE, 0);
            // 누른 것과 다른 버전이거나 받아 둔 파일이 없어졌으면 누른 일을 이어 하지 않는다
            if (wanted != null && wanted.version.equals(found.version) && wanted.sha.equals(found.sha)
                    && pressedInstall == have) {
                act();
            } else if (!have && !held && mayFetch()) {
                download(false);
            }
        }
        List<Answer> asked = new ArrayList<>(waiting);
        waiting.clear();
        for (Answer answer : asked) {
            answer.onAnswer(text, value);
        }
    }

    private static String ask(String url) throws IOException, Problem {
        HttpURLConnection connection = open(url, R.string.ff_update_check_http);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int count; (count = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, count);
                if (out.size() > 1 << 20) {
                    throw new Problem(R.string.ff_update_check_unreadable, 0);
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection open(String url, int refused) throws IOException, Problem {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(20_000);
        connection.setRequestProperty("User-Agent", "FoldDesk-updater");
        try {
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new Problem(refused, code);
            }
            return connection;
        } catch (IOException | Problem e) {
            connection.disconnect();
            throw e;
        }
    }

    // ---- 받기 ----

    /** 첫 화면의 단추를 눌렀다. */
    public void act() {
        if (checking && release != null) {
            // 확인이 끝나면 checked()가 이어서 한다
            pressed = release;
            pressedInstall = state.installs;
            set(new State(state.phase, release, 0, R.string.ff_update_after_check, 0, state.installs));
            return;
        }
        if (busy) {
            return;
        }
        if (state.phase == Phase.CONFIRM) {
            showConfirm();
        } else if (state.installs) {
            install();
        } else if (state.phase == Phase.AVAILABLE || state.phase == Phase.FAILED) {
            download(true);
        }
    }

    /** asked는 사용자가 눌러서 받는지. 스스로 받다가 끊긴 것은 실패로 보이지 않는다. */
    private void download(boolean asked) {
        if (held) {
            set(Phase.AVAILABLE, R.string.ff_update_held);
            return;
        }
        busy = true;
        Release wanted = release;
        set(Phase.DOWNLOADING, 0);
        work.execute(() -> {
            Problem problem = null;
            boolean stopped = false;
            File file = file(app);
            try {
                fetch(wanted, file);
                verify(wanted, file);
            } catch (Held e) {
                stopped = true;
            } catch (Problem e) {
                problem = e;
            } catch (IOException e) {
                LimeLog.warning("Update download failed: " + e);
                problem = new Problem(R.string.ff_update_fail_cut, 0);
            } catch (RuntimeException e) {
                LimeLog.warning("Update download failed: " + e);
                problem = new Problem(R.string.ff_update_fail_download, 0);
            }
            if (problem != null || stopped) {
                delete(file);
            }
            Problem failure = problem;
            boolean paused = stopped;
            main.post(() -> {
                busy = false;
                if (failure == null) {
                    set(paused ? Phase.AVAILABLE : Phase.READY, 0);
                    // 멈춘 사이에 원격 화면이 이미 닫혔으면 이어서 받는다
                    next();
                    return;
                }
                if (failure.repeats()) {
                    block(wanted);
                }
                if (asked || failure.repeats()) {
                    fail(failure, false);
                } else {
                    gaveUp = true;
                    set(Phase.AVAILABLE, 0);
                }
            });
        });
    }

    private void fetch(Release wanted, File file) throws IOException, Problem, Held {
        // 받은 파일과 설치할 때 시스템이 만드는 사본이 함께 들어갈 자리
        if (app.getCacheDir().getUsableSpace() < wanted.size * 2) {
            throw new Problem(R.string.ff_update_fail_space, 0);
        }
        HttpURLConnection connection = open(wanted.url, R.string.ff_update_fail_http);
        try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[65536];
            long got = 0;
            int shown = 0;
            for (int count; (count = in.read(buffer)) > 0; ) {
                if (held) {
                    throw new Held();
                }
                got += count;
                if (got > wanted.size) {
                    throw new Problem(R.string.ff_update_fail_changed, 0);
                }
                out.write(buffer, 0, count);
                int percent = (int) (got * 100 / wanted.size);
                if (percent > shown) {
                    shown = percent;
                    main.post(() -> set(new State(Phase.DOWNLOADING, wanted, percent, 0, 0, false)));
                }
            }
            if (got < wanted.size) {
                throw new Problem(R.string.ff_update_fail_cut, 0);
            }
        } finally {
            connection.disconnect();
        }
    }

    private boolean have(Release wanted) {
        File file = file(app);
        if (!file.exists()) {
            return false;
        }
        try {
            verify(wanted, file);
            return true;
        } catch (IOException | Problem | RuntimeException e) {
            LimeLog.warning("Downloaded update is not usable: " + e);
            delete(file);
            return false;
        }
    }

    /** 배포된 그 파일이고, 이 앱의 더 새로운 판이고, 같은 키로 서명됐는지 본다. */
    private void verify(Release wanted, File file) throws IOException, Problem {
        if (file.length() != wanted.size || !wanted.sha.equals(hash(file))) {
            throw new Problem(R.string.ff_update_fail_changed, 0);
        }
        PackageManager packages = app.getPackageManager();
        int flags = PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo next = packages.getPackageArchiveInfo(file.getPath(), flags), now;
        try {
            now = packages.getPackageInfo(app.getPackageName(), flags);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException(e);
        }
        if (next == null || !app.getPackageName().equals(next.packageName)
                || next.getLongVersionCode() <= now.getLongVersionCode()) {
            throw new Problem(R.string.ff_update_fail_other, 0);
        }
        Set<Signature> signers = signers(next);
        if (signers.isEmpty() || !signers.equals(signers(now))) {
            throw new Problem(R.string.ff_update_fail_signer, 0);
        }
    }

    private static Set<Signature> signers(PackageInfo info) {
        Signature[] signers = info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        return signers == null ? Collections.emptySet() : new HashSet<>(Arrays.asList(signers));
    }

    static String hash(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            for (int count; (count = in.read(buffer)) > 0; ) {
                digest.update(buffer, 0, count);
            }
        }
        StringBuilder text = new StringBuilder();
        for (byte b : digest.digest()) {
            text.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        }
        return text.toString();
    }

    // ---- 설치 ----

    private void install() {
        if (held) {
            set(Phase.READY, R.string.ff_update_held);
            return;
        }
        if (!app.getPackageManager().canRequestPackageInstalls()) {
            set(Phase.READY, R.string.ff_update_permission);
            if (front != null) {
                try {
                    front.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + app.getPackageName())));
                } catch (ActivityNotFoundException e) {
                    LimeLog.warning("No install permission screen");
                }
            }
            return;
        }
        busy = true;
        // 여기서 번호를 지워야, 앞 시도를 버려서 오는 결과를 새 시도의 결과로 받지 않는다
        forget();
        Release wanted = release;
        set(Phase.INSTALLING, 0);
        work.execute(() -> {
            boolean have = false, stopped = false, broken = false;
            int made = -1;
            try {
                // 받아 둔 사이에 시스템이 캐시를 지웠을 수 있다
                have = have(wanted);
                if (have) {
                    made = prepare(file(app));
                }
            } catch (Held e) {
                stopped = true;
            } catch (IOException | RuntimeException e) {
                LimeLog.warning("Update install failed: " + e);
                broken = true;
            }
            boolean gone = !have, paused = stopped, failed = broken;
            int id = made;
            main.post(() -> {
                busy = false;
                if (failed) {
                    fail(new Problem(R.string.ff_update_fail_start, 0), true);
                } else if (gone && network().isActiveNetworkMetered()) {
                    set(Phase.AVAILABLE, 0);
                } else if (gone) {
                    download(true);
                } else if (paused || held) {
                    if (id != -1) {
                        abandon(id);
                    }
                    set(Phase.READY, held ? R.string.ff_update_held : 0);
                } else {
                    commit(id);
                }
            });
        });
    }

    private PackageInstaller installer() {
        return app.getPackageManager().getPackageInstaller();
    }

    private void abandon(int id) {
        try {
            installer().abandonSession(id);
        } catch (RuntimeException e) {
            LimeLog.warning("Install session " + id + ": " + e);
        }
    }

    /** 맡긴 설치를 잊는다. 그 뒤에 오는 결과는 보지 않는다. */
    private void forget() {
        session = -1;
        confirm = null;
        confirmShown = false;
        main.removeCallbacks(noResult);
    }

    /** 파일을 시스템에 넘기고 번호를 돌려준다. 설치는 아직 시작하지 않는다. */
    private int prepare(File file) throws IOException, Held {
        PackageInstaller installer = installer();
        // 끝나지 않은 앞 시도가 저장 공간을 차지하지 않게 한다
        for (PackageInstaller.SessionInfo old : installer.getMySessions()) {
            abandon(old.getSessionId());
        }
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        params.setSize(file.length());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = installer.createSession(params);
        boolean done = false;
        try (PackageInstaller.Session open = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(file); OutputStream out = open.openWrite("folddesk", 0, file.length())) {
                byte[] buffer = new byte[65536];
                for (int count; (count = in.read(buffer)) > 0; ) {
                    if (held) {
                        throw new Held();
                    }
                    out.write(buffer, 0, count);
                }
                open.fsync(out);
            }
            done = true;
            return id;
        } finally {
            if (!done) {
                abandon(id);
            }
        }
    }

    /** 메인 스레드에서 맡겨야 결과나 원격 화면이 번호를 정하는 사이에 끼어들지 못한다. */
    private void commit(int id) {
        session = id;
        try (PackageInstaller.Session open = installer().openSession(id)) {
            // 시스템이 결과를 채워 넣어야 해서 바꿀 수 있게 하고, 받을 곳은 우리 리시버로 못박는다
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0);
            open.commit(PendingIntent.getBroadcast(app, id, new Intent(app, UpdateReceiver.class)
                    .setAction(UpdateReceiver.RESULT), flags).getIntentSender());
            watch();
        } catch (IOException | RuntimeException e) {
            LimeLog.warning("Update install failed: " + e);
            abandon(id);
            forget();
            fail(new Problem(R.string.ff_update_fail_start, 0), true);
        }
    }

    /** 시스템이 설치하는 중이라 끝나면 앱이 닫힐지. 설치 확인을 기다리는 동안은 아니다. */
    public boolean isInstalling() {
        return state.phase == Phase.INSTALLING && SystemClock.elapsedRealtime() - installingSince < BLOCK_MS;
    }

    private void watch() {
        main.removeCallbacks(noResult);
        if (front != null) {
            main.postDelayed(noResult, NO_RESULT_MS);
        }
    }

    /** 첫 화면이 앞에 있는데 한동안 결과가 없다. */
    private void noResult() {
        if (session == -1) {
            return;
        }
        boolean gone;
        try {
            gone = installer().getSessionInfo(session) == null;
        } catch (RuntimeException e) {
            LimeLog.warning("Install session " + session + ": " + e);
            gone = false;
        }
        if (gone) {
            forget();
            set(Phase.READY, 0);
        } else if (confirmShown) {
            // 확인 창에 답하지 않았는지, 설치가 오래 걸리는지 알 수 없다. 맡긴 설치는 두고 창만 다시 열 수 있게 한다
            set(Phase.CONFIRM, R.string.ff_update_waiting);
        } else {
            watch();
        }
    }

    void onResult(Intent result) {
        // 버린 앞 시도의 결과는 보지 않는다
        if (result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != session || session == -1) {
            return;
        }
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            confirm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    ? result.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : result.getParcelableExtra(Intent.EXTRA_INTENT);
            showConfirm();
            return;
        }
        forget();
        switch (status) {
            case PackageInstaller.STATUS_SUCCESS:
                // 대개 이 앱이 먼저 닫히고 ACTION_MY_PACKAGE_REPLACED가 온다
                release = null;
                clean(app);
                set(Phase.NONE, 0);
                break;
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                set(Phase.READY, R.string.ff_update_cancelled);
                break;
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                fail(new Problem(R.string.ff_update_fail_space, status), true);
                break;
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
            case PackageInstaller.STATUS_FAILURE_INVALID:
                // 같은 파일로는 다시 해도 같으므로 지우고 새로 받게 한다
                delete(file(app));
                block(release);
                fail(new Problem(R.string.ff_update_fail_refused, status), false);
                break;
            default:
                fail(new Problem(R.string.ff_update_fail_install, status), true);
                break;
        }
    }

    /** 시스템 확인 창은 첫 화면이 앞에 있을 때만 띄운다. */
    private void showConfirm() {
        if (confirm != null && front == null) {
            confirmShown = false;
            set(Phase.CONFIRM, 0);
            return;
        }
        try {
            if (confirm == null) {
                throw new ActivityNotFoundException("no confirmation");
            }
            front.startActivity(confirm);
            confirmShown = true;
            set(Phase.INSTALLING, 0);
            watch();
        } catch (RuntimeException e) {
            LimeLog.warning("Install confirmation: " + e);
            abandon(session);
            forget();
            fail(new Problem(R.string.ff_update_fail_start, 0), true);
        }
    }
}
