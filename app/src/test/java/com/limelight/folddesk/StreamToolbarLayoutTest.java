package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.limelight.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** 대상 기기의 화면 크기마다 도구를 실제로 그리고 눌러 본다. 그림은 build/ui-shots에 남는다. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StreamToolbarLayoutTest {
    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static Collection<Object[]> screens() {
        List<Object[]> out = new ArrayList<>();
        Object[][] sizes = {
                {"cover", 1080, 2520, 420, 300}, {"cover-land", 2520, 1080, 420, 200},
                {"fold", 1968, 2184, 420, 316}, {"fold-land", 2184, 1968, 420, 316},
                {"tab", 2960, 1848, 320, 372}, {"tab-port", 1848, 2960, 320, 372},
        };
        for (Object[] s : sizes) {
            for (float font : new float[]{1f, 2f}) {
                out.add(new Object[]{s[0] + (font > 1 ? "-big" : ""), s[1], s[2], s[3], font, s[4]});
            }
        }
        return out;
    }

    private final String name;
    private final int width;
    private final int height;
    private final int dpi;
    private final float font;
    private final int keyboard;

    private Activity activity;
    private StreamToolbar toolbar;
    private Rect frame;
    private final List<StreamToolbar.Action> actions = new ArrayList<>();
    private final List<String> pad = new ArrayList<>();
    private int repeatEnds;

    public StreamToolbarLayoutTest(String name, int width, int height, int dpi, float font, int keyboardDp) {
        this.name = name;
        this.width = width;
        this.height = height;
        this.dpi = dpi;
        this.font = font;
        this.keyboard = keyboardDp * dpi / 160;
    }

    @Before
    public void setUp() {
        RuntimeEnvironment.setQualifiers("ko-w" + width * 160 / dpi + "dp-h" + height * 160 / dpi + "dp-"
                + (width > height ? "land" : "port") + "-" + dpi + "dpi");
        RuntimeEnvironment.setFontScale(font);
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        toolbar = new StreamToolbar(activity, new StreamToolbar.Listener() {
            @Override public void onAction(StreamToolbar.Action action) { actions.add(action); }
            @Override public void onModifierChanged(StreamToolbar.Modifier modifier, boolean active) { }
            // 진짜 화면처럼 클릭과 되풀이가 끝나면 켜 둔 조합키를 푼다.
            @Override public void onRepeat(boolean active) {
                repeatEnds += active ? 0 : 1;
                if (!active) {
                    toolbar.clearModifiers();
                }
            }
            @Override public void onVideoLayout(Rect box, int bottomInset, int leftInset) { frame = box; }
            @Override public void onPadTouch(MotionEvent event) { pad.add("touch" + event.getActionMasked()); }
            @Override public void onPadButton(boolean right, boolean down, boolean canceled) {
                pad.add((right ? "right" : "left") + (down ? "Down" : "Up"));
                if (!down) {
                    toolbar.clearModifiers();
                }
            }
            @Override public void onHideKeyboard() { }
        });
        activity.addContentView(toolbar, new ViewGroup.LayoutParams(width, height));
        toolbar.setLink(StreamToolbar.Link.OK);
        layout();
        ShadowLooper.idleMainLooper();
    }

    private void layout() {
        toolbar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        toolbar.layout(0, 0, width, height);
    }

    private void settle() {
        layout();
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS);
        layout();
    }

    /** 16:9인 PC 화면 대신 격자를 영상 자리에 그리고 그 위에 도구를 그린다. */
    private void shot(String state) throws Exception {
        settle();
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.rgb(226, 231, 238));
        int w = Math.min(frame.width(), frame.height() * 16 / 9), h = Math.min(frame.height(), frame.width() * 9 / 16);
        Rect video = new Rect(0, 0, w, h);
        video.offsetTo(frame.left + (frame.width() - w) / 2, frame.top + toolbar.getVideoTop(w, h));
        canvas.drawRect(video, paint);
        paint.setColor(Color.rgb(170, 184, 204));
        for (int i = 0; i <= 10; i++) {
            float x = video.left + w * i / 10f;
            float y = video.top + h * i / 10f;
            canvas.drawLine(x, video.top, x, video.bottom, paint);
            canvas.drawLine(video.left, y, video.right, y, paint);
        }
        toolbar.draw(canvas);
        if (toolbar.getToolLayout().keyboardShown) {
            paint.setColor(Color.rgb(60, 64, 72));
            canvas.drawRect(0, height - keyboard, width, height, paint);
        }
        File dir = new File("build/ui-shots");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, "stream-" + name + "-" + state + ".png"))) {
            Bitmap.createScaledBitmap(bitmap, width * 160 / dpi, height * 160 / dpi, true)
                    .compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static void collect(View view, List<View> out) {
        if (view.isClickable() && view.getVisibility() == View.VISIBLE) {
            out.add(view);
        }
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                collect(((ViewGroup) view).getChildAt(i), out);
            }
        }
    }

    private View find(String description) {
        List<View> views = new ArrayList<>();
        collect(toolbar, views);
        for (View view : views) {
            if (description.contentEquals(String.valueOf(view.getContentDescription()))) {
                return view;
            }
        }
        for (View view : views) {
            if (view.getContentDescription() != null && view.getContentDescription().toString().startsWith(description)) {
                return view;
            }
        }
        return null;
    }

    private View find(int res) {
        View view = find(activity.getString(res));
        assertNotNull(activity.getString(res), view);
        return view;
    }

    private float[] center(View view) {
        float x = view.getWidth() / 2f;
        float y = view.getHeight() / 2f;
        for (View v = view; v != toolbar; v = (View) v.getParent()) {
            x += v.getX() - ((View) v.getParent()).getScrollX();
            y += v.getY() - ((View) v.getParent()).getScrollY();
        }
        return new float[]{x, y};
    }

    private boolean touch(int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(1000, SystemClock.uptimeMillis(), action, x, y, 0);
        boolean handled = toolbar.dispatchTouchEvent(event);
        event.recycle();
        return handled;
    }

    private void tap(View view) {
        float[] c = center(view);
        assertTrue(touch(MotionEvent.ACTION_DOWN, c[0], c[1]));
        touch(MotionEvent.ACTION_UP, c[0], c[1]);
        ShadowLooper.idleMainLooper();
    }

    private boolean isFold() {
        return toolbar.getShape() == ToolLayout.Shape.FOLD;
    }

    /** 누를 수 있는 것은 모두 48dp 이상이고 이름이 있다. 이름 없는 그림이나 포커스를 받는 뷰는 없다. */
    private void checkViews(String state) {
        settle();
        List<View> views = new ArrayList<>();
        collect(toolbar, views);
        int min = 48 * dpi / 160 - 1;
        for (View view : views) {
            if (view instanceof SlotView || view instanceof HandleView) {
                String label = name + " " + state + " " + view.getContentDescription();
                assertTrue(label, view.getContentDescription() != null && view.getContentDescription().length() > 0);
                assertTrue(label, view.getWidth() >= min && view.getHeight() >= min);
                assertFalse(label, view.isFocusable());
            }
        }
        assertFalse(toolbar.hasFocusable());
    }

    @Test
    public void drawsEveryState() throws Exception {
        toolbar.setZoom(1f);
        checkViews("closed");
        shot("closed");
        if (!isFold()) {
            assertEquals(new Rect(0, 0, width, height), frame);
            toolbar.setOpen(true);
            checkViews("open");
            shot("open");
            assertTrue(frame.width() < width);
            // 휴대폰 폭에서는 도구가 쓰고 남은 자리를 모두 영상에 준다.
            int free = frame.width() * frame.height();
            assertTrue(name + " " + frame, free > width * (long) height * (font > 1 ? 0.4 : 0.6));
            View flip = find(activity.getString(R.string.fd_st_more_desc));
            if (flip != null) {
                tap(flip);
                checkViews("back");
                shot("back");
                tap(find(R.string.fd_st_keys));
            }
        }
        toolbar.setPreview("한");
        toolbar.restoreModifiers(java.util.Arrays.asList(StreamToolbar.Modifier.CTRL, StreamToolbar.Modifier.SHIFT));
        toolbar.setInsets(Insets.NONE, keyboard);
        checkViews("keyboard-open");
        shot("keyboard-open");
        if (!isFold()) {
            toolbar.setOpen(false);
            checkViews("keyboard");
            shot("keyboard");
        }
        toolbar.setPreview("");
        toolbar.clearModifiers();
        toolbar.setInsets(Insets.NONE, 0);
        toolbar.showDisconnectSheet();
        shot("disconnect");
        toolbar.goBack();
        tapPlace();
        shot("place");
        checkSheetInside();
    }

    private void tapPlace() {
        if (isFold()) {
            tap(find(R.string.fd_st_place));
        } else {
            find(R.string.fd_st_open).performLongClick();
        }
        settle();
        assertTrue(toolbar.isPlaceSheetShown());
    }

    private void checkSheetInside() {
        View done = find(R.string.fd_st_done);
        float[] c = center(done);
        assertTrue(name + " " + c[1], c[0] > 0 && c[0] < width);
        if (font == 1f && !name.equals("cover-land")) {
            assertTrue(name + " " + c[1], c[1] + done.getHeight() / 2f <= height);
        }
    }

    @Test
    public void touchesOutsideTheToolsReachTheStream() {
        assertFalse(touch(MotionEvent.ACTION_DOWN, frame.left + 5, frame.top + 5));
        assertFalse(touch(MotionEvent.ACTION_DOWN, frame.exactCenterX(), frame.exactCenterY()));
        toolbar.setOpen(true);
        settle();
        for (int[] corner : new int[][]{{frame.left + 1, frame.top + 1}, {frame.right - 2, frame.top + 1},
                {frame.left + 1, frame.bottom - 2}, {frame.right - 2, frame.bottom - 2}}) {
            assertFalse(name + " " + frame, touch(MotionEvent.ACTION_DOWN, corner[0], corner[1]));
        }
        // 도구 사이의 빈 바탕도 PC로 새지 않는다.
        for (int x = 1; x < width; x += 37) {
            for (int y = 1; y < height; y += 37) {
                boolean video = frame.contains(x, y);
                boolean covered = touch(MotionEvent.ACTION_DOWN, x, y);
                touch(MotionEvent.ACTION_CANCEL, x, y);
                assertEquals(name + " " + x + "," + y, !video, covered);
            }
        }
    }

    /** 마우스 단추와 휠, 호버는 터치와 다른 길로 온다. 도구 위에서 새면 PC에 클릭이 간다. */
    @Test
    public void mouseOverToolsStaysInTheApp() {
        for (boolean open : new boolean[]{false, true}) {
            toolbar.setOpen(open);
            settle();
            for (int x = 1; x < width; x += 61) {
                for (int y = 1; y < height; y += 61) {
                    boolean tools = toolbar.getToolLayout().covers(x * 160f / dpi, y * 160f / dpi);
                    for (int action : new int[]{MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE,
                            MotionEvent.ACTION_SCROLL, MotionEvent.ACTION_HOVER_MOVE}) {
                        MotionEvent event = MotionEvent.obtain(1000, SystemClock.uptimeMillis(), action, x, y, 0);
                        event.setSource(android.view.InputDevice.SOURCE_MOUSE);
                        assertEquals(name + " " + action + " " + x + "," + y, tools, toolbar.dispatchGenericMotionEvent(event));
                        event.recycle();
                    }
                }
            }
        }
    }

    @Test
    public void backClosesSheetThenTools() {
        toolbar.setOpen(true);
        toolbar.showDisconnectSheet();
        settle();
        assertTrue(toolbar.canGoBack());
        assertTrue(toolbar.goBack());
        assertFalse(toolbar.isDisconnectSheetShown());
        assertEquals(!isFold(), toolbar.goBack());
        assertFalse(toolbar.isOpen() && !isFold());
        assertFalse(toolbar.goBack());
    }

    @Test
    public void disconnectNeedsASecondLook() {
        toolbar.showDisconnectSheet();
        settle();
        toolbar.goBack();
        toolbar.showDisconnectSheet();
        layout();
        View off = null;
        List<View> views = new ArrayList<>();
        collect(toolbar, views);
        for (View view : views) {
            if (!(view instanceof SlotView) && activity.getString(R.string.fd_tb_disconnect)
                    .contentEquals(String.valueOf(view.getContentDescription()))) {
                off = view;
            }
        }
        assertNotNull(off);
        off.performClick();
        assertTrue("0.5초 안의 누름은 무시", actions.isEmpty() && toolbar.isDisconnectSheetShown());
        ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS);
        off.performClick();
        assertEquals(java.util.Collections.singletonList(StreamToolbar.Action.DISCONNECT), actions);
    }

    @Test
    public void handleTogglesDragsAndRestores() {
        if (isFold()) {
            return;
        }
        HandleView handle = (HandleView) find(R.string.fd_st_open);
        assertEquals(1, handle.getSystemGestureExclusionRects().size());
        assertEquals(new Rect(0, 0, handle.getWidth(), handle.getHeight()), handle.getSystemGestureExclusionRects().get(0));
        float before = center(handle)[1];
        float[] c = center(handle);
        float up = -40f * dpi / 160;

        touch(MotionEvent.ACTION_DOWN, c[0], c[1]);
        touch(MotionEvent.ACTION_MOVE, c[0], c[1] + up);
        touch(MotionEvent.ACTION_CANCEL, c[0], c[1] + up);
        settle();
        assertEquals("시스템이 가져간 끌기", before, center(handle)[1], 1f);

        touch(MotionEvent.ACTION_DOWN, c[0], c[1]);
        touch(MotionEvent.ACTION_MOVE, c[0], c[1] + up);
        touch(MotionEvent.ACTION_UP, c[0], c[1] + up);
        settle();
        float after = center(handle)[1];
        if (toolbar.getShape() != ToolLayout.Shape.SHORT) {
            assertEquals(before + up, after, 2f);
        }
        assertFalse(toolbar.isOpen());
        toolbar.reloadSettings();
        settle();
        assertEquals("끈 위치를 기억함", after, center(handle)[1], 1f);

        tap(handle);
        assertTrue(toolbar.isOpen());
        assertTrue(handle.getSystemGestureExclusionRects().isEmpty());
        settle();
        tap(handle);
        assertFalse(toolbar.isOpen());
        assertTrue(actions.isEmpty());
    }

    @Test
    public void placeIsRememberedPerScreen() {
        boolean tab = toolbar.getShape() == ToolLayout.Shape.TAB;
        assertEquals(!tab, toolbar.getToolLayout().right);
        tapPlace();
        find(tab ? R.string.fd_st_side_right : R.string.fd_st_side_left).performClick();
        settle();
        assertEquals(tab, toolbar.getToolLayout().right);
        String device = isFold() ? "fold" : tab ? "tab" : "cover";
        assertEquals(tab ? "right" : "left", activity.getSharedPreferences("folddesk_toolbar", Context.MODE_PRIVATE)
                .getString("side_" + device, null));
        if (!isFold()) {
            find(R.string.fd_st_level_top).performClick();
            assertEquals("top", activity.getSharedPreferences("folddesk_toolbar", Context.MODE_PRIVATE)
                    .getString("height_" + device, null));
        }
        find(R.string.fd_st_done).performClick();
        assertFalse(toolbar.isPlaceSheetShown());
    }

    @Test
    public void modifiersShowTheirState() {
        toolbar.setOpen(true);
        settle();
        View shift = find(R.string.fd_tb_shift);
        assertEquals(activity.getString(R.string.fd_tb_off), shift.getStateDescription());
        shift.performClick();
        assertTrue(toolbar.isActive(StreamToolbar.Modifier.SHIFT));
        assertEquals(activity.getString(R.string.fd_tb_on), shift.getStateDescription());
        settle();
        assertTrue("다시 배치해도 같은 단추", shift == find(R.string.fd_tb_shift));
        toolbar.clearModifiers();
        assertEquals(activity.getString(R.string.fd_tb_off), shift.getStateDescription());
    }

    @Test
    public void arrowsRepeatWhileHeld() {
        toolbar.setOpen(true);
        settle();
        View left = find(R.string.fd_tb_left);
        if (left.getParent() != ((ViewGroup) toolbar.getChildAt(0))) {
            return; // 스크롤 안의 칸은 화면 밖일 수 있다.
        }
        float[] c = center(left);
        touch(MotionEvent.ACTION_DOWN, c[0], c[1]);
        ShadowLooper.idleMainLooper(1000, java.util.concurrent.TimeUnit.MILLISECONDS);
        int held = actions.size();
        assertTrue(name + " " + held, held >= 4);
        touch(MotionEvent.ACTION_UP, c[0], c[1]);
        ShadowLooper.idleMainLooper(1000, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals(held, actions.size());
        assertEquals(1, repeatEnds);
        tap(left);
        assertEquals(held + 1, actions.size());
    }

    private void resize(int w, int h) {
        for (int i = 0; i < 2; i++) {
            toolbar.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            toolbar.layout(0, 0, w, h);
            ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    /** 누르고 있던 칸이나 손잡이가 사라지거나 옮겨 가는 모든 배치 변경. 끝나면 누른 것이 남지 않는다. */
    @Test
    public void heldToolsSurviveEveryLayoutChange() {
        ToolLayout.Key[] held = {ToolLayout.Key.LEFT_CLICK, ToolLayout.Key.RIGHT_CLICK, ToolLayout.Key.LEFT,
                ToolLayout.Key.UP, ToolLayout.Key.DEL, ToolLayout.Key.HANDLE};
        Runnable[] changes = {
                () -> toolbar.setInsets(Insets.NONE, keyboard),
                () -> toolbar.setInsets(Insets.NONE, 250 * dpi / 160),
                () -> toolbar.setOpen(false),
                () -> resize(height, width),
                () -> resize(1080 * dpi / 420, 2520 * dpi / 420),
                () -> resize(750 * dpi / 160, 832 * dpi / 160),
                () -> resize(1480 * dpi / 160, 924 * dpi / 160),
        };
        for (ToolLayout.Key key : held) {
            for (Runnable change : changes) {
                resize(width, height);
                toolbar.setInsets(Insets.NONE, 0);
                toolbar.setOpen(true);
                settle();
                toolbar.restoreModifiers(java.util.Arrays.asList(StreamToolbar.Modifier.CTRL, StreamToolbar.Modifier.SHIFT));
                pad.clear();
                settle();
                ToolLayout.Box box = null;
                for (ToolLayout.Cell cell : toolbar.getToolLayout().cells) {
                    box = cell.key == key ? cell.box : box;
                }
                if (box == null) {
                    continue;
                }
                float x = (box.x + box.w / 2) * dpi / 160;
                float y = (box.y + box.h / 2) * dpi / 160;
                touch(MotionEvent.ACTION_DOWN, x, y);
                if (key == ToolLayout.Key.HANDLE) {
                    touch(MotionEvent.ACTION_MOVE, x, y - 30 * dpi / 160f);
                } else {
                    ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS);
                }
                change.run();
                ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS);
                touch(MotionEvent.ACTION_CANCEL, x, y);
                ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS);
                String label = name + " " + key + " " + pad;
                assertEquals(label, key != ToolLayout.Key.HANDLE, !toolbar.hasActiveModifiers());
                if (key == ToolLayout.Key.LEFT_CLICK || key == ToolLayout.Key.RIGHT_CLICK) {
                    assertEquals(label, 2, pad.size());
                }
                int sent = actions.size();
                ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS);
                assertEquals(label, sent, actions.size());
                // 보이는 칸은 배치와 같다.
                ViewGroup tools = (ViewGroup) toolbar.getChildAt(0);
                int slots = 0;
                for (int i = 0; i < tools.getChildCount(); i++) {
                    slots += tools.getChildAt(i) instanceof SlotView || tools.getChildAt(i) instanceof HandleView ? 1 : 0;
                }
                assertEquals(label, toolbar.getToolLayout().cells.size(), slots);
                toolbar.clearModifiers();
            }
        }
    }

    private static View findText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) {
            return view;
        }
        for (int i = 0; view instanceof ViewGroup && i < ((ViewGroup) view).getChildCount(); i++) {
            View found = findText(((ViewGroup) view).getChildAt(i), text);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Test
    public void unsentTextIsOnlySentWhenAsked() throws Exception {
        List<String> chosen = new ArrayList<>();
        String text = "내일 회의 자료는 오전 10시까지 보내 드리겠습니다.\n확인 부탁드립니다.";
        String[] buttons = {toolbar.getContext().getString(R.string.fd_st_unsent_send),
                toolbar.getContext().getString(R.string.fd_st_unsent_discard)};
        for (String button : buttons) {
            toolbar.showUnsentSheet(text, () -> chosen.add(buttons[0]), () -> chosen.add(buttons[1]));
            settle();
            if (button.equals(buttons[0])) {
                shot("unsent");
            }
            assertTrue(findText(toolbar, text).getHeight() > 0);
            View view = findText(toolbar, button);
            assertTrue(view.getHeight() >= 48 * dpi / 160);
            view.performClick();
            assertFalse(toolbar.isUnsentSheetShown());
        }
        assertEquals(java.util.Arrays.asList(buttons), chosen);
        toolbar.showUnsentSheet(text, () -> chosen.add("send"), () -> chosen.add("discard"));
        assertTrue(toolbar.goBack());
        assertEquals(2, chosen.size());
    }

    @Test
    public void previousPictureNoteStaysClearOfTheCamera() throws Exception {
        StreamState state = new StreamState();
        state.picture = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888);
        state.picture.eraseColor(Color.rgb(226, 231, 238));
        state.pictureScale = 3f;
        PreviousPicture picture = new PreviousPicture(toolbar.getContext(), state);
        boolean wide = width > height;
        int left = wide ? 100 : 0;
        int top = wide ? 0 : 100;
        picture.setInsets(left, top, 0);
        picture.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        picture.layout(0, 0, width, height);
        View note = picture.getChildAt(0);
        assertTrue(note.getLeft() >= left && note.getTop() >= top && note.getRight() <= width);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        picture.draw(canvas);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.drawCircle(wide ? 50 : width / 2f, wide ? height / 2f : 50, 30, paint);
        try (FileOutputStream out = new FileOutputStream("build/ui-shots/stream-" + name + "-previous.png")) {
            Bitmap.createScaledBitmap(bitmap, width * 160 / dpi, height * 160 / dpi, true)
                    .compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test
    public void placeSheetClosesWhenTheShapeChanges() {
        tapPlace();
        boolean fold = isFold();
        resize((fold ? 411 : 750) * dpi / 160, (fold ? 960 : 832) * dpi / 160);
        assertFalse(toolbar.isPlaceSheetShown());
        // 연결 끊기 확인은 어느 화면에서나 같은 뜻이므로 남긴다.
        toolbar.showDisconnectSheet();
        resize(width, height);
        assertTrue(toolbar.isDisconnectSheetShown());
    }

    @Test
    public void foldHasTrackpadAndClickButtons() {
        if (!isFold()) {
            return;
        }
        float[] c = center(find(R.string.fd_st_left_click));
        touch(MotionEvent.ACTION_DOWN, c[0], c[1]);
        assertEquals("[leftDown]", pad.toString());
        touch(MotionEvent.ACTION_UP, c[0], c[1]);
        assertEquals("[leftDown, leftUp]", pad.toString());
        pad.clear();
        ToolLayout.Box box = toolbar.getToolLayout().pad;
        float d = dpi / 160f;
        touch(MotionEvent.ACTION_DOWN, (box.x + box.w / 2) * d, (box.y + box.h / 2) * d);
        touch(MotionEvent.ACTION_UP, (box.x + box.w / 2) * d, (box.y + box.h / 2) * d);
        assertEquals("[touch0, touch1]", pad.toString());
    }

    @Test
    public void noticeStaysLongEnough() {
        toolbar.showNotice(activity.getString(R.string.fd_st_hint));
        ShadowLooper.idleMainLooper(3900, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(noticeShown());
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(200));
        assertFalse(noticeShown());
    }

    private boolean noticeShown() {
        for (int i = 0; i < toolbar.getChildCount(); i++) {
            if (toolbar.getChildAt(i) instanceof TextView) {
                return toolbar.getChildAt(i).getVisibility() == View.VISIBLE;
            }
        }
        return false;
    }
}
