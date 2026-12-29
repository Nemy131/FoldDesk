package com.limelight.folddesk.front;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.MediaCodecInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Vibrator;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.util.Range;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.limelight.LimeLog;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.binding.input.virtual_controller.VirtualControllerConfigurationLoader;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.folddesk.front.SettingsCatalog.Group;
import com.limelight.folddesk.front.SettingsCatalog.Item;
import com.limelight.folddesk.ui.FdUi;
import com.limelight.folddesk.update.Updater;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.utils.UiHelper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.Locale;
import java.util.Map;

/** 설정: 자주 쓰는 것 8개와 나머지. 넓은 화면은 둘을 나란히 놓는다. */
public class SettingsActivity extends FrontActivity {
    private static final String STATE_MORE = "more";

    private static final class Row {
        Item item;
        View view;
        String shown;
        float minDp;
    }

    private final Map<String, Row> rows = new LinkedHashMap<>();
    private SharedPreferences prefs;
    private SettingsCatalog.Device device;
    private int maxWidth, displayPixels, mainScroll;
    private float maxFps;
    private boolean hdrBroken, more;
    private String firstLanguage;
    private final Runnable updateChanged = this::refresh;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = FrontPrefs.main(this);
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);
        firstLanguage = PreferenceConfiguration.readPreferences(this).language;
        more = savedInstanceState != null && savedInstanceState.getBoolean(STATE_MORE);
        readDisplay();
        updateBack();
        rebuild();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Updater.get(this).addListener(updateChanged);
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Updater.get(this).removeListener(updateChanged);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(STATE_MORE, more);
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        // 폴드는 접고 펼 때 화면 자체가 바뀐다. 화면에 따라 고를 수 있는 값도 다시 정한다.
        if (pixels() != displayPixels) {
            readDisplay();
        }
        super.onConfigurationChanged(config);
        updateBack();
        refresh();
    }

    private void updateBack() {
        boolean cover = DeviceShape.layout(this) == DeviceShape.COVER;
        if (more && cover) {
            setBackAction(() -> showMore(false));
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            setBackAction(this::leave);
        } else {
            setBackAction(null);
        }
    }

    /** Android 13부터는 언어가 바뀌면 시스템이 화면을 새로 만든다. 그 전에는 첫 화면부터 다시 연다. */
    private void leave() {
        finish();
        if (!PreferenceConfiguration.readPreferences(this).language.equals(firstLanguage)) {
            startActivity(new Intent(this, PcView.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    void showMore(boolean show) {
        View scroll = findViewById(R.id.ff_scroll);
        if (show) {
            mainScroll = scroll.getScrollY();
        }
        scroll.scrollTo(0, 0);
        more = show;
        updateBack();
        rebuild();
        if (!show) {
            View main = findViewById(R.id.ff_scroll);
            main.post(() -> main.scrollTo(0, mainScroll));
        }
    }

    // ---- 이 기기에서 쓸 수 있는 것 ----

    private int pixels() {
        Display.Mode mode = UiHelper.getDisplay(this).getMode();
        return mode.getPhysicalWidth() * mode.getPhysicalHeight();
    }

    private void readDisplay() {
        displayPixels = pixels();
        PackageManager packages = getPackageManager();
        Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        device = new SettingsCatalog.Device();
        device.touchscreen = packages.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        // SHIELD는 포인터를 잡은 채로 마우스의 원래 움직임을 준다
        device.shield = packages.hasSystemFeature("com.nvidia.feature.shield");
        device.motionSensors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        device.ownSensors = packages.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER)
                || packages.hasSystemFeature(PackageManager.FEATURE_SENSOR_GYROSCOPE);
        device.usbHost = packages.hasSystemFeature(PackageManager.FEATURE_USB_HOST);
        // Fire OS는 앱 장터의 규칙이 작은 창을 막는다
        device.pip = packages.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
                && !packages.hasSystemFeature("com.amazon.software.fireos");
        device.vibrator = vibrator != null && vibrator.hasVibrator();
        device.vibratorStrength = device.vibrator && vibrator.hasAmplitudeControl();
        device.foldable = DeviceShape.isFoldable(this);
        device.unfolded = DeviceShape.device(this) == DeviceShape.FOLD;

        Display display = UiHelper.getDisplay(this);
        device.hdr = false;
        Display.HdrCapabilities hdr = display.getHdrCapabilities();
        if (hdr != null) {
            for (int type : hdr.getSupportedHdrTypes()) {
                device.hdr |= type == Display.HdrCapabilities.HDR_TYPE_HDR10;
            }
        }
        hdrBroken = device.hdr && PreferenceConfiguration.isShieldAtvFirmwareWithBrokenHdr();
        if (hdrBroken) {
            prefs.edit().putBoolean(SettingsCatalog.HDR, false).apply();
        }

        maxFps = display.getRefreshRate();
        maxWidth = 0;
        // 디코더가 엉뚱한 값을 알려 주는 기기가 있어, 화면이 보여 줄 수 있는 크기는 늘 고를 수 있게 한다
        for (Display.Mode mode : display.getSupportedModes()) {
            int width = Math.max(mode.getPhysicalWidth(), mode.getPhysicalHeight());
            int height = Math.min(mode.getPhysicalWidth(), mode.getPhysicalHeight());
            maxWidth = Math.max(maxWidth, width >= 3840 || height >= 2160 ? 3840
                    : width >= 2560 || height >= 1440 ? 2560 : width >= 1920 || height >= 1080 ? 1920 : 0);
            maxFps = Math.max(maxFps, mode.getRefreshRate());
        }
        MediaCodecHelper.initialize(this, GlPreferences.readPreferences(this).glRenderer);
        addDecoder("video/avc");
        addDecoder("video/hevc");
        LimeLog.info("Maximum resolution slot: " + maxWidth);
        applyLimits();
    }

    private void addDecoder(String type) {
        MediaCodecInfo decoder = MediaCodecHelper.findProbableSafeDecoder(type, -1);
        if (decoder == null) {
            return;
        }
        Range<Integer> widths = decoder.getCapabilitiesForType(type).getVideoCapabilities().getSupportedWidths();
        LimeLog.info(type + " supported width range: " + widths.getLower() + " - " + widths.getUpper());
        // 720p도 못 한다고 하면 이 정보는 믿지 않는다
        if (widths.contains(1280)) {
            maxWidth = Math.max(maxWidth, widths.contains(3840) ? 3840 : widths.contains(1920) ? 1920 : 1280);
        }
    }

    /** 이 기기가 할 수 없는 값이 저장되어 있으면 할 수 있는 값으로 낮춘다. */
    private void applyLimits() {
        String resolution = prefs.getString(SettingsCatalog.RESOLUTION, "auto");
        String fps = prefs.getString(SettingsCatalog.FPS, "60");
        String allowedResolution = SettingsCatalog.limitResolution(resolution, maxWidth);
        String allowedFps = SettingsCatalog.limitFps(fps, maxFps, prefs.getBoolean(SettingsCatalog.UNLOCK_FPS, false));
        if (!resolution.equals(allowedResolution) || !fps.equals(allowedFps)) {
            prefs.edit().putString(SettingsCatalog.RESOLUTION, allowedResolution)
                    .putString(SettingsCatalog.FPS, allowedFps)
                    .putInt(SettingsCatalog.BITRATE, PreferenceConfiguration.getDefaultBitrate(allowedResolution, allowedFps))
                    .apply();
        }
    }

    private boolean isAllowed(Item item, String value) {
        if (SettingsCatalog.RESOLUTION.equals(item.key)) {
            return SettingsCatalog.limitResolution(value, maxWidth).equals(value);
        }
        return !SettingsCatalog.FPS.equals(item.key) || SettingsCatalog.limitFps(value, maxFps,
                prefs.getBoolean(SettingsCatalog.UNLOCK_FPS, false)).equals(value);
    }

    // ---- 값 ----

    private boolean isOn(Item item) {
        return prefs.getBoolean(item.key, SettingsCatalog.SMALL_ICONS.equals(item.key)
                ? PreferenceConfiguration.getDefaultSmallMode(this) : item.on);
    }

    private String value(Item item) {
        switch (item.key) {
            case SettingsCatalog.TRACKPAD: return String.valueOf(prefs.getBoolean(item.key, false));
            case FrontPrefs.QUALITY: return String.valueOf(prefs.getInt(item.key, 0));
            default: return prefs.getString(item.key, item.def);
        }
    }

    private int number(Item item) {
        return SettingsCatalog.BITRATE.equals(item.key) ? PreferenceConfiguration.readPreferences(this).bitrate
                : prefs.getInt(item.key, Integer.parseInt(item.def));
    }

    private String numberText(Item item, int value) {
        String number = item.divisor == 1 ? String.valueOf(value)
                : String.format(Locale.ROOT, "%.1f", value / (float) item.divisor);
        String unit = getString(item.unit);
        return unit.length() > 1 ? number + " " + unit : number + unit;
    }

    private String[] values(Item item) {
        return item.valueList != null ? item.valueList : getResources().getStringArray(item.values);
    }

    private String[] names(Item item) {
        if (item.nameIds == null) {
            return getResources().getStringArray(item.names);
        }
        String[] names = new String[item.nameIds.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = getString(item.nameIds[i]);
        }
        return names;
    }

    private String valueText(Item item) {
        switch (item.type) {
            case LIST: {
                String value = value(item);
                if (SettingsCatalog.FPS.equals(item.key)) {
                    return value;
                }
                if (SettingsCatalog.RESOLUTION.equals(item.key) && "auto".equals(value)) {
                    return getString(R.string.ff_resolution_fit);
                }
                String[] values = values(item), names = names(item);
                for (int i = 0; i < values.length; i++) {
                    if (values[i].equalsIgnoreCase(value)) {
                        return names[i];
                    }
                }
                // 예전 판에서 고른, 지금은 목록에 없는 값
                return value;
            }
            case SLIDER:
                return numberText(item, number(item));
            case ACTION:
                if (SettingsCatalog.PLACE.equals(item.key)) {
                    return placeText();
                }
                if (SettingsCatalog.CHECK_UPDATE.equals(item.key)) {
                    return getString(Updater.get(this).isChecking() ? R.string.ff_update_checking : R.string.ff_update_check);
                }
                return getString(SettingsCatalog.FOLD_TIP.equals(item.key) ? R.string.ff_foldtip_how
                        : R.string.ff_set_reset_buttons_value);
            default:
                return "";
        }
    }

    private String placeText() {
        DeviceShape shape = DeviceShape.device(this);
        String side = getString("left".equals(FrontPrefs.side(this, shape)) ? R.string.ff_side_left : R.string.ff_side_right);
        if (shape == DeviceShape.FOLD) {
            return side;
        }
        String height = FrontPrefs.height(this, shape);
        if (FrontPrefs.isHeightMoved(this, shape)) {
            return getString(R.string.ff_place_value, side, getString(R.string.ff_height_moved));
        }
        return getString(R.string.ff_place_value, side, getString("top".equals(height) ? R.string.ff_height_top
                : "bottom".equals(height) ? R.string.ff_height_bottom : R.string.ff_height_mid));
    }

    private CharSequence detail(Item item) {
        DeviceShape shape = DeviceShape.device(this);
        switch (item.key) {
            case SettingsCatalog.PLACE:
                return getString(shape == DeviceShape.TAB ? R.string.ff_place_detail_tab
                        : shape == DeviceShape.FOLD ? R.string.ff_place_detail_fold : R.string.ff_place_detail_cover);
            case SettingsCatalog.TRACKPAD:
                return getString("true".equals(value(item)) ? R.string.ff_set_touch_pad : R.string.ff_set_touch_direct);
            case FrontPrefs.FOLD_SIZE:
                return getString(!isFitToScreen() ? R.string.ff_set_fold_size_unused
                        : "large".equals(value(item)) ? R.string.ff_set_fold_size_large
                        : R.string.ff_set_fold_size_detail);
            case SettingsCatalog.BITRATE:
                return getString(isEnabled(item) ? item.detail : R.string.ff_set_bitrate_auto);
            case SettingsCatalog.HDR:
                return getString(hdrBroken ? R.string.ff_set_hdr_broken : item.detail);
            case SettingsCatalog.CHECK_UPDATE:
                return getString(item.detail, Updater.installedVersion(this));
            default:
                return item.detail == 0 ? null : getString(item.detail);
        }
    }

    private int icon(Item item) {
        String value = item.type == SettingsCatalog.Type.LIST ? value(item) : "";
        if (FrontPrefs.QUALITY.equals(item.key)) {
            return "1".equals(value) ? R.drawable.fdi_gem : "2".equals(value) ? R.drawable.fdi_leaf : R.drawable.fdi_gauge;
        }
        return SettingsCatalog.TRACKPAD.equals(item.key) && "true".equals(value) ? R.drawable.fdi_pad : item.icon;
    }

    private boolean isFitToScreen() {
        return "auto".equals(prefs.getString(SettingsCatalog.RESOLUTION, "auto"));
    }

    private boolean isEnabled(Item item) {
        if (SettingsCatalog.BITRATE.equals(item.key)) {
            // 화면에 맞춤이면 "화질"이 비트레이트를 정한다
            return !isFitToScreen();
        }
        if (SettingsCatalog.HDR.equals(item.key)) {
            return !hdrBroken;
        }
        if (item.dependsOn == null) {
            return true;
        }
        Row parent = rows.get(item.dependsOn);
        return prefs.getBoolean(item.dependsOn, parent != null && parent.item.on);
    }

    // ---- 바꾸기 ----

    void click(Item item) {
        switch (item.type) {
            case SWITCH:
                setOn(item, !isOn(item));
                break;
            case LIST:
                if (SettingsCatalog.LANGUAGE.equals(item.key) && openSystemLanguage()) {
                    break;
                }
                pick(item);
                break;
            case SLIDER:
                slide(item);
                break;
            default:
                if (SettingsCatalog.PLACE.equals(item.key)) {
                    showPlace();
                } else if (SettingsCatalog.FOLD_TIP.equals(item.key)) {
                    PcActions.foldTip(this);
                } else if (SettingsCatalog.CHECK_UPDATE.equals(item.key)) {
                    Updater.get(this).checkNow((text, value) -> say(getString(text, value)));
                } else {
                    resetButtons();
                }
                break;
        }
    }

    private void setOn(Item item, boolean on) {
        prefs.edit().putBoolean(item.key, on).apply();
        if (FrontPrefs.LAST_SCREEN.equals(item.key) && !on) {
            LastScreen.deleteAll(this);
        }
        if (SettingsCatalog.UNLOCK_FPS.equals(item.key)) {
            applyLimits();
        }
        refresh();
    }

    void setValue(Item item, String value) {
        SharedPreferences.Editor editor = prefs.edit();
        switch (item.key) {
            case SettingsCatalog.TRACKPAD:
                editor.putBoolean(item.key, Boolean.parseBoolean(value));
                break;
            case FrontPrefs.QUALITY:
                editor.putInt(item.key, Integer.parseInt(value));
                break;
            default:
                editor.putString(item.key, value);
                break;
        }
        // 크기나 움직임을 바꾸면 비트레이트도 거기에 맞는 값으로 돌린다
        if (SettingsCatalog.RESOLUTION.equals(item.key)) {
            editor.putInt(SettingsCatalog.BITRATE, PreferenceConfiguration.getDefaultBitrate(value,
                    prefs.getString(SettingsCatalog.FPS, "60")));
        } else if (SettingsCatalog.FPS.equals(item.key)) {
            editor.putInt(SettingsCatalog.BITRATE, PreferenceConfiguration.getDefaultBitrate(
                    prefs.getString(SettingsCatalog.RESOLUTION, "auto"), value));
        }
        editor.apply();
        refresh();
    }

    private boolean openSystemLanguage() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false;
        }
        try {
            startActivity(new Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:" + getPackageName()))
                    .addCategory(Intent.CATEGORY_DEFAULT));
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    void pick(Item item) {
        FdSheet sheet = new FdSheet(this, getString(item.title));
        CharSequence detail = detail(item);
        if (detail != null && !SettingsCatalog.TRACKPAD.equals(item.key) && !FrontPrefs.FOLD_SIZE.equals(item.key)) {
            sheet.small(detail);
        }
        String[] values = values(item), names = names(item);
        String now = value(item);
        for (int i = 0; i < values.length; i++) {
            String value = values[i];
            if (isAllowed(item, value)) {
                sheet.choice(names[i], value.equalsIgnoreCase(now), () -> setValue(item, value));
            }
        }
        sheet.closeButton().show();
    }

    void slide(Item item) {
        TextView value = FrontUi.title(this, numberText(item, number(item)), 26);
        value.setAccessibilityHeading(false);
        value.setGravity(Gravity.CENTER_HORIZONTAL);
        SeekBar bar = new SeekBar(this);
        bar.setMinimumHeight(FdUi.dp(this, 48));
        bar.setMin(item.min);
        bar.setMax(item.max);
        bar.setKeyProgressIncrement(item.keyStep);
        bar.setProgress(number(item));
        bar.setContentDescription(getString(item.title));
        bar.setStateDescription(value.getText());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar view, int progress, boolean fromUser) {
                int stepped = Math.max(item.min, (progress + item.step - 1) / item.step * item.step);
                value.setText(numberText(item, stepped));
                bar.setStateDescription(value.getText());
                if (fromUser) {
                    prefs.edit().putInt(item.key, stepped).apply();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar view) { }

            @Override
            public void onStopTrackingTouch(SeekBar view) { }
        });
        FdSheet sheet = new FdSheet(this, getString(item.title));
        if (item.detail != 0) {
            sheet.small(getString(item.detail));
        }
        sheet.add(value, 16).add(bar, 8).add(FrontUi.button(this, R.drawable.fd_btn_primary, R.drawable.fdi_check,
                getString(R.string.ff_done), v -> sheet.dismiss()), 16).onClose(this::refresh).show();
    }

    private void resetButtons() {
        new FdSheet(this, getString(R.string.ff_reset_ask)).text(getString(R.string.ff_reset_text))
                .confirm(getString(R.string.ff_back), null, getString(R.string.ff_set_reset_buttons), R.drawable.fdi_undo,
                        () -> {
                            getSharedPreferences(VirtualControllerConfigurationLoader.OSC_PREFERENCE, MODE_PRIVATE)
                                    .edit().clear().apply();
                            say(getString(R.string.toast_reset_osc_success));
                        }).show();
    }

    // ---- 도구 자리 ----

    FdSheet showPlace() {
        DeviceShape shape = DeviceShape.device(this);
        FdSheet sheet = new FdSheet(this, getString(R.string.ff_place))
                .small(getString(shape == DeviceShape.TAB ? R.string.ff_place_only_tab
                        : shape == DeviceShape.FOLD ? R.string.ff_place_only_fold : R.string.ff_place_only_cover))
                .section(getString(shape == DeviceShape.TAB ? R.string.ff_place_side_tab
                        : shape == DeviceShape.FOLD ? R.string.ff_place_side_fold : R.string.ff_place_side_cover))
                .add(segments(v -> FrontPrefs.setSide(this, shape, v), FrontPrefs.side(this, shape), new String[]{"left", "right"},
                        new int[]{R.string.ff_side_left, R.string.ff_side_right},
                        new int[]{R.drawable.fdi_side_left, R.drawable.fdi_side_right}), 0);
        if (shape != DeviceShape.FOLD) {
            sheet.section(getString(R.string.ff_place_height))
                    .add(segments(v -> FrontPrefs.setHeight(this, shape, v),
                            FrontPrefs.isHeightMoved(this, shape) ? null : FrontPrefs.height(this, shape),
                            new String[]{"top", "mid", "bottom"},
                            new int[]{R.string.ff_height_top, R.string.ff_height_mid, R.string.ff_height_bottom},
                            new int[]{R.drawable.fdi_top, R.drawable.fdi_mid, R.drawable.fdi_bot}), 0);
        }
        return sheet.add(FrontUi.button(this, R.drawable.fd_btn_primary, R.drawable.fdi_check,
                getString(R.string.ff_done), v -> sheet.dismiss()), 16).onClose(this::refresh).show();
    }

    private View segments(Consumer<String> save, String now, String[] values, int[] names, int[] icons) {
        LinearLayout box = FrontUi.line(this);
        box.setBackgroundResource(R.drawable.fd_well_bg);
        int pad = FdUi.dp(this, 3);
        box.setPadding(pad, pad, pad, pad);
        ImageView[] cells = new ImageView[values.length];
        for (int i = 0; i < values.length; i++) {
            int index = i;
            cells[i] = FrontUi.iconButton(this, icons[i], getString(names[i]), R.drawable.ff_row, R.color.fd_text_muted,
                    26, v -> {
                        save.accept(values[index]);
                        select(cells, icons, index);
                    });
            cells[i].setMinimumHeight(FdUi.dp(this, 48));
            LinearLayout.LayoutParams params = FrontUi.lp(0, FrontUi.WRAP, 1);
            params.setMarginStart(i == 0 ? 0 : pad);
            box.addView(cells[i], params);
        }
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(now)) {
                select(cells, icons, i);
            }
        }
        return box;
    }

    private void select(ImageView[] cells, int[] icons, int chosen) {
        for (int i = 0; i < cells.length; i++) {
            boolean on = i == chosen;
            cells[i].setBackgroundResource(on ? R.drawable.ff_segment_on : R.drawable.ff_row);
            FdUi.setIcon(cells[i], icons[i], on ? R.color.fd_text : R.color.fd_text_muted, FrontUi.isBig(this) ? 35 : 26);
            cells[i].setAccessibilityDelegate(FrontUi.role("android.widget.RadioButton", on));
        }
    }

    // ---- 그리기 ----

    @Override
    protected void build() {
        device.unfolded = DeviceShape.device(this) == DeviceShape.FOLD;
        rows.clear();
        DeviceShape shape = DeviceShape.layout(this);
        List<Item> main = SettingsCatalog.main(device);
        List<Group> groups = SettingsCatalog.more(device);
        if (shape == DeviceShape.COVER) {
            setBody(more ? moreColumn(groups, true) : mainColumn(main, groups));
        } else {
            LinearLayout two = FrontUi.line(this);
            two.setGravity(Gravity.TOP);
            two.addView(mainColumn(main, null), FrontUi.lp(0, FrontUi.MATCH, 1));
            two.addView(moreColumn(groups, false), FrontUi.lp(0, FrontUi.MATCH, 1));
            int side = FdUi.dp(this, shape == DeviceShape.TAB ? 60 : 12);
            two.setPadding(side, 0, side, 0);
            setBody(two);
        }
    }

    private View mainColumn(List<Item> main, List<Group> groups) {
        LinearLayout card = listCard();
        for (Item item : main) {
            addRow(card, item, 62);
        }
        if (groups != null) {
            int count = 0;
            for (Group group : groups) {
                count += group.items.size();
            }
            card.addView(FrontUi.divider(this), new LinearLayout.LayoutParams(FrontUi.MATCH, FdUi.dp(this, 1)));
            LinearLayout row = FrontUi.row(this, FrontUi.iconWell(this, R.drawable.fdi_gear),
                    getString(R.string.ff_settings_more_count, count), null, 62, calm(() -> showMore(true)));
            row.addView(FrontUi.icon(this, R.drawable.fdi_right, R.color.fd_text_muted, 20));
            card.addView(row);
        }
        return column(topBar(getString(R.string.ff_settings), true), card, R.id.ff_scroll);
    }

    private View moreColumn(List<Group> groups, boolean back) {
        LinearLayout list = FrontUi.column(this);
        for (Group group : groups) {
            LinearLayout heading = FrontUi.line(this);
            heading.addView(FrontUi.icon(this, group.icon, R.color.fd_accent, 17));
            TextView name = FrontUi.section(this, getString(group.title));
            name.setPadding(FdUi.dp(this, 8), 0, 0, 0);
            heading.addView(name);
            heading.setPadding(FdUi.dp(this, 6), 0, 0, FdUi.dp(this, 8));
            list.addView(heading, FrontUi.lp(this, FrontUi.MATCH, FrontUi.WRAP, list.getChildCount() == 0 ? 4 : 18));
            LinearLayout card = listCard();
            for (Item item : group.items) {
                addRow(card, item, 54);
            }
            list.addView(card);
        }
        View bar;
        if (back) {
            bar = topBar(getString(R.string.ff_settings_more), true);
        } else {
            TextView title = FrontUi.title(this, getString(R.string.ff_settings_more), 18);
            title.setMinHeight(FdUi.dp(this, DeviceShape.layout(this) == DeviceShape.TAB ? 64 : 58));
            title.setGravity(Gravity.CENTER_VERTICAL);
            title.setPadding(FdUi.dp(this, 20), 0, FdUi.dp(this, 20), 0);
            bar = title;
        }
        return column(bar, list, back ? R.id.ff_scroll : View.NO_ID);
    }

    private LinearLayout listCard() {
        LinearLayout card = FrontUi.card(this, 16, 2, 2);
        card.setClipToOutline(true);
        return card;
    }

    private View column(View bar, View list, int id) {
        LinearLayout column = FrontUi.column(this);
        column.addView(bar, FrontUi.lp(FrontUi.MATCH, FrontUi.WRAP, 0));
        LinearLayout in = FrontUi.column(this);
        int side = FdUi.dp(this, DeviceShape.layout(this) == DeviceShape.COVER ? 16 : 12);
        in.setPadding(side, FdUi.dp(this, 4), side, FdUi.dp(this, 24));
        in.addView(list);
        ScrollView scroll = FrontUi.scroll(this, in);
        scroll.setId(id);
        column.addView(scroll, FrontUi.lp(FrontUi.MATCH, 0, 1));
        return column;
    }

    private void addRow(LinearLayout card, Item item, float minDp) {
        if (card.getChildCount() > 0) {
            card.addView(FrontUi.divider(this), new LinearLayout.LayoutParams(FrontUi.MATCH, FdUi.dp(this, 1)));
        }
        Row row = new Row();
        row.item = item;
        row.minDp = minDp;
        rows.put(item.key, row);
        row.shown = state(item);
        row.view = view(row);
        card.addView(row.view);
    }

    private String state(Item item) {
        return isEnabled(item) + "|" + (item.type == SettingsCatalog.Type.SWITCH ? isOn(item) : valueText(item))
                + "|" + detail(item);
    }

    private View view(Row row) {
        Item item = row.item;
        boolean enabled = isEnabled(item);
        LinearLayout view = FrontUi.row(this, item.icon == 0 || row.minDp < 60 ? null
                : FrontUi.iconWell(this, icon(item)), getString(item.title), detail(item), row.minDp,
                calm(() -> click(item)));
        if (item.type == SettingsCatalog.Type.SWITCH) {
            boolean on = isOn(item);
            FrontUi.addValue(view, FrontUi.switchView(this, on, enabled));
            view.setAccessibilityDelegate(FrontUi.role("android.widget.Switch", on));
        } else {
            FrontUi.addValue(view, FrontUi.label(this, valueText(item), 13.5f, R.color.fd_accent));
        }
        FrontUi.setEnabled(view, enabled);
        return view;
    }

    /** 바뀐 줄만 다시 그린다. */
    void refresh() {
        for (Row row : new ArrayList<>(rows.values())) {
            String now = state(row.item);
            if (now.equals(row.shown)) {
                continue;
            }
            ViewGroup card = (ViewGroup) row.view.getParent();
            int index = card.indexOfChild(row.view);
            boolean focused = row.view.isFocused(), reading = row.view.isAccessibilityFocused();
            card.removeViewAt(index);
            row.view = view(row);
            row.shown = now;
            card.addView(row.view, index);
            if (focused) {
                row.view.requestFocus();
            }
            if (reading) {
                row.view.performAccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            }
        }
    }
}
