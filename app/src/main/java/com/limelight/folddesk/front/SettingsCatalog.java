package com.limelight.folddesk.front;

import com.limelight.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 설정 항목의 표. 키와 저장값은 전부터 쓰던 것(res/xml/preferences.xml)과 같고, 새 항목만 folddesk_로 시작한다.
 */
final class SettingsCatalog {
    enum Type { SWITCH, LIST, SLIDER, ACTION }

    static final String RESOLUTION = "list_resolution";
    static final String FPS = "list_fps";
    static final String BITRATE = "seekbar_bitrate_kbps";
    static final String UNLOCK_FPS = "checkbox_unlock_fps";
    static final String TRACKPAD = "checkbox_touchscreen_trackpad";
    static final String AUTO_KEYBOARD = "checkbox_auto_keyboard";
    static final String HOST_AUDIO = "checkbox_host_audio";
    static final String PIP = "checkbox_enable_pip";
    static final String LANGUAGE = "list_languages";
    static final String SMALL_ICONS = "checkbox_small_icon_mode";
    static final String HDR = "checkbox_enable_hdr";
    /** 저장값이 아니라 누르면 하는 일 */
    static final String RESET_BUTTONS = "action_reset_osc";
    static final String PLACE = "action_place";
    static final String FOLD_TIP = "action_fold_tip";
    static final String CHECK_UPDATE = "action_check_update";

    static final class Item {
        final String key;
        final Type type;
        final int title;
        int detail;
        int icon;
        int names, values;
        /** 배열 대신 쓰는 이름과 값 */
        int[] nameIds;
        String[] valueList;
        String def;
        boolean on;
        String dependsOn;
        int min, max, step = 1, keyStep = 1, divisor = 1, unit;

        private Item(String key, Type type, int title, int detail) {
            this.key = key;
            this.type = type;
            this.title = title;
            this.detail = detail;
        }

        Item needs(String other) {
            dependsOn = other;
            return this;
        }

        Item icon(int id) {
            icon = id;
            return this;
        }
    }

    static final class Group {
        final int title, icon;
        final List<Item> items;

        Group(int title, int icon, Item... items) {
            this.title = title;
            this.icon = icon;
            this.items = new ArrayList<>(Arrays.asList(items));
        }
    }

    /** 이 기기에 없는 기능의 항목을 빼기 위한 정보 */
    static final class Device {
        boolean touchscreen = true, shield, motionSensors = true, ownSensors = true, usbHost = true, pip = true,
                vibrator = true, vibratorStrength = true, hdr = true, foldable;
        /** 지금 펼친 화면인지 */
        boolean unfolded;
    }

    private SettingsCatalog() { }

    private static Item toggle(String key, int title, int detail, boolean on) {
        Item item = new Item(key, Type.SWITCH, title, detail);
        item.on = on;
        return item;
    }

    private static Item list(String key, int title, int detail, int names, int values, String def) {
        Item item = new Item(key, Type.LIST, title, detail);
        item.names = names;
        item.values = values;
        item.def = def;
        return item;
    }

    private static Item list(String key, int title, int detail, int[] names, String[] values, String def) {
        Item item = new Item(key, Type.LIST, title, detail);
        item.nameIds = names;
        item.valueList = values;
        item.def = def;
        return item;
    }

    private static Item percent(String key, int title, int detail, int max, int def) {
        Item item = new Item(key, Type.SLIDER, title, detail);
        item.max = max;
        item.def = String.valueOf(def);
        item.unit = R.string.suffix_osc_opacity;
        return item;
    }

    private static Item resolution() {
        return list(RESOLUTION, R.string.ff_set_resolution, R.string.ff_set_resolution_detail,
                R.array.resolution_names, R.array.resolution_values, "auto").icon(R.drawable.fdi_fit);
    }

    private static Item foldSize() {
        return list(FrontPrefs.FOLD_SIZE, R.string.ff_set_fold_size, R.string.ff_set_fold_size_detail,
                new int[]{R.string.ff_fold_monitor, R.string.ff_fold_large}, new String[]{"monitor", "large"},
                "monitor").icon(R.drawable.fdi_pc);
    }

    private static Item pip() {
        return toggle(PIP, R.string.ff_set_pip, R.string.ff_set_pip_detail, false).icon(R.drawable.fdi_pip);
    }

    /** 첫 장의 항목 */
    static List<Item> main(Device device) {
        List<Item> items = new ArrayList<>();
        items.add(device.unfolded ? foldSize() : resolution());
        items.add(list(FrontPrefs.QUALITY, R.string.ff_set_quality, R.string.ff_set_quality_detail,
                new int[]{R.string.ff_quality_auto, R.string.ff_quality_high, R.string.ff_quality_saver},
                new String[]{"0", "1", "2"}, "0").icon(R.drawable.fdi_gauge));
        items.add(list(FPS, R.string.ff_set_fps, R.string.ff_set_fps_detail, R.array.fps_names, R.array.fps_values,
                "60").icon(R.drawable.fdi_film));
        items.add(list(TRACKPAD, R.string.ff_set_touch, R.string.ff_set_touch_direct,
                new int[]{R.string.ff_touch_direct, R.string.ff_touch_pad}, new String[]{"false", "true"}, "false")
                .icon(R.drawable.fdi_tap));
        items.add(toggle(AUTO_KEYBOARD, R.string.fd_title_auto_keyboard, R.string.fd_summary_auto_keyboard, true)
                .icon(R.drawable.fdi_kbd));
        items.add(new Item(PLACE, Type.ACTION, R.string.ff_place, 0).icon(R.drawable.fdi_move));
        items.add(toggle(HOST_AUDIO, R.string.ff_set_host_audio, R.string.ff_set_host_audio_detail, false)
                .icon(R.drawable.fdi_vol));
        if (device.foldable) {
            items.add(new Item(FOLD_TIP, Type.ACTION, R.string.ff_foldtip, R.string.ff_foldtip_detail)
                    .icon(R.drawable.fdi_fold));
        } else if (device.pip) {
            items.add(pip());
        }
        return items;
    }

    /** 나머지 설정. 이 기기에서 쓸 수 없는 것은 빠진다. */
    static List<Group> more(Device device) {
        List<Group> groups = new ArrayList<>();
        groups.add(new Group(R.string.ff_group_tools, R.drawable.fdi_key,
                list(FrontPrefs.NOW_SLOT, R.string.ff_set_now, R.string.ff_set_now_detail,
                        new int[]{R.string.ff_now_swap, R.string.ff_now_auto, R.string.ff_now_undo, R.string.ff_now_copy,
                                R.string.ff_now_paste, R.string.ff_now_zoom, R.string.ff_now_task},
                        new String[]{"swap", "auto", "undo", "copy", "paste", "zoom", "task"}, "swap"),
                toggle(FrontPrefs.AUTO_CONNECT, R.string.ff_set_auto_connect, R.string.ff_set_auto_connect_detail,
                        false)));

        Item bitrate = new Item(BITRATE, Type.SLIDER, R.string.ff_set_bitrate, R.string.summary_seekbar_bitrate);
        bitrate.min = 500;
        bitrate.max = 150_000;
        bitrate.step = 500;
        bitrate.keyStep = 1000;
        bitrate.divisor = 1000;
        bitrate.unit = R.string.suffix_seekbar_bitrate_mbps;
        Group video = new Group(R.string.ff_group_video, R.drawable.fdi_film);
        if (device.unfolded) {
            video.items.add(resolution());
        } else if (device.foldable) {
            video.items.add(foldSize());
        }
        video.items.add(bitrate);
        video.items.add(list("frame_pacing", R.string.ff_set_pacing, R.string.summary_frame_pacing,
                R.array.video_frame_pacing_names, R.array.video_frame_pacing_values, "latency"));
        video.items.add(toggle("checkbox_stretch_video", R.string.ff_set_stretch, 0, false));
        video.items.add(list("video_format", R.string.ff_set_codec, R.string.summary_video_format,
                R.array.video_format_names, R.array.video_format_values, "auto"));
        if (device.hdr) {
            video.items.add(toggle(HDR, R.string.ff_set_hdr, R.string.summary_enable_hdr, false));
        }
        video.items.add(toggle("checkbox_full_range", R.string.ff_set_full_range, R.string.summary_full_range, false));
        video.items.add(toggle(UNLOCK_FPS, R.string.ff_set_unlock_fps, R.string.summary_unlock_fps, false));
        video.items.add(toggle("checkbox_reduce_refresh_rate", R.string.ff_set_reduce_refresh,
                R.string.summary_checkbox_reduce_refresh_rate, false));
        groups.add(video);

        groups.add(new Group(R.string.ff_group_sound, R.drawable.fdi_vol,
                list("list_audio_config", R.string.ff_set_speakers, R.string.summary_audio_config_list,
                        R.array.audio_config_names, R.array.audio_config_values, "2"),
                toggle("checkbox_enable_audiofx", R.string.ff_set_equalizer,
                        R.string.summary_checkbox_enable_audiofx, false)));

        Group mouse = new Group(R.string.ff_group_mouse, R.drawable.fdi_mouse,
                toggle("checkbox_mouse_nav_buttons", R.string.ff_set_mouse_nav,
                        R.string.summary_checkbox_mouse_nav_buttons, false));
        if (!device.shield) {
            mouse.items.add(toggle("checkbox_absolute_mouse_mode", R.string.ff_set_absolute_mouse,
                    R.string.summary_checkbox_absolute_mouse_mode, false));
        }
        mouse.items.add(toggle("checkbox_enable_sops", R.string.ff_set_sops, R.string.summary_checkbox_enable_sops,
                true));
        groups.add(mouse);

        Group app = new Group(R.string.ff_group_app, R.drawable.fdi_apps);
        if (device.pip && device.foldable) {
            app.items.add(pip());
        }
        app.items.add(list(LANGUAGE, R.string.ff_set_language, 0, R.array.language_names, R.array.language_values,
                "default"));
        app.items.add(toggle(SMALL_ICONS, R.string.ff_set_small_icons, R.string.summary_checkbox_small_icon_mode, false));
        app.items.add(toggle("checkbox_disable_warnings", R.string.ff_set_hide_warnings,
                R.string.summary_checkbox_disable_warnings, false));
        app.items.add(toggle("checkbox_enable_perf_overlay", R.string.ff_set_perf, R.string.summary_enable_perf_overlay,
                false));
        app.items.add(toggle("checkbox_enable_post_stream_toast", R.string.ff_set_latency,
                R.string.summary_enable_post_stream_toast, false));
        app.items.add(toggle(FrontPrefs.LAST_SCREEN, R.string.ff_set_last_screen, R.string.ff_set_last_screen_detail,
                false));
        app.items.add(toggle(FrontPrefs.AUTO_UPDATE, R.string.ff_set_auto_update, R.string.ff_set_auto_update_detail,
                true));
        app.items.add(new Item(CHECK_UPDATE, Type.ACTION, R.string.ff_set_check_update,
                R.string.ff_set_check_update_detail));
        groups.add(app);

        Group pad = new Group(R.string.ff_group_gamepad, R.drawable.fdi_game,
                percent("seekbar_deadzone", R.string.ff_set_deadzone, R.string.summary_seekbar_deadzone, 20, 7),
                toggle("checkbox_multi_controller", R.string.ff_set_multi_controller,
                        R.string.summary_checkbox_multi_controller, true));
        // 전부터 이 막대는 1보다 작게 내려가지 않는다
        pad.items.get(0).min = 1;
        if (device.usbHost) {
            pad.items.add(toggle("checkbox_usb_driver", R.string.ff_set_usb, R.string.summary_checkbox_xb1_driver, true));
            pad.items.add(toggle("checkbox_usb_bind_all", R.string.ff_set_usb_all,
                    R.string.summary_checkbox_usb_bind_all, false).needs("checkbox_usb_driver"));
        }
        pad.items.add(toggle("checkbox_mouse_emulation", R.string.ff_set_pad_mouse,
                R.string.summary_checkbox_mouse_emulation, true));
        pad.items.add(list("analog_scrolling", R.string.ff_set_scroll_stick, R.string.summary_analog_scrolling,
                R.array.analog_scrolling_names, R.array.analog_scrolling_values, "right")
                .needs("checkbox_mouse_emulation"));
        if (device.vibrator) {
            pad.items.add(toggle("checkbox_vibrate_fallback", R.string.ff_set_vibrate_here,
                    R.string.summary_checkbox_vibrate_fallback, false));
            if (device.vibratorStrength) {
                Item strength = percent("seekbar_vibrate_fallback_strength", R.string.ff_set_vibrate_strength,
                        R.string.summary_seekbar_vibrate_fallback_strength, 200, 100)
                        .needs("checkbox_vibrate_fallback");
                strength.min = 1;
                pad.items.add(strength);
            }
        }
        pad.items.add(toggle("checkbox_flip_face_buttons", R.string.ff_set_flip,
                R.string.summary_checkbox_flip_face_buttons, false));
        pad.items.add(toggle("checkbox_gamepad_touchpad_as_mouse", R.string.ff_set_touchpad_mouse,
                R.string.summary_checkbox_gamepad_touchpad_as_mouse, false));
        if (device.motionSensors) {
            pad.items.add(toggle("checkbox_gamepad_motion_sensors", R.string.ff_set_motion,
                    R.string.summary_checkbox_gamepad_motion_sensors, true));
        }
        if (device.ownSensors) {
            pad.items.add(toggle("checkbox_gamepad_motion_fallback", R.string.ff_set_motion_here,
                    R.string.summary_checkbox_gamepad_motion_fallback, false));
        }
        groups.add(pad);

        if (device.touchscreen) {
            String shown = "checkbox_show_onscreen_controls";
            Group buttons = new Group(R.string.ff_group_buttons, R.drawable.fdi_tap,
                    toggle(shown, R.string.ff_set_buttons, R.string.summary_checkbox_show_onscreen_controls, false));
            if (device.vibrator) {
                buttons.items.add(toggle("checkbox_vibrate_osc", R.string.ff_set_buttons_vibrate,
                        R.string.summary_checkbox_vibrate_osc, true).needs(shown));
            }
            buttons.items.add(toggle("checkbox_only_show_L3R3", R.string.ff_set_only_l3r3, R.string.summary_only_l3r3,
                    false).needs(shown));
            buttons.items.add(toggle("checkbox_show_guide_button", R.string.ff_set_guide,
                    R.string.summary_show_guide_button, true).needs(shown));
            buttons.items.add(percent("seekbar_osc_opacity", R.string.ff_set_opacity, R.string.summary_osc_opacity,
                    100, 90).needs(shown));
            buttons.items.add(new Item(RESET_BUTTONS, Type.ACTION, R.string.ff_set_reset_buttons,
                    R.string.summary_reset_osc));
            groups.add(buttons);
        }
        return groups;
    }

    /** 기기가 받을 수 있는 폭을 넘는 해상도를 한 단계씩 낮춘다. 0은 모른다는 뜻이다. */
    static String limitResolution(String value, int maxWidth) {
        if (maxWidth == 0) {
            return value;
        }
        if (maxWidth < 3840 && "3840x2160".equalsIgnoreCase(value)) {
            value = "2560x1440";
        }
        if (maxWidth < 2560 && "2560x1440".equalsIgnoreCase(value)) {
            value = "1920x1080";
        }
        if (maxWidth < 1920 && "1920x1080".equalsIgnoreCase(value)) {
            value = "1280x720";
        }
        return value;
    }

    /** 화면이 120Hz가 아니면 120을 고르지 못하게 한다. 조금 낮게 알려 주는 기기가 있어 여유를 둔다. */
    static String limitFps(String value, float maxFps, boolean unlocked) {
        return !unlocked && maxFps < 118 && "120".equals(value) ? "60" : value;
    }
}
