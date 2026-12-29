package com.limelight.folddesk.front;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.view.View;

import com.limelight.PcView;
import com.limelight.R;
import com.limelight.folddesk.update.FakeGitHub;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.preferences.StreamSettings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.xmlpull.v1.XmlPullParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 저장값과 액티비티의 상태: 설정 키 보존, 마지막 화면 저장과 삭제, 바로 연결, 백업 제외. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, shadows = ShadowMoonBridge.class,
        instrumentedPackages = "com.limelight.nvstream.jni")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FrontStateTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private Context context;

    @Before
    public void prepare() {
        // 실제 기기처럼 액티비티가 자기 화면(Display)을 알게 한다
        System.setProperty("robolectric.createActivityContexts", "true");
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("GlPreferences", 0).edit().putString("Renderer", "test")
                .putString("Fingerprint", Build.FINGERPRINT).apply();
        FakeGitHub.reset(context);
    }

    // ---- 설정 ----

    private static Map<String, SettingsCatalog.Item> catalog(SettingsCatalog.Device device) {
        Map<String, SettingsCatalog.Item> items = new HashMap<>();
        for (SettingsCatalog.Item item : SettingsCatalog.main(device)) {
            assertNull(item.key, items.put(item.key, item));
        }
        for (SettingsCatalog.Group group : SettingsCatalog.more(device)) {
            for (SettingsCatalog.Item item : group.items) {
                assertNull(item.key + " twice", items.put(item.key, item));
            }
        }
        return items;
    }

    @Test
    public void everyOldSettingIsStillThereWithTheSameValues() throws Exception {
        SettingsCatalog.Device cover = new SettingsCatalog.Device(), fold = new SettingsCatalog.Device();
        fold.foldable = true;
        for (SettingsCatalog.Device device : new SettingsCatalog.Device[]{cover, fold}) {
            Map<String, SettingsCatalog.Item> items = catalog(device);
            int old = 0;
            XmlResourceParser xml = context.getResources().getXml(R.xml.preferences);
            for (int event; (event = xml.next()) != XmlPullParser.END_DOCUMENT; ) {
                if (event != XmlPullParser.START_TAG || xml.getName().startsWith("PreferenceScreen")
                        || xml.getName().equals("PreferenceCategory")) {
                    continue;
                }
                old++;
                String key = xml.getAttributeValue(ANDROID, "key");
                if (key == null) {
                    assertTrue(xml.getName().endsWith("ConfirmDeleteOscPreference"));
                    assertNotNull(items.get(SettingsCatalog.RESET_BUTTONS));
                    continue;
                }
                SettingsCatalog.Item item = items.get(key);
                assertNotNull(key, item);
                String def = xml.getAttributeValue(ANDROID, "defaultValue");
                if (def != null) {
                    assertEquals(key, def, item.type == SettingsCatalog.Type.SWITCH ? String.valueOf(item.on) : item.def);
                }
                int values = xml.getAttributeResourceValue(ANDROID, "entryValues", 0);
                if (values != 0) {
                    assertEquals(key, values, item.values);
                }
                if (item.type == SettingsCatalog.Type.SLIDER) {
                    assertEquals(key, xml.getAttributeIntValue(ANDROID, "max", 100), item.max);
                }
                String needs = xml.getAttributeValue(ANDROID, "dependency");
                assertEquals(key, needs, item.dependsOn);
            }
            assertEquals(42, old);
        }
    }

    @Test
    public void openingSettingsKeepsOldValues() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putString("list_resolution", "1280x720").putInt("seekbar_bitrate_kbps", 7500)
                .putBoolean("checkbox_touchscreen_trackpad", true).putInt("folddesk_quality", 2)
                .putString("video_format", "forceh265").putInt("seekbar_osc_opacity", 40).apply();
        Map<String, ?> before = new HashMap<>(prefs.getAll());
        Robolectric.buildActivity(StreamSettings.class).setup();
        for (Map.Entry<String, ?> each : before.entrySet()) {
            assertEquals(each.getKey(), each.getValue(), prefs.getAll().get(each.getKey()));
        }
    }

    @Test
    public void typesOfSavedValuesDoNotChange() {
        SettingsActivity settings = Robolectric.buildActivity(StreamSettings.class).setup().get();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        Map<String, SettingsCatalog.Item> items = catalog(new SettingsCatalog.Device());
        settings.setValue(items.get("checkbox_touchscreen_trackpad"), "true");
        settings.setValue(items.get(FrontPrefs.QUALITY), "1");
        settings.setValue(items.get("list_resolution"), "1280x720");
        settings.click(items.get("checkbox_host_audio"));
        assertTrue(prefs.getBoolean("checkbox_touchscreen_trackpad", false));
        assertEquals(1, prefs.getInt("folddesk_quality", 0));
        assertEquals("1280x720", prefs.getString("list_resolution", ""));
        assertTrue(prefs.getBoolean("checkbox_host_audio", false));
        // 해상도를 바꾸면 비트레이트도 그 크기의 기본값이 된다
        assertEquals(com.limelight.preferences.PreferenceConfiguration.getDefaultBitrate("1280x720", "60"),
                prefs.getInt("seekbar_bitrate_kbps", 0));
    }

    @Test
    public void unsupportedSizesAreLowered() {
        assertEquals("2560x1440", SettingsCatalog.limitResolution("3840x2160", 2560));
        assertEquals("1280x720", SettingsCatalog.limitResolution("3840x2160", 1280));
        assertEquals("3840x2160", SettingsCatalog.limitResolution("3840x2160", 0));
        assertEquals("auto", SettingsCatalog.limitResolution("auto", 1280));
        assertEquals("60", SettingsCatalog.limitFps("120", 60, false));
        assertEquals("120", SettingsCatalog.limitFps("120", 60, true));
        assertEquals("120", SettingsCatalog.limitFps("120", 119.8f, false));
    }

    // ---- 마지막 화면 ----

    @Test
    public void lastScreenIsKeptOnlyWhileTurnedOn() {
        Bitmap bitmap = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888);
        LastScreen.save(context, "pc-1", bitmap);
        assertFalse("off by default", LastScreen.file(context, "pc-1").exists());

        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.LAST_SCREEN, true).apply();
        LastScreen.save(context, "pc-1", bitmap);
        LastScreen.save(context, "pc-2", bitmap);
        assertTrue(LastScreen.time(context, "pc-1") > 0);

        // PC를 지우면 그 PC의 것만 지운다
        PcActions.forget(context, "pc-1");
        assertFalse(LastScreen.file(context, "pc-1").exists());
        assertTrue(LastScreen.file(context, "pc-2").exists());

        // 설정에서 끄면 모두 지운다
        SettingsActivity settings = Robolectric.buildActivity(StreamSettings.class).setup().get();
        settings.click(catalog(new SettingsCatalog.Device()).get(FrontPrefs.LAST_SCREEN));
        assertFalse(LastScreen.isEnabled(context));
        assertFalse(LastScreen.dir(context).exists());
        assertNull(LastScreen.load(context, "pc-2"));
    }

    // 지우는 시험과 나눈다. Windows에서는 Robolectric이 읽은 그림 파일을 닫지 않아 지울 수 없다.
    @Test
    public void lastScreenIsLoadedWhileTurnedOn() {
        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.LAST_SCREEN, true).apply();
        LastScreen.save(context, "pc-1", Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888));
        assertEquals(64, LastScreen.load(context, "pc-1").getWidth());
        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.LAST_SCREEN, false).apply();
        assertNull(LastScreen.load(context, "pc-1"));
    }

    @Test
    public void lastScreenNameCannotLeaveItsFolder() {
        assertEquals(LastScreen.dir(context), LastScreen.file(context, "../../shared_prefs/x").getParentFile());
    }

    @Test
    public void lastScreenIsNotBackedUp() throws Exception {
        assertEquals(1, excludes(R.xml.backup_rules));
        assertEquals(2, excludes(R.xml.backup_rules_s));
    }

    private int excludes(int id) throws Exception {
        int count = 0;
        XmlResourceParser xml = context.getResources().getXml(id);
        for (int event; (event = xml.next()) != XmlPullParser.END_DOCUMENT; ) {
            if (event == XmlPullParser.START_TAG && "exclude".equals(xml.getName())
                    && LastScreen.DIR.equals(xml.getAttributeValue(null, "path"))) {
                count++;
            }
        }
        return count;
    }

    // ---- 바로 연결 ----

    static ComputerDetails pc(String uuid, String name, ComputerDetails.State state, PairState pair) {
        ComputerDetails details = new ComputerDetails();
        details.uuid = uuid;
        details.name = name;
        details.state = state;
        details.pairState = pair;
        details.localAddress = new ComputerDetails.AddressTuple("192.168.0.24", 47989);
        details.activeAddress = state == ComputerDetails.State.ONLINE ? details.localAddress : null;
        details.macAddress = "00:11:22:33:44:55";
        return details;
    }

    private static final Intent LAUNCHER = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);

    private static HomeActivity load(ActivityController<PcView> controller) {
        HomeActivity view = controller.get();
        view.updateComputer(pc("pc-1", "DESKTOP", ComputerDetails.State.UNKNOWN, PairState.PAIRED));
        view.loaded();
        return view;
    }

    @Test
    public void autoConnectRunsOnceOnLaunch() {
        assertFalse("off by default", load(Robolectric.buildActivity(PcView.class, LAUNCHER).setup()).isWaiting());

        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.AUTO_CONNECT, true).apply();
        ActivityController<PcView> controller = Robolectric.buildActivity(PcView.class, LAUNCHER).setup();
        HomeActivity home = load(controller);
        assertTrue(home.isWaiting());
        // 원격 화면에 갔다가 돌아오면 다시 연결하지 않는다
        controller.pause().stop();
        assertFalse(home.isWaiting());
        controller.start().resume();
        home.loaded();
        assertFalse(home.isWaiting());
    }

    @Test
    public void autoConnectSkipsShortcutsAndRestarts() {
        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.AUTO_CONNECT, true).apply();
        assertFalse(load(Robolectric.buildActivity(PcView.class, new Intent()).setup()).isWaiting());
        assertFalse(load(Robolectric.buildActivity(PcView.class, LAUNCHER).setup(new Bundle())).isWaiting());
        context.getSharedPreferences("DecoderTombstone", 0).edit().putInt("CrashCount", 1).apply();
        ActivityController<PcView> crashed = Robolectric.buildActivity(PcView.class, LAUNCHER).setup();
        assertFalse(load(crashed).isWaiting());
    }

    @Test
    public void noRegisteredPcOpensRegistration() {
        HomeActivity view = Robolectric.buildActivity(PcView.class, LAUNCHER).setup().get();
        view.updateComputer(pc("pc-9", "NEW", ComputerDetails.State.ONLINE, PairState.NOT_PAIRED));
        view.loaded();
        Intent next = shadowOf(view).getNextStartedActivity();
        assertEquals(PairActivity.class.getName(), next.getComponent().getClassName());
        view.loaded();
        assertNull("only once", shadowOf(view).getNextStartedActivity());
    }

    // ---- 화면 크기 글 ----

    /** 어느 창에서도 모니터 크기이고, 예전 판의 "글자 크게"는 남아 있어도 쓰지 않는다. */
    @Test
    public void homeNamesTheMonitorSize() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putString("folddesk_fold_size", "large").commit();
        for (String window : new String[]{"ko-w411dp-h960dp-port-420dpi", "ko-w750dp-h832dp-port-420dpi",
                "ko-w1480dp-h924dp-land-320dpi"}) {
            RuntimeEnvironment.setQualifiers(window);
            HomeActivity home = Robolectric.buildActivity(PcView.class, LAUNCHER).setup().get();
            assertEquals(window, "PC 모니터 그대로, 최대 3840×2160",
                    org.robolectric.util.ReflectionHelpers.callInstanceMethod(HomeActivity.class, home, "sizeText"));
        }
        prefs.edit().putString("list_resolution", "1920x1080").commit();
        HomeActivity home = Robolectric.buildActivity(PcView.class, LAUNCHER).setup().get();
        assertEquals("설정한 크기의 화면 (1920×1080)",
                org.robolectric.util.ReflectionHelpers.callInstanceMethod(HomeActivity.class, home, "sizeText"));
    }

    // ---- 약속한 저장값 ----

    @Test
    public void toolbarValuesFollowTheAgreement() {
        Set<String> places = new HashSet<>();
        for (DeviceShape shape : DeviceShape.values()) {
            places.add(shape.key + "=" + FrontPrefs.side(context, shape) + "/" + FrontPrefs.height(context, shape));
        }
        assertEquals(new HashSet<>(List.of("cover=right/mid", "fold=right/mid", "tab=left/mid")), places);
        SettingsCatalog.Device fold = new SettingsCatalog.Device();
        fold.foldable = true;
        Map<String, SettingsCatalog.Item> items = catalog(fold);
        assertFalse(items.containsKey("folddesk_fold_size"));
        assertEquals("auto", items.get("list_resolution").def);
        assertEquals("swap", items.get("folddesk_now_slot").def);
        assertFalse(items.get("folddesk_auto_connect").on);
        assertFalse(items.get("folddesk_last_screen").on);
    }

    @Test
    public void choosingAHeightDropsTheDraggedPlace() {
        SharedPreferences prefs = FrontPrefs.toolbar(context);
        prefs.edit().putString("height_cover", "top").putString("drag_cover", "top:-31.5")
                .putString("drag_tab", "mid:12.0").commit();
        assertTrue(FrontPrefs.isHeightMoved(context, DeviceShape.COVER));
        // 쪽만 바꾸면 끈 자리는 남는다
        FrontPrefs.setSide(context, DeviceShape.COVER, "left");
        assertTrue(FrontPrefs.isHeightMoved(context, DeviceShape.COVER));
        // 같은 높이를 다시 골라도 지우고, 다른 기기 모양의 것은 둔다
        FrontPrefs.setHeight(context, DeviceShape.COVER, "top");
        assertFalse(prefs.contains("drag_cover"));
        assertEquals("top", prefs.getString("height_cover", null));
        assertEquals("mid:12.0", prefs.getString("drag_tab", null));
        // 높이와 맞지 않거나 읽을 수 없는 값은 도구 막대도 무시한다
        prefs.edit().putString("height_tab", "bottom").putString("drag_cover", "top:x").commit();
        assertFalse(FrontPrefs.isHeightMoved(context, DeviceShape.TAB));
        assertFalse(FrontPrefs.isHeightMoved(context, DeviceShape.COVER));
    }

    // ---- 보내지 못한 글 ----

    @Test
    public void unsentTextIsShownOnceAndNotStored() {
        String text = "보내지 못한 글입니다. ".repeat(40);
        StatusActivity.handOver(text);
        Intent intent = StatusActivity.intent(context, Failure.Kind.DROPPED, "PC", "pc-1", null);
        ActivityController<StatusActivity> controller = Robolectric.buildActivity(StatusActivity.class, intent).setup();
        assertFalse(controller.get().getIntent().getExtras().toString().contains("보내지"));

        ArrayList<View> found = new ArrayList<>();
        controller.get().getWindow().getDecorView().findViewsWithText(found,
                context.getString(R.string.ff_unsent_copy), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1, found.size());
        SystemClock.sleep(1000);
        found.get(0).performClick();
        assertEquals(text, context.getSystemService(ClipboardManager.class).getPrimaryClip().getItemAt(0)
                .getText().toString());

        Bundle state = new Bundle();
        controller.saveInstanceState(state);
        assertFalse(state.toString().contains("보내지"));

        found.clear();
        Robolectric.buildActivity(StatusActivity.class, intent).setup().get().getWindow().getDecorView()
                .findViewsWithText(found, context.getString(R.string.ff_unsent_copy),
                        View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertTrue(found.isEmpty());
    }
}
