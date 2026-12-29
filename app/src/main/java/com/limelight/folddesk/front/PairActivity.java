package com.limelight.folddesk.front;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService.ComputerManagerBinder;
import com.limelight.folddesk.ui.FdUi;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.preferences.StreamSettings;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;

import org.xmlpull.v1.XmlPullParserException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PC 등록. 찾은 PC를 고르거나 주소를 넣으면 숫자 4개를 보여 주고 PC의 답을 기다린다.
 * 기다리는 동안 접거나 펴도 끊기지 않게 매니페스트의 configChanges가 화면을 다시 만들지 않는다.
 */
public final class PairActivity extends FrontActivity {
    private static final String EXTRA_UUID = "UUID";
    private static final String EXTRA_FRESH = "Fresh";
    private static final String STATE_ADDRESS = "address";
    /** 고른 PC의 답을 이만큼 기다려 보고 응답 없음으로 넘어간다. */
    private static final long ANSWER_WAIT_MS = 12_000;

    /** Sunshine이 등록 숫자를 받는 주소. PC에서 열 때의 기본 포트다. */
    static final String PIN_URL = "https://localhost:47990/pin";

    private final Map<String, ComputerDetails> found = new LinkedHashMap<>();
    private final Map<String, View> rows = new LinkedHashMap<>();
    private ManagerLink link;
    private boolean fresh, foreground, polling, adding, pairing;
    private volatile boolean freezeUpdates;
    private String wanted, pin;
    /** 고른 PC의 답을 기다릴 시간 가운데 남은 것. 화면이 꺼져 있거나 다른 앱에 가 있는 동안은 세지 않는다. */
    private long waitLeft = ANSWER_WAIT_MS, waitFrom;
    /** 이 화면이 앞에 없을 때 나온 결과. 돌아오면 보여 준다. */
    private Runnable held;
    private String address = "", addressError;
    private LinearLayout foundList;
    private EditText field;
    private LinearLayout fieldBox;
    private ImageView addButton;
    private TextView errorText;

    public static Intent intent(Context context, String uuid) {
        return new Intent(context, PairActivity.class).putExtra(EXTRA_UUID, uuid);
    }

    /** 등록된 PC가 하나도 없을 때. 뒤로 가면 앱을 닫는다. */
    public static Intent firstRun(Context context) {
        return new Intent(context, PairActivity.class).putExtra(EXTRA_FRESH, true);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        fresh = getIntent().getBooleanExtra(EXTRA_FRESH, false);
        if (savedInstanceState == null) {
            wanted = getIntent().getStringExtra(EXTRA_UUID);
        } else {
            address = savedInstanceState.getString(STATE_ADDRESS, "");
        }
        setBackAction(this::leave);
        rebuild();
        link = new ManagerLink(this, this::startPolling);
        link.bind();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATE_ADDRESS, address);
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        if (held != null) {
            Runnable result = held;
            held = null;
            result.run();
            return;
        }
        if (wanted != null) {
            waitFrom = SystemClock.uptimeMillis();
            handler.postDelayed(giveUp, waitLeft);
        }
        startPolling();
    }

    @Override
    protected void onPause() {
        super.onPause();
        foreground = false;
        if (wanted != null) {
            handler.removeCallbacks(giveUp);
            waitLeft = Math.max(0, waitLeft - (SystemClock.uptimeMillis() - waitFrom));
        }
        stopPolling();
    }

    @Override
    protected void onDestroy() {
        link.unbind();
        super.onDestroy();
    }

    private void leave() {
        if (pairing) {
            confirmLeave();
        } else if (fresh) {
            finishAffinity();
        } else {
            finish();
        }
    }

    // ---- PC 찾기 ----

    private void startPolling() {
        ComputerManagerBinder binder = link.get();
        if (binder == null || polling || !foreground || pairing) {
            return;
        }
        polling = true;
        freezeUpdates = false;
        if (wanted != null) {
            // 방금 실패한 뒤라면 지난 상태를 믿지 않고 다시 묻는다
            binder.invalidateStateForComputer(wanted);
        }
        binder.startPolling(details -> {
            if (!freezeUpdates) {
                runOnUiThread(() -> updateComputer(details));
            }
        });
    }

    private void stopPolling() {
        ComputerManagerBinder binder = link.get();
        if (binder != null && polling) {
            freezeUpdates = true;
            binder.stopPolling();
        }
        polling = false;
    }

    void updateComputer(ComputerDetails details) {
        if (details.uuid == null || isDestroyed() || pairing) {
            return;
        }
        boolean online = details.state == ComputerDetails.State.ONLINE;
        if (details.uuid.equals(wanted) && online) {
            wanted = null;
            choose(details);
            return;
        }
        // 이미 등록되어 쓰고 있는 PC는 여기에 나오지 않는다
        boolean registered = details.pairState == PairState.PAIRED || !online && details.serverCert != null;
        boolean had = found.containsKey(details.uuid);
        if (registered) {
            found.remove(details.uuid);
        } else {
            found.put(details.uuid, details);
        }
        if (foundList != null && (had || !registered)) {
            showFound(details.uuid);
        }
    }

    private final Runnable giveUp = this::giveUpWaiting;

    private void giveUpWaiting() {
        if (wanted == null || isDestroyed()) {
            return;
        }
        ComputerManagerBinder binder = link.get();
        ComputerDetails details = binder == null ? null : binder.getComputer(wanted);
        startActivity(StatusActivity.intent(this, Failure.Kind.OFFLINE, details == null ? null : details.name, wanted, null));
        finish();
    }

    /** 바뀐 PC의 줄만 다시 그린다. 누르고 있는 다른 줄은 그대로 둔다. */
    private void showFound(String uuid) {
        View old = rows.remove(uuid);
        int at = old == null ? -1 : foundList.indexOfChild(old);
        ComputerDetails details = found.get(uuid);
        String state = details == null ? "" : details.name + "|" + details.state + "|" + addressOf(details);
        if (old != null && state.equals(old.getTag())) {
            rows.put(uuid, old);
            return;
        }
        if (old != null) {
            foundList.removeView(old);
        }
        if (details != null) {
            if (rows.isEmpty()) {
                foundList.removeAllViews();
                at = -1;
            }
            View row = foundRow(details);
            row.setTag(state);
            rows.put(uuid, row);
            foundList.addView(row, at);
        }
        if (rows.isEmpty()) {
            showSearching();
        }
    }

    private void showSearching() {
        foundList.removeAllViews();
        TextView text = FrontUi.label(this, getString(wanted != null ? R.string.ff_waiting_pc : R.string.ff_searching),
                15, R.color.fd_text_muted);
        text.setMinHeight(FdUi.dp(this, 56));
        text.setGravity(Gravity.CENTER_VERTICAL);
        foundList.addView(text);
    }

    private static String addressOf(ComputerDetails details) {
        ComputerDetails.AddressTuple tuple = details.activeAddress != null ? details.activeAddress
                : details.localAddress != null ? details.localAddress : details.manualAddress;
        return tuple == null ? "" : tuple.address;
    }

    private View foundRow(ComputerDetails details) {
        boolean online = details.state == ComputerDetails.State.ONLINE;
        LinearLayout row = FrontUi.line(this);
        row.setMinimumHeight(FdUi.dp(this, 56));
        row.setBackgroundResource(R.drawable.ff_row);
        if (!FrontUi.isBig(this)) {
            View icon = FrontUi.icon(this, R.drawable.fdi_pc, R.color.fd_busy, 21);
            icon.setBackgroundResource(R.drawable.ff_icon_well);
            row.addView(icon, new LinearLayout.LayoutParams(FdUi.dp(this, 40), FdUi.dp(this, 40)));
        }
        LinearLayout words = FrontUi.column(this);
        String where = online ? addressOf(details) : getString(details.state == ComputerDetails.State.OFFLINE
                ? R.string.ff_state_offline : R.string.ff_state_waiting);
        words.addView(FrontUi.label(this, details.name, 16, R.color.fd_text));
        words.addView(FrontUi.muted(this, where), FrontUi.lp(this, FrontUi.WRAP, FrontUi.WRAP, 3));
        LinearLayout.LayoutParams params = FrontUi.lp(0, FrontUi.WRAP, 1);
        params.setMargins(FdUi.dp(this, 12), FdUi.dp(this, 6), FdUi.dp(this, 12), FdUi.dp(this, 6));
        row.addView(words, params);
        View go = FrontUi.icon(this, online ? R.drawable.fdi_plus : R.drawable.fdi_dots, android.R.color.white, 22);
        go.setBackgroundResource(online ? R.drawable.ff_brand : R.drawable.fd_btn);
        row.addView(go, new LinearLayout.LayoutParams(FdUi.dp(this, 56), FdUi.dp(this, 44)));

        row.setContentDescription(online ? getString(R.string.ff_pair_this, details.name, where)
                : details.name + ", " + where);
        row.setAccessibilityDelegate(FrontUi.BUTTON);
        row.setOnClickListener(calm(() -> {
            if (online) {
                choose(details);
            } else {
                more(details);
            }
        }));
        row.setOnLongClickListener(v -> {
            more(details);
            return true;
        });
        return FrontUi.focusable(row);
    }

    /** 응답하지 않는 PC나 길게 누른 PC의 나머지 동작 */
    private void more(ComputerDetails details) {
        new FdSheet(this, details.name)
                .row(R.drawable.fdi_bolt, getString(R.string.ff_wake), getString(R.string.ff_wake_detail),
                        () -> PcActions.wake(this, details))
                .row(R.drawable.fdi_info, getString(R.string.ff_details), null, () -> PcActions.details(this, details))
                .row(R.drawable.fdi_trash, getString(R.string.ff_delete), null,
                        () -> PcActions.confirmDelete(this, link.get(), details, () -> more(details), () -> {
                            found.remove(details.uuid);
                            showFound(details.uuid);
                        }))
                .closeButton().show();
    }

    // ---- 주소로 더하기 ----

    private void addByAddress() {
        String input = address.trim();
        if (input.isEmpty()) {
            showAddressError(getString(R.string.ff_address_empty));
            field.requestFocus();
            return;
        }
        ComputerManagerBinder binder = link.get();
        if (adding || pairing) {
            return;
        }
        if (binder == null) {
            showAddressError(getString(R.string.error_manager_not_running));
            return;
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
        setAdding(true);
        new Thread(() -> {
            PcAdder.Result result;
            try {
                result = PcAdder.add(binder, input);
            } catch (InterruptedException e) {
                return;
            }
            runOnUiThread(() -> {
                if (isDestroyed()) {
                    return;
                }
                setAdding(false);
                if (result.computer != null) {
                    ComputerDetails known = binder.getComputer(result.computer.uuid);
                    choose(known != null ? known : result.computer);
                    return;
                }
                int message;
                switch (result.problem) {
                    case BAD_ADDRESS: message = R.string.ff_address_bad; break;
                    case WRONG_NETWORK: message = R.string.ff_address_other_network; break;
                    case BLOCKED: message = R.string.ff_known_blocked; break;
                    default: message = R.string.ff_address_no_answer; break;
                }
                showAddressError(getString(message));
            });
        }, "Add PC").start();
    }

    private void setAdding(boolean now) {
        adding = now;
        addressError = null;
        showAddressState();
    }

    void showAddressError(String text) {
        addressError = text;
        showAddressState();
    }

    private void showAddressState() {
        if (errorText == null) {
            return;
        }
        errorText.setVisibility(adding || addressError != null ? View.VISIBLE : View.GONE);
        errorText.setTextColor(getColor(adding ? R.color.fd_text_muted : R.color.fd_bad));
        errorText.setText(adding ? getString(R.string.ff_adding) : addressError);
        fieldBox.setBackgroundResource(addressError != null ? R.drawable.ff_field_bad : R.drawable.ff_field);
        field.setEnabled(!adding);
        addButton.setEnabled(!adding);
        addButton.setAlpha(adding ? .5f : 1f);
    }

    // ---- 등록 ----

    private void choose(ComputerDetails computer) {
        ComputerManagerBinder binder = link.get();
        if (pairing || binder == null) {
            return;
        }
        wanted = null;
        handler.removeCallbacks(giveUp);
        if (computer.activeAddress == null) {
            fail(Failure.Kind.OFFLINE, computer, null);
            return;
        }
        pairing = true;
        // 이미 등록되어 있는지 먼저 물어보므로 숫자는 그 뒤에 나온다
        if (foundList != null) {
            say(getString(R.string.ff_asking_pc, computer.name));
        }
        closeSheet();
        boolean wasPolling = polling;
        stopPolling();
        new Thread(() -> pair(binder, computer, wasPolling), "Pairing").start();
    }

    private void pair(ComputerManagerBinder binder, ComputerDetails computer, boolean wasPolling) {
        Failure.Kind failure;
        ArrayList<String> known = new ArrayList<>();
        try {
            if (wasPolling) {
                // 등록하는 동안 다른 요청이 끼어들지 않게 한다
                binder.waitForPollingStopped();
            }
            NvHTTP http = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer), computer.httpsPort,
                    binder.getUniqueId(), computer.serverCert, PlatformBinding.getCryptoProvider(this),
                    computer.isCaTrustedIdentity());
            if (http.getPairState() == PairState.PAIRED) {
                failure = null;
            } else {
                String digits = PairingManager.generatePinString();
                runOnUiThread(() -> showPin(digits));
                PairingManager manager = http.getPairingManager();
                PairState state = manager.pair(http.getServerInfo(true), digits, computer.serverId);
                failure = Failure.ofPairing(state);
                if (failure == null) {
                    // 앞으로의 HTTPS 연결에서 이 인증서만 받아들인다 (공인 인증서를 쓰는 PC는 null)
                    ComputerDetails managed = binder.getComputer(computer.uuid);
                    if (managed != null) {
                        managed.serverCert = manager.getPairedCert();
                    }
                    binder.invalidateStateForComputer(computer.uuid);
                } else if (computer.runningGameId != 0
                        && (failure == Failure.Kind.PAIR_FAILED || computer.nvidiaServer)) {
                    known.add(getString(R.string.ff_known_ingame));
                }
            }
        } catch (UnknownHostException e) {
            failure = Failure.Kind.PAIR_FAILED;
            known.add(getString(R.string.ff_known_no_host));
        } catch (FileNotFoundException e) {
            failure = Failure.Kind.PAIR_FAILED;
            known.add(getString(R.string.ff_known_404));
        } catch (XmlPullParserException | IOException e) {
            LimeLog.warning("Pairing failed: " + e);
            failure = Failure.Kind.PAIR_FAILED;
            if (e.getMessage() != null) {
                known.add(getString(R.string.ff_known_message, e.getMessage()));
            }
        }
        Failure.Kind result = failure;
        runOnUiThread(() -> {
            // 등록을 그만두고 나간 뒤의 결과는 알리지 않는다
            if (isDestroyed() || isFinishing()) {
                return;
            }
            pairing = false;
            if (result == null) {
                paired(computer);
            } else {
                fail(result, computer, known);
            }
        });
    }

    private void paired(ComputerDetails computer) {
        FrontPrefs.setLastPc(this, computer.uuid);
        new ShortcutHelper(this).createAppViewShortcut(computer, true, true);
        leaveFor(() -> HomeActivity.showPaired(this, computer.name));
    }

    private void fail(Failure.Kind kind, ComputerDetails computer, ArrayList<String> known) {
        Intent guide = StatusActivity.intent(this, kind, computer.name, computer.uuid, known);
        leaveFor(() -> startActivity(guide));
    }

    /** 결과 화면으로 넘어간다. 앞에 없을 때 열면 시스템이 막거나 사용자가 보지 못하므로 돌아올 때까지 둔다. */
    private void leaveFor(Runnable open) {
        if (foreground) {
            open.run();
            finish();
        } else {
            held = () -> leaveFor(open);
        }
    }

    void showPin(String digits) {
        if (isDestroyed() || isFinishing()) {
            return;
        }
        pairing = true;
        pin = digits;
        hideNotice();
        // 화면이 꺼지면 네트워크가 끊겨 등록이 멈춘다
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        rebuild();
    }

    private void confirmLeave() {
        new FdSheet(this, getString(R.string.ff_leave_ask))
                .text(getString(R.string.ff_leave_text))
                .confirm(getString(R.string.ff_leave_no), null, getString(R.string.ff_leave), R.drawable.fdi_exit, () -> {
                    if (fresh) {
                        startActivity(firstRun(this));
                    }
                    finish();
                })
                .show();
    }

    // ---- 그리기 ----

    @Override
    protected void build() {
        rows.clear();
        if (pin != null) {
            foundList = null;
            errorText = null;
            buildPin();
        } else {
            buildChoose();
        }
    }

    private void buildChoose() {
        LinearLayout how = FrontUi.card(this);
        how.addView(FrontUi.section(this, getString(R.string.ff_once)));
        how.addView(FrontUi.numbered(this, Arrays.asList(getString(R.string.ff_once_1), getString(R.string.ff_once_2),
                getString(R.string.ff_once_3))), FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 4));

        LinearLayout pick = FrontUi.card(this);
        pick.addView(FrontUi.section(this, getString(R.string.ff_found)));
        foundList = FrontUi.column(this);
        pick.addView(foundList);
        showSearching();
        for (String uuid : new ArrayList<>(found.keySet())) {
            showFound(uuid);
        }
        LinearLayout.LayoutParams line = FrontUi.lp(this, FrontUi.MATCH, FdUi.dp(this, 1), 14);
        line.bottomMargin = FdUi.dp(this, 14);
        pick.addView(FrontUi.divider(this), line);
        pick.addView(FrontUi.section(this, getString(R.string.ff_by_address)));
        pick.addView(addressField(), FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 4));
        errorText = FrontUi.label(this, "", 13, R.color.fd_bad);
        errorText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        pick.addView(errorText, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 8));
        showAddressState();

        LinearLayout menu = FrontUi.line(this);
        menu.addView(tile(R.drawable.fdi_help, R.string.ff_help,
                () -> startActivity(new Intent(this, HelpIconsActivity.class))), FrontUi.lp(0, FrontUi.WRAP, 1));
        LinearLayout.LayoutParams params = FrontUi.lp(0, FrontUi.WRAP, 1);
        params.setMarginStart(FdUi.dp(this, 10));
        menu.addView(tile(R.drawable.fdi_gear, R.string.ff_settings,
                () -> startActivity(new Intent(this, StreamSettings.class))), params);

        setPage(getString(R.string.ff_pair_title), !fresh, null,
                new FrontUi.Cards(this).add(how, false).add(pick, false), menu);
    }

    private View tile(int icon, int name, Runnable action) {
        View view = FrontUi.iconButton(this, icon, getString(name), R.drawable.ff_tile_btn, R.color.fd_accent, 26,
                calm(action));
        view.setMinimumHeight(FdUi.dp(this, 62));
        return view;
    }

    private View addressField() {
        boolean big = FrontUi.isBig(this);
        fieldBox = big ? FrontUi.column(this) : FrontUi.line(this);
        fieldBox.setPadding(FdUi.dp(this, 3), FdUi.dp(this, 3), FdUi.dp(this, 3), FdUi.dp(this, 3));
        field = new EditText(this);
        field.setId(R.id.ff_address);
        FdUi.text(field, 15, R.color.fd_text);
        field.setHintTextColor(0xFF98A1B6);
        field.setHint(R.string.ff_address_hint);
        field.setBackground(null);
        field.setSingleLine(true);
        field.setMinHeight(FdUi.dp(this, 50));
        field.setPadding(FdUi.dp(this, 12), 0, FdUi.dp(this, 12), 0);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        // 입력 종류를 바꾸면 글꼴이 처음으로 돌아간다
        field.setTypeface(FdUi.font(this));
        field.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setText(address);
        field.setSelection(address.length());
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                address = s.toString();
                if (addressError != null) {
                    showAddressError(null);
                }
            }
        });
        field.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE
                    || action == EditorInfo.IME_NULL && event != null && event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                addByAddress();
                return true;
            }
            return false;
        });
        addButton = FrontUi.iconButton(this, R.drawable.fdi_plus, getString(R.string.ff_add_address),
                R.drawable.fd_btn, R.color.fd_text, 22, calm(this::addByAddress));
        fieldBox.addView(field, big ? FrontUi.lp(FrontUi.MATCH, FrontUi.WRAP, 0) : FrontUi.lp(0, FrontUi.WRAP, 1));
        fieldBox.addView(addButton, FrontUi.lp(big ? FrontUi.MATCH : FdUi.dp(this, 56), FdUi.dp(this, 50), 0));
        return fieldBox;
    }

    private void buildPin() {
        LinearLayout numbers = FrontUi.card(this);
        numbers.addView(FrontUi.section(this, getString(R.string.ff_pin_digits)));
        LinearLayout digits = FrontUi.line(this);
        digits.setContentDescription(getString(R.string.ff_pin_read, TextUtils.join(" ", pin.split(""))));
        digits.setFocusable(true);
        for (int i = 0; i < pin.length(); i++) {
            TextView digit = FrontUi.label(this, pin.substring(i, i + 1), 40, R.color.fd_text);
            digit.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(digit.getTextSize(), FdUi.dp(this, 56)));
            digit.setGravity(Gravity.CENTER);
            digit.setBackgroundResource(R.drawable.ff_digit);
            digit.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams params = FrontUi.lp(0, FdUi.dp(this, 84), 1);
            params.setMarginStart(i == 0 ? 0 : FdUi.dp(this, 10));
            digits.addView(digit, params);
        }
        numbers.addView(digits, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 4));
        addFact(numbers, R.string.ff_pin_url, PIN_URL, 16);
        addFact(numbers, R.string.ff_pin_device, Build.MODEL, 10);

        LinearLayout todo = FrontUi.card(this);
        todo.addView(FrontUi.section(this, getString(R.string.ff_pin_todo)));
        todo.addView(FrontUi.numbered(this, Arrays.asList(getString(R.string.ff_pin_step_1),
                getString(R.string.ff_pin_step_2))), FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 4));
        todo.addView(FrontUi.muted(this, getString(R.string.ff_pin_port)),
                FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 10));

        View note = FrontUi.note(this, getString(R.string.ff_stay), getString(R.string.ff_stay_text));
        View stop = FrontUi.button(this, R.drawable.ff_btn_line, R.drawable.fdi_exit, getString(R.string.ff_leave),
                calm(this::confirmLeave));
        stop.setId(R.id.ff_primary);
        setPage(getString(R.string.ff_pin_screen), true, null, new FrontUi.Cards(this).add(numbers, false)
                .add(todo, false).add(note, true), actions(this, stop));
    }

    private void addFact(LinearLayout card, int name, String value, float topDp) {
        LinearLayout pair = FrontUi.column(this);
        pair.addView(FrontUi.muted(this, getString(name)));
        TextView text = FrontUi.label(this, value, 15, R.color.fd_text);
        text.setTextIsSelectable(false);
        pair.addView(text, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, 3));
        card.addView(pair, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, topDp));
    }
}
