package com.limelight.folddesk.front;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.folddesk.ui.FdUi;
import com.limelight.utils.HelpLauncher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** 도움말: 그림만 있는 단추의 이름을 한 장에 모으고, 안내 페이지와 글꼴 고지로 보낸다. */
public final class HelpIconsActivity extends FrontActivity {
    private static final int[][] FIRST = {
            {R.drawable.fdi_open, R.string.ff_open_desktop}, {R.drawable.fdi_pc, R.string.ff_this_pc},
            {R.drawable.fdi_apps, R.string.ff_apps}, {R.drawable.fdi_bolt, R.string.ff_wake},
            {R.drawable.fdi_pulse, R.string.ff_nettest}, {R.drawable.fdi_plus, R.string.ff_pair_other},
            {R.drawable.fdi_again, R.string.ff_retry}, {R.drawable.fdi_stop, R.string.ff_quit},
            {R.drawable.fdi_trash, R.string.ff_delete}, {R.drawable.fdi_home, R.string.ff_go_home},
            {R.drawable.fdi_gear, R.string.ff_settings}, {R.drawable.fdi_info, R.string.ff_details},
            {R.drawable.fdi_left, R.string.ff_back}, {R.drawable.fdi_close, R.string.ff_close},
            {R.drawable.fdi_check, R.string.ff_done}, {R.drawable.fdi_exit, R.string.ff_icon_exit},
            {R.drawable.fdi_get, R.string.ff_update_get}, {R.drawable.fdi_install, R.string.ff_update_install},
    };
    private static final int[][] REMOTE = {
            {R.drawable.fdi_swap, R.string.ff_icon_swap}, {R.drawable.fdi_task, R.string.ff_icon_task},
            {R.drawable.fdi_kbd, R.string.ff_icon_keyboard}, {R.drawable.fdi_kbdx, R.string.ff_icon_keyboard_close},
            {R.drawable.fdi_undo, R.string.ff_icon_undo}, {R.drawable.fdi_copy, R.string.ff_icon_copy},
            {R.drawable.fdi_paste, R.string.ff_icon_paste}, {R.drawable.fdi_lang, R.string.ff_icon_lang},
            {R.drawable.fdi_del, R.string.ff_icon_delete}, {R.drawable.fdi_tab, R.string.ff_icon_tab},
            {R.drawable.fdi_shift, R.string.ff_icon_shift}, {R.drawable.fdi_win, R.string.ff_icon_win},
            {R.drawable.fdi_mouse_left, R.string.ff_icon_left_click},
            {R.drawable.fdi_mouse_right, R.string.ff_icon_right_click},
            {R.drawable.fdi_tap, R.string.ff_touch_direct}, {R.drawable.fdi_pad, R.string.ff_touch_pad},
            {R.drawable.fdi_move, R.string.ff_place}, {R.drawable.fdi_fit, R.string.ff_icon_refit},
            {R.drawable.fdi_zoom, R.string.ff_icon_zoom}, {R.drawable.fdi_gauge, R.string.ff_icon_quality_auto},
            {R.drawable.fdi_gem, R.string.ff_icon_quality_high}, {R.drawable.fdi_leaf, R.string.ff_icon_quality_saver},
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rebuild();
    }

    @Override
    protected void build() {
        FrontUi.Cards cards = new FrontUi.Cards(this)
                .add(FrontUi.muted(this, getString(R.string.ff_help_hold)), true)
                .add(icons(R.string.ff_help_first, FIRST), true)
                .add(icons(R.string.ff_help_remote, REMOTE), true);

        LinearLayout more = FrontUi.card(this, 16, 2, 2);
        more.setClipToOutline(true);
        // Fire TV의 앱은 웹 페이지를 열 수 없다
        if (!getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")) {
            addRow(more, R.drawable.fdi_help, R.string.title_setup_guide, R.string.summary_setup_guide,
                    () -> HelpLauncher.launchSetupGuide(this));
            addRow(more, R.drawable.fdi_pulse, R.string.title_troubleshooting, R.string.summary_troubleshooting,
                    () -> HelpLauncher.launchTroubleshooting(this));
        }
        addRow(more, R.drawable.fdi_info, R.string.ff_font_notice, 0, this::showFontNotice);
        cards.add(more, true);
        setPage(getString(R.string.ff_help), true, null, cards, null);
    }

    private View icons(int title, int[][] icons) {
        LinearLayout card = FrontUi.card(this);
        card.addView(FrontUi.section(this, getString(title)));
        DeviceShape shape = DeviceShape.layout(this);
        boolean big = FrontUi.isBig(this);
        int columns = shape == DeviceShape.COVER ? (big ? 1 : 2) : shape == DeviceShape.FOLD ? (big ? 2 : 3) : (big ? 3 : 5);
        for (int start = 0; start < icons.length; start += columns) {
            LinearLayout line = FrontUi.line(this);
            line.setPadding(0, FdUi.dp(this, 5), 0, FdUi.dp(this, 5));
            for (int i = start; i < start + columns; i++) {
                LinearLayout.LayoutParams params = FrontUi.lp(0, FrontUi.WRAP, 1);
                params.setMarginStart(i == start ? 0 : FdUi.dp(this, 10));
                line.addView(i < icons.length ? cell(icons[i][0], icons[i][1]) : new View(this), params);
            }
            card.addView(line);
        }
        return card;
    }

    private View cell(int icon, int name) {
        LinearLayout cell = FrontUi.line(this);
        cell.addView(FrontUi.iconWell(this, icon));
        TextView text = FrontUi.label(this, getString(name), 14, R.color.fd_text);
        text.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = FrontUi.lp(0, FrontUi.WRAP, 1);
        params.setMarginStart(FdUi.dp(this, 12));
        cell.addView(text, params);
        return cell;
    }

    private void addRow(LinearLayout card, int icon, int name, int detail, Runnable action) {
        if (card.getChildCount() > 0) {
            card.addView(FrontUi.divider(this), new LinearLayout.LayoutParams(FrontUi.MATCH, FdUi.dp(this, 1)));
        }
        card.addView(FrontUi.row(this, FrontUi.iconWell(this, icon), getString(name),
                detail == 0 ? null : getString(detail), 62, calm(action)));
    }

    FdSheet showFontNotice() {
        return new FdSheet(this, getString(R.string.ff_font_notice)).small(readNotice()).closeButton().show();
    }

    private String readNotice() {
        try (InputStream in = getAssets().open("licenses/NanumSquareRound.txt")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int count; (count = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, count);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "NanumSquareRound";
        }
    }
}
