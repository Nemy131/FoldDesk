package com.limelight.folddesk.front;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Looper;
import android.view.View;

import com.limelight.PcView;
import com.limelight.R;
import com.limelight.folddesk.update.FakeGitHub;
import com.limelight.folddesk.update.Updater;
import com.limelight.folddesk.update.Updater.Phase;
import com.limelight.nvstream.http.ComputerDetails.State;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.preferences.StreamSettings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowNetworkInfo;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.ArrayList;

/** 새 버전이 첫 화면, 설정, 등록 화면에 어떻게 이어지는지 본다. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ko", application = Application.class, shadows = ShadowMoonBridge.class,
        instrumentedPackages = "com.limelight.nvstream.jni")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FrontUpdateTest {
    private Context context;
    private FakeGitHub github;
    private Updater updater;

    @Before
    public void prepare() throws Exception {
        System.setProperty("robolectric.createActivityContexts", "true");
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("GlPreferences", 0).edit().putString("Renderer", "test")
                .putString("Fingerprint", Build.FINGERPRINT).apply();
        github = new FakeGitHub(context);
        shadowOf(context.getPackageManager()).setCanRequestPackageInstalls(true);
        shadowOf(context.getSystemService(ConnectivityManager.class)).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, true));
        updater = Updater.get(context);
    }

    @After
    public void finish() throws Exception {
        github.close();
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private static ArrayList<View> named(Activity activity, int name) {
        ArrayList<View> found = new ArrayList<>();
        activity.getWindow().getDecorView().findViewsWithText(found, activity.getString(name),
                View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        return found;
    }

    private static boolean shows(Activity activity, String text) {
        ArrayList<View> found = new ArrayList<>();
        activity.getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
        found.removeIf(view -> !view.isShown());
        return !found.isEmpty();
    }

    private ActivityController<PcView> home() {
        ActivityController<PcView> controller = Robolectric.buildActivity(PcView.class).setup();
        HomeActivity home = controller.get();
        home.updateComputer(FrontStateTest.pc("pc-1", "DESKTOP-7K2M", State.ONLINE, PairState.PAIRED));
        home.loaded();
        idle(1000);
        return controller;
    }

    @Test
    public void homeShowsTheNewVersionAndInstallsOnPress() throws Exception {
        ActivityController<PcView> controller = home();
        HomeActivity home = controller.get();
        assertFalse(shows(home, "새 버전"));
        assertTrue(named(home, R.string.ff_update_install).isEmpty());

        controller.pause();
        FakeGitHub.makeDue(context);
        controller.resume();
        FakeGitHub.waitUntil("받음", () -> updater.state().phase == Phase.READY);
        assertTrue(shows(home, "새 버전 0.5.0"));
        assertTrue(shows(home, home.getString(R.string.ff_update_ready)));

        // 화면이 막 나왔을 때의 누름은 무시한다
        named(home, R.string.ff_update_install).get(0).performClick();
        assertEquals(Phase.READY, updater.state().phase);
        idle(1000);
        named(home, R.string.ff_update_install).get(0).performClick();
        assertEquals(Phase.INSTALLING, updater.state().phase);
        assertTrue(shows(home, home.getString(R.string.ff_update_installing)));
        assertTrue(named(home, R.string.ff_update_install).isEmpty());
        FakeGitHub.waitUntil("맡김", () -> ReflectionHelpers.<Integer>getField(updater, "session") != -1);

        // 화면을 다시 그려도 남는다
        home.rebuild();
        assertTrue(shows(home, "새 버전 0.5.0"));
        controller.pause().stop().destroy();
    }

    @Test
    public void otherScreensDoNotCheckByThemselves() {
        FakeGitHub.makeDue(context);
        Robolectric.buildActivity(StreamSettings.class).setup();
        Robolectric.buildActivity(HelpIconsActivity.class).setup();
        idle(1000);
        assertFalse(updater.isChecking());
        assertEquals(0, github.requests.size());
    }

    @Test
    public void settingsCheckNowTellsTheResult() throws Exception {
        RuntimeEnvironment.setQualifiers("+w1480dp-h924dp-land-320dpi");
        SettingsActivity settings = Robolectric.buildActivity(StreamSettings.class).setup().get();
        assertTrue(shows(settings, "지금 버전은 0.4.0입니다."));
        SettingsCatalog.Item now = null, auto = null;
        for (SettingsCatalog.Group group : SettingsCatalog.more(new SettingsCatalog.Device())) {
            for (SettingsCatalog.Item item : group.items) {
                now = item.key.equals(SettingsCatalog.CHECK_UPDATE) ? item : now;
                auto = item.key.equals(FrontPrefs.AUTO_UPDATE) ? item : auto;
            }
        }
        assertTrue(auto.on);
        github.release = null;
        settings.click(now);
        assertTrue(shows(settings, "확인하는 중"));
        FakeGitHub.waitUntil("답", () -> shows(settings, "GitHub에서 받은 오류 번호: 404"));
        assertFalse(shows(settings, "확인하는 중"));
        github.release = "{\"tag_name\":\"v0.4.0\",\"assets\":[]}";
        settings.click(now);
        FakeGitHub.waitUntil("답", () -> shows(settings, "지금 버전 0.4.0보다 새로운 버전이 없습니다."));

        settings.click(auto);
        assertFalse(FrontPrefs.main(context).getBoolean(FrontPrefs.AUTO_UPDATE, true));
    }

    @Test
    public void pairingBlocksUntilItEnds() {
        ActivityController<PairActivity> controller = Robolectric.buildActivity(PairActivity.class,
                PairActivity.firstRun(context)).setup();
        assertFalse(FakeGitHub.isHeld());
        controller.get().showPin("4827");
        assertTrue(FakeGitHub.isHeld());
        controller.pause().stop().destroy();
        assertFalse(FakeGitHub.isHeld());
        assertNull(shadowOf(controller.get()).getNextStartedActivity());
    }
}
