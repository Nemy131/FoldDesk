package com.limelight.folddesk.update;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;

import com.limelight.R;
import com.limelight.folddesk.front.FrontPrefs;
import com.limelight.folddesk.update.Updater.Phase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkInfo;
import org.robolectric.util.ReflectionHelpers;

import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 새 버전 확인, 받기, 검사, 설치. 통신은 127.0.0.1의 가짜 서버하고만 한다. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ko", application = Application.class, shadows = LiveInstaller.class)
public class UpdaterTest {
    private Context context;
    private FakeGitHub github;
    private Updater updater;
    private Activity home;
    private int answer;
    private Object value;

    @Before
    public void prepare() throws Exception {
        context = RuntimeEnvironment.getApplication();
        LiveInstaller.committed.clear();
        LiveInstaller.abandoned.clear();
        github = new FakeGitHub(context);
        network(ConnectivityManager.TYPE_WIFI);
        shadowOf(context.getPackageManager()).setCanRequestPackageInstalls(true);
        home = Robolectric.buildActivity(Activity.class).setup().get();
        updater = Updater.get(context);
        FakeGitHub.makeDue(context);
    }

    @After
    public void finish() throws Exception {
        updater.pause(home);
        FakeGitHub.waitUntil("하던 일이 끝남", () -> !ReflectionHelpers.<Boolean>getField(updater, "busy"));
        github.close();
    }

    // ---- 도우미 ----

    private void network(int type) {
        shadowOf(context.getSystemService(ConnectivityManager.class)).setActiveNetworkInfo(
                ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, true));
        assertEquals(type == ConnectivityManager.TYPE_MOBILE,
                context.getSystemService(ConnectivityManager.class).isActiveNetworkMetered());
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private void until(Phase phase) throws Exception {
        try {
            FakeGitHub.waitUntil(phase.name(), () -> updater.state().phase == phase
                    && (phase == Phase.DOWNLOADING || phase == Phase.INSTALLING
                    || !ReflectionHelpers.<Boolean>getField(updater, "busy")));
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + ", 지금은 " + updater.state().phase + " "
                    + (updater.state().note == 0 ? "" : context.getResources().getResourceEntryName(updater.state().note)));
        }
    }

    /** "지금 확인"을 누르고 답을 기다린다. */
    private void ask(int expected) throws Exception {
        answer = 0;
        updater.checkNow((text, value) -> {
            answer = text;
            this.value = value;
        });
        FakeGitHub.waitUntil("확인의 답", () -> answer != 0);
        assertEquals(context.getResources().getResourceEntryName(expected),
                context.getResources().getResourceEntryName(answer));
    }

    private void failsWith(int note) throws Exception {
        until(Phase.FAILED);
        assertEquals(context.getResources().getResourceEntryName(note),
                context.getResources().getResourceEntryName(updater.state().note));
        assertFalse(Updater.file(context).exists());
        assertFalse(updater.state().installs);
        assertNull(session());
    }

    private PackageInstaller.SessionInfo session() {
        List<PackageInstaller.SessionInfo> all = context.getPackageManager().getPackageInstaller().getMySessions();
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    private int waitForCommit() throws Exception {
        until(Phase.INSTALLING);
        FakeGitHub.waitUntil("설치를 맡김", () -> !ReflectionHelpers.<Boolean>getField(updater, "busy"));
        assertEquals(Phase.INSTALLING, updater.state().phase);
        return ReflectionHelpers.getField(updater, "session");
    }

    /** 시스템이 PendingIntent로 보내는 것처럼 매니페스트의 리시버를 거친다. */
    private void result(int session, int status, Intent confirm) {
        context.sendBroadcast(new Intent(context, UpdateReceiver.class).setAction(UpdateReceiver.RESULT)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, session).putExtra(PackageInstaller.EXTRA_STATUS, status)
                .putExtra(Intent.EXTRA_INTENT, confirm));
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** 작업 스레드를 세워 둔다. 돌려준 것을 내리면 이어 한다. */
    private CountDownLatch stall() {
        CountDownLatch gate = new CountDownLatch(1);
        ReflectionHelpers.<ThreadPoolExecutor>getField(updater, "work").execute(() -> {
            try {
                gate.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                // 시험이 끝났다
            }
        });
        return gate;
    }

    private void shows(Phase phase, int note) {
        assertEquals(phase, updater.state().phase);
        assertEquals(note == 0 ? "" : context.getResources().getResourceEntryName(note), updater.state().note == 0 ? ""
                : context.getResources().getResourceEntryName(updater.state().note));
    }

    private void comeBack() {
        updater.pause(home);
        updater.resume(home);
    }

    // ---- 확인 ----

    @Test
    public void newVersionIsDownloadedCheckedAndWaitsForThePress() throws Exception {
        updater.resume(home);
        until(Phase.READY);
        assertEquals("0.5.0", updater.state().version);
        assertTrue(updater.state().installs);
        assertArrayEquals(github.apk, Files.readAllBytes(Updater.file(context).toPath()));
        assertEquals(Arrays.asList("/repos/Nemy131/FoldDesk/releases/latest",
                "/Nemy131/FoldDesk/releases/download/v0.5.0/FoldDesk-0.5.0.apk"), github.requests);
        idle(60_000);
        assertNull("누르기 전에는 설치하지 않는다", session());
        assertNull(shadowOf(home).getNextStartedActivity());
    }

    @Test
    public void sameOrLowerVersionsAreNotOffered() throws Exception {
        for (String tag : new String[]{"v0.4.0", "v0.3.9", "v0.0.10", "0.5.0", "v0.5", "v0.5.0-beta", "latest"}) {
            github.release = github.json(tag, "");
            ask(R.string.ff_update_none);
            assertEquals(Phase.NONE, updater.state().phase);
        }
        for (String tag : new String[]{"v0.4.1", "v0.10.0", "v1.0.0"}) {
            network(ConnectivityManager.TYPE_MOBILE);
            github.release = github.json(tag, "");
            ask(R.string.ff_update_found);
            assertEquals(tag.substring(1), value);
        }
        assertEquals(0, github.downloads());
    }

    @Test
    public void draftsAndPrereleasesAreIgnored() throws Exception {
        github.release = github.json("v0.5.0", "\"draft\":true,");
        ask(R.string.ff_update_none);
        github.release = github.json("v0.5.0", "\"prerelease\":true,");
        ask(R.string.ff_update_none);
        assertEquals(Phase.NONE, updater.state().phase);
    }

    @Test
    public void onlyTheExpectedFileIsAccepted() throws Exception {
        String good = github.files() + "v0.5.0/a.apk", sha = "sha256:" + github.sha;
        String[] bad = {
                "",
                FakeGitHub.asset("a.zip", good, sha, 10),
                FakeGitHub.asset("a.apk", Updater.site + "/Other/FoldDesk/releases/download/v0.5.0/a.apk", sha, 10),
                FakeGitHub.asset("a.apk", "https://example.com/Nemy131/FoldDesk/releases/download/a.apk", sha, 10),
                FakeGitHub.asset("a.apk", github.files() + "../../../Other/x/a.apk", sha, 10),
                FakeGitHub.asset("a.apk", good, null, 10),
                FakeGitHub.asset("a.apk", good, "sha256:" + github.sha.substring(1), 10),
                FakeGitHub.asset("a.apk", good, "md5:" + github.sha, 10),
                FakeGitHub.asset("a.apk", good, sha, 0),
                FakeGitHub.asset("a.apk", good, sha, (200L << 20) + 1),
        };
        for (String asset : bad) {
            github.release = FakeGitHub.json("v0.5.0", "", asset);
            ask(R.string.ff_update_no_file);
            assertEquals(asset, Phase.NONE, updater.state().phase);
        }
        network(ConnectivityManager.TYPE_MOBILE);
        github.release = FakeGitHub.json("v0.5.0", "", bad[1] + "," + FakeGitHub.asset("a.apk", good, sha, 200L << 20));
        ask(R.string.ff_update_found);
        assertEquals(0, github.downloads());
    }

    @Test
    public void quietFailureShowsNothingButTheAskedOneExplains() throws Exception {
        github.release = null;
        updater.resume(home);
        FakeGitHub.waitUntil("확인", () -> github.checks() == 1 && !updater.isChecking());
        assertEquals(Phase.NONE, updater.state().phase);
        ask(R.string.ff_update_check_http);
        assertEquals(404, value);
        github.release = "<html>";
        ask(R.string.ff_update_check_unreadable);
        Updater.api = "http://127.0.0.1:9";
        ask(R.string.ff_update_check_offline);
        assertEquals(Phase.NONE, updater.state().phase);
    }

    @Test
    public void quietCheckRunsOnceInSixHours() throws Exception {
        github.release = github.json("v0.4.0", "");
        updater.resume(home);
        FakeGitHub.waitUntil("첫 확인", () -> github.checks() == 1 && !updater.isChecking());
        for (long ago : new long[]{0, Updater.CHECK_EVERY_MS - 60_000}) {
            Updater.prefs(context).edit().putLong(Updater.CHECKED, System.currentTimeMillis() - ago).commit();
            updater.pause(home);
            updater.resume(home);
            assertFalse(updater.isChecking());
        }
        Updater.prefs(context).edit().putLong(Updater.CHECKED, System.currentTimeMillis() - Updater.CHECK_EVERY_MS).commit();
        updater.pause(home);
        assertFalse("화면이 앞에 없으면 확인하지 않는다", updater.isChecking());
        updater.resume(home);
        assertTrue(updater.isChecking());
        FakeGitHub.waitUntil("둘째 확인", () -> github.checks() == 2 && !updater.isChecking());

        // 시계를 뒤로 돌려도 영영 멈추지 않는다
        Updater.prefs(context).edit().putLong(Updater.CHECKED, System.currentTimeMillis() + 3600_000).commit();
        updater.resume(home);
        assertTrue(updater.isChecking());
    }

    @Test
    public void noQuietCheckWhenTurnedOffOrWithoutNetwork() throws Exception {
        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.AUTO_UPDATE, false).commit();
        updater.resume(home);
        assertFalse(updater.isChecking());
        FrontPrefs.main(context).edit().remove(FrontPrefs.AUTO_UPDATE).commit();
        shadowOf(context.getSystemService(ConnectivityManager.class)).setActiveNetworkInfo(null);
        updater.resume(home);
        assertFalse(updater.isChecking());
        assertEquals("네트워크가 없던 때는 확인한 것으로 치지 않는다", 0, Updater.prefs(context).getLong(Updater.CHECKED, 0));
        network(ConnectivityManager.TYPE_WIFI);
        updater.resume(home);
        assertTrue(updater.isChecking());
        until(Phase.READY);
    }

    @Test
    public void unexpectedErrorsDoNotCloseTheApp() throws Exception {
        String api = Updater.api, site = Updater.site;
        // 포트 번호가 너무 커서 IOException이 아니라 IllegalArgumentException이 난다
        String broken = "http://127.0.0.1:99999";
        Updater.api = broken;
        ask(R.string.ff_update_check_failed);
        assertFalse(updater.isChecking());

        network(ConnectivityManager.TYPE_MOBILE);
        Updater.api = api;
        Updater.site = broken;
        github.release = github.json("v0.5.0", "");
        ask(R.string.ff_update_found);
        updater.act();
        failsWith(R.string.ff_update_fail_download);

        Updater.site = site;
        github.release = github.json("v0.5.0", "");
        ask(R.string.ff_update_found);
        updater.act();
        until(Phase.READY);
        PackageInfo odd = new PackageInfo() {
            @Override
            public long getLongVersionCode() {
                throw new IllegalStateException("test");
            }
        };
        odd.packageName = context.getPackageName();
        shadowOf(context.getPackageManager()).setPackageArchiveInfo(Updater.file(context).getPath(), odd);
        restart();
        until(Phase.AVAILABLE);
        assertFalse(Updater.file(context).exists());
    }

    @Test
    public void pressDuringACheckGoesOnAfterwards() throws Exception {
        ready();
        FakeGitHub.makeDue(context);
        CountDownLatch gate = stall();
        comeBack();
        assertTrue(updater.isChecking());
        updater.act();
        shows(Phase.READY, R.string.ff_update_after_check);
        gate.countDown();
        int id = waitForCommit();
        result(id, PackageInstaller.STATUS_FAILURE_ABORTED, null);

        // 확인하지 못했어도 받아 둔 것은 설치할 수 있다
        String api = Updater.api;
        Updater.api = "http://127.0.0.1:9";
        FakeGitHub.makeDue(context);
        gate = stall();
        comeBack();
        updater.act();
        gate.countDown();
        id = waitForCommit();
        result(id, PackageInstaller.STATUS_FAILURE_ABORTED, null);
        Updater.api = api;

        // 그사이 더 새로운 버전이 나왔으면 받아만 두고 설치하지 않는다
        LiveInstaller.committed.clear();
        github.release = github.json("v0.6.0", "");
        assertTrue(Updater.file(context).delete());
        FakeGitHub.makeDue(context);
        gate = stall();
        comeBack();
        updater.act();
        gate.countDown();
        FakeGitHub.waitUntil("새 버전", () -> "0.6.0".equals(updater.state().version));
        until(Phase.READY);
        shows(Phase.READY, 0);
        idle(1000);
        assertTrue(LiveInstaller.committed.isEmpty());
    }

    // ---- 받기 ----

    @Test
    public void meteredNetworkOnlyTellsUntilPressed() throws Exception {
        network(ConnectivityManager.TYPE_MOBILE);
        updater.resume(home);
        until(Phase.AVAILABLE);
        updater.pause(home);
        updater.resume(home);
        idle(1000);
        assertEquals(0, github.downloads());
        updater.act();
        until(Phase.READY);
        assertEquals(1, github.downloads());
        assertNull("받기를 눌러도 설치는 따로 누른다", session());
    }

    @Test
    public void meteredFindIsDownloadedLaterOnWifi() throws Exception {
        network(ConnectivityManager.TYPE_MOBILE);
        updater.resume(home);
        until(Phase.AVAILABLE);
        updater.pause(home);
        network(ConnectivityManager.TYPE_WIFI);
        updater.resume(home);
        until(Phase.READY);
        assertEquals(1, github.checks());
    }

    @Test
    public void progressIsShownWhileDownloading() throws Exception {
        github.gate = new CountDownLatch(1);
        updater.resume(home);
        until(Phase.DOWNLOADING);
        FakeGitHub.waitUntil("절반", () -> updater.state().percent == 50);
        ask(R.string.ff_update_found);
        updater.act();
        assertEquals("받는 중에는 다시 시작하지 않는다", Phase.DOWNLOADING, updater.state().phase);
        github.gate.countDown();
        until(Phase.READY);
        assertEquals(1, github.downloads());
    }

    @Test
    public void brokenDownloadsAreRejectedAndCanBeRetried() throws Exception {
        github.cutAt = 200_000;
        updater.resume(home);
        until(Phase.AVAILABLE);
        shows(Phase.AVAILABLE, 0);
        assertFalse(Updater.file(context).exists());
        comeBack();
        assertEquals("스스로 받다가 끊기면 다음 확인 때까지 다시 받지 않는다", Phase.AVAILABLE, updater.state().phase);
        assertEquals(1, github.downloads());
        updater.act();
        failsWith(R.string.ff_update_fail_cut);
        github.cutAt = Integer.MAX_VALUE;
        github.fileStatus = 503;
        updater.act();
        failsWith(R.string.ff_update_fail_http);
        assertEquals(503, updater.state().code);
        github.fileStatus = 200;
        updater.act();
        until(Phase.READY);
    }

    @Test
    public void interruptedQuietDownloadIsTriedAgainWithTheNextCheck() throws Exception {
        github.fileStatus = 503;
        updater.resume(home);
        until(Phase.AVAILABLE);
        shows(Phase.AVAILABLE, 0);
        github.fileStatus = 200;
        FakeGitHub.makeDue(context);
        comeBack();
        until(Phase.READY);
        assertEquals(2, github.downloads());
    }

    @Test
    public void sameBadFileIsNotDownloadedAgainByItself() throws Exception {
        github.file(context.getPackageName(), 5, 2);
        updater.resume(home);
        failsWith(R.string.ff_update_fail_signer);
        for (int i = 0; i < 2; i++) {
            FakeGitHub.makeDue(context);
            comeBack();
            assertTrue(updater.isChecking());
            until(Phase.AVAILABLE);
            comeBack();
            assertEquals(Phase.AVAILABLE, updater.state().phase);
            restart();
            until(Phase.AVAILABLE);
            updater.resume(home);
            assertEquals(Phase.AVAILABLE, updater.state().phase);
        }
        assertEquals(1, github.downloads());
        // 눌러서는 받을 수 있다
        github.file(context.getPackageName(), 5, 1);
        updater.act();
        until(Phase.READY);
        assertEquals(2, github.downloads());
    }

    @Test
    public void wrongDigestOrSizeIsRejected() throws Exception {
        String url = github.files() + "v0.5.0/a.apk";
        String other = "sha256:" + (github.sha.charAt(0) == '0' ? '1' : '0') + github.sha.substring(1);
        github.release = FakeGitHub.json("v0.5.0", "", FakeGitHub.asset("a.apk", url, other, github.apk.length));
        updater.resume(home);
        failsWith(R.string.ff_update_fail_changed);
        github.release = FakeGitHub.json("v0.5.0", "",
                FakeGitHub.asset("a.apk", url, "sha256:" + github.sha, github.apk.length - 1));
        ask(R.string.ff_update_found);
        failsWith(R.string.ff_update_fail_changed);
    }

    @Test
    public void otherAppsOldCodesAndOtherSignersAreRejected() throws Exception {
        github.file("com.example", 5, 1);
        updater.resume(home);
        failsWith(R.string.ff_update_fail_other);
        github.file(context.getPackageName(), 4, 1);
        updater.act();
        failsWith(R.string.ff_update_fail_other);
        github.file(context.getPackageName(), 5, 2);
        updater.act();
        failsWith(R.string.ff_update_fail_signer);
        github.file(context.getPackageName(), 5, 1);
        updater.act();
        until(Phase.READY);
    }

    // ---- 앱을 다시 켰을 때 ----

    @Test
    public void foundVersionSurvivesARestart() throws Exception {
        updater.resume(home);
        until(Phase.READY);
        restart();
        until(Phase.READY);
        assertEquals("0.5.0", updater.state().version);
        // 시스템이 캐시를 지웠으면 다시 받는다
        assertTrue(Updater.file(context).delete());
        restart();
        until(Phase.AVAILABLE);
        updater.resume(home);
        until(Phase.READY);
        assertEquals(1, github.checks());
        assertEquals(2, github.downloads());
    }

    private void restart() {
        updater.pause(home);
        ReflectionHelpers.setStaticField(Updater.class, "instance", null);
        updater = Updater.get(context);
    }

    @Test
    public void installedFileIsDeleted() throws Exception {
        updater.resume(home);
        until(Phase.READY);
        assertTrue(Updater.file(context).exists());
        context.sendBroadcast(new Intent(context, UpdateReceiver.class).setAction(Intent.ACTION_MY_PACKAGE_REPLACED));
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(Updater.file(context).exists());
        restart();
        assertEquals(Phase.NONE, updater.state().phase);

        // 리시버가 불리지 않았어도 다음에 켤 때 지운다
        ask(R.string.ff_update_found);
        until(Phase.READY);
        shadowOf(context.getPackageManager()).getInternalMutablePackageInfo(context.getPackageName()).versionName = "0.5.0";
        restart();
        assertEquals(Phase.NONE, updater.state().phase);
        assertFalse(Updater.file(context).exists());
    }

    @Test
    public void withdrawnReleaseDeletesTheFile() throws Exception {
        updater.resume(home);
        until(Phase.READY);
        github.release = github.json("v0.4.0", "");
        ask(R.string.ff_update_none);
        assertEquals(Phase.NONE, updater.state().phase);
        assertFalse(Updater.file(context).exists());
    }

    // ---- 설치 ----

    private void ready() throws Exception {
        updater.resume(home);
        until(Phase.READY);
    }

    @Test
    public void pressInstallsThroughASession() throws Exception {
        ready();
        updater.act();
        int id = waitForCommit();
        assertNotNull(session());
        assertEquals(id, session().getSessionId());
        assertEquals(context.getPackageName(), session().getAppPackageName());
        result(id, PackageInstaller.STATUS_SUCCESS, null);
        assertEquals(Phase.NONE, updater.state().phase);
        assertFalse(Updater.file(context).exists());
    }

    @Test
    public void confirmationOpensOnlyWhileHomeIsInFront() throws Exception {
        ready();
        updater.act();
        int id = waitForCommit();
        Intent confirm = new Intent("test.CONFIRM");
        result(id, PackageInstaller.STATUS_PENDING_USER_ACTION, confirm);
        assertEquals("test.CONFIRM", shadowOf(home).getNextStartedActivity().getAction());

        // 취소하면 받은 파일을 두고 다시 누를 수 있다
        result(id, PackageInstaller.STATUS_FAILURE_ABORTED, null);
        assertEquals(Phase.READY, updater.state().phase);
        assertEquals(R.string.ff_update_cancelled, updater.state().note);
        assertTrue(Updater.file(context).exists());

        updater.act();
        id = waitForCommit();
        updater.pause(home);
        result(id, PackageInstaller.STATUS_PENDING_USER_ACTION, confirm);
        assertEquals(Phase.CONFIRM, updater.state().phase);
        assertNull(shadowOf(home).getNextStartedActivity());
        updater.resume(home);
        assertEquals("test.CONFIRM", shadowOf(home).getNextStartedActivity().getAction());

    }

    /** 확인 창을 띄운 데까지 간다. */
    private int confirming() throws Exception {
        ready();
        updater.act();
        int id = waitForCommit();
        result(id, PackageInstaller.STATUS_PENDING_USER_ACTION, new Intent("test.CONFIRM"));
        assertEquals("test.CONFIRM", shadowOf(home).getNextStartedActivity().getAction());
        updater.pause(home);
        LiveInstaller.abandoned.clear();
        return id;
    }

    @Test
    public void unansweredConfirmationCanBeOpenedAgain() throws Exception {
        int id = confirming();
        idle(10 * Updater.NO_RESULT_MS);
        shows(Phase.INSTALLING, 0);
        updater.resume(home);
        idle(Updater.NO_RESULT_MS - 1000);
        shows(Phase.INSTALLING, 0);
        assertTrue(updater.isInstalling());
        idle(1000);
        shows(Phase.CONFIRM, R.string.ff_update_waiting);
        assertFalse(updater.isInstalling());

        // 다시 누르면 맡긴 설치는 두고 창만 다시 연다
        updater.act();
        assertEquals("test.CONFIRM", shadowOf(home).getNextStartedActivity().getAction());
        shows(Phase.INSTALLING, 0);
        comeBack();
        idle(Updater.NO_RESULT_MS);
        shows(Phase.CONFIRM, R.string.ff_update_waiting);
        assertTrue(LiveInstaller.abandoned.isEmpty());
        assertEquals(1, LiveInstaller.committed.size());
        // 늦게 온 결과도 받는다
        result(id, PackageInstaller.STATUS_FAILURE_ABORTED, null);
        shows(Phase.READY, R.string.ff_update_cancelled);
    }

    @Test
    public void vanishedInstallCanBeStartedAgain() throws Exception {
        int id = confirming();
        updater.resume(home);
        context.getPackageManager().getPackageInstaller().abandonSession(id);
        idle(Updater.NO_RESULT_MS);
        shows(Phase.READY, 0);
        updater.act();
        assertNotEquals(id, waitForCommit());
    }

    @Test
    public void foldingUnderTheConfirmationDoesNotStartTheWait() throws Exception {
        confirming();
        // 멈춘 화면을 다시 만들면 안드로이드는 onResume 다음에 바로 onPause를 부른다
        Activity folded = Robolectric.buildActivity(Activity.class).setup().get();
        updater.resume(folded);
        updater.pause(folded);
        idle(10 * Updater.NO_RESULT_MS);
        shows(Phase.INSTALLING, 0);
        assertNull("확인 창을 겹쳐 띄우지 않는다", shadowOf(folded).getNextStartedActivity());
        updater.resume(folded);
        idle(Updater.NO_RESULT_MS - 1000);
        shows(Phase.INSTALLING, 0);
        idle(1000);
        shows(Phase.CONFIRM, R.string.ff_update_waiting);
        updater.pause(folded);
    }

    @Test
    public void lateResultOfTheEarlierTryIsIgnored() throws Exception {
        int first = confirming();
        updater.resume(home);
        context.getPackageManager().getPackageInstaller().abandonSession(first);
        idle(Updater.NO_RESULT_MS);
        shows(Phase.READY, 0);

        CountDownLatch gate = stall();
        updater.act();
        shows(Phase.INSTALLING, 0);
        result(first, PackageInstaller.STATUS_FAILURE_ABORTED, null);
        shows(Phase.INSTALLING, 0);
        gate.countDown();
        int second = waitForCommit();
        assertNotEquals(first, second);
        result(first, PackageInstaller.STATUS_FAILURE_ABORTED, null);
        shows(Phase.INSTALLING, 0);
        result(second, PackageInstaller.STATUS_FAILURE_ABORTED, null);
        shows(Phase.READY, R.string.ff_update_cancelled);
    }

    @Test
    public void pcScreenWithdrawsAnInstallThatNeedsNoConfirmation() throws Exception {
        ready();
        updater.act();
        int id = waitForCommit();
        idle(2 * Updater.NO_RESULT_MS);
        shows(Phase.INSTALLING, 0);
        assertTrue(updater.isInstalling());
        LiveInstaller.abandoned.clear();
        Object game = new Object();
        Updater.hold(game, true);
        assertEquals(Arrays.asList(id), LiveInstaller.abandoned);
        shows(Phase.READY, R.string.ff_update_held);
        result(id, PackageInstaller.STATUS_FAILURE_ABORTED, null);
        shows(Phase.READY, R.string.ff_update_held);
        Updater.hold(game, false);
        idle(0);
        shows(Phase.READY, 0);

        // 파일을 넘기는 중이었으면 맡기지 않는다
        LiveInstaller.committed.clear();
        CountDownLatch gate = stall();
        updater.act();
        Updater.hold(game, true);
        gate.countDown();
        until(Phase.READY);
        shows(Phase.READY, R.string.ff_update_held);
        assertTrue(LiveInstaller.committed.isEmpty());
        assertNull(session());
        Updater.hold(game, false);
    }

    @Test
    public void stuckInstallStopsBlockingTheConnection() throws Exception {
        updater.resume(home);
        until(Phase.READY);
        updater.act();
        int id = waitForCommit();
        idle(Updater.BLOCK_MS - 5000);
        assertTrue(updater.isInstalling());
        idle(5000);
        shows(Phase.INSTALLING, 0);
        assertFalse(updater.isInstalling());

        // 그 뒤에 PC 화면을 열면 맡긴 설치를 거둔다
        Updater.hold(this, true);
        assertTrue(LiveInstaller.abandoned.contains(id));
        shows(Phase.READY, R.string.ff_update_held);
        Updater.hold(this, false);
    }

    @Test
    public void lostFileIsNotDownloadedOnAMeteredNetworkByInstalling() throws Exception {
        ready();
        network(ConnectivityManager.TYPE_MOBILE);
        assertTrue(Updater.file(context).delete());
        updater.act();
        until(Phase.AVAILABLE);
        assertEquals(1, github.downloads());
        network(ConnectivityManager.TYPE_WIFI);
        comeBack();
        until(Phase.READY);
        assertTrue(Updater.file(context).delete());
        updater.act();
        until(Phase.READY);
        assertEquals(3, github.downloads());
        assertTrue(LiveInstaller.committed.isEmpty());
    }

    @Test
    public void failuresKeepOrDropTheFile() throws Exception {
        ready();
        for (int status : new int[]{PackageInstaller.STATUS_FAILURE, PackageInstaller.STATUS_FAILURE_BLOCKED,
                PackageInstaller.STATUS_FAILURE_STORAGE}) {
            updater.act();
            int id = waitForCommit();
            result(id - 1, status, null);
            assertEquals("다른 세션의 결과는 보지 않는다", Phase.INSTALLING, updater.state().phase);
            result(id, status, null);
            assertEquals(Phase.FAILED, updater.state().phase);
            assertEquals(status, updater.state().code);
            assertTrue(updater.state().installs);
            assertTrue(Updater.file(context).exists());
        }
        updater.act();
        result(waitForCommit(), PackageInstaller.STATUS_FAILURE_CONFLICT, null);
        assertEquals(R.string.ff_update_fail_refused, updater.state().note);
        assertFalse(Updater.file(context).exists());
        assertFalse(updater.state().installs);
        updater.act();
        until(Phase.READY);
    }

    @Test
    public void missingPermissionOpensSettingsAndCanBePressedAgain() throws Exception {
        ready();
        shadowOf(context.getPackageManager()).setCanRequestPackageInstalls(false);
        updater.act();
        Intent settings = shadowOf(home).getNextStartedActivity();
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settings.getAction());
        assertEquals("package:" + context.getPackageName(), settings.getDataString());
        assertEquals(Phase.READY, updater.state().phase);
        assertEquals(R.string.ff_update_permission, updater.state().note);
        updater.pause(home);
        shadowOf(context.getPackageManager()).setCanRequestPackageInstalls(true);
        updater.resume(home);
        shows(Phase.READY, 0);
        idle(60_000);
        assertNull("돌아왔다고 스스로 설치하지 않는다", session());
        updater.act();
        waitForCommit();
    }

    @Test
    public void nothingHappensWhileThePcScreenOrPairingIsOpen() throws Exception {
        Object game = new Object(), pair = new Object();
        Updater.hold(game, true);
        updater.resume(home);
        assertFalse(updater.isChecking());
        updater.checkNow((text, value) -> answer = text);
        assertEquals(R.string.ff_update_check_held, answer);
        assertEquals(0, github.requests.size());

        // 원격 화면은 첫 화면이 나온 뒤에 없어진다
        Updater.hold(game, false);
        until(Phase.READY);

        Updater.hold(pair, true);
        Updater.hold(game, true);
        updater.act();
        assertEquals(Phase.READY, updater.state().phase);
        assertEquals(R.string.ff_update_held, updater.state().note);
        Updater.hold(game, false);
        idle(1000);
        updater.act();
        assertEquals(R.string.ff_update_held, updater.state().note);
        assertNull(session());
        Updater.hold(pair, false);
        idle(1000);
        assertEquals(0, updater.state().note);
        assertNull("끝났다고 스스로 설치하지 않는다", session());
        updater.act();
        int id = waitForCommit();

        // 맡긴 뒤에 PC 화면을 열면 설치를 거두고, 늦게 온 확인 창도 띄우지 않는다
        Updater.hold(game, true);
        result(id, PackageInstaller.STATUS_PENDING_USER_ACTION, new Intent("test.CONFIRM"));
        shows(Phase.READY, R.string.ff_update_held);
        Updater.hold(game, false);
        idle(0);
        shows(Phase.READY, 0);
        assertNull(shadowOf(home).getNextStartedActivity());
    }

    @Test
    public void downloadStopsForThePcScreenAndStartsOverAfterwards() throws Exception {
        github.gate = new CountDownLatch(1);
        updater.resume(home);
        FakeGitHub.waitUntil("절반", () -> updater.state().percent == 50);
        updater.pause(home);
        Object game = new Object();
        Updater.hold(game, true);
        github.gate.countDown();
        until(Phase.AVAILABLE);
        assertFalse(Updater.file(context).exists());
        updater.resume(home);
        assertEquals(1, github.downloads());
        Updater.hold(game, false);
        until(Phase.READY);
        assertEquals(2, github.downloads());
    }

    @Test
    public void installCodeForSdk30And32OpensTheConfirmation() throws Exception {
        for (int sdk : new int[]{30, 32}) {
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", sdk);
            try {
                if (updater.state().phase == Phase.NONE) {
                    ready();
                }
                updater.act();
                int id = waitForCommit();
                result(id, PackageInstaller.STATUS_PENDING_USER_ACTION, new Intent("test.CONFIRM"));
                assertEquals("test.CONFIRM", shadowOf(home).getNextStartedActivity().getAction());
                result(id, PackageInstaller.STATUS_FAILURE_ABORTED, null);
            } finally {
                ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 35);
            }
        }
    }

    // ---- 매니페스트 ----

    @Test
    public void receiverIsClosedAndPermissionsAreDeclared() throws Exception {
        PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(),
                PackageManager.GET_RECEIVERS | PackageManager.GET_PERMISSIONS);
        boolean found = false;
        for (ActivityInfo receiver : info.receivers) {
            if (receiver.name.equals(UpdateReceiver.class.getName())) {
                found = true;
                assertFalse(receiver.exported);
            }
        }
        assertTrue(found);
        assertTrue(Arrays.asList(info.requestedPermissions).containsAll(Arrays.asList(
                "android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION")));
    }
}
