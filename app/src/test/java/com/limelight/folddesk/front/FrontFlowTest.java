package com.limelight.folddesk.front;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import com.limelight.AppView;
import com.limelight.Game;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.folddesk.update.FakeGitHub;
import com.limelight.folddesk.update.Updater;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.ComputerDetails.State;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.StringReader;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** 화면 사이의 흐름. PC 목록 서비스 자리에 가짜를 넣고, 네트워크에는 아무것도 보내지 않는다. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ko", application = Application.class, shadows = ShadowMoonBridge.class,
        instrumentedPackages = "com.limelight.nvstream.jni")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FrontFlowTest {
    private static final int REQUEST = MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989;
    private static final Intent LAUNCHER = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);

    private Context context;
    private Manager manager;

    /** PC에 요청하기 직전에 부르는 getUniqueId에서 멈췄다가 통신 오류를 낸다. */
    private static final class Manager extends ComputerManagerService.ComputerManagerBinder {
        final List<ComputerDetails> pcs = new ArrayList<>();
        final CountDownLatch asked = new CountDownLatch(1), answer = new CountDownLatch(1);
        volatile boolean broken;
        volatile String error;
        volatile boolean polled;
        /** 다시 물으라고 하면 상태를 지우고, 답은 시험이 나중에 준다. */
        boolean forgets;
        ComputerManagerListener listener;

        Manager(ComputerManagerService service) {
            service.super();
        }

        @Override
        public void waitForReady() { }

        @Override
        public void waitForPollingStopped() { }

        @Override
        public void startPolling(ComputerManagerListener listener) {
            polled = true;
            this.listener = listener;
            for (ComputerDetails pc : pcs) {
                listener.notifyComputerUpdated(pc);
            }
        }

        @Override
        public void stopPolling() { }

        @Override
        public void invalidateStateForComputer(String uuid) {
            if (forgets) {
                getComputer(uuid).state = State.UNKNOWN;
            }
        }

        @Override
        public ComputerDetails getComputer(String uuid) {
            for (ComputerDetails pc : pcs) {
                if (pc.uuid.equals(uuid)) {
                    return pc;
                }
            }
            return null;
        }

        @Override
        public String getUniqueId() {
            if (broken) {
                asked.countDown();
                try {
                    answer.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) { }
                sneak(new IOException(error));
            }
            return "0123456789ABCDEF";
        }

        @SuppressWarnings("unchecked")
        private static <T extends Throwable> void sneak(Throwable error) throws T {
            throw (T) error;
        }
    }

    @Before
    public void prepare() {
        // 실제 기기처럼 액티비티가 자기 화면(Display)을 알게 한다
        System.setProperty("robolectric.createActivityContexts", "true");
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("GlPreferences", 0).edit().putString("Renderer", "test")
                .putString("Fingerprint", Build.FINGERPRINT).apply();
        FakeGitHub.reset(context);
        manager = new Manager(new ComputerManagerService());
        shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
                new ComponentName(context, ComputerManagerService.class), manager);
    }

    // ---- 도우미 ----

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private static void waitUntil(String what, BooleanSupplier done) throws Exception {
        for (int i = 0; i < 1000; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("기다려도 안 됨: " + what);
    }

    /** 이름이 같은 작업 스레드가 끝나고 그 결과가 화면에 전해질 때까지 기다린다. */
    private static void finishThread(String name) throws Exception {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().equals(name)) {
                thread.join(10_000);
            }
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static boolean shows(View root, String text) {
        ArrayList<View> found = new ArrayList<>();
        root.findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
        return !found.isEmpty();
    }

    private static boolean shows(Activity activity, int text) {
        return shows(activity.getWindow().getDecorView(), activity.getString(text));
    }

    private static void click(View root, int name) {
        ArrayList<View> found = new ArrayList<>();
        root.findViewsWithText(found, root.getContext().getString(name), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1, found.size());
        found.get(0).performClick();
    }

    private static void clickText(View root, String text) {
        ArrayList<View> found = new ArrayList<>();
        root.findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
        View view = found.get(found.size() - 1);
        while (!view.isClickable()) {
            view = (View) view.getParent();
        }
        view.performClick();
    }

    private Intent next() {
        return shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
    }

    private static void assertOpens(Class<?> screen, Intent intent) {
        assertNotNull(screen.getSimpleName(), intent);
        assertEquals(screen.getName(), intent.getComponent().getClassName());
    }

    private ComputerDetails add(String uuid, String name, State state, PairState pair) {
        ComputerDetails pc = FrontStateTest.pc(uuid, name, state, pair);
        pc.rawAppList = "<root status_code=\"200\">"
                + "<App><AppTitle>Desktop</AppTitle><ID>1</ID><IsHdrSupported>0</IsHdrSupported></App>"
                + "<App><AppTitle>Steam</AppTitle><ID>5</ID><IsHdrSupported>0</IsHdrSupported></App></root>";
        manager.pcs.add(pc);
        return pc;
    }

    private ActivityController<PcView> home(Intent intent) throws Exception {
        ActivityController<PcView> controller = Robolectric.buildActivity(PcView.class, intent).setup();
        waitUntil("PC 목록", () -> manager.polled);
        return controller;
    }

    private Activity game(String uuid, int appId, String appName) {
        return Robolectric.buildActivity(HelpIconsActivity.class, new Intent().putExtra(Game.EXTRA_PC_UUID, uuid)
                .putExtra(Game.EXTRA_PC_NAME, "PC").putExtra(Game.EXTRA_APP_ID, appId)
                .putExtra(Game.EXTRA_APP_NAME, appName)).setup().get();
    }

    private StatusActivity guide() {
        Intent intent = next();
        assertOpens(StatusActivity.class, intent);
        return Robolectric.buildActivity(StatusActivity.class, intent).setup().get();
    }

    private StatusActivity failedStart(int ports, int code, String message) {
        GameFailure.start(game("pc-1", 1, "Desktop"), "Desktop", ports, code, MoonBridge.ML_TEST_RESULT_INCONCLUSIVE,
                message, null);
        return guide();
    }

    // ---- 안내 ----

    @Test
    public void wakeButtonInTheGuideIgnoresAnOldState() throws Exception {
        // MAC 주소가 없어 신호는 나가지 않는다. 상태에서 멈추지 않고 다음 확인까지 갔는지만 본다.
        add("pc-1", "PC", State.ONLINE, PairState.PAIRED).macAddress = null;
        StatusActivity guide = Robolectric.buildActivity(StatusActivity.class,
                StatusActivity.intent(context, Failure.Kind.OFFLINE, "PC", "pc-1", null)).setup().get();
        idle(1000);
        View root = guide.getWindow().getDecorView();
        waitUntil("깨우기", () -> {
            click(root, R.string.ff_wake);
            return !shows(guide, R.string.error_manager_not_running);
        });
        assertFalse(shows(guide, R.string.ff_wake_already));
        assertTrue(shows(guide, R.string.ff_wake_no_mac));
    }

    @Test
    public void cutRequestsDoNotSayThatThePcAnswered() {
        for (String message : new String[]{"Connection reset", "unexpected end of stream on http://192.168.0.24:47989/...",
                "Software caused connection abort", null}) {
            StatusActivity guide = failedStart(REQUEST, 0, message);
            assertFalse(message, shows(guide, R.string.ff_nostart_known));
            assertFalse(message, shows(guide, R.string.ff_known_answers));
            assertTrue(message, shows(guide, R.string.ff_unsure_unknown));
        }
        // PC의 답을 받은 뒤의 실패는 그대로 답했다고 적는다
        assertTrue(shows(failedStart(REQUEST, 0, "Certificate mismatch"), R.string.ff_nostart_known));
        assertTrue(shows(failedStart(0, 503, "Host PC returned error"), R.string.ff_nostart_known));
        assertTrue(shows(failedStart(MoonBridge.ML_PORT_FLAG_TCP_48010, 110, null), R.string.ff_nostart_known));
    }

    @Test
    public void endWhileUsingIsAlwaysADrop() {
        assertTrue(GameFailure.terminated(game("pc-1", 1, "Desktop"), MoonBridge.ML_ERROR_FRAME_CONVERSION, true, 0,
                MoonBridge.ML_TEST_RESULT_INCONCLUSIVE, null));
        StatusActivity guide = guide();
        assertTrue(shows(guide, R.string.ff_dropped_title));
        assertTrue(shows(guide, R.string.ff_known_encoder));
        GameFailure.terminated(game("pc-1", 1, "Desktop"), MoonBridge.ML_ERROR_PROTECTED_CONTENT, true, 0,
                MoonBridge.ML_TEST_RESULT_INCONCLUSIVE, null);
        guide = guide();
        assertTrue(shows(guide, R.string.ff_dropped_title));
        assertTrue(shows(guide, R.string.ff_known_protected));
    }

    @Test
    public void failedReconnectShowsWhereItStopped() {
        GameFailure.start(game("pc-1", 1, "Desktop"), "RTSP handshake", MoonBridge.ML_PORT_FLAG_TCP_48010, 110,
                MoonBridge.ML_TEST_RESULT_INCONCLUSIVE, null, null, true);
        StatusActivity guide = guide();
        assertTrue(shows(guide, R.string.ff_dropped_title));
        assertTrue(shows(guide.getWindow().getDecorView(), guide.getString(R.string.ff_known_stage, "RTSP handshake")));
        assertFalse(shows(guide, R.string.ff_nostart_known));
    }

    @Test
    public void tryAgainGoesToTheSamePcAndApp() throws Exception {
        add("pc-1", "ONE", State.ONLINE, PairState.PAIRED);
        add("pc-2", "TWO", State.ONLINE, PairState.PAIRED);
        FrontPrefs.setLastPc(context, "pc-1");
        GameFailure.start(game("pc-2", 5, "Steam"), "Steam", REQUEST, 0, MoonBridge.ML_TEST_RESULT_INCONCLUSIVE,
                "timeout", null);
        StatusActivity guide = guide();
        idle(1000);
        guide.findViewById(R.id.ff_primary).performClick();
        Intent again = next();
        assertOpens(PcView.class, again);

        home(again);
        Intent[] game = new Intent[1];
        waitUntil("연결", () -> (game[0] = next()) != null);
        assertOpens(Game.class, game[0]);
        assertEquals("pc-2", game[0].getStringExtra(Game.EXTRA_PC_UUID));
        assertEquals(5, game[0].getIntExtra(Game.EXTRA_APP_ID, 0));
        assertEquals("Steam", game[0].getStringExtra(Game.EXTRA_APP_NAME));
        assertEquals("pc-2", FrontPrefs.lastPc(context));
    }

    /** 응답 없음 안내에서 "다시 시도"를 눌러 첫 화면으로 가는 Intent를 얻는다. */
    private Intent tryAgain() {
        GameFailure.start(game("pc-2", 5, "Steam"), "Steam", REQUEST, 0, MoonBridge.ML_TEST_RESULT_INCONCLUSIVE,
                "timeout", null);
        StatusActivity guide = guide();
        idle(1000);
        guide.findViewById(R.id.ff_primary).performClick();
        Intent again = next();
        assertOpens(PcView.class, again);
        return again;
    }

    /** 다시 물은 PC가 답하면 그 PC의 그 앱으로 한 번만 연결되는지 본다. */
    private void assertConnectsOnce(ComputerDetails pc) {
        assertNull("답이 오기 전에는 연결하지 않는다", next());
        for (int i = 0; i < 3; i++) {
            pc.state = State.ONLINE;
            for (ComputerDetails each : manager.pcs) {
                manager.listener.notifyComputerUpdated(each);
            }
            idle(100);
        }
        Intent game = next();
        assertOpens(Game.class, game);
        assertEquals("pc-2", game.getStringExtra(Game.EXTRA_PC_UUID));
        assertEquals(5, game.getIntExtra(Game.EXTRA_APP_ID, 0));
        assertEquals("Steam", game.getStringExtra(Game.EXTRA_APP_NAME));
        assertEquals("pc-2", FrontPrefs.lastPc(context));
        idle(20_000);
        assertNull(next());
    }

    @Test
    public void tryAgainReusesTheOpenHomeScreen() throws Exception {
        add("pc-1", "ONE", State.ONLINE, PairState.PAIRED);
        ComputerDetails pc = add("pc-2", "TWO", State.ONLINE, PairState.PAIRED);
        FrontPrefs.setLastPc(context, "pc-1");
        ActivityController<PcView> home = home(LAUNCHER);
        idle(1000);
        assertNull(next());
        home.pause().stop();

        Intent again = tryAgain();
        manager.forgets = true;
        home.restart().start().newIntent(again).resume();
        idle(0);
        assertConnectsOnce(pc);
        // 원격 화면에 갔다가 돌아와도 다시 연결하지 않는다
        home.pause().stop().restart().start().resume();
        idle(1000);
        assertNull(next());
    }

    @Test
    public void tryAgainWorksInARestoredHomeScreen() throws Exception {
        add("pc-1", "ONE", State.ONLINE, PairState.PAIRED);
        ComputerDetails pc = add("pc-2", "TWO", State.ONLINE, PairState.PAIRED);
        FrontPrefs.setLastPc(context, "pc-1");
        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.AUTO_CONNECT, true).commit();
        Intent again = tryAgain();
        manager.forgets = true;
        Bundle state = new Bundle();
        ActivityController<PcView> home = Robolectric.buildActivity(PcView.class, LAUNCHER)
                .create(state).start().restoreInstanceState(state).postCreate(state).newIntent(again).resume().visible();
        waitUntil("PC 목록", () -> manager.polled);
        idle(0);
        assertConnectsOnce(pc);
        assertFalse(((HomeActivity) home.get()).isWaiting());
    }

    // ---- PC가 답했지만 내용이 잘못된 경우 ----

    private static String parseError(String response) {
        try {
            ReflectionHelpers.callStaticMethod(NvHTTP.class, "getXmlString",
                    ReflectionHelpers.ClassParameter.from(String.class, response),
                    ReflectionHelpers.ClassParameter.from(String.class, "appversion"),
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
        } catch (Exception e) {
            Throwable error = e;
            while (!(error instanceof XmlPullParserException) && error.getCause() != null) {
                error = error.getCause();
            }
            assertTrue(error.toString(), error instanceof XmlPullParserException);
            return error.getMessage();
        }
        throw new AssertionError("오류가 나지 않음: " + response);
    }

    @Test
    public void brokenAnswersAreStillAnswers() throws Exception {
        List<String> messages = new ArrayList<>();
        // NvHTTP가 실제로 만드는 문장
        for (String response : new String[]{"<root status_code=\"200\"></root>", "<root></root>",
                "<root status_code=\"x\"></root>", "<html></html>", "<timeout></timeout>", "",
                "<root status_code=\"200\">" + "<a>".repeat(200),
                // 여기부터는 문장을 XML 해석기가 만든다
                "로그인이 필요합니다", "<root status_code=\"200\"><a></root>", "<root status_code=\"200\"><a",
                "<root status_code=\"200\"><a>&none;</a></root>", "<!DOCTYPE html><html><br></html>"}) {
            messages.add(parseError(response));
        }
        try {
            NvHTTP.getAppListByReader(new StringReader("<root status_code=\"200\"><App><ID>x</ID></App></root>"));
        } catch (XmlPullParserException e) {
            messages.add(e.getMessage());
        }
        assertEquals(13, messages.size());
        // getHttpsUrl은 해석 오류를 IOException으로 감싼다
        messages.add(new IOException(new XmlPullParserException("Malformed HttpsPort field: x")).getMessage());
        messages.add("Malformed server version field: 7");
        messages.add("HTTP response body too large: 99999999");
        messages.add("HTTP response body exceeded maximum size");
        // 404는 주소만 적혀 온다
        messages.add("http://192.168.0.24:47989/serverinfo?uniqueid=0&uuid=0");
        messages.add("https://timeout.example:47984/launch?uniqueid=0");
        List<String> wrong = new ArrayList<>();
        for (String message : messages) {
            Failure.Kind kind = Failure.ofStage(REQUEST, 0, message, false);
            if (kind != Failure.Kind.NO_START) {
                wrong.add(kind + ": " + message);
            }
        }
        assertEquals(new ArrayList<>(), wrong);
        // 통신 오류는 주소가 들어 있어도 그대로 나눈다
        assertEquals(Failure.Kind.UNSURE, Failure.ofStage(REQUEST, 0,
                "unexpected end of stream on http://192.168.0.24:47989/...", false));
        assertEquals(Failure.Kind.OFFLINE, Failure.ofStage(REQUEST, 0,
                "Failed to connect to certificate.example/192.168.0.24:47989", false));
    }

    @Test
    public void unsentTextIsKeptOutOfPicturesOnOldAndroid() {
        ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 32);
        try {
            StatusActivity.handOver("글");
            Intent intent = StatusActivity.intent(context, Failure.Kind.DROPPED, "PC", "pc-1", null);
            Activity with = Robolectric.buildActivity(StatusActivity.class, intent).setup().get();
            assertTrue((with.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
            Activity without = Robolectric.buildActivity(StatusActivity.class, intent).setup().get();
            assertEquals(0, without.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", 35);
        }
    }

    // ---- 첫 화면 ----

    @Test
    public void otherAppsCannotAskForAConnection() throws Exception {
        add("pc-1", "ONE", State.UNKNOWN, PairState.PAIRED);
        add("pc-2", "TWO", State.UNKNOWN, PairState.PAIRED);
        FrontPrefs.setLastPc(context, "pc-1");
        Intent forged = new Intent().putExtra("ConnectUUID", "pc-2").putExtra("ConnectAppId", 5)
                .putExtra("ConnectAppName", "Steam").putExtra("Paired", "거짓 이름");
        ActivityController<PcView> home = home(forged);
        idle(0);
        assertFalse(((HomeActivity) home.get()).isWaiting());
        assertEquals("pc-1", FrontPrefs.lastPc(context));
        assertFalse(shows(home.get().getWindow().getDecorView(), "거짓 이름"));
        home.newIntent(forged);
        assertFalse(((HomeActivity) home.get()).isWaiting());
        assertEquals("pc-1", FrontPrefs.lastPc(context));
    }

    @Test
    public void installingAnUpdateKeepsHomeFromConnecting() throws Exception {
        ComputerDetails pc = add("pc-1", "ONE", State.ONLINE, PairState.PAIRED);
        pc.state = State.UNKNOWN;
        FrontPrefs.setLastPc(context, "pc-1");
        HomeActivity home = home(LAUNCHER).get();
        idle(1000);
        // PC의 답을 기다리는 사이에 설치가 시작됐다
        home.openDesktop();
        assertTrue(home.isWaiting());
        updateIs(Updater.Phase.INSTALLING);
        pc.state = State.ONLINE;
        home.updateComputer(pc);
        assertFalse(home.isWaiting());
        assertNull(next());
        assertTrue(shows(home, R.string.ff_update_no_connect));
        home.openDesktop();
        assertFalse(home.isWaiting());
        assertNull(next());
        // 시스템의 확인을 기다리는 동안은 막지 않는다
        updateIs(Updater.Phase.CONFIRM);
        home.openDesktop();
        assertOpens(Game.class, next());
    }

    private void updateIs(Updater.Phase phase) {
        ReflectionHelpers.setField(Updater.get(context), "state", FakeGitHub.state(phase, 0, 0, 0, false));
    }

    private HomeActivity askForApps() throws Exception {
        add("pc-1", "ONE", State.ONLINE, PairState.PAIRED).rawAppList = null;
        add("pc-2", "TWO", State.ONLINE, PairState.PAIRED);
        FrontPrefs.setLastPc(context, "pc-1");
        HomeActivity home = home(LAUNCHER).get();
        idle(1000);
        manager.broken = true;
        home.openDesktop();
        assertTrue(manager.asked.await(10, TimeUnit.SECONDS));
        return home;
    }

    @Test
    public void askingForAppsIsShownAndEndsInTheAppList() throws Exception {
        HomeActivity home = askForApps();
        assertTrue(shows(home, R.string.ff_state_asking));
        manager.answer.countDown();
        finishThread("Find desktop");
        Intent apps = next();
        assertOpens(AppView.class, apps);
        assertEquals("pc-1", apps.getStringExtra(AppView.UUID_EXTRA));
        assertFalse(shows(home, R.string.ff_state_asking));
    }

    @Test
    public void anotherPcDropsTheAnswerOfTheFirst() throws Exception {
        HomeActivity home = askForApps();
        home.showPcSheet();
        idle(1000);
        clickText(home.currentSheet().root(), "TWO");
        assertEquals("pc-2", FrontPrefs.lastPc(context));
        manager.answer.countDown();
        finishThread("Find desktop");
        assertNull(next());
        assertEquals("pc-2", FrontPrefs.lastPc(context));
        // 새로 고른 PC는 바로 열린다
        manager.broken = false;
        home.openDesktop();
        Intent game = next();
        assertOpens(Game.class, game);
        assertEquals("pc-2", game.getStringExtra(Game.EXTRA_PC_UUID));
    }

    // ---- 등록 ----

    @Test
    public void waitingForThePcStopsWhileTheScreenIsOff() throws Exception {
        add("pc-1", "PC", State.UNKNOWN, PairState.NOT_PAIRED);
        ActivityController<PairActivity> pair = Robolectric.buildActivity(PairActivity.class,
                PairActivity.intent(context, "pc-1")).setup();
        idle(11_000);
        pair.pause().stop();
        idle(30_000);
        assertNull(next());
        assertFalse(pair.get().isFinishing());
        // 돌아오면 새로 묻기 시작하므로 12초를 새로 준다
        pair.start().resume();
        idle(11_500);
        assertNull(next());
        idle(1000);
        assertEquals(Failure.Kind.OFFLINE.name(), next().getStringExtra(StatusActivity.EXTRA_KIND));
    }

    private ActivityController<PairActivity> pairing(String error) throws Exception {
        add("pc-1", "PC", State.ONLINE, PairState.NOT_PAIRED);
        manager.broken = true;
        manager.error = error;
        ActivityController<PairActivity> pair = Robolectric.buildActivity(PairActivity.class,
                PairActivity.intent(context, "pc-1")).setup();
        waitUntil("등록 시작", () -> manager.asked.getCount() == 0);
        return pair;
    }

    @Test
    public void resultOfRegistrationWaitsForTheUser() throws Exception {
        ActivityController<PairActivity> pair = pairing("Connection reset");
        pair.pause().stop();
        manager.answer.countDown();
        finishThread("Pairing");
        assertNull(next());
        assertFalse(pair.get().isFinishing());
        pair.start().resume();
        idle(0);
        assertEquals(Failure.Kind.PAIR_FAILED.name(), next().getStringExtra(StatusActivity.EXTRA_KIND));
        assertTrue(pair.get().isFinishing());
    }

    @Test
    public void errorsWithoutAMessageAreNotShownAsNull() throws Exception {
        pairing(null);
        manager.answer.countDown();
        finishThread("Pairing");
        Intent guide = next();
        assertOpens(StatusActivity.class, guide);
        assertFalse(guide.getStringArrayListExtra(StatusActivity.EXTRA_KNOWN).toString().contains("null"));
    }

    @Test
    public void registrationIsNotRestartedByAnyConfigurationChange() throws Exception {
        int handled = context.getPackageManager().getActivityInfo(new ComponentName(context, PairActivity.class), 0)
                .configChanges;
        int needed = ActivityInfo.CONFIG_COLOR_MODE | ActivityInfo.CONFIG_FONT_WEIGHT_ADJUSTMENT
                | ActivityInfo.CONFIG_GRAMMATICAL_GENDER | ActivityInfo.CONFIG_DENSITY | ActivityInfo.CONFIG_LOCALE;
        assertEquals(needed, handled & needed);
    }

    // ---- 연결 중 ----

    @Test
    public void nothingStartsBeforeTheGraceEnds() {
        ConnectingScreen screen = ConnectingScreen.show(game("pc-1", 1, "Desktop"), "PC", "pc-1");
        int[] started = {0};
        // 화면 크기가 두 번 알려져도 한 번만 시작한다
        screen.startAfterGrace(() -> started[0]++);
        idle(400);
        screen.startAfterGrace(() -> started[0]++);
        idle(599);
        assertEquals(0, started[0]);
        idle(1);
        assertEquals(1, started[0]);
        idle(5000);
        assertEquals(1, started[0]);
        screen.dismiss();
    }

    @Test
    public void cancelIgnoresTheSecondTapButWorksWithinOneSecond() {
        Activity game = game("pc-1", 1, "Desktop");
        ConnectingScreen screen = ConnectingScreen.show(game, "PC", "pc-1");
        int[] started = {0};
        screen.startAfterGrace(() -> started[0]++);
        idle(200);
        screen.root().findViewById(R.id.ff_primary).performClick();
        idle(0);
        assertFalse(game.isFinishing());
        idle(400);
        screen.root().findViewById(R.id.ff_primary).performClick();
        idle(0);
        assertTrue(game.isFinishing());
        idle(5000);
        assertEquals("취소한 뒤에는 시작하지 않는다", 0, started[0]);
    }

    @Test
    public void connectingScreenNamesWhatItOpens() {
        String[][] names = {{"Desktop", context.getString(R.string.ff_connecting)},
                {null, context.getString(R.string.ff_connecting_screen)},
                // 열린 연결을 이어서 쓸 때는 앱 이름을 모른다
                {"app", context.getString(R.string.ff_connecting_screen)},
                {"Steam", context.getString(R.string.ff_connecting_app, "Steam")}};
        for (String[] each : names) {
            ConnectingScreen screen = ConnectingScreen.show(game("pc-1", 1, each[0]), "PC", "pc-1");
            assertTrue(each[0], shows(screen.root(), each[1]));
            screen.dismiss();
        }
    }

    // ---- 이름 ----

    private void assertSameNames() {
        int[][] pairs = {{R.string.ff_icon_keyboard, R.string.fd_st_kb_open},
                {R.string.ff_icon_keyboard_close, R.string.fd_st_kb_close},
                {R.string.ff_icon_swap, R.string.fd_tb_alt_tab_desc}, {R.string.ff_icon_task, R.string.fd_tb_task_view},
                {R.string.ff_icon_undo, R.string.fd_tb_undo}, {R.string.ff_icon_copy, R.string.fd_tb_copy},
                {R.string.ff_icon_paste, R.string.fd_tb_paste}, {R.string.ff_icon_lang, R.string.fd_tb_hangul},
                {R.string.ff_icon_delete, R.string.fd_tb_del_desc}, {R.string.ff_icon_tab, R.string.fd_tb_tab},
                {R.string.ff_icon_shift, R.string.fd_tb_shift}, {R.string.ff_icon_win, R.string.fd_tb_win},
                {R.string.ff_icon_left_click, R.string.fd_st_left_click},
                {R.string.ff_icon_right_click, R.string.fd_st_right_click},
                {R.string.ff_icon_refit, R.string.fd_st_refit}, {R.string.ff_icon_zoom, R.string.fd_st_zoom},
                {R.string.ff_touch_direct, R.string.fd_mode_touch}, {R.string.ff_touch_pad, R.string.fd_mode_trackpad},
                {R.string.ff_place, R.string.fd_st_place}, {R.string.ff_place_height, R.string.fd_st_level},
                {R.string.ff_height_top, R.string.fd_st_level_top}, {R.string.ff_height_mid, R.string.fd_st_level_mid},
                {R.string.ff_height_bottom, R.string.fd_st_level_bottom},
                {R.string.ff_side_left, R.string.fd_st_side_left}, {R.string.ff_side_right, R.string.fd_st_side_right},
                {R.string.ff_place_side_cover, R.string.fd_st_side},
                {R.string.ff_place_side_fold, R.string.fd_st_side_fold},
                {R.string.ff_place_side_tab, R.string.fd_st_side_tab},
                {R.string.ff_place_only_cover, R.string.fd_st_place_phone},
                {R.string.ff_place_only_fold, R.string.fd_st_place_fold},
                {R.string.ff_place_only_tab, R.string.fd_st_place_tab}, {R.string.ff_help_hold, R.string.fd_st_hint}};
        List<String> different = new ArrayList<>();
        for (int[] pair : pairs) {
            if (!context.getString(pair[0]).equals(context.getString(pair[1]))) {
                different.add(context.getString(pair[0]) + " / " + context.getString(pair[1]));
            }
        }
        int[][] qualities = {{R.string.ff_icon_quality_auto, R.string.fd_quality_auto, R.string.ff_quality_auto},
                {R.string.ff_icon_quality_high, R.string.fd_quality_high, R.string.ff_quality_high},
                {R.string.ff_icon_quality_saver, R.string.fd_quality_saver, R.string.ff_quality_saver}};
        for (int[] each : qualities) {
            String remote = context.getString(R.string.fd_tb_quality_value, context.getString(each[1]));
            if (!context.getString(each[0]).equals(remote)
                    || !context.getString(each[2]).equalsIgnoreCase(context.getString(each[1]))) {
                different.add(context.getString(each[0]) + ", " + context.getString(each[2]) + " / " + remote);
            }
        }
        assertEquals(new ArrayList<>(), different);
    }

    @Test
    public void namesMatchTheStreamScreen() {
        assertSameNames();
    }

    @Test
    @Config(qualifiers = "en")
    public void englishNamesMatchTheStreamScreen() {
        assertSameNames();
    }
}
