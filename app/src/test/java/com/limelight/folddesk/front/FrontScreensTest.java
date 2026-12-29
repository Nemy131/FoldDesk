package com.limelight.folddesk.front;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.text.Layout;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.AppView;
import com.limelight.Game;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.folddesk.update.FakeGitHub;
import com.limelight.folddesk.update.Updater.Phase;
import com.limelight.grid.AppGridAdapter;
import com.limelight.nvstream.http.ComputerDetails.State;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowBuild;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * 화면마다 실제로 그려 작은 단추, 이름 없는 단추, 잘린 글자, 겹친 단추를 찾는다. 그림은 build/ui-shots에 남는다.
 */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, shadows = ShadowMoonBridge.class,
        instrumentedPackages = "com.limelight.nvstream.jni")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FrontScreensTest {
    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-font{5}")
    public static Collection<Object[]> screens() {
        List<Object[]> out = new ArrayList<>();
        for (float font : new float[]{1f, 2f}) {
            out.add(new Object[]{"cover", 411, 960, 420, true, font});
            out.add(new Object[]{"fold", 749, 832, 420, true, font});
            out.add(new Object[]{"tab", 1480, 924, 320, false, font});
            // 가로로 눕힌 커버와 좁은 분할 화면
            out.add(new Object[]{"cover-land", 960, 411, 420, true, font});
            out.add(new Object[]{"split", 320, 420, 420, true, font});
        }
        return out;
    }

    private final String device;
    private final int widthDp, heightDp, dpi;
    private final boolean foldable;
    private final float font;
    private final List<String> problems = new ArrayList<>();

    public FrontScreensTest(String device, int widthDp, int heightDp, int dpi, boolean foldable, float font) {
        this.device = device;
        this.widthDp = widthDp;
        this.heightDp = heightDp;
        this.dpi = dpi;
        this.foldable = foldable;
        this.font = font;
    }

    @Test
    public void everyScreenIsUsable() throws Exception {
        // 실제 기기처럼 액티비티가 자기 화면(Display)을 알게 한다
        System.setProperty("robolectric.createActivityContexts", "true");
        RuntimeEnvironment.setQualifiers("ko-w" + widthDp + "dp-h" + heightDp + "dp-"
                + (widthDp > heightDp ? "land" : "port") + "-" + dpi + "dpi");
        RuntimeEnvironment.setFontScale(font);
        ShadowBuild.setModel("SM-F966N");
        Context context = RuntimeEnvironment.getApplication();
        for (String feature : new String[]{PackageManager.FEATURE_TOUCHSCREEN, PackageManager.FEATURE_USB_HOST,
                PackageManager.FEATURE_PICTURE_IN_PICTURE, PackageManager.FEATURE_SENSOR_GYROSCOPE}) {
            shadowOf(context.getPackageManager()).setSystemFeature(feature, true);
        }
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE, foldable);
        context.getSharedPreferences("GlPreferences", 0).edit().putString("Renderer", "test")
                .putString("Fingerprint", Build.FINGERPRINT).apply();
        FakeGitHub.reset(context);

        home(context);
        pair();
        failures();
        unsent();
        Activity app = Robolectric.buildActivity(HelpIconsActivity.class,
                new Intent().putExtra(Game.EXTRA_APP_NAME, "이름이 아주 길어서 한 줄에 들어가지 않는 프로그램")).setup().get();
        ConnectingScreen connecting = ConnectingScreen.show(app, "DESKTOP-7K2M", "pc-1");
        shoot("connecting-app", connecting.root());
        connecting.dismiss();
        connecting = ConnectingScreen.show(activity(), "DESKTOP-7K2M", "pc-1");
        shoot("connecting-0", connecting.root());
        connecting.stage("RTSP handshake");
        shoot("connecting-2", connecting.root());
        connecting.dismiss();
        settings();
        apps(context);
        HelpIconsActivity help = Robolectric.buildActivity(HelpIconsActivity.class).setup().get();
        shoot("help", help);
        shoot("sheet-font", help.showFontNotice());

        assertTrue(device + " font " + font + "\n" + TextUtils.join("\n", problems), problems.isEmpty());
    }

    private Activity activity() {
        return Robolectric.buildActivity(HelpIconsActivity.class,
                new Intent().putExtra(Game.EXTRA_APP_NAME, "Desktop")).setup().get();
    }

    private void home(Context context) throws Exception {
        HomeActivity home = Robolectric.buildActivity(PcView.class).setup().get();
        home.updateComputer(FrontStateTest.pc("pc-1", "DESKTOP-7K2M", State.ONLINE, PairState.PAIRED));
        home.updateComputer(FrontStateTest.pc("pc-2", "작업실에 있는 아주 긴 이름의 컴퓨터", State.OFFLINE, PairState.PAIRED));
        home.loaded();
        shoot("home-tip", home);
        find(home.getWindow().getDecorView(), UpdateCard.class).show(
                FakeGitHub.state(Phase.READY, 0, 0, 0, true));
        shoot("home-tip-update", home);
        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.FOLD_TIP_SEEN, true).apply();
        home.rebuild();
        shoot("home", home);
        updates(home);
        home.showPcSheet();
        shoot("sheet-pc", home.currentSheet());
        PcActions.confirmDelete(home, null, FrontStateTest.pc("pc-1", "A", State.ONLINE, PairState.PAIRED), null, null);
        shoot("sheet-delete", home.currentSheet());
        PcActions.foldTip(home);
        shoot("sheet-foldtip", home.currentSheet());

        FrontPrefs.main(context).edit().putBoolean(FrontPrefs.LAST_SCREEN, true).apply();
        Bitmap picture = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
        picture.eraseColor(Color.rgb(40, 90, 110));
        LastScreen.save(context, "pc-2", picture);
        FrontPrefs.setLastPc(context, "pc-2");
        home.updateComputer(FrontStateTest.pc("pc-2", "작업실에 있는 아주 긴 이름의 컴퓨터", State.OFFLINE, PairState.PAIRED));
        shoot("home-long", home);
    }

    /** 새 버전 카드의 모습들 */
    private void updates(HomeActivity home) throws Exception {
        UpdateCard card = find(home.getWindow().getDecorView(), UpdateCard.class);
        card.show(FakeGitHub.state(Phase.AVAILABLE, 0, 0, 0, false));
        shoot("home-update-available", home);
        card.show(FakeGitHub.state(Phase.DOWNLOADING, 42, 0, 0, false));
        shoot("home-update-downloading", home);
        card.show(FakeGitHub.state(Phase.READY, 0, 0, 0, true));
        shoot("home-update-ready", home);
        card.show(FakeGitHub.state(Phase.READY, 0, R.string.ff_update_held, 0, true));
        shoot("home-update-held", home);
        card.show(FakeGitHub.state(Phase.INSTALLING, 0, 0, 0, false));
        shoot("home-update-installing", home);
        card.show(FakeGitHub.state(Phase.CONFIRM, 0, R.string.ff_update_waiting, 0, true));
        shoot("home-update-waiting", home);
        card.show(FakeGitHub.state(Phase.READY, 0, R.string.ff_update_after_check, 0, true));
        shoot("home-update-after-check", home);
        card.show(FakeGitHub.state(Phase.FAILED, 0, R.string.ff_update_fail_refused, 4, false));
        shoot("home-update-failed", home);
        home.rebuild();
    }

    private void pair() throws Exception {
        PairActivity pair = Robolectric.buildActivity(PairActivity.class,
                PairActivity.firstRun(RuntimeEnvironment.getApplication())).setup().get();
        shoot("pair-empty", pair);
        pair.updateComputer(FrontStateTest.pc("a", "DESKTOP-7K2M", State.ONLINE, PairState.NOT_PAIRED));
        shoot("pair", pair);
        pair.updateComputer(FrontStateTest.pc("b", "작업실에 있는 아주 긴 이름의 컴퓨터", State.OFFLINE, PairState.NOT_PAIRED));
        pair.showAddressError(pair.getString(R.string.ff_address_empty));
        shoot("pair-error", pair);
        pair.showPin("4827");
        shoot("pin", pair);
        pair.onBackPressed();
        shoot("sheet-leave", pair.currentSheet());
    }

    private void failures() throws Exception {
        for (Failure.Kind kind : Failure.Kind.values()) {
            ArrayList<String> known = new ArrayList<>();
            if (kind == Failure.Kind.NO_START) {
                known.add("멈춘 단계: RTSP handshake");
                known.add("받은 오류 번호: 110");
            }
            Intent intent = StatusActivity.intent(RuntimeEnvironment.getApplication(), kind, "DESKTOP-7K2M", "pc-1", known);
            shoot("fail-" + kind.name().toLowerCase(java.util.Locale.ROOT),
                    Robolectric.buildActivity(StatusActivity.class, intent).setup().get());
        }
    }

    private void unsent() throws Exception {
        StatusActivity.handOver("회의는 오후 3시로 옮기고, 자료는 내일 아침까지 보내 주세요.\n감사합니다.");
        Intent intent = StatusActivity.intent(RuntimeEnvironment.getApplication(), Failure.Kind.DROPPED,
                "DESKTOP-7K2M", "pc-1", null);
        shoot("fail-unsent", Robolectric.buildActivity(StatusActivity.class, intent).setup().get());
    }

    private void settings() throws Exception {
        SettingsActivity settings = Robolectric.buildActivity(StreamSettings.class).setup().get();
        shoot("settings", settings);
        boolean cover = DeviceShape.layout(settings) == DeviceShape.COVER;
        if (cover) {
            settings.showMore(true);
        }
        View root = settings.getWindow().getDecorView();
        shoot("settings-update", root);
        ArrayList<View> found = new ArrayList<>();
        root.findViewsWithText(found, settings.getString(R.string.ff_set_auto_update), View.FIND_VIEWS_WITH_TEXT);
        View row = found.get(0);
        while (!(row.getParent().getParent().getParent() instanceof ScrollView)) {
            row = (View) row.getParent();
        }
        ScrollView scroll = (ScrollView) row.getParent().getParent().getParent();
        Rect at = bounds(scroll, found.get(0));
        scroll.scrollTo(0, scroll.getScrollY() + at.top - 60 * dpi / 160);
        shoot("settings-update", root);
        scroll.scrollTo(0, 0);
        if (cover) {
            settings.showMore(false);
        }
        if (DeviceShape.layout(settings) == DeviceShape.COVER) {
            settings.showMore(true);
            shoot("settings-more", settings);
            settings.showMore(false);
        }
        shoot("sheet-place", settings.showPlace());
        SettingsCatalog.Device all = new SettingsCatalog.Device();
        for (SettingsCatalog.Group group : SettingsCatalog.more(all)) {
            for (SettingsCatalog.Item item : group.items) {
                if (item.key.equals(FrontPrefs.NOW_SLOT) || item.key.equals("frame_pacing")) {
                    settings.pick(item);
                    shoot("sheet-" + item.key, settings.currentSheet());
                } else if (item.key.equals(SettingsCatalog.BITRATE)) {
                    settings.slide(item);
                    shoot("sheet-bitrate", settings.currentSheet());
                }
            }
        }
    }

    private void apps(Context context) throws Exception {
        AppListActivity apps = Robolectric.buildActivity(AppView.class, new Intent()
                .putExtra(AppView.NAME_EXTRA, "DESKTOP-7K2M").putExtra(AppView.UUID_EXTRA, "pc-1")).setup().get();
        shoot("apps-empty", apps);
        apps.useAdapter(new AppGridAdapter(apps, PreferenceConfiguration.readPreferences(context),
                FrontStateTest.pc("pc-1", "DESKTOP-7K2M", State.ONLINE, PairState.PAIRED), "0123", false));
        apps.showApps(Arrays.asList(new NvApp("Desktop", 1, false), new NvApp("Steam Big Picture", 2, false),
                new NvApp("이름이 아주 길어서 한 줄에 들어가지 않는 프로그램", 3, false)));
        apps.showRunning(2);
        shoot("apps", apps);
        GridView grid = find(apps.getWindow().getDecorView(), GridView.class);
        apps.menu((AppView.AppObject) grid.getAdapter().getItem(1), grid.getChildAt(1));
        shoot("sheet-app", apps.currentSheet());
    }

    // ---- 그리고 살피기 ----

    private void shoot(String name, Activity activity) throws Exception {
        shoot(name, activity.getWindow().getDecorView());
    }

    private void shoot(String name, FdSheet sheet) throws Exception {
        shoot(name, sheet.root());
        sheet.dismiss();
    }

    private void shoot(String name, View root) throws Exception {
        int width = widthDp * dpi / 160, height = heightDp * dpi / 160;
        for (int i = 0; i < 2; i++) {
            root.forceLayout();
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);
        }
        settle(root);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xFF20242E);
        root.draw(new Canvas(bitmap));
        File dir = new File("build/ui-shots");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir,
                name + "-" + device + "-font" + (int) font + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        List<View> buttons = new ArrayList<>();
        check(name, root, root, buttons);
        for (int i = 0; i < buttons.size(); i++) {
            for (int j = i + 1; j < buttons.size(); j++) {
                Rect a = visible(root, buttons.get(i)), b = visible(root, buttons.get(j));
                if (a.intersect(b) && a.width() > 1 && a.height() > 1) {
                    problems.add(name + ": 겹침 " + label(buttons.get(i)) + " / " + label(buttons.get(j)));
                }
            }
        }
    }

    /** 나타나는 움직임이 끝난 모습으로 만든다. */
    private static void settle(View view) {
        view.animate().cancel();
        view.setAlpha(view.getAlpha() == .5f ? .5f : 1f);
        view.setTranslationY(0);
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                settle(((ViewGroup) view).getChildAt(i));
            }
        }
    }

    private void check(String name, View root, View view, List<View> buttons) {
        if (view.getVisibility() != View.VISIBLE) {
            return;
        }
        float density = dpi / 160f;
        boolean row = view.getParent() instanceof GridView;
        boolean scrim = view.isClickable() && view.getWidth() == root.getWidth() && view.getHeight() == root.getHeight();
        // FdSheet의 내용 상자는 뒤의 어두운 곳으로 누름이 새지 않게 막을 뿐이다
        boolean shield = view.isClickable() && view.getParent() instanceof ScrollView;
        if ((view.isClickable() || row) && !scrim && !shield && !(view instanceof GridView)) {
            buttons.add(view);
            if (view.getWidth() < 48 * density - 1 || view.getHeight() < 48 * density - 1) {
                problems.add(name + ": 작음 " + label(view) + " " + view.getWidth() / density + "x" + view.getHeight() / density);
            }
            if (label(view).isEmpty()) {
                problems.add(name + ": 이름 없음 " + view);
            }
        }
        if (view instanceof TextView && ((TextView) view).getText().length() > 0 && view.getWidth() > 0) {
            TextView text = (TextView) view;
            Layout layout = text.getLayout();
            int room = text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom();
            if (layout.getHeight() > room + 1) {
                problems.add(name + ": 글자 높이 잘림 " + text.getText());
            }
            for (int i = 0; i < layout.getLineCount(); i++) {
                if (layout.getEllipsisCount(i) > 0 || layout.getLineMax(i) > layout.getWidth() + 1) {
                    problems.add(name + ": 글자 폭 잘림 " + text.getText());
                }
            }
            // 낱말 하나가 글자마다 줄이 바뀌면 자리가 너무 좁은 것이다
            if (text.getText().length() >= 4 && layout.getLineCount() > text.getText().length() / 2) {
                problems.add(name + ": 너무 좁음 " + text.getText());
            }
        }
        if (view.getParent() instanceof ViewGroup && !(view.getParent() instanceof ScrollView)
                && !(view.getParent() instanceof GridView) && view.getWidth() > 0) {
            ViewGroup parent = (ViewGroup) view.getParent();
            int slack = (int) (13 * density);
            if (view.getLeft() < -slack || view.getRight() > parent.getWidth() + slack
                    || view.getTop() < -slack || view.getBottom() > parent.getHeight() + slack) {
                problems.add(name + ": 부모 밖 " + label(view) + " " + view);
            }
            // 여백으로 나간 만큼은 그려지지 않는다
            if (view.getBackground() != null && parent.getClipToPadding() && parent.getPaddingLeft() > 0
                    && (view.getLeft() < parent.getPaddingLeft()
                    || view.getRight() > parent.getWidth() - parent.getPaddingRight())) {
                problems.add(name + ": 옆이 잘림 " + label(view));
            }
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                check(name, root, ((ViewGroup) view).getChildAt(i), buttons);
            }
        }
    }

    /** 스크롤해서 가려진 부분을 뺀 자리 */
    private static Rect visible(View root, View view) {
        Rect rect = bounds(root, view);
        for (Object at = view.getParent(); at instanceof View && at != root; at = ((View) at).getParent()) {
            if (at instanceof ScrollView && !rect.intersect(bounds(root, (View) at))) {
                return new Rect();
            }
        }
        return rect;
    }

    private static Rect bounds(View root, View view) {
        Rect rect = new Rect(0, 0, view.getWidth(), view.getHeight());
        ((ViewGroup) root).offsetDescendantRectToMyCoords(view, rect);
        return rect;
    }

    private static String label(View view) {
        if (!TextUtils.isEmpty(view.getContentDescription())) {
            return view.getContentDescription().toString();
        }
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            return (text.getText().length() > 0 ? text.getText() : text.getHint() == null ? "" : text.getHint()).toString();
        }
        StringBuilder all = new StringBuilder();
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                all.append(label(((ViewGroup) view).getChildAt(i)));
            }
        }
        return all.toString();
    }

    private static <T extends View> T find(View view, Class<T> type) {
        if (type.isInstance(view)) {
            return type.cast(view);
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                T found = find(((ViewGroup) view).getChildAt(i), type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
