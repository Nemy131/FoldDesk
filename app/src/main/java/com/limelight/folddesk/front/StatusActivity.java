package com.limelight.folddesk.front;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.PcView;
import com.limelight.R;
import com.limelight.nvstream.http.NvApp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 막혔을 때의 안내: 무엇이 확인됐는지, 무엇을 모르는지, 무엇을 해 볼지. */
public final class StatusActivity extends FrontActivity {
    static final String EXTRA_KIND = "Kind";
    static final String EXTRA_NAME = "Name";
    static final String EXTRA_UUID = "UUID";
    static final String EXTRA_KNOWN = "Known";
    static final String EXTRA_TIME = "Time";
    static final String EXTRA_APP_ID = "AppId";
    static final String EXTRA_APP_NAME = "AppName";
    static final String EXTRA_APP_HDR = "AppHdr";
    private static final long OLD_REQUEST_MS = 5 * 60_000;

    /** 다음에 열리는 안내가 가져갈 글. Intent에 넣지 않아 기기 어디에도 저장되지 않는다. */
    private static String handedOver;

    private Failure.Kind kind;
    private String unsent;
    private String uuid;
    private ManagerLink link;

    public static Intent intent(Context context, Failure.Kind kind, String name, String uuid, ArrayList<String> known) {
        return new Intent(context, StatusActivity.class)
                .putExtra(EXTRA_KIND, kind.name())
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_UUID, uuid)
                .putExtra(EXTRA_TIME, System.currentTimeMillis())
                .putStringArrayListExtra(EXTRA_KNOWN, known == null ? new ArrayList<>() : known);
    }

    /** PC에 보내지 못한 글을 바로 뒤에 열 안내에 넘긴다. */
    static void handOver(String text) {
        handedOver = text;
    }

    @Override
    @SuppressWarnings("deprecation")
    public Object onRetainNonConfigurationInstance() {
        return unsent;
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        unsent = handedOver != null ? handedOver : (String) getLastNonConfigurationInstance();
        handedOver = null;
        if (!TextUtils.isEmpty(unsent)) {
            // 최근 앱 그림은 기기에 저장된다
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setRecentsScreenshotEnabled(false);
            } else {
                // 최근 앱 그림만 막는 방법이 없다. 이 화면은 사용자의 화면 캡처도 막힌다.
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
        }
        try {
            kind = Failure.Kind.valueOf(String.valueOf(getIntent().getStringExtra(EXTRA_KIND)));
        } catch (IllegalArgumentException e) {
            finish();
            return;
        }
        uuid = getIntent().getStringExtra(EXTRA_UUID);
        setBackAction(this::home);
        rebuild();
        if (kind == Failure.Kind.OFFLINE) {
            // 깨우기 신호를 보내려면 저장된 PC 정보가 있어야 한다
            link = new ManagerLink(this, () -> { });
            link.bind();
        }
    }

    @Override
    protected void onDestroy() {
        if (link != null) {
            link.unbind();
        }
        super.onDestroy();
    }

    private void home() {
        startActivity(new Intent(this, PcView.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    private void connectAgain() {
        Intent from = getIntent();
        int app = from.getIntExtra(EXTRA_APP_ID, 0);
        String name = from.getStringExtra(EXTRA_APP_NAME);
        HomeActivity.connect(this, uuid, app == 0 ? null : new NvApp(name == null ? HomeRules.UNKNOWN_APP : name, app,
                from.getBooleanExtra(EXTRA_APP_HDR, false)));
        finish();
    }

    private void pairAgain() {
        startActivity(PairActivity.intent(this, uuid));
        finish();
    }

    private View unsentCard() {
        LinearLayout card = FrontUi.card(this);
        card.addView(FrontUi.section(this, getString(R.string.ff_unsent)));
        TextView text = FrontUi.label(this, unsent, 15, R.color.fd_text);
        text.setSaveEnabled(false);
        // 길면 앞부분만 보인다. 복사는 전부 한다.
        text.setMaxLines(6);
        text.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(text);
        card.addView(FrontUi.muted(this, getString(R.string.ff_unsent_note)),
                FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 8));
        card.addView(button(R.drawable.fdi_copy, R.string.ff_unsent_copy, this::copyUnsent),
                FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 12));
        return card;
    }

    private void copyUnsent() {
        ClipData clip = ClipData.newPlainText(getString(R.string.ff_unsent), unsent);
        PersistableBundle extras = new PersistableBundle();
        // ClipDescription.EXTRA_IS_SENSITIVE(Android 13). 시스템이 내용을 미리 보여 주지 않게 한다.
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        getSystemService(ClipboardManager.class).setPrimaryClip(clip);
        say(getString(R.string.ff_unsent_copied));
    }

    private String time(long at) {
        return DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_TIME);
    }

    /** 예: "오늘 오후 1:52" */
    static CharSequence dayAndTime(Context context, long at) {
        return DateUtils.getRelativeDateTimeString(context, at, DateUtils.DAY_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0);
    }

    @Override
    protected void build() {
        long at = getIntent().getLongExtra(EXTRA_TIME, 0);
        String name = getIntent().getStringExtra(EXTRA_NAME);
        String network = getString(R.string.ff_known_network, NetworkNow.describe(this));
        List<String> known = new ArrayList<>();
        List<String> todo;
        int label, title, unknown;
        int icon = R.drawable.fdi_again, primaryName = R.string.ff_retry;
        Runnable primary = this::connectAgain;
        View second = button(R.drawable.fdi_home, R.string.ff_go_home, this::home);

        switch (kind) {
            case OFFLINE: {
                label = R.string.ff_offline_label;
                title = R.string.ff_offline_title;
                long seen = uuid == null ? 0 : FrontPrefs.lastSeen(this, uuid);
                known.add(seen == 0 ? getString(R.string.ff_known_never_seen)
                        : getString(R.string.ff_known_last_seen, dayAndTime(this, seen)));
                known.add(network);
                unknown = R.string.ff_offline_unknown;
                todo = list(R.string.ff_offline_1, R.string.ff_offline_2, R.string.ff_offline_3);
                second = button(R.drawable.fdi_bolt, R.string.ff_wake, () -> PcActions.sendWake(this,
                        link == null || link.get() == null ? null : link.get().getComputer(uuid)));
                break;
            }
            case PAIR_REJECTED:
                label = R.string.ff_rejected_label;
                title = R.string.ff_rejected_title;
                known.add(getString(R.string.ff_known_answers));
                known.add(getString(R.string.ff_rejected_known, time(at)));
                unknown = R.string.ff_rejected_unknown;
                todo = Arrays.asList(getString(R.string.ff_rejected_1, time(at + OLD_REQUEST_MS)),
                        getString(R.string.ff_rejected_2));
                primary = this::pairAgain;
                break;
            case PAIR_WRONG_PIN:
                label = R.string.ff_pin_label;
                title = R.string.ff_pin_title;
                known.add(getString(R.string.ff_known_answers));
                known.add(getString(R.string.ff_pin_known));
                unknown = R.string.ff_pin_unknown;
                todo = list(R.string.ff_pin_1, R.string.ff_pin_2);
                primary = this::pairAgain;
                primaryName = R.string.ff_pin_retry;
                break;
            case PAIR_BUSY:
                label = R.string.ff_busy_label;
                title = R.string.ff_busy_title;
                known.add(getString(R.string.ff_known_answers));
                known.add(getString(R.string.ff_busy_known));
                unknown = R.string.ff_busy_unknown;
                todo = list(R.string.ff_busy_1, R.string.ff_rejected_2);
                primary = this::pairAgain;
                break;
            case PAIR_FAILED:
                label = R.string.ff_pairfail_label;
                title = R.string.ff_pairfail_title;
                known.add(network);
                unknown = R.string.ff_pairfail_unknown;
                todo = list(R.string.ff_offline_3, R.string.ff_offline_2, R.string.ff_pin_1);
                primary = this::pairAgain;
                break;
            case DROPPED:
                label = R.string.ff_dropped_label;
                title = R.string.ff_dropped_title;
                known.add(getString(R.string.ff_dropped_known, time(at)));
                known.add(network);
                unknown = R.string.ff_dropped_unknown;
                todo = list(R.string.ff_dropped_1, R.string.ff_dropped_2);
                primaryName = R.string.ff_reconnect;
                break;
            case UNPAIRED:
                label = R.string.ff_unpaired_label;
                title = R.string.ff_unpaired_title;
                known.add(getString(R.string.ff_known_answers));
                known.add(getString(R.string.ff_unpaired_known));
                unknown = R.string.ff_unpaired_unknown;
                todo = list(R.string.ff_unpaired_1, R.string.ff_unpaired_2);
                primary = this::pairAgain;
                primaryName = R.string.ff_pair_again;
                icon = R.drawable.fdi_plus;
                break;
            case UNSURE:
                label = R.string.ff_nostart_label;
                title = R.string.ff_unsure_title;
                known.add(getString(R.string.ff_unsure_known));
                known.add(network);
                unknown = R.string.ff_unsure_unknown;
                todo = list(R.string.ff_dropped_1, R.string.ff_offline_2, R.string.ff_offline_3);
                second = button(R.drawable.fdi_pulse, R.string.ff_nettest, () -> PcActions.testNetwork(this));
                break;
            default:
                label = R.string.ff_nostart_label;
                title = R.string.ff_nostart_title;
                known.add(getString(R.string.ff_nostart_known));
                unknown = R.string.ff_nostart_unknown;
                todo = list(R.string.ff_nostart_1, R.string.ff_nostart_2);
                second = button(R.drawable.fdi_pulse, R.string.ff_nettest, () -> PcActions.testNetwork(this));
                break;
        }
        ArrayList<String> more = getIntent().getStringArrayListExtra(EXTRA_KNOWN);
        if (more != null) {
            known.addAll(more);
        }

        LinearLayout facts = FrontUi.card(this);
        TextView pill = FrontUi.pill(this, FrontUi.Tone.BAD, getString(label));
        facts.addView(pill, new LinearLayout.LayoutParams(FrontUi.WRAP, FrontUi.WRAP));
        facts.addView(FrontUi.title(this, getString(title), 20), FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 10));
        facts.addView(FrontUi.section(this, getString(R.string.ff_known)),
                FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 14));
        facts.addView(FrontUi.bullets(this, known));
        facts.addView(FrontUi.muted(this, getString(unknown)), FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 8));

        LinearLayout tasks = FrontUi.card(this);
        TextView heading = FrontUi.section(this, getString(R.string.ff_todo));
        heading.setTextColor(0xFFCDBCFF);
        tasks.addView(heading);
        tasks.addView(FrontUi.numbered(this, todo), FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 4));

        Runnable run = primary;
        View main = FrontUi.button(this, R.drawable.fd_btn_primary, icon, getString(primaryName), calm(run));
        main.setId(R.id.ff_primary);

        boolean pairing = kind == Failure.Kind.PAIR_REJECTED || kind == Failure.Kind.PAIR_WRONG_PIN
                || kind == Failure.Kind.PAIR_BUSY || kind == Failure.Kind.PAIR_FAILED;
        DesktopPreview preview = null;
        if (!pairing && !FrontUi.isBig(this)) {
            preview = new DesktopPreview(this, 140, 18);
            if (uuid != null && LastScreen.time(this, uuid) != 0) {
                preview.setPicture(LastScreen.load(this, uuid),
                        getString(R.string.ff_last_screen, dayAndTime(this, LastScreen.time(this, uuid))));
            }
        }
        FrontUi.Cards cards = new FrontUi.Cards(this).add(facts, false).add(tasks, false);
        if (!TextUtils.isEmpty(unsent)) {
            cards.add(unsentCard(), true);
        }
        setPage(name == null || name.isEmpty() ? getString(R.string.ff_app_name) : name, true, preview,
                cards, actions(this, second, main));
    }

    private View button(int icon, int name, Runnable action) {
        return FrontUi.button(this, R.drawable.ff_btn_line, icon, getString(name), calm(action));
    }

    private List<String> list(int... ids) {
        List<String> items = new ArrayList<>();
        for (int id : ids) {
            items.add(getString(id));
        }
        return items;
    }
}
