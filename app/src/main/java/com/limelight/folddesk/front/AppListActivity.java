package com.limelight.folddesk.front;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.AppView.AppObject;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.computers.ComputerManagerService;
import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;
import com.limelight.folddesk.ui.FdUi;
import com.limelight.grid.AppGridAdapter;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.utils.CacheHelper;
import com.limelight.utils.Dialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.UiHelper;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.StringReader;
import java.util.HashSet;
import java.util.List;

/** "다른 앱 열기": PC의 앱 목록. 길게 누르면 나머지 동작이 나온다. */
public class AppListActivity extends FrontActivity {
    public static final String HIDDEN_APPS_PREF_FILENAME = "HiddenApps";

    public static final String NAME_EXTRA = "Name";
    public static final String UUID_EXTRA = "UUID";
    public static final String NEW_PAIR_EXTRA = "NewPair";
    public static final String SHOW_HIDDEN_APPS_EXTRA = "ShowHiddenApps";

    private final HashSet<Integer> hiddenAppIds = new HashSet<>();
    private AppGridAdapter adapter;
    private String uuid;
    private ShortcutHelper shortcutHelper;
    private ComputerDetails computer;
    private ComputerManagerService.ApplistPoller poller;
    private ManagerLink link;
    private String lastRawList;
    private int lastRunningId;
    private volatile boolean suspendUpdates;
    private boolean polling, foreground, showHidden, received;
    private GridView grid;
    private TextView loading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        foreground = true;
        shortcutHelper = new ShortcutHelper(this);
        showHidden = getIntent().getBooleanExtra(SHOW_HIDDEN_APPS_EXTRA, false);
        uuid = getIntent().getStringExtra(UUID_EXTRA);
        setTitle(getIntent().getStringExtra(NAME_EXTRA));

        SharedPreferences hidden = getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE);
        for (String id : hidden.getStringSet(uuid, new HashSet<>())) {
            hiddenAppIds.add(Integer.parseInt(id));
        }

        rebuild();
        link = new ManagerLink(this, this::connected);
        link.bind();
    }

    private void connected() {
        computer = link.get().getComputer(uuid);
        if (computer == null) {
            finish();
            return;
        }
        // 사용자가 직접 연 것이므로 자리가 없으면 다른 바로가기를 밀어내고 더한다
        shortcutHelper.createAppViewShortcut(computer, true, getIntent().getBooleanExtra(NEW_PAIR_EXTRA, false));
        shortcutHelper.reportComputerShortcutUsed(computer);
        FrontPrefs.setLastPc(this, uuid);
        useAdapter(new AppGridAdapter(this, PreferenceConfiguration.readPreferences(this), computer,
                link.get().getUniqueId(), showHidden));
        // 저장해 둔 목록을 먼저 보여 주고 PC의 답으로 고친다
        loadCache();
        startUpdates();
    }

    void useAdapter(AppGridAdapter next) {
        adapter = next;
        adapter.updateHiddenApps(hiddenAppIds, true);
        grid.setAdapter(adapter);
    }

    private void loadCache() {
        try {
            lastRawList = CacheHelper.readInputStreamToString(
                    CacheHelper.openCacheFileForInput(getCacheDir(), "applist", uuid));
            showApps(NvHTTP.getAppListByReader(new StringReader(lastRawList)));
        } catch (IOException | XmlPullParserException e) {
            LimeLog.info("Loading applist from the network: " + e);
        }
    }

    // ---- 새 소식 ----

    private void startUpdates() {
        ComputerManagerBinder binder = link.get();
        if (binder == null || computer == null || adapter == null || !foreground || polling) {
            return;
        }
        polling = true;
        binder.startPolling(details -> {
            if (!suspendUpdates && uuid.equalsIgnoreCase(details.uuid)) {
                runOnUiThread(() -> update(details));
            }
        });
        if (poller == null) {
            poller = binder.createAppListPoller(computer);
        }
        poller.start();
    }

    private void stopUpdates() {
        if (!polling) {
            return;
        }
        polling = false;
        poller.stop();
        ComputerManagerBinder binder = link.get();
        if (binder != null) {
            binder.stopPolling();
        }
        adapter.cancelQueuedOperations();
    }

    private void update(ComputerDetails details) {
        if (isFinishing() || isDestroyed() || !foreground) {
            return;
        }
        if (details.state == ComputerDetails.State.OFFLINE) {
            Toast.makeText(this, R.string.lost_connection, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (details.state == ComputerDetails.State.ONLINE && details.pairState != PairState.PAIRED) {
            // 다시 등록할 때까지 바로가기를 막아 둔다
            shortcutHelper.disableComputerShortcut(details, getString(R.string.scut_not_paired));
            startActivity(StatusActivity.intent(this, Failure.Kind.UNPAIRED, details.name, uuid, null));
            finish();
            return;
        }
        if (details.rawAppList != null && !details.rawAppList.equals(lastRawList)) {
            try {
                showApps(NvHTTP.getAppListByReader(new StringReader(details.rawAppList)));
                lastRawList = details.rawAppList;
                showRunning(details.runningGameId);
            } catch (XmlPullParserException | IOException e) {
                LimeLog.warning("Bad app list: " + e);
            }
        } else if (details.runningGameId != lastRunningId) {
            showRunning(details.runningGameId);
        }
    }

    void showRunning(int id) {
        lastRunningId = id;
        boolean changed = false;
        for (int i = 0; i < adapter.getCount(); i++) {
            AppObject app = (AppObject) adapter.getItem(i);
            boolean running = id != 0 && app.app.getAppId() == id;
            changed |= app.isRunning != running;
            app.isRunning = running;
        }
        if (changed) {
            adapter.notifyDataSetChanged();
        }
    }

    void showApps(List<NvApp> apps) {
        received = true;
        loading.setVisibility(View.GONE);
        boolean changed = false;
        for (NvApp app : apps) {
            AppObject known = null;
            for (int i = 0; i < adapter.getCount() && known == null; i++) {
                AppObject each = (AppObject) adapter.getItem(i);
                known = each.app.getAppId() == app.getAppId() ? each : null;
            }
            if (known == null) {
                adapter.addApp(new AppObject(app));
                // 지웠다가 다시 생긴 앱의 바로가기가 남아 있으면 되살린다
                shortcutHelper.enableAppShortcut(computer, app);
                changed = true;
            } else if (!known.app.getAppName().equals(app.getAppName())) {
                known.app.setAppName(app.getAppName());
                changed = true;
            }
        }
        for (int i = adapter.getCount() - 1; i >= 0; i--) {
            AppObject old = (AppObject) adapter.getItem(i);
            boolean stays = false;
            for (NvApp app : apps) {
                stays |= app.getAppId() == old.app.getAppId();
            }
            if (!stays) {
                shortcutHelper.disableAppShortcut(computer, old.app, getString(R.string.ff_app_removed));
                adapter.removeApp(old);
                changed = true;
            }
        }
        if (changed) {
            adapter.notifyDataSetChanged();
        }
    }

    // ---- 동작 ----

    private void start(NvApp app) {
        ServerHelper.doStart(this, app, computer, link.get());
    }

    private void click(AppObject app, View row) {
        // 이미 실행 중인 앱이 있으면 이어서 할지, 끝내고 열지 고르게 한다
        if (lastRunningId != 0) {
            menu(app, row);
        } else {
            start(app.app);
        }
    }

    void menu(AppObject app, View row) {
        int id = app.app.getAppId();
        FdSheet sheet = new FdSheet(this, app.app.getAppName());
        if (lastRunningId == id && id != 0) {
            sheet.row(R.drawable.fdi_open, getString(R.string.ff_resume), null, () -> start(app.app));
            sheet.row(R.drawable.fdi_stop, getString(R.string.ff_quit), getString(R.string.ff_quit_detail),
                    () -> confirmQuit(app));
        } else if (lastRunningId != 0) {
            sheet.row(R.drawable.fdi_swap, getString(R.string.ff_switch), null, () ->
                    new FdSheet(this, getString(R.string.ff_switch_ask)).text(getString(R.string.ff_switch_text))
                            .confirm(getString(R.string.ff_back), null, getString(R.string.ff_switch),
                                    R.drawable.fdi_stop, () -> start(app.app)).show());
        } else {
            sheet.row(R.drawable.fdi_open, getString(R.string.ff_open), null, () -> start(app.app));
        }
        // 실행 중인 앱은 숨기지 않는다. 이미 숨긴 것은 되돌릴 수 있다.
        if (lastRunningId != id || app.isHidden) {
            sheet.row(R.drawable.fdi_close, getString(app.isHidden ? R.string.ff_app_unhide : R.string.ff_app_hide),
                    null, () -> toggleHidden(id, app.isHidden));
        }
        sheet.row(R.drawable.fdi_info, getString(R.string.ff_details), null, () ->
                new FdSheet(this, getString(R.string.ff_details)).small(app.app.toString()).closeButton().show());
        ImageView art = row.findViewById(R.id.grid_image);
        Bitmap picture = art != null && art.getDrawable() instanceof BitmapDrawable
                ? ((BitmapDrawable) art.getDrawable()).getBitmap() : null;
        if (picture != null) {
            sheet.row(R.drawable.fdi_home, getString(R.string.ff_app_shortcut), null, () ->
                    shortcutHelper.createPinnedGameShortcut(computer, app.app, picture,
                            () -> say(getString(R.string.unable_to_pin_shortcut))));
        }
        sheet.closeButton().show();
    }

    private void confirmQuit(AppObject app) {
        new FdSheet(this, getString(R.string.ff_quit_ask)).text(getString(R.string.ff_quit_text))
                .confirm(getString(R.string.ff_back), null, getString(R.string.ff_quit), R.drawable.fdi_stop, () -> {
                    suspendUpdates = true;
                    ServerHelper.doQuit(this, computer, app.app, link.get(), () -> {
                        suspendUpdates = false;
                        if (poller != null) {
                            poller.pollNow();
                        }
                    });
                }).show();
    }

    private void toggleHidden(int id, boolean wasHidden) {
        if (wasHidden) {
            hiddenAppIds.remove(id);
        } else {
            hiddenAppIds.add(id);
        }
        HashSet<String> ids = new HashSet<>();
        for (Integer each : hiddenAppIds) {
            ids.add(each.toString());
        }
        getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE).edit().putStringSet(uuid, ids).apply();
        // 바로 없애지 않고 흐리게 두어, 잘못 눌렀으면 되돌릴 수 있게 한다
        adapter.updateHiddenApps(hiddenAppIds, false);
    }

    // ---- 화면 ----

    @Override
    protected void build() {
        DeviceShape shape = DeviceShape.layout(this);
        int side = FdUi.dp(this, shape == DeviceShape.COVER ? 16 : shape == DeviceShape.FOLD ? 24 : 60);
        int gap = FdUi.dp(this, 10);

        LinearLayout page = FrontUi.column(this);
        page.addView(topBar(getString(R.string.ff_apps_of, String.valueOf(getIntent().getStringExtra(NAME_EXTRA))),
                true), FrontUi.lp(FrontUi.MATCH, FrontUi.WRAP, 0));
        TextView hint = FrontUi.muted(this, getString(R.string.ff_apps_hint));
        hint.setPadding(side, 0, side, FdUi.dp(this, 10));
        page.addView(hint);

        FrameLayout box = new FrameLayout(this);
        grid = new GridView(this);
        grid.setNumColumns(shape == DeviceShape.COVER || FrontUi.isBig(this) && shape == DeviceShape.FOLD ? 1
                : shape == DeviceShape.FOLD ? 2 : 3);
        grid.setHorizontalSpacing(gap);
        grid.setVerticalSpacing(gap);
        grid.setPadding(side, FdUi.dp(this, 4), side, FdUi.dp(this, 20));
        grid.setClipToPadding(false);
        // 고른 줄은 줄의 테두리로 표시한다
        grid.setSelector(new ColorDrawable(0));
        grid.setOnItemClickListener((parent, view, position, id) ->
                calm(() -> click((AppObject) adapter.getItem(position), view)).onClick(view));
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            menu((AppObject) adapter.getItem(position), view);
            return true;
        });
        if (adapter != null) {
            adapter.updateLayoutWithPreferences(this, PreferenceConfiguration.readPreferences(this));
            grid.setAdapter(adapter);
        }
        box.addView(grid, new FrameLayout.LayoutParams(FrontUi.MATCH, FrontUi.MATCH));
        loading = FrontUi.label(this, getString(R.string.ff_apps_loading), 15, R.color.fd_text_muted);
        loading.setGravity(Gravity.CENTER);
        loading.setVisibility(received ? View.GONE : View.VISIBLE);
        box.addView(loading, new FrameLayout.LayoutParams(FrontUi.MATCH, FrontUi.WRAP, Gravity.CENTER));
        page.addView(box, FrontUi.lp(FrontUi.MATCH, 0, 1));
        setBody(page);
        grid.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        UiHelper.showDecoderCrashDialog(this);
        foreground = true;
        quiet();
        startUpdates();
    }

    @Override
    protected void onPause() {
        super.onPause();
        foreground = false;
        stopUpdates();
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
}
