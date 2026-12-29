package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;

import com.limelight.folddesk.HeldInput;
import com.limelight.folddesk.StreamToolbar;
import com.limelight.folddesk.ToolLayout;
import com.limelight.folddesk.ViewportTransform;

import org.junit.Test;

import java.util.Arrays;

/** 원격 화면이 도구 배치에 맞춰 영상을 놓고, 누른 자리를 PC 좌표로 맞게 보내는지 본다. */
public class GameLayoutTest extends GameTestBase {
    private void assertFrameMatches() {
        settle();
        ToolLayout.Box view = toolbar.getToolLayout().view;
        float d = density();
        assertEquals(view.x * d, frame.getLeft(), 1f);
        assertEquals(view.y * d, frame.getTop(), 1f);
        assertEquals(view.w * d, frame.getWidth(), 1.5f);
        assertEquals(view.h * d, frame.getHeight(), 1.5f);
        assertTrue(video.getWidth() > 0 && video.getWidth() <= frame.getWidth());
    }

    /** 창 좌표를 눌러 PC에 간 자리(0~1)가 fx, fy인지 본다. */
    private void assertTap(float x, float y, float fx, float fy) {
        FakeBridge.log.clear();
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_UP, x, y);
        settle();
        assertEquals("[move, down1, up1]", log());
        assertEquals(fx, FakeBridge.x, 0.004f);
        assertEquals(fy, FakeBridge.y, 0.004f);
    }

    /** 확대하지 않은 영상의 네 모서리와 안쪽 한 점. 자리는 뷰의 배치에서 바로 얻는다. */
    private void assertCorners() {
        float left = frame.getLeft() + video.getLeft();
        float top = frame.getTop() + video.getTop();
        float w = video.getWidth();
        float h = video.getHeight();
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

        // 영상 안 (100, 200)을 중심으로 6배: 그 점은 제자리이고 영상의 왼쪽 위 모서리는 -500, -1000만큼 간다.
        ViewportTransform viewport = get("viewport");
        float top = video.getTop() - 1000;
        viewport.zoomBy(6f, 100, video.getTop() + 200);
        call("applyViewportTransform");
        float w = video.getWidth();
        float h = video.getHeight();
        assertTap(frame.getLeft() + 333, frame.getTop() + 444, (333 + 500) / 6f / w, (444 - top) / 6f / h);

        // 도구를 닫아 틀이 커지면 배율은 그대로이고, 가운데 보이던 곳이 새 틀의 가운데에 온다.
        float centerX = (w / 2 + 500) / 6f / w;
        float centerY = (frame.getHeight() / 2f - top) / 6f / h;
        toolbar.setOpen(false);
        assertFrameMatches();
        assertEquals(full, frame.getWidth());
        w = video.getWidth();
        h = video.getHeight();
        assertTap(333, 444, centerX + (333 - w / 2) / 6f / w, centerY + (444 - frame.getHeight() / 2f) / 6f / h);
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
        float d = density();
        ToolLayout.Box pad = toolbar.getToolLayout().pad;
        touch(MotionEvent.ACTION_DOWN, (pad.x + 60) * d, (pad.y + 60) * d);
        touch(MotionEvent.ACTION_UP, (pad.x + 60) * d, (pad.y + 60) * d);
        settle();
        assertEquals("[move, down1, up1]", log());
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
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        // 영상 안 (200, 300)을 중심으로 6배: 왼쪽 위 모서리는 -1000, -1500만큼 간다.
        ViewportTransform viewport = get("viewport");
        viewport.zoomBy(6f, 200, video.getTop() + 300);
        call("applyViewportTransform");
        float centerX = (frame.getWidth() / 2f + 1000) / 6 / video.getWidth();
        float centerY = (frame.getHeight() / 2f - video.getTop() + 1500) / 6 / video.getHeight();
        HeldInput held = get("heldInput");
        held.text("쓰던 글");

        restart();
        assertTrue(toolbar.isActive(StreamToolbar.Modifier.CTRL));
        assertNotNull(get("previousPicture"));

        // 새 장면이 올 때까지는 누름도 글도 보내지 않는다.
        FakeCopy.result = PixelCopy.ERROR_SOURCE_NO_DATA;
        connect();
        touch(MotionEvent.ACTION_DOWN, 300, frame.getHeight() / 2f);
        touch(MotionEvent.ACTION_UP, 300, frame.getHeight() / 2f);
        settle();
        assertEquals("[]", log());
        FakeCopy.result = PixelCopy.SUCCESS;
        settle();
        assertNull(get("previousPicture"));
        assertEquals("[text:쓰던 글, keya2+0]", log());

        FakeBridge.log.clear();
        assertFrameMatches();
        touch(MotionEvent.ACTION_DOWN, frame.getWidth() / 2f, frame.getHeight() / 2f);
        touch(MotionEvent.ACTION_UP, frame.getWidth() / 2f, frame.getHeight() / 2f);
        settle();
        assertEquals(centerX, FakeBridge.x, 0.004f);
        assertEquals(centerY, FakeBridge.y, 0.004f);
    }
}
