package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.inputmethod.InputMethodManager;

import com.limelight.folddesk.ToolLayout;
import com.limelight.folddesk.ViewportTransform;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Before;
import org.junit.Test;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowSurface;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

/** 무언가를 하던 중에 창이 바뀐다: 확대하고 입력하던 중, 누르고 있던 중. */
@Config(shadows = {GameWindowChangeTest.FakeActivity.class, GameWindowChangeTest.FakeSurface.class})
public class GameWindowChangeTest extends GameTestBase {
    private static final String COVER = "w411dp-h960dp-port-420dpi", FOLD = "w750dp-h832dp-port-420dpi";
    private static final int DOWN = MotionEvent.ACTION_DOWN, UP = MotionEvent.ACTION_UP, MOVE = MotionEvent.ACTION_MOVE,
            CANCEL = MotionEvent.ACTION_CANCEL;

    @Implements(Activity.class)
    public static class FakeActivity extends ShadowActivity {
        static PictureInPictureParams pip;
        /** 무언가가 창을 덮고 있다. 시험 환경은 새 액티비티에 늘 초점을 준다. */
        static boolean covered;

        @Implementation
        protected boolean hasWindowFocus() {
            return !covered && Shadow.<Boolean, Activity>directlyOn(realActivity, Activity.class, "hasWindowFocus");
        }

        @Implementation
        protected void setPictureInPictureParams(PictureInPictureParams params) {
            pip = params;
        }
    }

    @Implements(Surface.class)
    public static class FakeSurface extends ShadowSurface {
        static final List<Float> rates = new ArrayList<>();

        @Implementation
        protected void setFrameRate(float rate, int compatibility, int strategy) {
            rates.add(rate);
        }
    }

    @Before
    public void forget() {
        FakeActivity.pip = null;
        FakeActivity.covered = false;
        FakeSurface.rates.clear();
    }

    private void start(String window) throws Exception {
        open(window);
        connect();
        controller.windowFocusChanged(true);
        settle();
    }

    private int px(float dp) {
        return Math.round(dp * density());
    }

    // ---- 확대하고 입력하던 중 ----

    /** 누른 줄이 화면에서 가려지지 않은 곳에 있는가. */
    private void assertLineVisible(String name, float line) {
        ToolLayout layout = toolbar.getToolLayout();
        assertTrue(name, layout.keyboardShown);
        float y = video.getTop() + video.getTranslationY() + line * video.getHeight() * video.getScaleY();
        float end = (layout.view.h - layout.bottomInset) * density();
        assertTrue(name + ": 0 < " + y + " < " + end, y > 0 && y < end);
    }

    private void typeZoomedAndChange(String from, int fromKeyboard, String to, int toKeyboard, float offset)
            throws Exception {
        typeZoomedAndChange(from, fromKeyboard, to, toKeyboard, offset, true);
        typeZoomedAndChange(from, fromKeyboard, to, toKeyboard, offset, false);
    }

    /** offset은 누른 줄이 보이는 곳의 가운데에서 벗어난 만큼(영상 높이의 비율). */
    private void typeZoomedAndChange(String from, int fromKeyboard, String to, int toKeyboard, float offset,
                                     boolean insetsFirst) throws Exception {
        String name = from + " -> " + to + ", " + offset + (insetsFirst ? ", 키보드 먼저" : ", 창 먼저");
        start(from);
        ViewportTransform viewport = get("viewport");
        float line = 0.3f, x = frame.getLeft() + video.getWidth() / 2f, y = frame.getTop() + video.getTop() + video.getHeight() * line;
        touch(DOWN, x, y);
        touch(UP, x, y);
        settle();
        assertEquals(line, FakeBridge.y, 0.005f);
        keyboard(px(fromKeyboard));
        settle();
        // 키보드를 띄운 채 확대해 읽고 있다.
        viewport.restore(6f, 0.5f, line - offset);
        call("applyViewportTransform");
        assertLineVisible(name + ", 바뀌기 전", line);

        if (insetsFirst) {
            keyboard(px(toKeyboard));
            resize(to);
        }
        else {
            resize(to);
            keyboard(px(toKeyboard));
        }
        settle();
        assertEquals(name, 6f, video.getScaleX(), 0.001f);
        assertLineVisible(name, line);
    }

    @Test
    public void zoomedTypingLineIsStillThereAfterUnfolding() throws Exception {
        for (float offset : new float[]{0f, 0.15f, -0.15f}) {
            typeZoomedAndChange(COVER, 300, FOLD, 316, offset);
        }
    }

    @Test
    public void zoomedTypingLineIsStillThereAfterFolding() throws Exception {
        for (float offset : new float[]{0f, 0.05f, -0.05f}) {
            typeZoomedAndChange(FOLD, 316, COVER, 300, offset);
        }
    }

    /** 펼친 화면에서는 키보드가 떠도 영상 틀과 가림이 그대로다. */
    @Test
    public void typingLineIsShownAgainWhenTheKeyboardReturns() throws Exception {
        for (float zoom : new float[]{3f, 6f}) {
            for (boolean closedFirst : new boolean[]{true, false}) {
                start(COVER);
                float offset = 0.5f / zoom;
                float line = 0.3f;
                float y = video.getTop() + video.getHeight() * line;
                touch(DOWN, video.getWidth() / 2f, y);
                touch(UP, video.getWidth() / 2f, y);
                settle();
                keyboard(px(300));
                settle();
                ViewportTransform viewport = get("viewport");
                viewport.restore(zoom, 0.5f, line - offset);
                call("applyViewportTransform");
                assertLineVisible(zoom + "배, 바뀌기 전", line);
                if (closedFirst) {
                    keyboard(0);
                    resize(FOLD);
                }
                else {
                    resize(FOLD);
                    keyboard(0);
                }
                settle();
                keyboard(px(316));
                settle();
                assertLineVisible(zoom + "배, " + (closedFirst ? "키보드 먼저" : "창 먼저"), line);
            }
        }
    }

    @Test
    public void movingTheToolsKeepsWhatTheUserLooksAt() throws Exception {
        start(COVER);
        float x = video.getWidth() / 2f, y = video.getTop() + video.getHeight() * 0.2f;
        touch(DOWN, x, y);
        touch(UP, x, y);
        settle();
        keyboard(px(300));
        settle();
        ViewportTransform viewport = get("viewport");
        viewport.restore(6f, 0.5f, 0.7f);
        call("applyViewportTransform");
        float seen = viewport.toContentY(300) / viewport.getContentHeight();
        int top = video.getTop();
        float[] handle = center(ToolLayout.Key.HANDLE);
        touch(DOWN, handle[0], handle[1]);
        for (int i = 1; i <= 10; i++) {
            touch(MOVE, handle[0], handle[1] - i * px(20));
        }
        touch(UP, handle[0], handle[1] - px(200));
        settle();
        assertTrue("영상을 놓는 자리는 띠를 피해 바뀌었다", top != video.getTop());
        assertEquals(seen, viewport.toContentY(300) / viewport.getContentHeight(), 0.002f);
    }

    // ---- 키보드 ----

    private boolean keyboardAsked() {
        return Shadows.shadowOf(game.getSystemService(InputMethodManager.class)).isSoftInputVisible();
    }

    /** 키보드가 떠 있는 접은 화면. 키보드를 띄우라는 요청은 아직 없었던 것으로 한다. */
    private void typing() throws Exception {
        start(COVER);
        game.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(video.getWindowToken(), 0);
        keyboard(px(300));
        settle();
        assertFalse(keyboardAsked());
    }

    @Test
    public void keyboardComesBackIfItClosedBeforeTheNewLayout() throws Exception {
        typing();
        keyboard(0);
        idle(300);
        assertFalse(keyboardAsked());
        resize(FOLD);
        settle();
        assertTrue(keyboardAsked());
    }

    @Test
    public void keyboardComesBackIfItClosedAfterTheNewLayout() throws Exception {
        for (int late : new int[]{0, 300, 1200}) {
            typing();
            resize(FOLD);
            idle(late);
            keyboard(0);
            settle();
            assertTrue(late + "ms", keyboardAsked());
        }
    }

    @Test
    public void keyboardStaysClosedIfTheUserClosedIt() throws Exception {
        // 앱의 키보드 단추
        typing();
        game.toggleKeyboard();
        keyboard(px(300)); // 닫히는 도중에 한 번 더 온 옛 상태
        keyboard(0);
        resize(FOLD);
        settle();
        assertFalse("단추", keyboardAsked());

        // 뒤로. 키보드가 먼저 받는다.
        typing();
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            long now = SystemClock.uptimeMillis();
            KeyEvent back = new KeyEvent(now, now, action, KeyEvent.KEYCODE_BACK, 0, 0, -1, 0, KeyEvent.FLAG_VIRTUAL_HARD_KEY);
            assertFalse(video.onKeyPreIme(KeyEvent.KEYCODE_BACK, back));
        }
        keyboard(0);
        resize(FOLD);
        settle();
        assertFalse("뒤로", keyboardAsked());

        // 창이 바뀐 직후에 닫았다.
        typing();
        resize(FOLD);
        game.toggleKeyboard();
        keyboard(0);
        settle();
        assertFalse("바뀐 직후", keyboardAsked());

        // 키보드 자신의 닫기 단추. 앱은 알 수 없지만 창이 바뀌기 한참 전이다.
        typing();
        keyboard(0);
        idle(5000);
        resize(FOLD);
        settle();
        assertFalse("한참 전", keyboardAsked());
    }

    /** 펼친 직후 다른 앱으로 간다. 창은 그대로 보이거나(나눈 화면) 가려진다. */
    @Test
    public void keyboardDoesNotOpenLongAfterLeaving() throws Exception {
        for (boolean hidden : new boolean[]{false, true}) {
            for (int away : new int[]{3000, 60000}) {
                String name = (hidden ? "가려짐 " : "보임 ") + away;
                typing();
                resize(FOLD);
                controller.windowFocusChanged(false);
                keyboard(0);
                if (hidden) {
                    controller.pause().stop();
                }
                idle(away);
                assertFalse(name, keyboardAsked());
                if (hidden) {
                    returnToTheScreen();
                    connect();
                }
                controller.windowFocusChanged(true);
                settle();
                assertEquals(name, away < 10000, keyboardAsked());
            }
        }
    }

    private void returnToTheScreen() throws Exception {
        Game old = game;
        controller.restart().start().resume();
        settle();
        if (controller.get() == old) {
            controller.recreate();
        }
        attach();
        controller.windowFocusChanged(false);
    }

    /** 기다린 시간은 자리를 비운 시간이 아니다. */
    @Test
    public void keyboardStillOpensAfterASlowReconnect() throws Exception {
        typing();
        resize(FOLD);
        controller.windowFocusChanged(false);
        keyboard(0);
        controller.pause().stop();
        idle(2000);
        FakeActivity.covered = true;
        returnToTheScreen();
        idle(40000);
        assertFalse(keyboardAsked());
        connect();
        FakeActivity.covered = false;
        controller.windowFocusChanged(true);
        settle();
        assertTrue(keyboardAsked());

        // 접속을 기다리다 나갔으면 그때부터 잰다.
        for (int away : new int[]{3000, 60000}) {
            typing();
            resize(FOLD);
            controller.windowFocusChanged(false);
            keyboard(0);
            controller.pause().stop();
            FakeActivity.covered = true;
            returnToTheScreen();
            idle(40000);
            controller.pause().stop();
            idle(away);
            returnToTheScreen();
            connect();
            FakeActivity.covered = false;
            controller.windowFocusChanged(true);
            settle();
            assertEquals("기다리다 나감 " + away, away < 10000, keyboardAsked());
        }
    }

    // ---- 누르고 있던 중 ----

    private void nothingIsHeld(String name) {
        assertTrue(name + log(), count("down1") > 0);
        assertEquals(name + log(), count("down1"), count("up1"));
    }

    @Test
    public void dragOnTheVideoIsReleased() throws Exception {
        for (int end : new int[]{CANCEL, UP}) {
            start(COVER);
            float y = video.getTop() + 200;
            touch(DOWN, 300, y);
            idle(100);
            touch(MOVE, 400, y);
            touch(MOVE, 500, y);
            assertEquals(log(), 1, count("down1"));
            assertEquals(log(), 0, count("up1"));
            resize(FOLD);
            touch(end, 500, y);
            settle();
            nothingIsHeld("끌기 ");
        }
    }

    @Test
    public void mouseButtonIsReleasedInTheNewWindow() throws Exception {
        start(FOLD);
        grab();
        FakeBridge.log.clear();
        mouse(DOWN, MotionEvent.BUTTON_PRIMARY, 500, 300);
        mouse(MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.BUTTON_PRIMARY, 500, 300);
        assertEquals(log(), 1, count("down1"));
        resize(COVER);
        settle();
        // 같은 자리가 이제는 영상 밖이다.
        assertTrue(300 < video.getTop() - 24 * density());
        mouse(MotionEvent.ACTION_BUTTON_RELEASE, 0, 500, 300);
        mouse(UP, 0, 500, 300);
        nothingIsHeld("마우스 ");
    }

    @Test
    public void clickButtonAndTrackpadAreReleasedWhenTheyDisappear() throws Exception {
        start(FOLD);
        float[] left = center(ToolLayout.Key.LEFT_CLICK);
        touch(DOWN, left[0], left[1]);
        assertEquals("[down1]", log());
        resize(COVER);
        settle();
        nothingIsHeld("클릭 단추 ");

        start(FOLD);
        ToolLayout.Box pad = toolbar.getToolLayout().pad;
        float x = (pad.x + 100) * density(), y = (pad.y + 100) * density();
        touch(DOWN, x, y);
        touch(UP, x, y);
        idle(100);
        touch(DOWN, x, y);
        idle(100);
        touch(MOVE, x + 100, y);
        assertTrue(log(), count("down1") > count("up1"));
        resize(COVER);
        settle();
        nothingIsHeld("트랙패드 ");
    }

    // ---- 시스템에 알려 주는 것 ----

    @Test
    public void pictureInPictureStartsFromTheNewPlace() throws Exception {
        start(COVER);
        this.<PreferenceConfiguration>get("prefConfig").enablePip = true;
        for (String window : new String[]{FOLD, COVER}) {
            FakeActivity.pip = null;
            resize(window);
            settle();
            assertTrue(window, FakeActivity.pip != null);
            Rect video = new Rect(frame.getLeft() + this.video.getLeft(), frame.getTop() + this.video.getTop(),
                    frame.getLeft() + this.video.getRight(), frame.getTop() + this.video.getBottom());
            assertEquals(window, video, ReflectionHelpers.callInstanceMethod(FakeActivity.pip, "getSourceRectHint"));
            assertTrue(window, ReflectionHelpers.<Boolean>callInstanceMethod(FakeActivity.pip, "isAutoEnterEnabled"));
        }
    }

    @Test
    public void displayModeAndFrameRateAreChosenAgain() throws Exception {
        start(COVER);
        // 다른 화면에는 없는 표시 모드를 쓰고 있었다.
        game.getWindow().getAttributes().preferredDisplayModeId = 99;
        FakeSurface.rates.clear();
        resize(FOLD);
        settle();
        assertEquals(0, game.getWindow().getAttributes().preferredDisplayModeId);
        assertFalse(FakeSurface.rates.isEmpty());
        assertEquals(this.<PreferenceConfiguration>get("prefConfig").fps, FakeSurface.rates.get(0), 0.5f);
    }
}
