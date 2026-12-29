package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.InputDevice;
import android.view.MotionEvent;

import com.limelight.folddesk.StreamToolbar;
import com.limelight.folddesk.ToolLayout;
import com.limelight.folddesk.ViewportTransform;

import org.junit.Test;

import java.util.Arrays;

/** 도구와 영상을 함께 만지는 손가락, 누르고 있는 칸이 사라지는 배치 변경. 도구의 리스너는 Game의 진짜 것이다. */
public class GameTouchTest extends GameTestBase {
    private static final int DOWN = MotionEvent.ACTION_DOWN, UP = MotionEvent.ACTION_UP, MOVE = MotionEvent.ACTION_MOVE,
            SECOND_DOWN = MotionEvent.ACTION_POINTER_DOWN, SECOND_UP = MotionEvent.ACTION_POINTER_UP;
    private static final int[] ONE = {0}, TWO = {0, 1}, THREE = {0, 1, 2};

    private void openFold() throws Exception {
        open("w750dp-h832dp-port-420dpi");
        connect();
    }

    private void openCover() throws Exception {
        open("w411dp-h960dp-port-420dpi");
        connect();
        toolbar.setOpen(true);
        settle();
    }

    private void nothingIsStuck() {
        for (String button : new String[]{"1", "3"}) {
            assertEquals(log(), count("down" + button), count("up" + button));
        }
        for (String vk : new String[]{"a0", "a2", "25"}) {
            assertEquals(log(), FakeBridge.log.stream().filter(s -> s.startsWith("key" + vk)).count(),
                    FakeBridge.log.stream().filter(s -> s.startsWith("keyUp" + vk)).count());
        }
    }

    @Test
    public void clickHeldWithCtrlWhileTheKeyboardOpens() throws Exception {
        openFold();
        float[] ctrl = center(ToolLayout.Key.CTRL);
        touch(DOWN, ctrl[0], ctrl[1]);
        touch(UP, ctrl[0], ctrl[1]);
        settle();
        assertTrue(toolbar.isActive(StreamToolbar.Modifier.CTRL));
        float[] left = center(ToolLayout.Key.LEFT_CLICK);
        touch(DOWN, left[0], left[1]);
        insets(0, 0, Math.round(250 * density()));
        assertEquals("[keya2+0, down1, up1, keyUpa2+0]", log());
        assertFalse(toolbar.hasActiveModifiers());
        touch(UP, left[0], left[1]);
        settle();
        nothingIsStuck();
        // 배치도 끝까지 맞춰졌다.
        assertTrue(toolbar.getToolLayout().keyboardShown);
        center(ToolLayout.Key.CTRL);
    }

    @Test
    public void arrowHeldWithShiftWhileTheToolsClose() throws Exception {
        openCover();
        float[] shift = center(ToolLayout.Key.SHIFT);
        touch(DOWN, shift[0], shift[1]);
        touch(UP, shift[0], shift[1]);
        settle();
        float[] arrow = center(ToolLayout.Key.LEFT);
        touch(DOWN, arrow[0], arrow[1]);
        settle();
        assertTrue(log(), count("key25+1") > 3);
        toolbar.setOpen(false);
        settle();
        assertFalse(toolbar.hasActiveModifiers());
        int sent = FakeBridge.log.size();
        settle();
        assertEquals(sent, FakeBridge.log.size());
        nothingIsStuck();
    }

    @Test
    public void handleTappedWhileASlotIsHeld() throws Exception {
        for (ToolLayout.Key key : new ToolLayout.Key[] {ToolLayout.Key.RIGHT, ToolLayout.Key.DEL, ToolLayout.Key.UNDO}) {
            openCover();
            float[] slot = center(key);
            float[] handle = center(ToolLayout.Key.HANDLE);
            fingers(DOWN, 0, ONE, slot);
            fingers(SECOND_DOWN, 1, TWO, slot[0], slot[1], handle[0], handle[1]);
            fingers(SECOND_UP, 1, TWO, slot[0], slot[1], handle[0], handle[1]);
            settle();
            assertFalse(key + ": 닫힘", toolbar.isOpen());
            int sent = FakeBridge.log.size();
            settle();
            assertEquals(key + ": 되풀이가 멈춤", sent, FakeBridge.log.size());
            fingers(UP, 0, ONE, slot);
            settle();
            nothingIsStuck();
        }
    }

    @Test
    public void padDragWithCtrlWhileTheKeyboardOpens() throws Exception {
        openFold();
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        ToolLayout.Box pad = toolbar.getToolLayout().pad;
        float x = (pad.x + 100) * density();
        float y = (pad.y + 100) * density();
        touch(DOWN, x, y);
        touch(UP, x, y);
        idle(100);
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        touch(DOWN, x, y);
        idle(100);
        touch(MOVE, x + 100, y);
        assertEquals(log(), 2, count("down1"));
        insets(0, 0, Math.round(316 * density()));
        assertEquals(log(), 2, count("up1"));
        assertFalse(toolbar.hasActiveModifiers());
    }

    @Test
    public void draggingTheVideoWhileHoldingTheClickButton() throws Exception {
        openFold();
        float[] left = center(ToolLayout.Key.LEFT_CLICK);
        float x = frame.getLeft() + 200;
        float y = frame.getTop() + 200;
        fingers(DOWN, 0, ONE, left);
        fingers(SECOND_DOWN, 1, TWO, left[0], left[1], x, y);
        idle(100);
        fingers(MOVE, 0, TWO, left[0], left[1], x + 60, y);
        fingers(MOVE, 0, TWO, left[0], left[1], x + 300, y + 100);
        assertTrue(log(), count("move") > 0);
        assertEquals((200f + 300) / video.getWidth(), FakeBridge.x, 0.004f);
        assertEquals((200f + 100) / video.getHeight(), FakeBridge.y, 0.004f);
        fingers(SECOND_UP, 1, TWO, left[0], left[1], x + 300, y + 100);
        // 단추는 아직 누르고 있다.
        assertEquals(log(), 1, count("down1"));
        assertEquals(log(), 0, count("up1"));
        fingers(UP, 0, ONE, left);
        settle();
        assertEquals(1, count("down1"));
        nothingIsStuck();
        assertEquals(0, count("down3"));
    }

    @Test
    public void restingFingerOnTheVideoDoesNotRightClickDuringAHeldClick() throws Exception {
        openFold();
        float[] left = center(ToolLayout.Key.LEFT_CLICK);
        fingers(DOWN, 0, ONE, left);
        fingers(SECOND_DOWN, 1, TWO, left[0], left[1], 300, 300);
        settle();
        fingers(SECOND_UP, 1, TWO, left[0], left[1], 300, 300);
        fingers(UP, 0, ONE, left);
        settle();
        assertEquals(log(), 0, count("down3"));
        assertEquals(log(), 1, count("down1"));
        nothingIsStuck();
    }

    @Test
    public void thumbOnTheToolsLeavesTheVideoFree() throws Exception {
        openCover();
        // 도구 바탕: 칸도 영상도 아닌 자리.
        float[] ground = null;
        ToolLayout layout = toolbar.getToolLayout();
        for (float y = layout.view.bottom() + 2; y < 958 && ground == null; y += 3) {
            for (float x = 2; x < 409 && ground == null; x += 3) {
                boolean free = layout.covers(x, y);
                for (ToolLayout.Cell cell : layout.cells) {
                    free &= !cell.box.contains(x, y);
                }
                ground = free ? new float[]{x * density(), y * density()} : null;
            }
        }
        for (float[] thumb : new float[][]{ground, center(ToolLayout.Key.ESC)}) {
            FakeBridge.log.clear();
            float w = video.getWidth();
            float h = video.getHeight();
            float top = video.getTop();
            fingers(DOWN, 0, ONE, thumb);
            fingers(SECOND_DOWN, 1, TWO, thumb[0], thumb[1], w / 4, top + h / 4);
            fingers(SECOND_UP, 1, TWO, thumb[0], thumb[1], w / 4, top + h / 4);
            settle();
            assertEquals("[move, down1, up1]", log());
            assertEquals(0.25f, FakeBridge.x, 0.004f);

            // 엄지를 댄 채 두 손가락으로 확대한다.
            FakeBridge.log.clear();
            fingers(SECOND_DOWN, 1, TWO, thumb[0], thumb[1], w / 4, top + h / 4);
            fingers(SECOND_DOWN, 2, THREE, thumb[0], thumb[1], w / 4, top + h / 4, w / 2, top + h / 2);
            fingers(MOVE, 0, THREE, thumb[0], thumb[1], w / 5, top + h / 5, w * 0.6f, top + h * 0.6f);
            fingers(MOVE, 0, THREE, thumb[0], thumb[1], w / 8, top + h / 8, w * 0.8f, top + h * 0.8f);
            fingers(SECOND_UP, 2, THREE, thumb[0], thumb[1], w / 8, top + h / 8, w * 0.8f, top + h * 0.8f);
            fingers(SECOND_UP, 1, TWO, thumb[0], thumb[1], w / 8, top + h / 8);
            ViewportTransform viewport = get("viewport");
            assertTrue(viewport.getScale() > 1.5f);
            assertEquals("[]", log());
            fingers(UP, 0, ONE, thumb);
            settle();
            viewport.reset();
            call("applyViewportTransform");
        }
        // 엄지로 누른 Esc만 갔다.
        assertEquals("[key1b+0, keyUp1b+0]", log());
    }

    @Test
    public void slotsWorkWhileTheThumbRestsBesideThem() throws Exception {
        openCover();
        ToolLayout.Box view = toolbar.getToolLayout().view;
        float x = 4 * density();
        float y = (view.bottom() + 4) * density();
        float[] esc = center(ToolLayout.Key.ESC);
        fingers(DOWN, 0, ONE, x, y);
        fingers(SECOND_DOWN, 1, TWO, x, y, esc[0], esc[1]);
        fingers(SECOND_UP, 1, TWO, x, y, esc[0], esc[1]);
        settle();
        assertEquals("[key1b+0, keyUp1b+0]", log());
        fingers(UP, 0, ONE, x, y);
        settle();
        assertEquals("[key1b+0, keyUp1b+0]", log());
    }

    @Test
    public void toolsPressedWhileDraggingTheVideo() throws Exception {
        openCover();
        float[] esc = center(ToolLayout.Key.ESC);
        float y = video.getTop() + 200;
        fingers(DOWN, 0, ONE, 200, y);
        idle(100);
        fingers(MOVE, 0, ONE, 300, y);
        fingers(MOVE, 0, ONE, 400, y);
        fingers(SECOND_DOWN, 1, TWO, 400, y, esc[0], esc[1]);
        fingers(SECOND_UP, 1, TWO, 400, y, esc[0], esc[1]);
        settle();
        assertEquals(1, count("key1b+0"));
        assertEquals(0, count("up1"));
        fingers(MOVE, 0, ONE, 500, y);
        assertEquals(500f / video.getWidth(), FakeBridge.x, 0.004f);
        fingers(UP, 0, ONE, 500, y);
        settle();
        nothingIsStuck();
    }

    @Test
    public void penWorksWithThePalmOnTheTools() throws Exception {
        openCover();
        grab();
        float[] palm = center(ToolLayout.Key.SHIFT);
        fingers(DOWN, 0, ONE, palm);
        int source = InputDevice.SOURCE_TOUCHSCREEN | InputDevice.SOURCE_STYLUS;
        for (int action : new int[]{SECOND_DOWN, MOVE, SECOND_UP}) {
            MotionEvent event = event(action, 1, source, 0, MotionEvent.TOOL_TYPE_STYLUS, TWO, palm[0], palm[1],
                    300, video.getTop() + 200);
            game.dispatchTouchEvent(event);
            event.recycle();
        }
        assertEquals(log(), 3, FakeBridge.log.size());
        assertTrue(log(), FakeBridge.log.get(0).startsWith("pen"));
        fingers(MotionEvent.ACTION_CANCEL, 0, ONE, palm);
        settle();
        assertEquals(log(), 3, FakeBridge.log.size());
        assertFalse(toolbar.hasActiveModifiers());
    }

    // ---- 영상 밖의 검은 자리 ----

    private static final int PRESS = MotionEvent.ACTION_BUTTON_PRESS, RELEASE = MotionEvent.ACTION_BUTTON_RELEASE,
            LEFT = MotionEvent.BUTTON_PRIMARY, RIGHT = MotionEvent.BUTTON_SECONDARY;

    private void pen(int action, float x, float y) {
        point(action, InputDevice.SOURCE_TOUCHSCREEN | InputDevice.SOURCE_STYLUS, MotionEvent.TOOL_TYPE_STYLUS, 0, x, y);
    }

    /** 닫은 접은 화면. 영상의 위아래가 비어 있다. */
    private float[] openWithBlack() throws Exception {
        open("w411dp-h960dp-port-420dpi");
        connect();
        grab();
        FakeBridge.log.clear();
        float inside = video.getTop() + video.getHeight() / 2f, outside = video.getBottom() + 60 * density();
        assertTrue(outside < toolbar.getHeight());
        return new float[]{inside, outside};
    }

    @Test
    public void penStrokeFromTheBlackIsIgnoredAsAWhole() throws Exception {
        for (int result : new int[]{0, com.limelight.nvstream.jni.MoonBridge.LI_ERR_UNSUPPORTED}) {
            float[] y = openWithBlack();
            FakeBridge.penResult = result;
            pen(DOWN, 500, y[1]);
            pen(MOVE, 500, y[0]);
            pen(UP, 500, y[0]);
            settle();
            assertEquals("[]", log());
            // 다음 획은 평소와 같다.
            pen(DOWN, 500, y[0]);
            assertEquals(log(), result == 0 ? 0 : 1, count("down1"));
            assertTrue(log(), count("pen1") == 1);
            pen(UP, 500, y[0]);
            assertTrue(log(), count("pen2") == 1);
            nothingIsStuck();
        }
    }

    @Test
    public void penStrokeFromTheVideoIsFinishedInTheBlack() throws Exception {
        float[] y = openWithBlack();
        pen(DOWN, 500, y[0]);
        pen(MOVE, 500, y[1]);
        pen(UP, 500, y[1]);
        assertEquals("[pen1, pen3, pen2]", log());
        FakeBridge.log.clear();
        // 영상 가장자리를 조금 벗어난 펜은 가장자리를 누른다.
        pen(DOWN, 500, video.getBottom() + 10 * density());
        pen(UP, 500, video.getBottom() + 10 * density());
        assertEquals("[pen1, pen2]", log());
        FakeBridge.log.clear();
        FakeBridge.penResult = com.limelight.nvstream.jni.MoonBridge.LI_ERR_UNSUPPORTED;
        pen(DOWN, 500, y[0]);
        pen(MOVE, 500, y[1]);
        pen(UP, 500, y[1]);
        assertEquals(log(), 1, count("down1"));
        nothingIsStuck();
    }

    @Test
    public void mousePressedInTheBlackClicksNothing() throws Exception {
        float[] y = openWithBlack();
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        for (int button : new int[]{LEFT, RIGHT}) {
            mouse(DOWN, button, 500, y[1]);
            mouse(PRESS, button, 500, y[1]);
            mouse(MOVE, button, 500, y[0]);
            mouse(RELEASE, 0, 500, y[0]);
            mouse(UP, 0, 500, y[0]);
        }
        settle();
        assertTrue("커서는 따라온다", count("move") > 0);
        assertEquals(log(), 0, FakeBridge.log.stream().filter(s -> !s.equals("move")).count());
        assertTrue("누르지 않았으니 Ctrl도 그대로다", toolbar.isActive(StreamToolbar.Modifier.CTRL));
        toolbar.clearModifiers();

        // 뗌을 놓쳤어도 다음 누름은 먹힌다.
        mouse(DOWN, RIGHT, 500, y[1]);
        FakeBridge.log.clear();
        mouse(DOWN, RIGHT, 500, y[0]);
        mouse(PRESS, RIGHT, 500, y[0]);
        mouse(RELEASE, 0, 500, y[0]);
        mouse(UP, 0, 500, y[0]);
        assertEquals(log(), 1, count("down3"));
        nothingIsStuck();
    }

    @Test
    public void mousePressedOnTheVideoIsReleasedInTheBlack() throws Exception {
        float[] y = openWithBlack();
        mouse(DOWN, LEFT, 500, y[0]);
        mouse(PRESS, LEFT, 500, y[0]);
        mouse(MOVE, LEFT, 500, y[1]);
        assertEquals(log(), 1, count("down1"));
        assertEquals(log(), 0, count("up1"));
        // 끄는 동안 검은 자리에서 더 누른 단추는 가지 않는다.
        mouse(PRESS, LEFT | RIGHT, 500, y[1]);
        mouse(RELEASE, LEFT, 500, y[1]);
        assertEquals(log(), 0, count("down3"));
        assertEquals(log(), 0, count("up1"));
        mouse(RELEASE, 0, 500, y[1]);
        mouse(UP, 0, 500, y[1]);
        assertEquals(log(), 1, count("down1"));
        nothingIsStuck();
    }

    @Test
    public void capturedMouseClicksWhereverItsEventsPoint() throws Exception {
        float[] y = openWithBlack();
        point(PRESS, InputDevice.SOURCE_MOUSE_RELATIVE, MotionEvent.TOOL_TYPE_MOUSE, LEFT, 500, y[1]);
        point(RELEASE, InputDevice.SOURCE_MOUSE_RELATIVE, MotionEvent.TOOL_TYPE_MOUSE, 0, 500, y[1]);
        assertEquals(log(), 1, count("down1"));
        nothingIsStuck();
    }

    @Test
    public void repeatStopsWhenItsOwnFingerLifts() throws Exception {
        openCover();
        float[] arrow = center(ToolLayout.Key.LEFT);
        fingers(DOWN, 0, ONE, arrow);
        settle();
        fingers(SECOND_DOWN, 1, TWO, arrow[0], arrow[1], 300, 300);
        fingers(SECOND_UP, 0, TWO, arrow[0], arrow[1], 300, 300);
        idle(100);
        int sent = count("key25+0");
        assertTrue(sent > 3);
        settle();
        assertEquals(sent, count("key25+0"));
        fingers(UP, 0, new int[]{1}, 300, 300);
        settle();
        nothingIsStuck();
    }

    @Test
    public void clickButtonFollowsItsOwnFinger() throws Exception {
        openFold();
        float[] left = center(ToolLayout.Key.LEFT_CLICK);
        fingers(DOWN, 0, ONE, left);
        fingers(SECOND_DOWN, 1, TWO, left[0], left[1], left[0] + 20, left[1]);
        fingers(SECOND_UP, 0, TWO, left[0], left[1], left[0] + 20, left[1]);
        settle();
        assertEquals("[down1, up1]", log());
        fingers(UP, 0, new int[]{1}, left[0] + 20, left[1]);
        settle();
        assertEquals("[down1, up1]", log());
    }
}
