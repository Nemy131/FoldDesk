package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.limelight.folddesk.HeldInput;
import com.limelight.folddesk.PreviousPicture;
import com.limelight.folddesk.StreamState;
import com.limelight.folddesk.StreamToolbar;
import com.limelight.folddesk.ToolLayout;
import com.limelight.folddesk.front.StatusActivity;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;

import org.junit.Test;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.Arrays;

/** 접고 펼 때, 다른 PC로 갈 때, 화면을 껐다 켤 때 이어지는 것과 이어지면 안 되는 것. */
public class GameReconnectTest extends GameTestBase {
    private static final String COVER = "w411dp-h960dp-port-420dpi", FOLD = "w750dp-h832dp-port-420dpi";

    private void tap(float x, float y) {
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_UP, x, y);
        settle();
    }

    private void tapPad() {
        ToolLayout.Box pad = toolbar.getToolLayout().pad;
        tap((pad.x + 60) * density(), (pad.y + 60) * density());
    }

    /** 창 크기만 바뀐다. 액티비티는 그대로다. */
    private void resize(String qualifiers) throws Exception {
        RuntimeEnvironment.setQualifiers(qualifiers);
        Configuration config = new Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration());
        DisplayMetrics metrics = RuntimeEnvironment.getApplication().getResources().getDisplayMetrics();
        game.getResources().updateConfiguration(config, metrics);
        View root = game.getWindow().getDecorView();
        game.onConfigurationChanged(config);
        root.dispatchConfigurationChanged(config);
        // 시험 환경의 창은 처음 크기에 머무르므로 내용의 크기를 직접 준다.
        View content = (View) frame.getParent();
        content.getLayoutParams().width = metrics.widthPixels;
        content.getLayoutParams().height = metrics.heightPixels;
        content.requestLayout();
        idle(100);
    }

    // ---- 마지막 위치 ----

    @Test
    public void trackpadTapAfterReconnectClicksTheSameSpot() throws Exception {
        open(FOLD);
        connect();
        tap(frame.getLeft() + frame.getWidth() * 0.2f, frame.getTop() + frame.getHeight() * 0.7f);
        restart();
        connect();
        tapPad();
        assertEquals("[move, down1, up1]", log());
        assertEquals(0.2f, FakeBridge.x, 0.005f);
        assertEquals(0.7f, FakeBridge.y, 0.005f);
        // 한 번 더 다시 접속해도 잊지 않는다.
        restart();
        connect();
        tapPad();
        assertEquals(0.2f, FakeBridge.x, 0.005f);
    }

    @Test
    public void withoutAnyPressTheTrackpadStillStartsInTheMiddle() throws Exception {
        open(FOLD);
        connect();
        restart();
        connect();
        tapPad();
        assertEquals(0.5f, FakeBridge.x, 0.005f);
        assertEquals(0.5f, FakeBridge.y, 0.005f);
    }

    @Test
    public void typedLineStaysAboveTheKeyboardAfterReconnect() throws Exception {
        open(COVER);
        connect();
        tap(200, frame.getHeight() * 0.9f);
        restart();
        connect();
        int keyboard = Math.round(300 * density());
        insets(0, 0, keyboard);
        float line = frame.getTop() + video.getTop() + video.getTranslationY() + video.getHeight() * 0.9f;
        assertTrue(line + " " + (frame.getHeight() - keyboard), line < frame.getHeight() - keyboard);
    }

    // ---- 다른 PC ----

    private static Intent stream(String uuid, int app) {
        return new Intent(RuntimeEnvironment.getApplication(), Game.class)
                .putExtra(Game.EXTRA_PC_UUID, uuid).putExtra("TestApp", app);
    }

    private void openFor(String uuid) {
        RuntimeEnvironment.setQualifiers(COVER);
        controller = Robolectric.buildActivity(Game.class, stream(uuid, 1)).create().start().resume().visible();
        attach();
    }

    @Test
    public void nothingFollowsToAnotherPcEvenIfTheIntentComesTwice() throws Exception {
        openFor("first-pc");
        connect();
        tap(200, 200);
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        HeldInput held = get("heldInput");
        held.text("첫 PC에 쓰던 글");
        Game old = game;
        controller.newIntent(stream("second-pc", 1));
        controller.newIntent(stream("second-pc", 1));
        // 기기에서는 setIntent()로 바꾼 인텐트로 다시 만들어진다.
        ReflectionHelpers.setField(org.robolectric.android.controller.ComponentController.class, controller, "intent",
                game.getIntent());
        settle();
        if (controller.get() == old) {
            controller.recreate();
        }
        attach();
        assertNull(get("previousPicture"));
        assertFalse(toolbar.hasActiveModifiers());
        held = get("heldInput");
        assertTrue(held.isEmpty());
        // 첫 접속으로 다룬다.
        assertNotNull("연결 중 화면", get("spinner"));
        connect();
        assertEquals("[]", log());
    }

    @Test
    public void theSamePcKeepsEverything() throws Exception {
        openFor("first-pc");
        connect();
        HeldInput held = get("heldInput");
        held.text("쓰던 글");
        Game old = game;
        controller.newIntent(stream("first-pc", 1));
        settle();
        if (controller.get() == old) {
            controller.recreate();
        }
        attach();
        assertNotNull(get("previousPicture"));
        held = get("heldInput");
        assertEquals("쓰던 글", held.peekText());
        assertNull("재접속에는 연결 중 화면이 뜨지 않는다", get("spinner"));
    }

    // ---- 이전 그림 ----

    @Test
    public void pictureKeepsTheSizeFromBeforeUnfolding() throws Exception {
        open(COVER);
        connect();
        this.<com.limelight.preferences.PreferenceConfiguration>get("prefConfig").autoResolution = true;
        float shown = video.getWidth();
        int frameWidth = frame.getWidth();
        int frameHeight = frame.getHeight();
        resize(FOLD);
        assertEquals(ToolLayout.Shape.FOLD, toolbar.getShape());
        assertTrue(frame.getWidth() + " " + video.getWidth(), video.getWidth() != (int) shown);
        call("restartStream");
        settle();
        StreamState state = get("savedState");
        assertNotNull(state.picture);
        assertEquals(shown, state.picture.getWidth() * state.pictureScale, 1f);
        assertEquals(frameWidth, state.frameWidth);
        assertEquals(frameHeight, state.frameHeight);
        assertEquals(ToolLayout.Shape.PHONE, state.shape);
    }

    @Test
    public void unfoldingAndFoldingBackUsesTheCurrentSize() throws Exception {
        open(COVER);
        connect();
        this.<com.limelight.preferences.PreferenceConfiguration>get("prefConfig").autoResolution = true;
        resize(FOLD);
        assertNotNull(get("beforeResize"));
        resize(COVER);
        assertNull(get("beforeResize"));
        toolbar.setOpen(true);
        idle(100);
        float shown = video.getWidth();
        call("restartStream");
        settle();
        StreamState state = get("savedState");
        assertEquals(shown, state.picture.getWidth() * state.pictureScale, 1f);
        assertEquals(ToolLayout.Shape.PHONE, state.shape);
    }

    @Test
    public void noteOverThePictureStaysClearOfTheCamera() throws Exception {
        open(COVER);
        connect();
        restart();
        insets(90, 150, 0);
        PreviousPicture picture = get("previousPicture");
        View label = picture.getChildAt(0);
        assertTrue(label.getTop() + " " + label.getLeft(), label.getTop() >= 150 && label.getLeft() >= 90);
    }

    // ---- 기다리는 동안의 물리 키보드와 마우스 ----

    private void waitForFrame() throws Exception {
        connect();
        restart();
        FakeCopy.result = PixelCopy.ERROR_SOURCE_NO_DATA;
        connect();
        assertNotNull(get("previousPicture"));
    }

    private void frameArrives() {
        FakeCopy.result = PixelCopy.SUCCESS;
        settle();
    }

    @Test
    public void physicalKeysKeepTheirOrder() throws Exception {
        open(COVER);
        waitForFrame();
        HeldInput held = get("heldInput");
        held.text("가");
        type(KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_B);
        held.text("나");
        assertEquals("[]", log());
        assertEquals("가a\nb나", held.peekText());
        frameArrives();
        assertEquals("[text:가, key41+0, keyUp41+0, keyd+0, keyUpd+0, key42+0, keyUp42+0, text:나]", log());
    }

    @Test
    public void shortcutsAreNotHeldAndNothingStaysDown() throws Exception {
        open(COVER);
        waitForFrame();
        int ctrl = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
        press(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, ctrl);
        press(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_S, ctrl);
        press(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_S, ctrl);
        type(KeyEvent.KEYCODE_DPAD_LEFT);
        // 누른 채로 첫 장면이 온다. 보내지 않은 누름의 뗌은 보내지 않는다.
        press(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F5, ctrl);
        assertEquals("[]", log());
        frameArrives();
        press(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F5, ctrl);
        press(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, 0);
        assertEquals("[]", log());
        type(KeyEvent.KEYCODE_A);
        assertEquals("[key41+0, keyUp41+0]", log());
    }

    private void mouse(int action, int source, int buttons) {
        MotionEvent event = event(action, 0, source, buttons, MotionEvent.TOOL_TYPE_MOUSE, new int[]{0}, 5, 5);
        game.onGenericMotion(video, event);
        event.recycle();
    }

    private void grab() throws Exception {
        java.lang.reflect.Method grab = Game.class.getDeclaredMethod("setInputGrabState", boolean.class);
        grab.setAccessible(true);
        grab.invoke(game, true);
    }

    @Test
    public void capturedMouseDoesNotClickWhatIsNotVisible() throws Exception {
        open(COVER);
        waitForFrame();
        grab();
        int source = InputDevice.SOURCE_MOUSE_RELATIVE;
        mouse(MotionEvent.ACTION_MOVE, source, 0);
        mouse(MotionEvent.ACTION_BUTTON_PRESS, source, MotionEvent.BUTTON_PRIMARY);
        mouse(MotionEvent.ACTION_SCROLL, source, MotionEvent.BUTTON_PRIMARY);
        assertEquals("[]", log());
        frameArrives();
        mouse(MotionEvent.ACTION_BUTTON_RELEASE, source, 0);
        assertEquals("[]", FakeBridge.log.stream().filter(s -> !s.equals("delta")).toList().toString());
        FakeBridge.log.clear();
        mouse(MotionEvent.ACTION_BUTTON_PRESS, source, MotionEvent.BUTTON_PRIMARY);
        mouse(MotionEvent.ACTION_BUTTON_RELEASE, source, 0);
        assertEquals("[down1, up1]", FakeBridge.log.stream().filter(s -> !s.equals("delta")).toList().toString());
    }

    @Test
    public void mouseCountsAsInputButHoverDoesNot() throws Exception {
        open(COVER);
        connect();
        grab();
        set(game, "lastInputTime", 1L);
        mouse(MotionEvent.ACTION_HOVER_MOVE, InputDevice.SOURCE_MOUSE, 0);
        assertEquals(1L, (long) get("lastInputTime"));
        mouse(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_MOUSE_RELATIVE, MotionEvent.BUTTON_PRIMARY);
        assertEquals(SystemClock.uptimeMillis(), (long) get("lastInputTime"));
        set(game, "lastInputTime", 1L);
        mouse(MotionEvent.ACTION_SCROLL, InputDevice.SOURCE_MOUSE, 0);
        assertEquals(SystemClock.uptimeMillis(), (long) get("lastInputTime"));
    }

    // ---- 첫 장면이 오지 않음 ----

    private Intent failure() {
        return Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
    }

    private static String handedOver() {
        return ReflectionHelpers.getStaticField(StatusActivity.class, "handedOver");
    }

    @Test
    public void heldTextIsNotSentWithoutAFirstFrame() throws Exception {
        open(COVER);
        waitForFrame();
        HeldInput held = get("heldInput");
        held.text("못 보낸 글");
        idle(12000);
        assertEquals("[]", log());
        Intent failure = failure();
        assertNotNull(failure);
        assertEquals(StatusActivity.class.getName(), failure.getComponent().getClassName());
        assertEquals("DROPPED", failure.getStringExtra("Kind"));
        assertEquals(java.util.List.of(game.getString(com.limelight.R.string.ff_known_no_first_frame)), failure.getStringArrayListExtra("Known"));
        assertEquals("못 보낸 글", handedOver());
        assertTrue(game.isFinishing());
        assertNull("한 번만 연다", failure());
    }

    @Test
    public void slowConnectionStillGetsTimeForItsFirstFrame() throws Exception {
        open(COVER);
        connect();
        restart();
        FakeCopy.result = PixelCopy.ERROR_SOURCE_NO_DATA;
        // 접속 단계만 30초. 끊는 판정은 접속 단계가 스스로 한다.
        idle(30000);
        assertNull(failure());
        HeldInput held = get("heldInput");
        held.text("글");
        connect();
        idle(2000);
        assertNull(failure());
        frameArrives();
        assertEquals("[text:글]", log());
        idle(20000);
        assertNull(failure());
    }

    @Test
    public void withoutAPictureTextStillWaitsForTheFirstFrame() throws Exception {
        open(COVER);
        connect();
        FakeCopy.result = PixelCopy.ERROR_UNKNOWN;
        restart();
        assertNull(get("previousPicture"));
        FakeCopy.result = PixelCopy.ERROR_SOURCE_NO_DATA;
        connect();
        type(KeyEvent.KEYCODE_A);
        tap(300, 300);
        assertEquals("[]", log());
        frameArrives();
        assertEquals("[key41+0, keyUp41+0]", log());
    }

    // ---- 밀도 ----

    @Test
    public void gestureDistancesFollowTheDensity() throws Exception {
        open("w411dp-h960dp-port-420dpi");
        connect();
        // 420dpi에서 8dp는 21px, 160dpi에서는 8px이다.
        resize("w1080dp-h2520dp-port-160dpi");
        settle();
        FakeBridge.log.clear();
        touch(MotionEvent.ACTION_DOWN, 300, 300);
        idle(100);
        touch(MotionEvent.ACTION_MOVE, 314, 300);
        assertEquals("[move, down1, move]", log());
        touch(MotionEvent.ACTION_UP, 314, 300);
    }

    // ---- 화면을 끄고 자리를 비움 ----

    private void awayFor(long ms) throws Exception {
        Game old = game;
        controller.pause().stop();
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(ms));
        controller.restart().start().resume();
        settle();
        if (controller.get() == old) {
            controller.recreate();
        }
        attach();
        connect();
        settle();
    }

    @Test
    public void oldTextIsShownInsteadOfSent() throws Exception {
        open(COVER);
        connect();
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        HeldInput held = get("heldInput");
        held.text("오래된 글");
        FakeBridge.log.clear();
        awayFor(61000);
        assertEquals("[]", log());
        assertFalse(toolbar.hasActiveModifiers());
        assertNotNull("보내지 못한 글을 보여 준다", findText(toolbar, "오래된 글"));

        // 고르지 않고 닫으면 다음 접속 때 다시 묻는다.
        assertTrue(toolbar.goBack());
        assertEquals("오래된 글", call("getUnsentText"));
        restart();
        connect();
        assertNotNull(findText(toolbar, "오래된 글"));
        settle();
        findText(toolbar, game.getString(R.string.fd_st_unsent_send)).performClick();
        assertEquals("[text:오래된 글]", log());
        assertNull(call("getUnsentText"));
    }

    @Test
    public void shortBreaksCarryOn() throws Exception {
        open(COVER);
        connect();
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        HeldInput held = get("heldInput");
        held.text("방금 쓴 글");
        controller.pause().stop();
        Game old = game;
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(20000));
        controller.restart().start().resume();
        settle();
        if (controller.get() == old) {
            controller.recreate();
        }
        attach();
        FakeBridge.log.clear();
        connectWithoutFrame();
        settle();
        assertEquals("[text:방금 쓴 글, keya2+0]", log());
    }

    static View findText(ViewGroup parent, String text) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof TextView && text.contentEquals(((TextView) child).getText())) {
                return child;
            }
            View found = child instanceof ViewGroup ? findText((ViewGroup) child, text) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
