package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.Handler;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.folddesk.StreamToolbar;
import com.limelight.folddesk.ToolLayout;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.utils.UiHelper;

import org.junit.Before;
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
import org.robolectric.shadows.ShadowSurfaceView;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 접속 정보 없이 원격 화면을 열고, 보낸 것을 기록하는 가짜 네이티브 층을 붙이는 도우미.
 * 터치는 실제로 오는 길인 {@link Game#dispatchTouchEvent}로 넣는다.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class,
        instrumentedPackages = {"com.limelight.nvstream", "com.limelight.utils.UiHelper"},
        shadows = {GameTestBase.FakeBridge.class, GameTestBase.FakeCopy.class, GameTestBase.FakeSurfaceView.class,
                GameTestBase.FakeUi.class})
public abstract class GameTestBase {
    @Implements(MoonBridge.class)
    public static class FakeBridge {
        static final List<String> log = new ArrayList<>();
        static float x, y;
        /** 펜 이벤트를 모르는 PC면 LI_ERR_UNSUPPORTED. 그때는 마우스로 보낸다. */
        static int penResult;

        @Implementation
        protected static void __staticInitializer__() { }

        @Implementation
        protected static void sendMousePosition(short px, short py, short w, short h) {
            x = (float) px / w;
            y = (float) py / h;
            log.add("move");
        }

        @Implementation
        protected static void sendMouseMove(short dx, short dy) {
            log.add("delta");
        }

        @Implementation
        protected static void sendMouseButton(byte event, byte button) {
            log.add((event == 0x07 ? "down" : "up") + button);
        }

        @Implementation
        protected static void sendMouseHighResScroll(short amount) {
            log.add("wheel");
        }

        @Implementation
        protected static int sendPenEvent(byte type, byte tool, byte buttons, float x, float y, float pressure,
                                          float major, float minor, short rotation, byte tilt) {
            log.add("pen" + type);
            return penResult;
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

    /** 영상에 장면이 있는지를 시험이 정한다. */
    @Implements(PixelCopy.class)
    public static class FakeCopy {
        static int result;

        @Implementation
        protected static void request(SurfaceView view, Bitmap dest, PixelCopy.OnPixelCopyFinishedListener listener,
                                      Handler handler) {
            int now = result;
            handler.post(() -> listener.onPixelCopyFinished(now));
        }
    }

    @Implements(SurfaceView.class)
    public static class FakeSurfaceView extends ShadowSurfaceView {
        static final List<SurfaceHolder.Callback> callbacks = new ArrayList<>();
        static SurfaceHolder holder;

        @Implementation
        protected SurfaceHolder getHolder() {
            if (holder == null) {
                Surface surface = new Surface(new SurfaceTexture(0));
                holder = (SurfaceHolder) Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{SurfaceHolder.class}, (proxy, method, args) -> {
                            if (method.getName().equals("addCallback")) {
                                callbacks.add((SurfaceHolder.Callback) args[0]);
                            }
                            return method.getName().equals("getSurface") ? surface : null;
                        });
            }
            return holder;
        }
    }

    /** 시험 환경의 액티비티는 자기 디스플레이를 모른다. */
    @Implements(UiHelper.class)
    public static class FakeUi {
        @Implementation
        protected static Display getDisplay(Context context) {
            return context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        }
    }

    ActivityController<Game> controller;
    Game game;
    StreamToolbar toolbar;
    ViewGroup frame;
    View video;

    @Before
    public void resetFakes() {
        FakeBridge.log.clear();
        FakeBridge.penResult = 0;
        FakeCopy.result = PixelCopy.SUCCESS;
        FakeSurfaceView.callbacks.clear();
        FakeSurfaceView.holder = null;
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
                new ComponentName("test", "test"), new Binder());
    }

    static void set(Object target, String name, Object value) throws Exception {
        Field field = Game.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @SuppressWarnings("unchecked")
    <T> T get(String name) throws Exception {
        Field field = Game.class.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(game);
    }

    Object call(String name) throws Exception {
        Method method = Game.class.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(game);
    }

    static <T> T bare(Class<T> type) throws Exception {
        Field field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        return type.cast(unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, type));
    }

    void open(String qualifiers) {
        RuntimeEnvironment.setQualifiers(qualifiers);
        controller = Robolectric.buildActivity(Game.class).create().start().resume().visible();
        attach();
    }

    void attach() {
        game = controller.get();
        settle();
        // 접속 정보가 없어 스스로 끝낸 화면을 계속 쓴다.
        ReflectionHelpers.setField(Activity.class, game, "mFinished", false);
        findViews();
    }

    void findViews() {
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

    void connect() throws Exception {
        connectWithoutFrame();
        settle();
        FakeBridge.log.clear();
    }

    /** 연결만 된 상태. 이어받은 것이 있으면 첫 장면은 {@link FakeCopy#result}에 따라 온다. */
    void connectWithoutFrame() throws Exception {
        PreferenceConfiguration config = get("prefConfig");
        set(game, "conn", new NvConnection(RuntimeEnvironment.getApplication(),
                new ComputerDetails.AddressTuple("127.0.0.1", 1), 0, "test",
                new StreamConfiguration.Builder().build(), null, null));
        set(game, "decoderRenderer", bare(MediaCodecDecoderRenderer.class));
        if (FakeCopy.result == PixelCopy.SUCCESS) {
            frameRendered();
        }
        set(game, "controllerHandler", new ControllerHandler(game, get("conn"), game, config));
        set(game, "keyboardTranslator", new KeyboardTranslator());
        set(game, "connected", true);
        call("onStreamConnected");
    }

    /** 디코더가 첫 장면을 화면에 내보냈다. */
    void frameRendered() throws Exception {
        ReflectionHelpers.setField(MediaCodecDecoderRenderer.class, get("decoderRenderer"), "renderedFrame", true);
    }

    /** 새 액티비티로 넘어가기까지. 아직 연결하지 않는다. */
    void restart() throws Exception {
        Game old = game;
        call("restartStream");
        settle();
        if (controller.get() == old) {
            controller.recreate();
        }
        attach();
        assertNotSame(old, game);
        FakeBridge.log.clear();
    }

    /** 창 크기만 바뀐다. 액티비티는 그대로다. */
    void resize(String qualifiers) throws Exception {
        RuntimeEnvironment.setQualifiers(qualifiers);
        Configuration config = new Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration());
        DisplayMetrics metrics = RuntimeEnvironment.getApplication().getResources().getDisplayMetrics();
        game.getResources().updateConfiguration(config, metrics);
        View root = game.getWindow().getDecorView();
        game.onConfigurationChanged(config);
        root.dispatchConfigurationChanged(config);
        // 시험 환경의 창은 처음 크기에 머무르므로 내용의 크기를 직접 준다.
        for (View view = (View) frame.getParent(); view != root; view = (View) view.getParent()) {
            view.getLayoutParams().width = metrics.widthPixels;
            view.getLayoutParams().height = metrics.heightPixels;
            view.requestLayout();
        }
        idle(100);
    }

    static void settle() {
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
    }

    static void idle(long ms) {
        ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS);
    }

    float density() {
        return game.getResources().getDisplayMetrics().density;
    }

    /** 카메라 구멍과 키보드가 있는 창. 단위는 px. */
    void insets(int left, int top, int keyboard) {
        toolbar.dispatchApplyWindowInsets(new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.displayCutout(), Insets.of(left, top, 0, 0))
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboard)).build());
        settle();
    }

    /**
     * 시스템이 알려 주는 키보드 상태. 창 전체의 값을 먼저 바꾸고 도구에 전한다. 화면 배치는 기다리지 않는다.
     */
    void keyboard(int height) {
        WindowInsets insets = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, height))
                .setVisible(WindowInsets.Type.ime(), height > 0).build();
        ReflectionHelpers.setField(ReflectionHelpers.callInstanceMethod(View.class, video, "getViewRootImpl"),
                "mLastWindowInsets", insets);
        assertEquals(height > 0, video.getRootWindowInsets().isVisible(WindowInsets.Type.ime()));
        toolbar.dispatchApplyWindowInsets(insets);
    }

    void grab() throws Exception {
        Method grab = Game.class.getDeclaredMethod("setInputGrabState", boolean.class);
        grab.setAccessible(true);
        grab.invoke(game, true);
    }

    /** 손가락이 아닌 것. 실제로 오는 두 길 가운데 하나로 넣는다. 좌표는 창 기준이다. */
    void point(int action, int source, int tool, int buttons, float x, float y) {
        MotionEvent event = event(action, 0, source, buttons, tool, new int[]{0}, x, y);
        if (action == MotionEvent.ACTION_BUTTON_PRESS || action == MotionEvent.ACTION_BUTTON_RELEASE) {
            game.dispatchGenericMotionEvent(event);
        }
        else {
            game.dispatchTouchEvent(event);
        }
        event.recycle();
    }

    void mouse(int action, int buttons, float x, float y) {
        point(action, InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE, buttons, x, y);
    }

    void touch(int action, float x, float y) {
        fingers(action, 0, new int[]{0}, x, y);
    }

    void fingers(int action, int index, int[] ids, float... xy) {
        MotionEvent event = event(action, index, InputDevice.SOURCE_TOUCHSCREEN, 0, MotionEvent.TOOL_TYPE_FINGER, ids, xy);
        game.dispatchTouchEvent(event);
        event.recycle();
    }

    static MotionEvent event(int action, int index, int source, int buttons, int tool, int[] ids, float... xy) {
        MotionEvent.PointerProperties[] pointers = new MotionEvent.PointerProperties[ids.length];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[ids.length];
        for (int i = 0; i < ids.length; i++) {
            pointers[i] = new MotionEvent.PointerProperties();
            pointers[i].id = ids[i];
            pointers[i].toolType = i == index || tool == MotionEvent.TOOL_TYPE_FINGER ? tool : MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = xy[i * 2];
            coords[i].y = xy[i * 2 + 1];
        }
        return MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(),
                action | index << MotionEvent.ACTION_POINTER_INDEX_SHIFT, ids.length, pointers, coords,
                0, buttons, 1f, 1f, 0, 0, source, 0);
    }

    /** 도구 칸의 가운데(창 px). 스크롤 안의 칸은 첫 화면에 보이는 것만. */
    float[] center(ToolLayout.Key key) {
        ToolLayout layout = toolbar.getToolLayout();
        for (ToolLayout.Cell cell : layout.cells) {
            if (cell.key == key) {
                return new float[]{(cell.box.x + cell.box.w / 2) * density(), (cell.box.y + cell.box.h / 2) * density()};
            }
        }
        throw new AssertionError(key + " " + layout.cells);
    }

    /** 기기 번호가 없는 키는 게임 패드로 여기므로 그쪽 처리를 잠시 떼어 둔다. */
    void press(int action, int code, int meta) throws Exception {
        ControllerHandler handler = get("controllerHandler");
        set(game, "controllerHandler", null);
        KeyEvent event = new KeyEvent(0, 0, action, code, 0, meta);
        assertTrue(action == KeyEvent.ACTION_DOWN ? game.handleKeyDown(event) : game.handleKeyUp(event));
        set(game, "controllerHandler", handler);
    }

    void type(int... codes) throws Exception {
        for (int code : codes) {
            press(KeyEvent.ACTION_DOWN, code, 0);
            press(KeyEvent.ACTION_UP, code, 0);
        }
    }

    static String log() {
        return FakeBridge.log.toString();
    }

    static int count(String entry) {
        int count = 0;
        for (String s : FakeBridge.log) {
            count += s.equals(entry) ? 1 : 0;
        }
        return count;
    }
}
