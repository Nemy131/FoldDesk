package com.limelight.folddesk.front;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.AppView;
import com.limelight.LimeLog;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.binding.crypto.AndroidCryptoProvider;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;
import com.limelight.folddesk.StreamSizing;
import com.limelight.folddesk.ui.FdUi;
import com.limelight.folddesk.update.Updater;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;
import com.limelight.utils.CacheHelper;
import com.limelight.utils.Dialog;
import com.limelight.utils.HelpLauncher;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.UiHelper;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** 첫 화면: PC 한 대와 "바탕화면 열기". 나머지는 "이 PC", 도움말, 설정에 있다. */
public class HomeActivity extends FrontActivity {
    /** 바탕화면을 눌렀는데 PC의 답을 아직 못 받았을 때 기다리는 시간 */
    private static final long ANSWER_WAIT_MS = 12_000;

    /** 연결하기로 했지만 PC의 답을 기다리는 일 */
    private static final class Pending {
        final String uuid;
        /** null이면 바탕화면 */
        final NvApp app;
        /** 앱을 열면 바로 연결. 막히면 조용히 첫 화면에 남는다. */
        final boolean automatic;
        final boolean fresh;

        Pending(String uuid, NvApp app, boolean automatic, boolean fresh) {
            this.uuid = uuid;
            this.app = app;
            this.automatic = automatic;
            this.fresh = fresh;
        }
    }

    /**
     * 앱 안의 다른 화면이 첫 화면에 부탁하는 일. 첫 화면은 런처가 열 수 있게 밖에 열려 있어서,
     * Intent에 적으면 다른 앱도 같은 부탁을 만들 수 있다. 그래서 앱 안에서만 닿는 곳으로 넘긴다.
     */
    private static Pending askedConnection;
    private static String askedPairedName;

    /** 첫 화면으로 가서 이 PC에 바로 연결한다 (실패 안내의 "다시 시도"). app이 null이면 바탕화면. */
    static void connect(Activity from, String uuid, NvApp app) {
        askedConnection = uuid == null ? null : new Pending(uuid, app, false, true);
        askedPairedName = null;
        show(from);
    }

    /** 첫 화면으로 가서 방금 등록한 PC를 알린다. */
    static void showPaired(Activity from, String name) {
        askedConnection = null;
        askedPairedName = name;
        show(from);
    }

    private static void show(Activity from) {
        from.startActivity(new Intent(from, PcView.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private final Map<String, ComputerDetails> computers = new LinkedHashMap<>();
    private ManagerLink link;
    private ShortcutHelper shortcutHelper;
    /** 디코더가 받는 폭. 아직 읽지 않았으면 -1. */
    /** 모든 형식, H.264만. -1은 아직 묻지 않은 것 */
    private final int[] decoderWidths = {-1, -1};
    private boolean ready, polling, foreground, listLoaded, firstRunShown, autoConnect;
    private volatile boolean freezeUpdates;
    private Pending pending;
    /** PC에 앱 목록을 물어보는 중인 연결. 그만두거나 PC를 바꾸면 null이 되고, 늦게 온 답은 버린다. */
    private Pending finding;
    private String shownUuid, shownName;
    private long shownPicture;
    private TextView status, network, size;
    private DesktopPreview preview;
    private UpdateCard update;
    private final Runnable updateChanged = () -> {
        if (update != null) {
            update.show(Updater.get(this).state());
        }
    };

    // ---- 시작 ----

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        foreground = true;
        link = new ManagerLink(this, () -> {
            startPolling();
            // 첫 등록이 늦어지지 않게 이 기기의 인증서를 미리 만든다
            new Thread(() -> new AndroidCryptoProvider(this).getClientCertificate(), "Client certificate").start();
        });

        Intent intent = getIntent();
        boolean launcher = Intent.ACTION_MAIN.equals(intent.getAction()) && intent.getCategories() != null
                && (intent.hasCategory(Intent.CATEGORY_LAUNCHER) || intent.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                || intent.hasCategory("android.intent.category.MULTIWINDOW_LAUNCHER"));
        SharedPreferences crashes = getSharedPreferences("DecoderTombstone", 0);
        autoConnect = HomeRules.autoConnect(FrontPrefs.main(this).getBoolean(FrontPrefs.AUTO_CONNECT, false),
                launcher, savedInstanceState != null,
                crashes.getInt("CrashCount", 0) != crashes.getInt("LastNotifiedCrashCount", 0));
        if (savedInstanceState == null) {
            readRequest();
        }

        GlPreferences gl = GlPreferences.readPreferences(this);
        if (gl.savedFingerprint.equals(Build.FINGERPRINT) && !gl.glRenderer.isEmpty()) {
            start();
        } else {
            readRenderer(gl);
        }
    }

    /** 디코더를 고르는 데 쓰는 그래픽 칩 이름을 처음 한 번 읽는다. */
    private void readRenderer(GlPreferences gl) {
        GLSurfaceView surface = new GLSurfaceView(this);
        surface.setRenderer(new GLSurfaceView.Renderer() {
            @Override
            public void onSurfaceCreated(GL10 gl10, EGLConfig config) {
                gl.glRenderer = gl10.glGetString(GL10.GL_RENDERER);
                gl.savedFingerprint = Build.FINGERPRINT;
                gl.writePreferences();
                LimeLog.info("Fetched GL Renderer: " + gl.glRenderer);
                runOnUiThread(() -> start());
            }

            @Override
            public void onSurfaceChanged(GL10 gl10, int width, int height) { }

            @Override
            public void onDrawFrame(GL10 gl10) { }
        });
        setBody(surface);
    }

    private void start() {
        if (ready || isDestroyed()) {
            return;
        }
        ready = true;
        shortcutHelper = new ShortcutHelper(this);
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);
        // 전부터 쓰던 설정 이름을 새 이름으로 옮기는 일도 여기서 한다
        PreferenceConfiguration.readPreferences(this);
        rebuild();
        link.bind();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readRequest();
        startPolling();
        openPending();
    }

    private void readRequest() {
        if (askedPairedName != null) {
            say(getString(R.string.ff_paired, askedPairedName));
        }
        if (askedConnection != null) {
            finding = null;
            setPending(askedConnection);
        }
        askedPairedName = null;
        askedConnection = null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        UiHelper.showDecoderCrashDialog(this);
        foreground = true;
        startPolling();
        if (ready) {
            quiet();
            refresh();
        }
        Updater updater = Updater.get(this);
        updater.addListener(updateChanged);
        updater.resume(this);
        updateChanged.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Updater updater = Updater.get(this);
        updater.pause(this);
        updater.removeListener(updateChanged);
        foreground = false;
        firstRunShown = false;
        // 다른 화면으로 간 뒤에 갑자기 연결되지 않게 한다
        setPending(null);
        finding = null;
        autoConnect = false;
        stopPolling();
    }

    @Override
    protected void onStop() {
        super.onStop();
        Dialog.closeDialogs();
    }

    @Override
    protected void onDestroy() {
        link.unbind();
        super.onDestroy();
    }

    // ---- PC 상태 ----

    private void startPolling() {
        ComputerManagerBinder binder = link.get();
        if (binder == null || polling || !foreground) {
            return;
        }
        polling = true;
        freezeUpdates = false;
        if (pending != null && pending.fresh) {
            // 방금 실패한 뒤라면 지난 상태를 믿지 않고 다시 묻는다
            binder.invalidateStateForComputer(pending.uuid);
        }
        // 저장된 PC를 모두 한 번씩 알린 뒤에 돌아온다
        binder.startPolling(details -> {
            if (!freezeUpdates) {
                runOnUiThread(() -> updateComputer(details));
                if (details.pairState == PairState.PAIRED) {
                    shortcutHelper.createAppViewShortcutForOnlineHost(details);
                }
            }
        });
        loaded();
    }

    private void stopPolling() {
        ComputerManagerBinder binder = link.get();
        if (binder != null && polling) {
            freezeUpdates = true;
            binder.stopPolling();
        }
        polling = false;
    }

    /** 저장된 PC를 다 읽은 뒤 */
    void loaded() {
        listLoaded = true;
        if (isDestroyed() || !foreground) {
            return;
        }
        ComputerDetails current = current();
        if (current == null) {
            if (!firstRunShown) {
                firstRunShown = true;
                startActivity(PairActivity.firstRun(this));
            }
            return;
        }
        refresh();
        if (autoConnect) {
            autoConnect = false;
            if (pending == null) {
                setPending(new Pending(current.uuid, null, true, false));
            }
        }
        openPending();
    }

    public void updateComputer(ComputerDetails details) {
        if (details.uuid == null || isDestroyed()) {
            return;
        }
        computers.put(details.uuid, details);
        if (details.state == ComputerDetails.State.ONLINE) {
            FrontPrefs.seen(this, details.uuid, System.currentTimeMillis());
        }
        if (listLoaded && foreground) {
            if (ready) {
                refresh();
            }
            openPending();
        }
    }

    private static boolean isRegistered(ComputerDetails details) {
        return details.pairState == PairState.PAIRED || details.serverCert != null || details.isCaTrustedIdentity();
    }

    private List<ComputerDetails> registered() {
        List<ComputerDetails> list = new ArrayList<>();
        for (ComputerDetails details : computers.values()) {
            if (isRegistered(details)) {
                list.add(details);
            }
        }
        return list;
    }

    private ComputerDetails current() {
        List<String> uuids = new ArrayList<>();
        for (ComputerDetails details : registered()) {
            uuids.add(details.uuid);
        }
        String uuid = HomeRules.pickPc(uuids, FrontPrefs.lastPc(this));
        return uuid == null ? null : computers.get(uuid);
    }

    // ---- 열기 ----

    private final Runnable answerTimeout = () -> {
        Pending waiting = pending;
        setPending(null);
        if (waiting != null && !waiting.automatic) {
            fail(Failure.Kind.OFFLINE, waiting.uuid);
        }
    };

    private void setPending(Pending next) {
        handler.removeCallbacks(answerTimeout);
        pending = next;
        if (next != null) {
            handler.postDelayed(answerTimeout, ANSWER_WAIT_MS);
        }
    }

    /** 연결하기로 하고 PC의 답을 기다리는 중인지 (시험용) */
    boolean isWaiting() {
        return pending != null;
    }

    void openDesktop() {
        ComputerDetails current = current();
        if (current == null || isUpdating()) {
            return;
        }
        if (finding != null && finding.uuid.equals(current.uuid)) {
            say(getString(R.string.ff_asking_apps));
            return;
        }
        finding = null;
        setPending(new Pending(current.uuid, null, false, false));
        if (current.state == ComputerDetails.State.UNKNOWN) {
            say(getString(R.string.ff_waiting_pc));
        }
        openPending();
    }

    /** 기다리던 연결을 할 수 있으면 하고, 할 수 없다는 답이 왔으면 안내로 간다. */
    private void openPending() {
        Pending now = pending;
        ComputerManagerBinder binder = link.get();
        ComputerDetails details = now == null ? null : computers.get(now.uuid);
        if (details != null && isRegistered(details) && !now.uuid.equals(FrontPrefs.lastPc(this))) {
            // 연결하려는 PC를 첫 화면에도 보인다
            FrontPrefs.setLastPc(this, now.uuid);
            if (ready) {
                refresh();
            }
        }
        if (details == null || binder == null || !foreground || details.state == ComputerDetails.State.UNKNOWN) {
            return;
        }
        setPending(null);
        if (details.state == ComputerDetails.State.OFFLINE || details.activeAddress == null) {
            if (!now.automatic) {
                fail(Failure.Kind.OFFLINE, now.uuid);
            }
        } else if (details.pairState != PairState.PAIRED) {
            if (!now.automatic) {
                fail(Failure.Kind.UNPAIRED, now.uuid);
            }
        } else if (now.app != null) {
            open(details, now.app, now.automatic);
        } else {
            NvApp desktop = HomeRules.findDesktop(cachedApps(details));
            if (desktop != null) {
                open(details, desktop, now.automatic);
            } else {
                askForDesktop(binder, details, now);
            }
        }
    }

    private List<NvApp> cachedApps(ComputerDetails details) {
        try {
            String raw = details.rawAppList != null ? details.rawAppList : CacheHelper.readInputStreamToString(
                    CacheHelper.openCacheFileForInput(getCacheDir(), "applist", details.uuid));
            return NvHTTP.getAppListByReader(new StringReader(raw));
        } catch (IOException | XmlPullParserException e) {
            return null;
        }
    }

    /** 앱 목록을 아직 받은 적이 없으면 PC에 물어본다. */
    private void askForDesktop(ComputerManagerBinder binder, ComputerDetails details, Pending asked) {
        finding = asked;
        say(getString(R.string.ff_asking_apps));
        refresh();
        new Thread(() -> {
            NvApp found = null;
            try {
                NvHTTP http = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(details), details.httpsPort,
                        binder.getUniqueId(), details.serverCert, PlatformBinding.getCryptoProvider(this),
                        details.isCaTrustedIdentity());
                String raw = http.getAppListRaw();
                found = HomeRules.findDesktop(NvHTTP.getAppListByReader(new StringReader(raw)));
                if (found != null) {
                    try (OutputStream out = CacheHelper.openCacheFileForOutput(getCacheDir(), "applist", details.uuid)) {
                        CacheHelper.writeStringToOutputStream(out, raw);
                    }
                }
            } catch (IOException | XmlPullParserException e) {
                LimeLog.warning("App list request failed: " + e);
            }
            NvApp desktop = found;
            runOnUiThread(() -> {
                if (finding == asked && !isDestroyed()) {
                    finding = null;
                    refresh();
                    open(details, desktop, asked.automatic);
                }
            });
        }, "Find desktop").start();
    }

    private void open(ComputerDetails details, NvApp app, boolean automatic) {
        switch (HomeRules.decide(app, details.runningGameId)) {
            case START:
                startStream(details, app);
                break;
            case ASK_QUIT:
                if (!automatic) {
                    new FdSheet(this, getString(R.string.ff_switch_ask))
                            .text(getString(R.string.ff_switch_text))
                            .confirm(getString(R.string.ff_back), null, getString(R.string.ff_switch),
                                    R.drawable.fdi_stop, () -> startStream(details, app))
                            .show();
                }
                break;
            default:
                if (!automatic) {
                    openApps(details, false);
                }
                break;
        }
    }

    /** 앱을 바꾸는 중이면 연결해도 곧 끊기므로 알리고 연결하지 않는다. */
    private boolean isUpdating() {
        if (!Updater.get(this).isInstalling()) {
            return false;
        }
        say(getString(R.string.ff_update_no_connect));
        return true;
    }

    private void startStream(ComputerDetails details, NvApp app) {
        if (isUpdating()) {
            return;
        }
        ComputerManagerBinder binder = link.get();
        if (binder == null) {
            say(getString(R.string.error_manager_not_running));
            return;
        }
        FrontPrefs.setLastPc(this, details.uuid);
        ServerHelper.doStart(this, app, details, binder);
    }

    private void openApps(ComputerDetails details, boolean showHidden) {
        if (details.state == ComputerDetails.State.OFFLINE) {
            fail(Failure.Kind.OFFLINE, details.uuid);
            return;
        }
        startActivity(new Intent(this, AppView.class)
                .putExtra(AppView.NAME_EXTRA, details.name)
                .putExtra(AppView.UUID_EXTRA, details.uuid)
                .putExtra(AppView.SHOW_HIDDEN_APPS_EXTRA, showHidden));
    }

    private void fail(Failure.Kind kind, String uuid) {
        ComputerDetails details = computers.get(uuid);
        startActivity(StatusActivity.intent(this, kind, details == null ? null : details.name, uuid, null));
    }

    // ---- "이 PC" ----

    void showPcSheet() {
        ComputerDetails pc = current();
        if (pc == null) {
            return;
        }
        // 판을 연 뒤에 갑자기 연결되지 않게 한다
        setPending(null);
        finding = null;
        refresh();
        FdSheet sheet = new FdSheet(this, pc.name);
        List<ComputerDetails> all = registered();
        if (all.size() > 1) {
            sheet.section(getString(R.string.ff_pick_pc));
            for (ComputerDetails other : all) {
                sheet.choice(other.name, other == pc, () -> {
                    FrontPrefs.setLastPc(this, other.uuid);
                    refresh();
                });
            }
        }
        boolean running = pc.state == ComputerDetails.State.ONLINE && pc.pairState == PairState.PAIRED
                && pc.runningGameId != 0;
        if (running) {
            sheet.row(R.drawable.fdi_open, getString(R.string.ff_resume), getString(R.string.ff_resume_detail),
                    () -> startStream(pc, new NvApp(HomeRules.UNKNOWN_APP, pc.runningGameId, false)));
        }
        sheet.row(R.drawable.fdi_apps, getString(R.string.ff_apps), null, () -> openApps(pc, false));
        if (!getSharedPreferences(AppView.HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE)
                .getStringSet(pc.uuid, java.util.Collections.emptySet()).isEmpty()) {
            sheet.row(R.drawable.fdi_apps, getString(R.string.ff_apps_hidden), null, () -> openApps(pc, true));
        }
        sheet.row(R.drawable.fdi_bolt, getString(R.string.ff_wake), getString(R.string.ff_wake_detail),
                () -> PcActions.wake(this, pc));
        if (running) {
            sheet.row(R.drawable.fdi_stop, getString(R.string.ff_quit), getString(R.string.ff_quit_detail),
                    () -> confirmQuit(pc));
        }
        sheet.row(R.drawable.fdi_pulse, getString(R.string.ff_nettest), null, () -> PcActions.testNetwork(this))
                .row(R.drawable.fdi_info, getString(R.string.ff_details), null, () -> PcActions.details(this, pc))
                .row(R.drawable.fdi_plus, getString(R.string.ff_pair_other), null,
                        () -> startActivity(PairActivity.intent(this, null)));
        if (pc.nvidiaServer) {
            sheet.row(R.drawable.fdi_help, getString(R.string.pcview_menu_eol), null,
                    () -> HelpLauncher.launchGameStreamEolFaq(this));
        }
        sheet.row(R.drawable.fdi_trash, getString(R.string.ff_delete), getString(LastScreen.isEnabled(this)
                ? R.string.ff_delete_detail_picture : R.string.ff_delete_detail), () -> PcActions.confirmDelete(
                this, link.get(), pc, this::showPcSheet, () -> {
                    computers.remove(pc.uuid);
                    shownUuid = null;
                    loaded();
                }));
        sheet.closeButton().show();
    }

    private void confirmQuit(ComputerDetails pc) {
        new FdSheet(this, getString(R.string.ff_quit_ask))
                .text(getString(R.string.ff_quit_text))
                .confirm(getString(R.string.ff_back), this::showPcSheet, getString(R.string.ff_quit),
                        R.drawable.fdi_stop, () -> {
                            ComputerManagerBinder binder = link.get();
                            if (binder == null) {
                                say(getString(R.string.error_manager_not_running));
                                return;
                            }
                            ServerHelper.doQuit(this, pc, new NvApp("app", 0, false), binder,
                                    () -> binder.invalidateStateForComputer(pc.uuid));
                        })
                .show();
    }

    // ---- 그리기 ----

    /** 바뀐 글자만 바꾼다. PC가 바뀌었을 때만 화면을 다시 만든다. */
    private void refresh() {
        ComputerDetails pc = current();
        if (pc == null) {
            return;
        }
        if (!pc.uuid.equals(shownUuid) || !String.valueOf(pc.name).equals(shownName)) {
            rebuild();
            return;
        }
        if (status == null) {
            return;
        }
        if (finding != null && finding.uuid.equals(pc.uuid)) {
            FrontUi.setPill(status, FrontUi.Tone.BUSY, getString(R.string.ff_state_asking));
        } else if (pc.state == ComputerDetails.State.ONLINE) {
            boolean paired = pc.pairState == PairState.PAIRED;
            FrontUi.setPill(status, paired ? FrontUi.Tone.OK : FrontUi.Tone.WARN,
                    getString(paired ? R.string.ff_state_online : R.string.ff_state_unpaired));
        } else if (pc.state == ComputerDetails.State.OFFLINE) {
            FrontUi.setPill(status, FrontUi.Tone.BAD, getString(R.string.ff_state_offline));
        } else {
            FrontUi.setPill(status, FrontUi.Tone.BUSY, getString(R.string.ff_state_waiting));
        }
        String here = getString(R.string.ff_this_device, NetworkNow.describe(this));
        if (!here.contentEquals(network.getText())) {
            network.setText(here);
        }
        String opens = sizeText();
        if (!opens.contentEquals(size.getText())) {
            size.setText(opens);
        }
        long time = LastScreen.time(this, pc.uuid);
        if (time != shownPicture) {
            shownPicture = time;
            preview.setPicture(time == 0 ? null : LastScreen.load(this, pc.uuid),
                    getString(R.string.ff_last_screen, StatusActivity.dayAndTime(this, time)));
        }
    }

    @Override
    protected void build() {
        ComputerDetails pc = current();
        status = null;
        update = null;
        shownUuid = pc == null ? null : pc.uuid;
        shownName = pc == null ? null : String.valueOf(pc.name);
        shownPicture = 0;
        LinearLayout page = FrontUi.column(this);
        page.addView(topBar(getString(R.string.ff_app_name), false), FrontUi.lp(FrontUi.MATCH, FrontUi.WRAP, 0));
        if (pc != null) {
            page.addView(home(pc), FrontUi.lp(FrontUi.MATCH, 0, 1));
        }
        setBody(page);
        if (pc != null) {
            refresh();
        }
    }

    private View home(ComputerDetails pc) {
        DeviceShape shape = DeviceShape.layout(this);
        boolean tab = shape == DeviceShape.TAB, cover = shape == DeviceShape.COVER, big = FrontUi.isBig(this);

        LinearLayout card = FrontUi.card(this, tab ? 14 : 10, tab ? 14 : 10, tab ? 18 : 14);
        preview = new DesktopPreview(this, big ? 220 : 120, 12);
        card.addView(preview, FrontUi.lp(FrontUi.MATCH, 0, 1));

        // 이름과 상태. 자리가 모자라면 상태가 아래로 내려간다.
        LinearLayout names = FrontUi.column(this);
        LinearLayout first = big ? FrontUi.column(this) : FrontUi.line(this);
        TextView name = FrontUi.title(this, pc.name, shape == DeviceShape.FOLD ? 26 : 22);
        first.addView(name, big ? FrontUi.lp(FrontUi.MATCH, FrontUi.WRAP, 0) : FrontUi.lp(0, FrontUi.WRAP, 1));
        status = FrontUi.pill(this, FrontUi.Tone.BUSY, getString(R.string.ff_state_waiting));
        LinearLayout.LayoutParams params = FrontUi.lp(this, FrontUi.WRAP, FrontUi.WRAP, big ? 6 : 0);
        params.setMarginStart(big ? 0 : FdUi.dp(this, 10));
        first.addView(status, params);
        names.addView(first);
        network = FrontUi.muted(this, "");
        names.addView(network, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 6));

        LinearLayout open = FrontUi.column(this);
        ImageView button = FrontUi.button(this, R.drawable.fd_btn_primary, R.drawable.fdi_open,
                getString(R.string.ff_open_desktop), calm(this::openDesktop));
        button.setId(R.id.ff_primary);
        button.setMinimumHeight(FdUi.dp(this, shape == DeviceShape.FOLD ? 62 : 54));
        open.addView(button, FrontUi.lp(FrontUi.MATCH, FrontUi.WRAP, 0));
        size = FrontUi.muted(this, sizeText());
        size.setGravity(Gravity.CENTER_HORIZONTAL);
        open.addView(size, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 8));

        LinearLayout info = FrontUi.column(this);
        info.setPadding(FdUi.dp(this, cover ? 8 : 10), FdUi.dp(this, cover ? 14 : 16), FdUi.dp(this, cover ? 8 : 10),
                FdUi.dp(this, cover ? 0 : 4));
        View tip = foldTip();
        if (cover || big) {
            info.addView(names);
            if (tip != null) {
                info.addView(tip, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 12));
            }
            info.addView(open, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 12));
        } else {
            LinearLayout line = FrontUi.line(this);
            line.addView(names, FrontUi.lp(0, FrontUi.WRAP, 1));
            LinearLayout.LayoutParams at = FrontUi.lp(FdUi.dp(this, 300), FrontUi.WRAP, 0);
            at.setMarginStart(FdUi.dp(this, 12));
            line.addView(open, at);
            info.addView(line);
            if (tip != null) {
                info.addView(tip, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 12));
            }
        }
        card.addView(info);

        // 새 버전이 없으면 자리를 차지하지 않는다
        update = new UpdateCard(this, calm(this::actOnUpdate));
        update.show(Updater.get(this).state());

        LinearLayout in = tab ? FrontUi.line(this) : FrontUi.column(this);
        in.setClipToPadding(false);
        int side = FdUi.dp(this, tab ? 28 : cover ? 16 : 24);
        in.setPadding(side, FdUi.dp(this, tab ? 8 : 4), side, FdUi.dp(this, tab ? 28 : cover ? 18 : 24));
        if (tab) {
            LinearLayout left = FrontUi.column(this);
            left.addView(update);
            left.addView(card, FrontUi.lp(FrontUi.MATCH, 0, 1));
            in.addView(left, FrontUi.lp(0, FrontUi.MATCH, 1));
            LinearLayout.LayoutParams at = FrontUi.lp(FdUi.dp(this, 92), FrontUi.WRAP, 0);
            at.setMarginStart(FdUi.dp(this, 18));
            at.gravity = Gravity.BOTTOM;
            in.addView(menu(true), at);
        } else {
            in.addView(update);
            in.addView(card, FrontUi.lp(FrontUi.MATCH, 0, 1));
            in.addView(menu(false), FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 12));
        }
        return FrontUi.scroll(this, in);
    }

    private void actOnUpdate() {
        // 설치하다가 갑자기 연결되지 않게 한다
        setPending(null);
        finding = null;
        refresh();
        Updater.get(this).act();
    }

    private View menu(boolean tall) {
        LinearLayout menu = tall ? FrontUi.column(this) : FrontUi.line(this);
        if (tall) {
            addTile(menu, R.drawable.fdi_apps, R.string.ff_apps, () -> {
                ComputerDetails pc = current();
                if (pc != null) {
                    openApps(pc, false);
                }
            });
            addTile(menu, R.drawable.fdi_pulse, R.string.ff_nettest, () -> PcActions.testNetwork(this));
            addTile(menu, R.drawable.fdi_plus, R.string.ff_pair_other,
                    () -> startActivity(PairActivity.intent(this, null)));
            addTile(menu, R.drawable.fdi_pc, R.string.ff_this_pc_more, this::showPcSheet);
        }
        addTile(menu, R.drawable.fdi_help, R.string.ff_help,
                () -> startActivity(new Intent(this, HelpIconsActivity.class)));
        if (!tall) {
            addTile(menu, R.drawable.fdi_pc, R.string.ff_this_pc, this::showPcSheet);
        }
        addTile(menu, R.drawable.fdi_gear, R.string.ff_settings,
                () -> startActivity(new Intent(this, StreamSettings.class)));
        return menu;
    }

    private void addTile(LinearLayout menu, int icon, int name, Runnable action) {
        boolean tall = menu.getOrientation() == LinearLayout.VERTICAL;
        View tile = FrontUi.iconButton(this, icon, getString(name), R.drawable.ff_tile_btn, R.color.fd_accent, 26,
                calm(action));
        tile.setMinimumHeight(FdUi.dp(this, tall || DeviceShape.layout(this) == DeviceShape.FOLD ? 76 : 62));
        LinearLayout.LayoutParams params = tall ? FrontUi.lp(FrontUi.MATCH, FrontUi.WRAP, 0)
                : FrontUi.lp(0, FrontUi.WRAP, 1);
        if (menu.getChildCount() > 0) {
            if (tall) {
                params.topMargin = FdUi.dp(this, 10);
            } else {
                params.setMarginStart(FdUi.dp(this, 10));
            }
        }
        menu.addView(tile, params);
    }

    /** 폰을 접을 때 화면이 잠기면 연결이 끊기므로 처음에 한 번 알린다. */
    private View foldTip() {
        if (!DeviceShape.isFoldable(this) || FrontPrefs.main(this).getBoolean(FrontPrefs.FOLD_TIP_SEEN, false)) {
            return null;
        }
        LinearLayout note = FrontUi.note(this, null, getString(R.string.ff_foldtip_note));
        LinearLayout buttons = FrontUi.line(this);
        buttons.addView(FrontUi.iconButton(this, R.drawable.fdi_info, getString(R.string.ff_foldtip_how),
                R.drawable.ff_row, R.color.fd_warn, 24, calm(() -> PcActions.foldTip(this))));
        buttons.addView(FrontUi.iconButton(this, R.drawable.fdi_close, getString(R.string.ff_close),
                R.drawable.ff_row, R.color.fd_text, 20, calm(() -> {
                    FrontPrefs.main(this).edit().putBoolean(FrontPrefs.FOLD_TIP_SEEN, true).apply();
                    ((LinearLayout) note.getParent()).removeView(note);
                })));
        LinearLayout.LayoutParams params = FrontUi.lp(this, FrontUi.WRAP, FrontUi.WRAP, 2);
        params.setMarginStart(-FdUi.dp(this, 12));
        params.bottomMargin = -FdUi.dp(this, 6);
        note.addView(buttons, params);
        return note;
    }

    /** 바탕화면을 어떤 크기로 여는지 */
    private String sizeText() {
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(this);
        if (!config.autoResolution) {
            return getString(R.string.ff_size_fixed, config.width, config.height);
        }
        boolean h264Only = config.videoFormat == PreferenceConfiguration.FormatOption.FORCE_H264;
        int asked = h264Only ? 1 : 0;
        if (decoderWidths[asked] < 0) {
            MediaCodecHelper.initialize(this, GlPreferences.readPreferences(this).glRenderer);
            decoderWidths[asked] = StreamSizing.decoderWidth(h264Only);
        }
        int[] size = StreamSizing.monitor(decoderWidths[asked]);
        return getString(size[0] == StreamSizing.MONITOR_WIDTH ? R.string.ff_size_monitor : R.string.ff_size_reduced,
                size[0], size[1]);
    }
}
