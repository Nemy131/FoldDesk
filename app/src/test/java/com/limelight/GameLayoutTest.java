package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.os.Binder;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.folddesk.HeldInput;
import com.limelight.folddesk.PreviousPicture;
import com.limelight.folddesk.StreamState;
import com.limelight.folddesk.StreamToolbar;
import com.limelight.folddesk.ToolLayout;
import com.limelight.folddesk.ViewportTransform;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 원격 화면이 도구 배치에 맞춰 영상을 놓고, 누른 자리를 PC 좌표로 맞게 보내는지 본다.
 * 접속 정보 없이 열어 화면만 만든 뒤, 보낸 것을 기록하는 가짜 네이티브 층을 붙인다.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, shadows = GameLayoutTest.FakeBridge.class,
        instrumentedPackages = "com.limelight.nvstream.jni")
public class GameLayoutTest {
    @Implements(MoonBridge.class)
    public static class FakeBridge {
        static final List<String> log = new ArrayList<>();
        static float x, y;

        @Implementation
        protected static void __staticInitializer__() { }

        @Implementation
        protected static void sendMousePosition(short px, short py, short w, short h) {
            x = (float) px / w;
            y = (float) py / h;
            log.add("move");
        }

        @Implementation
        protected static void sendMouseButton(byte event, byte button) {
            log.add((event == 0x07 ? "down" : "up") + button);
        }

        @Implementation
        protected static void sendUtf8Text(String text) {
            log.add("text:" + text);
        }

        @Implementation
        protected static void sendKeyboardInput(short key, byte direction, byte modifier, byte flags) {
            log.add((direction == 0x03 ? "key" : "keyUp") + Integer.toHexString(key & 0xFF) + "+" + modifier);
        }
    }

    private ActivityController<Game> controller;
    private Game game;
    private StreamToolbar toolbar;
    private ViewGroup frame;
    private View video;

    @Before
    public void setUp() {
        FakeBridge.log.clear();
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = Game.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @SuppressWarnings("unchecked")
    private <T> T get(String name) throws Exception {
        Field field = Game.class.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(game);
    }

    private void call(String name) throws Exception {
        Method method = Game.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(game);
    }

    private static <T> T bare(Class<T> type) throws Exception {
        Field field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        return type.cast(unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, type));
    }

    private void open(String qualifiers) {
        RuntimeEnvironment.setQualifiers(qualifiers);
        controller = Robolectric.buildActivity(Game.class).create().start().resume().visible();
        attach();
    }

    private void attach() {
        game = controller.get();
        settle();
        // 접속 정보가 없어 스스로 끝낸 화면을 계속 쓴다.
        ReflectionHelpers.setField(android.app.Activity.class, game, "mFinished", false);
        frame = game.findViewById(R.id.streamFrame);
        video = game.findViewById(R.id.surfaceView);
        toolbar = null;
        ViewGroup root = (ViewGroup) frame.getParent();
        for (int i = 0; i < root.getChildCount(); i++) {
            if (root.getChildAt(i) instanceof StreamToolbar) {
                toolbar = (StreamToolbar) root.getChildAt(i);
            }
        }
        assertNotNull(toolbar);
    }

    private void connect() throws Exception {
        PreferenceConfiguration config = get("prefConfig");
        config.autoResolution = false;
        set(game, "conn", new NvConnection(RuntimeEnvironment.getApplication(),
                new ComputerDetails.AddressTuple("127.0.0.1", 1), 0, "test",
                new StreamConfiguration.Builder().build(), null, null));
        set(game, "connected", true);
        call("onStreamConnected");
        settle();
    }

    private static void settle() {
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
    }

    private void assertFrameMatches() {
        settle();
        ToolLayout.Box view = toolbar.getToolLayout().view;
        float d = game.getResources().getDisplayMetrics().density;
        assertEquals(view.x * d, frame.getLeft(), 1f);
        assertEquals(view.y * d, frame.getTop(), 1f);
        assertEquals(view.w * d, frame.getWidth(), 1.5f);
        assertEquals(view.h * d, frame.getHeight(), 1.5f);
        assertTrue(video.getWidth() > 0 && video.getWidth() <= frame.getWidth());
    }

    private void touch(int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        ((ViewGroup) frame.getParent()).dispatchTouchEvent(event);
        event.recycle();
    }

    /** 창 좌표를 눌러 PC에 간 자리(0~1)가 fx, fy인지 본다. */
    private void assertTap(float x, float y, float fx, float fy) {
        FakeBridge.log.clear();
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_UP, x, y);
        settle();
        assertEquals("[move, down1, up1]", FakeBridge.log.toString());
        assertEquals(fx, FakeBridge.x, 0.004f);
        assertEquals(fy, FakeBridge.y, 0.004f);
    }

    private void assertCorners() throws Exception {
        ViewportTransform viewport = get("viewport");
        float left = frame.getLeft() + viewport.toScreenX(0);
        float top = frame.getTop() + viewport.toScreenY(0);
        float w = viewport.getContentWidth();
        float h = viewport.getContentHeight();
        assertTap(left + 1, top + 1, 0f, 0f);
        assertTap(left + w - 2, top + 1, 1f, 0f);
        assertTap(left + 1, top + h - 2, 0f, 1f);
        assertTap(left + w - 2, top + h - 2, 1f, 1f);
        assertTap(left + w / 2, top + h / 3, 0.5f, 1 / 3f);
    }

    @Test
    public void tapsLandWhereTheVideoIs() throws Exception {
        open("w411dp-h960dp-port-420dpi");
        connect();
        assertFrameMatches();
        int full = frame.getWidth();
        assertCorners();
        toolbar.setOpen(true);
        assertFrameMatches();
        assertTrue(frame.getWidth() < full);
        assertCorners();

        ViewportTransform viewport = get("viewport");
        viewport.zoomBy(4f, 100, 200);
        call("applyViewportTransform");
        float px = frame.getLeft() + 333;
        float py = frame.getTop() + 444;
        assertTap(px, py, viewport.toContentX(333) / viewport.getContentWidth(),
                viewport.toContentY(444) / viewport.getContentHeight());
        // 확대한 채 도구를 닫아도 누른 곳이 맞는다.
        toolbar.setOpen(false);
        assertFrameMatches();
        assertEquals(full, frame.getWidth());
        assertEquals(4f, viewport.getScale(), 0.01f);
        assertTap(px, py, viewport.toContentX(333) / viewport.getContentWidth(),
                viewport.toContentY(444) / viewport.getContentHeight());
    }

    @Test
    public void unfoldedVideoStaysOnTop() throws Exception {
        open("w750dp-h832dp-port-420dpi");
        connect();
        assertFrameMatches();
        assertEquals(16f / 9f, (float) frame.getWidth() / frame.getHeight(), 0.01f);
        assertCorners();

        // 트랙패드 탭은 마지막으로 누른 곳을 다시 누른다.
        float x = FakeBridge.x;
        FakeBridge.log.clear();
        float d = game.getResources().getDisplayMetrics().density;
        ToolLayout.Box pad = toolbar.getToolLayout().pad;
        touch(MotionEvent.ACTION_DOWN, (pad.x + 60) * d, (pad.y + 60) * d);
        touch(MotionEvent.ACTION_UP, (pad.x + 60) * d, (pad.y + 60) * d);
        settle();
        assertEquals("[move, down1, up1]", FakeBridge.log.toString());
        assertEquals(x, FakeBridge.x, 0.001f);
    }

    private static KeyEvent back(int action) {
        return new KeyEvent(0, 0, action, KeyEvent.KEYCODE_BACK, 0, 0, -1, 0, KeyEvent.FLAG_VIRTUAL_HARD_KEY);
    }

    @Test
    public void backClosesToolsBeforeAskingToDisconnect() throws Exception {
        open("w411dp-h960dp-port-420dpi");
        connect();
        toolbar.setOpen(true);
        assertTrue(game.handleKeyDown(back(KeyEvent.ACTION_DOWN)));
        assertTrue(toolbar.isOpen());
        assertTrue(game.handleKeyUp(back(KeyEvent.ACTION_UP)));
        assertFalse(toolbar.isOpen());
        assertFalse(game.handleKeyDown(back(KeyEvent.ACTION_DOWN)));
        assertFalse(game.handleKeyUp(back(KeyEvent.ACTION_UP)));

        game.onBackPressed();
        assertTrue(toolbar.canGoBack());
        assertFalse(game.isFinishing());
        game.onBackPressed();
        assertFalse(toolbar.canGoBack());
        assertFalse(game.isFinishing());
    }

    @Test
    public void refitCarriesStateToTheNextActivity() throws Exception {
        open("w411dp-h960dp-port-420dpi");
        connect();
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
                new ComponentName("test", "test"), new Binder());
        set(game, "decoderRenderer", bare(MediaCodecDecoderRenderer.class));
        set(game, "controllerHandler", new ControllerHandler(game, get("conn"), game, get("prefConfig")));
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        ViewportTransform viewport = get("viewport");
        viewport.zoomBy(2f, 200, 300);
        float center = viewport.toContentX(frame.getWidth() / 2f) / viewport.getContentWidth();
        HeldInput held = get("heldInput");
        held.text("쓰던 글");

        set(game, "restarting", true);
        call("finishRestart");
        StreamState state = (StreamState) game.onRetainNonConfigurationInstance();
        assertNotNull(state);
        state.picture = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);
        state.pictureScale = 5f;
        Game old = game;
        settle();
        attach();
        if (game == old) {
            controller.recreate();
            attach();
        }
        assertNotSame(old, game);

        assertTrue(toolbar.isActive(StreamToolbar.Modifier.CTRL));
        PreviousPicture picture = get("previousPicture");
        assertNotNull(picture);
        viewport = get("viewport");
        assertEquals(2f, viewport.getScale(), 0.01f);
        assertEquals(center, viewport.toContentX(frame.getWidth() / 2f) / viewport.getContentWidth(), 0.01f);

        // 새 장면이 올 때까지는 누름도 글도 보내지 않는다.
        FakeBridge.log.clear();
        connectWithoutFrame();
        touch(MotionEvent.ACTION_DOWN, 300, 300);
        touch(MotionEvent.ACTION_UP, 300, 300);
        assertEquals("[]", FakeBridge.log.toString());
        call("removePreviousPicture");
        assertNull(get("previousPicture"));
        assertEquals("[text:쓰던 글, keya2+0]", FakeBridge.log.toString());
    }

    private void connectWithoutFrame() throws Exception {
        set(game, "conn", new NvConnection(RuntimeEnvironment.getApplication(),
                new ComputerDetails.AddressTuple("127.0.0.1", 1), 0, "test",
                new StreamConfiguration.Builder().build(), null, null));
        set(game, "connected", true);
    }
}
