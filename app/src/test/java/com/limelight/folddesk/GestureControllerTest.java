package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** density 1이므로 슬롭은 8px이다. */
public class GestureControllerTest {
    private static final float EPS = 0.05f;

    private static final class Task {
        final Runnable runnable;
        final long time;

        Task(Runnable runnable, long time) {
            this.runnable = runnable;
            this.time = time;
        }
    }

    /** 가짜 시계와 이벤트 기록. 버튼 짝이 어긋나면 바로 실패한다. */
    private final class FakeOutput implements GestureController.Output {
        final List<String> log = new ArrayList<>();
        final List<Task> tasks = new ArrayList<>();
        boolean cancelWorks = true;
        boolean left;
        float scrollX, scrollY;
        int transformChanges;
        int tapClicks;

        @Override
        public void moveMouse(float x, float y) {
            assertTrue(x >= 0 && x <= t.getContentWidth() && y >= 0 && y <= t.getContentHeight());
            log.add(String.format(Locale.ROOT, "move %.0f,%.0f", x, y));
        }

        @Override
        public void leftDown() {
            assertFalse("누름이 겹침", left);
            left = true;
            log.add("down");
        }

        @Override
        public void leftUp() {
            assertTrue("누르지 않았는데 뗌", left);
            left = false;
            log.add("up");
        }

        @Override
        public void tapClicked() {
            assertFalse("떼기 전에 탭을 알림", left);
            assertEquals("up", log.get(log.size() - 1));
            tapClicks++;
        }

        @Override
        public void rightClick() {
            assertFalse("왼쪽 버튼을 누른 채 우클릭", left);
            log.add("right");
        }

        @Override
        public void scroll(float dy, float dx) {
            assertFalse("왼쪽 버튼을 누른 채 휠", left);
            scrollY += dy;
            scrollX += dx;
            if (log.isEmpty() || !log.get(log.size() - 1).equals("scroll")) {
                log.add("scroll");
            }
        }

        @Override
        public void toggleKeyboard() {
            log.add("keyboard");
        }

        @Override
        public void transformChanged() {
            transformChanges++;
        }

        @Override
        public void schedule(Runnable r, long delayMs) {
            tasks.add(new Task(r, now + delayMs));
        }

        @Override
        public void cancel(Runnable r) {
            if (cancelWorks) {
                tasks.removeIf(task -> task.runnable == r);
            }
        }
    }

    private final ViewportTransform t = new ViewportTransform();
    private final FakeOutput out = new FakeOutput();
    private final Map<Integer, float[]> fingers = new TreeMap<>();
    private GestureController g;
    private long now;

    @Before
    public void setUp() {
        t.setViewport(1000, 2000);
        t.setContent(0, 0, 1000, 2000);
        g = new GestureController(t, out, 1f);
        now = 10_000;
    }

    private void advance(long ms) {
        long end = now + ms;
        while (true) {
            Task next = null;
            for (Task task : out.tasks) {
                if (task.time <= end && (next == null || task.time < next.time)) {
                    next = task;
                }
            }
            if (next == null) {
                break;
            }
            out.tasks.remove(next);
            now = Math.max(now, next.time);
            next.runnable.run();
        }
        now = end;
    }

    private void down(int id, float x, float y) {
        fingers.put(id, new float[]{x, y});
        g.onDown(id, x, y, now);
    }

    private void sendMove() {
        int[] ids = new int[fingers.size()];
        float[] xs = new float[ids.length];
        float[] ys = new float[ids.length];
        int i = 0;
        for (Map.Entry<Integer, float[]> e : fingers.entrySet()) {
            ids[i] = e.getKey();
            xs[i] = e.getValue()[0];
            ys[i++] = e.getValue()[1];
        }
        g.onMove(ids, xs, ys, now);
    }

    /** x0,y0,x1,y1,... 을 손가락 번호 순서대로 적용한다. */
    private void move(float... xy) {
        int i = 0;
        for (float[] p : fingers.values()) {
            p[0] = xy[i++];
            p[1] = xy[i++];
        }
        sendMove();
    }

    private void up(int id) {
        float[] p = fingers.remove(id);
        g.onUp(id, p[0], p[1], now);
    }

    private void tap(float x, float y) {
        down(1, x, y);
        advance(60);
        up(1);
    }

    private void assertLog(String... expected) {
        assertEquals(Arrays.asList(expected), out.log);
    }

    // ---- 탭 알림 ----

    @Test
    public void tapIsReportedAfterRelease() {
        tap(300, 400);
        advance(39);
        assertEquals(0, out.tapClicks);
        advance(1);
        assertEquals(1, out.tapClicks);
        advance(1000);
        assertEquals(1, out.tapClicks);
    }

    @Test
    public void doubleTapReportsEachFinishedClick() {
        tap(300, 400);
        advance(100);
        tap(300, 400);
        advance(100);
        assertEquals(2, out.tapClicks);
    }

    @Test
    public void quickDoubleTapReportsOnlyLastClick() {
        tap(300, 400);
        advance(20);
        tap(300, 400);
        assertEquals(0, out.tapClicks);
        advance(100);
        assertEquals(1, out.tapClicks);
    }

    @Test
    public void dragIsNotReported() {
        down(1, 300, 400);
        advance(100);
        move(400, 400);
        up(1);
        advance(1000);
        assertLog("move 300,400", "down", "move 400,400", "move 400,400", "up");
        assertEquals(0, out.tapClicks);
    }

    @Test
    public void dragRightAfterTapIsNotReported() {
        tap(300, 400);
        advance(20);
        down(1, 300, 400);
        advance(100);
        move(400, 400);
        up(1);
        advance(1000);
        assertEquals(0, out.tapClicks);
    }

    @Test
    public void longPressAndMultiFingerGesturesAreNotReported() {
        down(1, 300, 400);
        advance(600);
        up(1);
        advance(1000);

        down(1, 400, 400); // 핀치
        down(2, 600, 400);
        advance(20);
        move(300, 400, 700, 400);
        up(1);
        up(2);
        advance(1000);
        assertTrue(t.getScale() > 1f);

        down(1, 400, 400); // 두 손가락 탭(우클릭)
        down(2, 600, 400);
        advance(60);
        up(1);
        up(2);
        advance(1000);
        assertEquals(0, out.tapClicks);
    }

    @Test
    public void trackpadTapIsReportedButCursorMoveIsNot() {
        g.setTrackpadMode(true);
        down(1, 300, 400);
        advance(20);
        move(400, 400);
        up(1);
        advance(1000);
        assertEquals(0, out.tapClicks);
        tap(300, 400);
        advance(40);
        assertEquals(1, out.tapClicks);
    }

    @Test
    public void cancelledClickIsNotReported() {
        tap(300, 400);
        g.onCancel();
        advance(1000);
        assertFalse(out.left);
        assertEquals(0, out.tapClicks);
    }

    // ---- 탭 ----

    @Test
    public void tapClicksOnReleaseAndHoldsFortyMs() {
        down(1, 300, 400);
        advance(60);
        assertLog();
        up(1);
        assertLog("move 300,400", "down");
        advance(39);
        assertTrue(out.left);
        advance(1);
        assertLog("move 300,400", "down", "up");
        advance(1000);
        assertEquals(3, out.log.size());
        assertEquals(300, g.getLastContentX(), EPS);
        assertEquals(400, g.getLastContentY(), EPS);
    }

    @Test
    public void tapInZoomedViewHitsContent() {
        t.zoomBy(2f, 1000, 2000);
        tap(300, 400);
        assertLog("move 650,1200", "down");
    }

    @Test
    public void slowPressIsClickInDirectModeOnly() {
        down(1, 300, 400);
        advance(499);
        up(1);
        assertLog("move 300,400", "down");
        advance(1000);
        out.log.clear();
        g.setTrackpadMode(true);
        down(1, 300, 400);
        advance(301);
        up(1);
        advance(1000);
        assertLog();
    }

    @Test
    public void jitterWithinSlopIsStillTapAtDownPosition() {
        down(1, 300, 400);
        advance(100);
        move(305, 405);
        up(1);
        assertLog("move 300,400", "down");
    }

    @Test
    public void doubleTapUsesFirstTapPosition() {
        tap(300, 400);
        advance(150);
        tap(325, 420);
        advance(100);
        assertLog("move 300,400", "down", "up", "move 300,400", "down", "up");
        tap(310, 380);
        advance(100);
        assertEquals("move 300,400", out.log.get(6));
    }

    @Test
    public void farOrLateSecondTapUsesOwnPosition() {
        tap(300, 400);
        advance(150);
        tap(341, 400);
        advance(301);
        tap(350, 400);
        advance(100);
        assertLog("move 300,400", "down", "up", "move 341,400", "down", "up",
                "move 350,400", "down", "up");
    }

    @Test
    public void quickSecondTapReleasesFirst() {
        tap(300, 400);
        advance(10);
        down(1, 300, 400);
        advance(10);
        up(1);
        assertLog("move 300,400", "down", "up", "move 300,400", "down");
        advance(39);
        assertTrue(out.left);
        advance(1);
        assertFalse(out.left);
    }

    // ---- 길게 누르기 ----

    @Test
    public void longPressSendsOnlyRightClick() {
        down(1, 300, 400);
        advance(499);
        assertLog();
        advance(1);
        assertLog("move 300,400", "right");
        advance(300);
        move(600, 800);
        up(1);
        advance(1000);
        assertLog("move 300,400", "right");
    }

    @Test
    public void longPressSurvivesLateTimer() {
        down(1, 300, 400);
        now += 520; // 예약 작업이 아직 실행되지 않음
        up(1);
        advance(1000);
        assertLog("move 300,400", "right");
    }

    @Test
    public void secondFingerDuringHoldNeverPressesLeft() {
        for (long hold : new long[]{100, 200, 350, 499}) {
            out.log.clear();
            down(1, 300, 400);
            advance(hold);
            down(2, 500, 400);
            advance(20);
            move(300, 440, 500, 440);
            advance(20);
            move(300, 480, 500, 480);
            up(2);
            move(300, 700);
            advance(700);
            up(1);
            advance(1000);
            assertLog("move 400,400", "scroll");
        }
    }

    @Test
    public void secondFingerDuringHoldWithoutMoveDoesNothing() {
        down(1, 300, 400);
        advance(400);
        down(2, 500, 400);
        advance(50);
        up(2);
        up(1);
        advance(1000);
        assertLog();
    }

    // ---- 끌기 ----

    @Test
    public void dragPressesAtStartPoint() {
        down(1, 300, 400);
        advance(100);
        move(330, 400);
        assertLog("move 300,400", "down", "move 330,400");
        move(400, 500);
        up(1);
        assertLog("move 300,400", "down", "move 330,400", "move 400,500", "move 400,500", "up");
    }

    @Test
    public void dragWaitsForEightyMs() {
        down(1, 300, 400);
        advance(79);
        move(330, 400);
        assertLog();
        advance(1);
        move(340, 400);
        assertLog("move 300,400", "down", "move 340,400");
    }

    @Test
    public void shortFlickDoesNothing() {
        down(1, 300, 400);
        advance(50);
        move(360, 400);
        up(1);
        advance(1000);
        assertLog();
    }

    @Test
    public void slopCrossedWithoutMoreEventsNeverPressesByTime() {
        down(1, 300, 400);
        advance(50);
        move(360, 400);
        advance(2000);
        assertLog();
    }

    @Test
    public void extraFingersDuringDragAreIgnored() {
        down(1, 300, 400);
        advance(100);
        move(330, 400);
        down(2, 600, 600);
        move(340, 400, 700, 900);
        up(2);
        move(350, 400);
        assertTrue(out.left);
        down(2, 600, 600);
        up(1);
        assertFalse(out.left);
        out.log.clear();
        move(900, 900);
        up(2);
        advance(1000);
        assertLog();
        assertEquals(1f, t.getScale(), 0f);
    }

    @Test
    public void dragRightAfterTapReleasesClickFirst() {
        tap(300, 400);
        down(1, 300, 400);
        now += 85; // 클릭 해제 예약이 늦어진 경우
        move(350, 400);
        assertLog("move 300,400", "down", "up", "move 300,400", "down", "move 350,400");
        advance(100);
        assertTrue("늦은 해제가 끌기를 끊으면 안 됨", out.left);
        up(1);
        assertFalse(out.left);
    }

    // ---- 두 손가락 ----

    private void twoDown() {
        down(1, 400, 1000);
        advance(10);
        down(2, 600, 1000);
        advance(10);
    }

    @Test
    public void parallelDragScrollsAtScaleOne() {
        twoDown();
        move(400, 1010, 600, 1010);
        move(400, 1050, 600, 1050);
        assertLog("move 500,1000", "scroll");
        assertEquals(42, out.scrollY, EPS); // 슬롭 8을 뺀 값, 손가락 방향 부호
        assertEquals(0, out.scrollX, EPS);
        move(300, 1050, 700, 1050); // 휠로 판정된 뒤에는 핀치로 바뀌지 않음
        assertEquals(1f, t.getScale(), 0f);
    }

    @Test
    public void parallelDragPansWhenZoomed() {
        t.zoomBy(2f, 500, 1000);
        twoDown();
        move(430, 1040, 630, 1040); // 50px, 슬롭을 빼면 42px
        assertEquals(-500 + 30 * 42 / 50f, t.getTranslationX(), EPS);
        assertEquals(-1000 + 40 * 42 / 50f, t.getTranslationY(), EPS);
        assertLog();
        assertTrue(out.transformChanges > 0);
    }

    @Test
    public void parallelDragPansWithKeyboard() {
        t.setBottomInset(800);
        twoDown();
        move(400, 900, 600, 900);
        assertEquals(-92, t.getTranslationY(), EPS);
        assertLog();
    }

    @Test
    public void pinchZoomsAroundCenter() {
        twoDown();
        move(395, 1000, 605, 1000);
        move(300, 1000, 700, 1000);
        assertEquals(400f / 208f, t.getScale(), 0.001f);
        assertEquals(500, t.toContentX(500), EPS);
        assertEquals(1000, t.toContentY(1000), EPS);
        assertLog();
    }

    @Test
    public void pinchFollowsMovingCenter() {
        t.zoomBy(2f, 500, 1000);
        twoDown();
        move(390, 1000, 610, 1000);
        float cx = t.toContentX(500);
        float cy = t.toContentY(1000);
        move(400, 1060, 700, 1060);
        assertEquals(cx, t.toContentX(550), EPS);
        assertEquals(cy, t.toContentY(1060), EPS);
    }

    @Test
    public void panBecomesPinchAfterDoubleSlop() {
        t.zoomBy(2f, 500, 1000);
        twoDown();
        move(400, 1030, 600, 1030);
        move(392, 1030, 608, 1030); // 거리 변화 16: 아직 이동
        assertEquals(2f, t.getScale(), 0f);
        move(380, 1030, 620, 1030);
        assertEquals(2f * 240 / 216, t.getScale(), 0.001f);
    }

    @Test
    public void remainingFingerAfterPinchIsIgnored() {
        twoDown();
        move(300, 1000, 700, 1000);
        up(2);
        float scale = t.getScale();
        float x = t.getTranslationX();
        advance(100);
        move(100, 300);
        advance(1000);
        down(3, 800, 800);
        move(100, 200, 900, 900);
        up(3);
        up(1);
        advance(1000);
        assertLog();
        assertEquals(scale, t.getScale(), 0f);
        assertEquals(x, t.getTranslationX(), 0f);
        tap(0, 0); // 다음 동작은 정상
        assertTrue(out.left);
    }

    @Test
    public void twoFingerTapRightClicksAtCenter() {
        twoDown();
        advance(80);
        up(1);
        assertLog();
        advance(20);
        up(2);
        advance(1000);
        assertLog("move 500,1000", "right");
    }

    @Test
    public void slowTwoFingerTapDoesNothing() {
        twoDown();
        advance(300);
        up(1);
        up(2);
        advance(1000);
        assertLog();
    }

    @Test
    public void rotatingFingersIsNotTap() {
        twoDown();
        move(402, 1012, 598, 988);
        up(1);
        up(2);
        assertLog();
    }

    // ---- 세 손가락 ----

    @Test
    public void threeFingerTapTogglesKeyboard() {
        twoDown();
        down(3, 500, 1100);
        advance(80);
        up(2);
        up(1);
        up(3);
        advance(1000);
        assertLog("keyboard");
    }

    @Test
    public void threeFingerDragAlwaysScrolls() {
        t.zoomBy(2f, 500, 1000);
        float y = t.getTranslationY();
        twoDown();
        down(3, 800, 1000);
        move(400, 960, 600, 960, 800, 960);
        move(400, 940, 600, 940, 800, 940);
        assertLog("move 550,1000", "scroll");
        assertEquals(-52, out.scrollY, EPS);
        assertEquals(y, t.getTranslationY(), 0f);
        up(3);
        move(400, 700, 600, 700);
        assertEquals(-52, out.scrollY, EPS);
    }

    @Test
    public void fourFingersDoNothing() {
        twoDown();
        down(3, 800, 1000);
        down(4, 900, 1000);
        advance(50);
        for (int id = 1; id <= 4; id++) {
            up(id);
        }
        advance(1000);
        assertLog();
    }

    // ---- 취소와 비정상 순서 ----

    @Test
    public void cancelReleasesDrag() {
        down(1, 300, 400);
        advance(100);
        move(330, 400);
        assertTrue(out.left);
        g.onCancel();
        fingers.clear();
        assertFalse(out.left);
        advance(1000);
        assertFalse(out.log.contains("right"));
    }

    @Test
    public void cancelReleasesPendingClickAndLongPress() {
        tap(300, 400);
        down(1, 300, 400);
        g.onCancel();
        fingers.clear();
        assertLog("move 300,400", "down", "up");
        advance(1000);
        assertLog("move 300,400", "down", "up");
        tap(320, 400); // 취소 뒤에는 두 번 탭으로 잇지 않음
        assertEquals("move 320,400", out.log.get(3));
    }

    @Test
    public void lostUpEventReleasesButton() {
        down(1, 300, 400);
        advance(100);
        move(330, 400);
        g.onDown(1, 500, 500, now);
        assertFalse(out.left);
        g.onUp(1, 500, 500, now + 50);
        assertTrue(out.left);
        advance(40);
        assertFalse(out.left);
        g.onUp(9, 0, 0, now);
    }

    @Test
    public void fingerMissingFromMoveReleasesButton() {
        down(1, 300, 400);
        advance(100);
        move(330, 400);
        g.onMove(new int[0], new float[0], new float[0], now);
        assertFalse(out.left);
    }

    @Test
    public void modeChangeDuringDragReleasesButton() {
        down(1, 300, 400);
        advance(100);
        move(330, 400);
        g.setTrackpadMode(true);
        assertTrue(g.isTrackpadMode());
        assertFalse(out.left);
        out.log.clear();
        move(500, 500);
        up(1);
        advance(1000);
        assertLog();
    }

    // ---- 트랙패드 ----

    @Test
    public void trackpadStartsAtCenterAndMovesRelatively() {
        g.setTrackpadMode(true);
        assertEquals(500, g.getLastContentX(), 0f);
        assertEquals(1000, g.getLastContentY(), 0f);
        down(1, 100, 100);
        advance(100);
        move(118, 100); // 슬롭을 빼면 10px → 12
        assertLog("move 512,1000");
        move(118, 150);
        assertLog("move 512,1000", "move 512,1060");
        up(1);
        tap(900, 1900);
        advance(40);
        assertLog("move 512,1000", "move 512,1060", "move 512,1060", "down", "up");
    }

    @Test
    public void trackpadSpeedFollowsScaleAndViewFollowsCursor() {
        g.setTrackpadMode(true);
        t.zoomBy(2f, 500, 1000); // 보이는 영역 250~750
        down(1, 100, 100);
        advance(100);
        move(208, 100); // 100px → 60
        assertLog("move 560,1000");
        assertEquals(0, out.transformChanges);
        move(608, 100); // 400px → 240, 커서 800은 화면 밖
        assertEquals(800, g.getLastContentX(), EPS);
        assertEquals(1, out.transformChanges);
        assertEquals(1000 - 24, t.getTranslationX() + 800 * 2, EPS);
    }

    @Test
    public void trackpadCursorStaysInContent() {
        g.setTrackpadMode(true);
        down(1, 900, 900);
        advance(100);
        move(0, 900);
        assertEquals(0, g.getLastContentX(), 0f);
    }

    @Test
    public void trackpadTapThenDragHoldsLeft() {
        g.setTrackpadMode(true);
        tap(200, 200);
        advance(100);
        out.log.clear();
        down(1, 210, 200);
        advance(100);
        move(228, 200);
        assertLog("move 500,1000", "down", "move 512,1000");
        up(1);
        assertLog("move 500,1000", "down", "move 512,1000", "up");
    }

    @Test
    public void trackpadRightClicksAtCursor() {
        g.setTrackpadMode(true);
        down(1, 100, 100);
        advance(500);
        up(1);
        assertLog("move 500,1000", "right");
        twoDown();
        up(1);
        up(2);
        assertLog("move 500,1000", "right", "move 500,1000", "right");
    }

    @Test
    public void wheelPointsCursorOnceAndKeepsLastPosition() {
        tap(300, 400);
        advance(400);
        out.log.clear();
        twoDown();
        move(400, 1030, 600, 1030);
        move(400, 1060, 600, 1060);
        up(1);
        up(2);
        twoDown();
        down(3, 800, 1000);
        move(400, 960, 600, 960, 800, 960);
        move(400, 940, 600, 940, 800, 940);
        assertLog("move 500,1000", "scroll", "move 600,1000", "scroll");
        assertEquals(300, g.getLastContentX(), EPS);
        assertEquals(400, g.getLastContentY(), EPS);
    }

    @Test
    public void trackpadWheelDoesNotMoveCursor() {
        g.setTrackpadMode(true);
        twoDown();
        move(400, 1030, 600, 1030);
        up(1);
        up(2);
        twoDown();
        down(3, 800, 1000);
        move(400, 960, 600, 960, 800, 960);
        assertLog("scroll");
    }

    @Test
    public void trackpadFlickMovesCursorImmediately() {
        g.setTrackpadMode(true);
        down(1, 100, 100);
        advance(10);
        move(107, 100);
        assertLog();
        move(118, 100);
        assertLog("move 512,1000");
        advance(10);
        up(1);
        assertLog("move 512,1000");
    }

    @Test
    public void trackpadFlickRightAfterTapMovesWithoutPressing() {
        g.setTrackpadMode(true);
        tap(100, 100);
        advance(100);
        out.log.clear();
        down(1, 100, 100);
        advance(40);
        move(118, 100);
        assertLog();
        up(1);
        advance(1000);
        assertLog("move 512,1000");
    }

    @Test
    public void secondFingerDuringCursorMoveStartsTwoFingerGesture() {
        g.setTrackpadMode(true);
        down(1, 400, 1000);
        advance(200);
        move(418, 1000);
        down(2, 618, 1000);
        move(418, 1050, 618, 1050);
        assertLog("move 512,1000", "scroll");
        assertEquals(42, out.scrollY, EPS);
        up(2);
        move(700, 700);
        up(1);
        assertLog("move 512,1000", "scroll");

        down(1, 400, 1000);
        move(418, 1000);
        down(2, 618, 1000);
        move(318, 1000, 718, 1000);
        assertEquals(400f / 208f, t.getScale(), 0.001f);
    }

    @Test
    public void secondFingerTouchDuringCursorMoveIsNotRightClick() {
        g.setTrackpadMode(true);
        down(1, 400, 1000);
        move(418, 1000);
        down(2, 618, 1000);
        advance(50);
        up(2);
        up(1);
        advance(1000);
        assertLog("move 512,1000");
    }

    @Test
    public void secondFingerDuringTrackpadButtonDragIsIgnored() {
        g.setTrackpadMode(true);
        tap(200, 200);
        advance(100);
        down(1, 200, 200);
        advance(100);
        move(218, 200);
        down(2, 400, 200);
        move(218, 300, 400, 300);
        assertTrue(out.left);
        assertFalse(out.log.contains("scroll"));
        up(1);
        assertFalse(out.left);
        up(2);
    }

    // ---- 무작위 ----

    @Test
    public void randomEventsKeepButtonsPaired() {
        int presses = 0;
        for (int seed = 0; seed < 300; seed++) {
            Random r = new Random(seed);
            out.cancelWorks = seed % 3 != 0; // 취소가 늦어 예약 작업이 그대로 실행되는 경우 포함
            for (int step = 0; step < 400; step++) {
                int action = r.nextInt(100);
                int id = r.nextInt(4);
                if (action < 25) {
                    down(id, r.nextInt(1000), r.nextInt(2000)); // 같은 번호 중복 포함
                } else if (action < 55) {
                    int range = r.nextBoolean() ? 10 : 200;
                    for (float[] p : fingers.values()) {
                        p[0] += r.nextInt(range) - range / 2f;
                        p[1] += r.nextInt(range) - range / 2f;
                    }
                    sendMove();
                } else if (action < 80) {
                    if (fingers.containsKey(id)) {
                        up(id);
                    } else {
                        g.onUp(id, 0, 0, now);
                    }
                } else if (action < 82) {
                    g.onCancel();
                    fingers.clear();
                    assertFalse(out.left);
                } else if (action < 84) {
                    g.setTrackpadMode(r.nextBoolean());
                } else if (action < 86) {
                    t.setBottomInset(r.nextBoolean() ? 0 : 700);
                } else if (action < 88 && !fingers.isEmpty()) {
                    fingers.remove(fingers.keySet().iterator().next()); // 뗌 유실
                    sendMove();
                }
                if (r.nextInt(4) == 0) {
                    now += r.nextInt(100); // 예약 작업이 밀린 상태
                } else {
                    advance(r.nextInt(200));
                }
            }
            for (int id : new ArrayList<>(fingers.keySet())) {
                up(id);
            }
            advance(2000);
            assertFalse("seed " + seed, out.left);
            for (String s : out.log) {
                presses += s.equals("down") ? 1 : 0;
            }
            out.log.clear();
        }
        assertTrue("누름이 거의 없으면 검사가 의미 없음: " + presses, presses > 1000);
    }

    // ---- 펜과 섞인 입력 ----

    @Test
    public void newTouchRecoversFromMissedLift() {
        down(1, 300, 400);
        advance(60);
        fingers.clear(); // 펜이 끼어들어 뗌 이벤트가 오지 않음
        g.cancelStalePointers();
        advance(1000);
        assertLog();

        down(0, 500, 600);
        advance(60);
        up(0);
        advance(100);
        assertLog("move 500,600", "down", "up");
    }

    @Test
    public void newTouchKeepsDoubleTap() {
        tap(300, 400);
        advance(100);
        g.cancelStalePointers();
        tap(306, 404);
        advance(100);
        assertLog("move 300,400", "down", "up", "move 300,400", "down", "up");
    }

    @Test
    public void penPositionIsRemembered() {
        g.setLastContent(120, 340);
        assertEquals(120, g.getLastContentX(), EPS);
        assertEquals(340, g.getLastContentY(), EPS);
    }

    // ---- 영상과 떨어진 트랙패드 ----

    @Test
    public void detachedPadAlwaysScrollsWithTwoFingers() {
        g.setDetachedPad();
        t.zoomBy(3f, 500, 1000);
        float x = t.getTranslationX();
        float y = t.getTranslationY();
        down(1, 100, 100);
        down(2, 200, 100);
        advance(16);
        move(100, 200, 200, 200);
        assertLog("scroll");
        assertEquals(92f, out.scrollY, EPS);
        assertEquals(x, t.getTranslationX(), EPS);
        assertEquals(y, t.getTranslationY(), EPS);
    }

    @Test
    public void detachedPadZoomsAroundTheCursor() {
        g.setDetachedPad();
        g.setLastContent(250, 700);
        down(1, 100, 100);
        down(2, 200, 100);
        advance(16);
        move(50, 100, 250, 100);
        assertTrue(t.isZoomed());
        assertEquals(250, t.toScreenX(250), 0.5f);
        assertEquals(700, t.toScreenY(700), 0.5f);
    }

    @Test
    public void detachedPadMovesAndClicksAtTheSharedCursor() {
        g.setDetachedPad();
        g.setLastContent(300, 400);
        tap(20, 20);
        advance(1000);
        assertLog("move 300,400", "down", "up");
    }

    @Test
    public void rememberedPositionFollowsTheResizedVideo() {
        tap(400, 1000);
        advance(1000);
        t.setLayout(500, 1000, 0, 0, 500, 1000, 0, 0);
        g.contentResized(0.5f, 0.5f);
        assertEquals(200, g.getLastContentX(), EPS);
        assertEquals(500, g.getLastContentY(), EPS);
    }

    // ---- 영상 밖의 검은 자리 ----

    @Test
    public void blackAreaNeitherClicksNorDrags() {
        t.setContent(0, 700, 1000, 560);
        tap(500, 300);
        advance(1000);
        down(1, 500, 300);
        advance(1000);
        up(1);
        down(1, 500, 300);
        advance(100);
        move(500, 900);
        advance(100);
        up(1);
        down(1, 400, 300);
        down(2, 600, 300);
        advance(50);
        up(1);
        up(2);
        advance(1000);
        assertLog();
        assertFalse(g.hasLastContent());
    }

    @Test
    public void blackAreaStillTakesPinchesAndTheEdgeIsForgiving() {
        t.setContent(0, 700, 1000, 560);
        tap(500, 690);
        advance(1000);
        assertLog("move 500,0", "down", "up");
        out.log.clear();
        down(1, 400, 300);
        advance(200);
        down(2, 600, 300);
        move(200, 300, 800, 300);
        assertTrue(t.getScale() > 2f);
        up(1);
        up(2);
        advance(1000);
        assertLog();
    }

    @Test
    public void wheelFromTheBlackAreaIsNotSent() {
        t.setContent(0, 700, 1000, 560);
        down(1, 400, 300);
        down(2, 600, 300);
        move(400, 450, 600, 450);
        move(400, 800, 600, 800);
        up(1);
        up(2);
        advance(1000);
        assertLog();
        // 영상에서 시작하면 보내고, 확대한 뒤에는 검은 자리에서 시작해도 옮겨진다.
        down(1, 400, 900);
        down(2, 600, 900);
        move(400, 1000, 600, 1000);
        up(1);
        up(2);
        assertTrue(out.log.toString(), out.log.stream().anyMatch(s -> s.startsWith("scroll")));
        out.log.clear();
        t.zoomBy(1.5f, 500, 980);
        float x = t.getTranslationX();
        down(1, 400, 200);
        down(2, 600, 200);
        move(300, 200, 500, 200);
        up(1);
        up(2);
        assertTrue(t.getTranslationX() < x);
        assertLog();
    }

    @Test
    public void trackpadModeWorksOnTheBlackArea() {
        t.setContent(0, 700, 1000, 560);
        g.setTrackpadMode(true);
        g.setLastContent(300, 200);
        tap(500, 300);
        advance(1000);
        assertLog("move 300,200", "down", "up");
    }
}
