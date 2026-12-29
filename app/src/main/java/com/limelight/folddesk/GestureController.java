package com.limelight.folddesk;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 손가락 터치를 마우스 동작, 확대, 이동, 휠로 바꾼다. 입력은 화면 좌표이고 안드로이드 API에
 * 의존하지 않는다. 모든 호출(예약 작업 포함)은 같은 스레드에서 해야 한다.
 *
 * <p>왼쪽 버튼은 의도가 확정된 뒤에만 누른다. 시간이 지났다는 이유만으로 누르지 않는다.
 */
public final class GestureController {
    public interface Output {
        /** 콘텐츠 기준 절대 좌표. */
        void moveMouse(float contentX, float contentY);

        void leftDown();

        void leftUp();

        /** 한 손가락 탭 클릭의 왼쪽 버튼까지 뗐고, 그 사이 새로 닿은 손가락이 없다. */
        void tapClicked();

        void rightClick();

        /** 화면 px. 부호는 손가락이 움직인 방향 그대로다. */
        void scroll(float dyPx, float dxPx);

        void toggleKeyboard();

        /** ViewportTransform이 바뀌었으니 뷰에 반영한다. */
        void transformChanged();

        void schedule(Runnable r, long delayMs);

        void cancel(Runnable r);
    }

    private static final float SLOP_DP = 8f;
    private static final float DOUBLE_TAP_DISTANCE_DP = 40f;
    private static final float CURSOR_EDGE_DP = 24f;
    /** 영상 밖의 검은 자리라도 이만큼 가까우면 영상 가장자리를 누른 것으로 본다. */
    public static final float OUTSIDE_DP = 24f;
    private static final float TRACKPAD_SPEED = 1.2f;
    private static final long LONG_PRESS_MS = 500;
    private static final long DRAG_MIN_MS = 80;
    private static final long TAP_MAX_MS = 300;
    public static final long DOUBLE_TAP_GAP_MS = 300;
    private static final long CLICK_HOLD_MS = 40;

    private enum Phase {
        IDLE,
        /** 한 손가락, 의도 미정. */
        ONE_PENDING,
        /** 왼쪽 버튼을 누른 끌기. */
        DRAG,
        /** 트랙패드 커서 이동. */
        CURSOR,
        TWO_PENDING,
        PINCH,
        PAN,
        TWO_WHEEL,
        THREE_PENDING,
        THREE_WHEEL,
        /** 두·세 손가락 탭 후보에서 손가락을 떼는 중. */
        LIFTING,
        /** 모든 손가락을 뗄 때까지 무시. */
        IGNORE
    }

    private static final class Pointer {
        final float downX, downY;
        float x, y;

        Pointer(float x, float y) {
            downX = this.x = x;
            downY = this.y = y;
        }
    }

    private final ViewportTransform transform;
    private final Output output;
    private float slop;
    private float doubleTapDistance;
    private float cursorEdge;
    private float outsideMargin;

    private final Map<Integer, Pointer> pointers = new LinkedHashMap<>();
    private Phase phase = Phase.IDLE;
    private boolean trackpadMode;
    /** 영상 밖에 따로 있는 트랙패드의 입력인가. */
    private boolean detachedPad;

    // 마지막으로 PC에 보낸 위치(휠을 위한 이동은 제외)
    private boolean hasLast;
    private float lastX, lastY;

    // 버튼과 예약 작업
    private boolean leftHeld;
    private Runnable pendingLeftUp;
    private Runnable pendingLongPress;

    // 첫 손가락
    private int primaryId;
    private long downTime;
    private float downContentX, downContentY;
    private boolean slopExceeded;
    private boolean followsTap;
    /** 직접 터치가 영상 밖의 검은 자리에서 시작했다. 누르지 않고, 두 손가락 확대·이동만 받는다. */
    private boolean outside;
    private float anchorX, anchorY; // 트랙패드 이동량의 기준점(화면)

    // 직전 탭. 연속 탭은 첫 탭의 위치를 유지한다.
    private boolean hasTap;
    private long tapUpTime;
    private float tapScreenX, tapScreenY, tapContentX, tapContentY;

    // 두·세 손가락
    private int tapFingers;
    private boolean multiMoved;
    private float startCenterX, startCenterY, startDistance;
    private float prevCenterX, prevCenterY, prevDistance;

    public GestureController(ViewportTransform transform, Output output, float density) {
        this.transform = transform;
        this.output = output;
        setDensity(density);
    }

    /** 화면 밀도가 바뀌면 손가락 거리의 기준도 바꾼다. */
    public void setDensity(float density) {
        slop = SLOP_DP * density;
        doubleTapDistance = DOUBLE_TAP_DISTANCE_DP * density;
        cursorEdge = CURSOR_EDGE_DP * density;
        outsideMargin = OUTSIDE_DP * density;
    }

    public void setTrackpadMode(boolean enabled) {
        if (trackpadMode == enabled) {
            return;
        }
        abort();
        trackpadMode = enabled;
    }

    /**
     * 영상과 떨어진 트랙패드에 쓴다. 트랙패드 모드의 규칙을 그대로 쓰되, 손가락 위치가 영상 위의 자리가
     * 아니므로 두 손가락 끌기는 늘 휠이고 확대는 커서를 중심으로 한다.
     */
    public void setDetachedPad() {
        setTrackpadMode(true);
        detachedPad = true;
    }

    public boolean isTrackpadMode() {
        return trackpadMode;
    }

    /** 클릭하거나 커서를 옮긴 적이 있는가. */
    public boolean hasLastContent() {
        return hasLast;
    }

    /** 마지막 클릭·끌기·커서 위치. 아직 없으면 콘텐츠 가운데. 휠 위치는 포함하지 않는다. */
    public float getLastContentX() {
        float width = transform.getContentWidth();
        return hasLast ? clamp(lastX, width) : width / 2f;
    }

    public float getLastContentY() {
        float height = transform.getContentHeight();
        return hasLast ? clamp(lastY, height) : height / 2f;
    }

    public void onDown(int pointerId, float x, float y, long timeMs) {
        if (pointers.containsKey(pointerId)) {
            onCancel(); // 뗌 이벤트를 놓친 경우
        }
        fireLongPressIfDue(timeMs);
        pointers.put(pointerId, new Pointer(x, y));

        switch (phase) {
            case IDLE:
                beginOne(pointerId, x, y, timeMs);
                break;
            case ONE_PENDING:
                cancelLongPress();
                hasTap = false;
                multiMoved = slopExceeded;
                beginMulti(Phase.TWO_PENDING, 2);
                break;
            case CURSOR: // 버튼을 누르지 않았으므로 두 손가락 동작으로 넘어간다.
                multiMoved = true;
                beginMulti(Phase.TWO_PENDING, 2);
                break;
            case TWO_PENDING:
                beginMulti(Phase.THREE_PENDING, 3);
                break;
            case THREE_PENDING:
            case LIFTING:
                phase = Phase.IGNORE;
                break;
            default:
                break; // 이미 시작된 동작은 나중에 닿은 손가락을 무시한다.
        }
    }

    public void onMove(int[] pointerIds, float[] xs, float[] ys, long timeMs) {
        if (dropMissingPointers(pointerIds)) {
            abort();
            return;
        }
        fireLongPressIfDue(timeMs);
        for (int i = 0; i < pointerIds.length; i++) {
            updatePointer(pointerIds[i], xs[i], ys[i]);
        }
        process(timeMs);
    }

    public void onUp(int pointerId, float x, float y, long timeMs) {
        if (!pointers.containsKey(pointerId)) {
            return;
        }
        fireLongPressIfDue(timeMs);
        updatePointer(pointerId, x, y);

        switch (phase) {
            case ONE_PENDING:
                process(timeMs); // 마지막 이동으로 끌기가 확정될 수 있다.
                cancelLongPress();
                if (phase == Phase.ONE_PENDING) {
                    finishOne(timeMs);
                } else {
                    releaseLeft();
                }
                phase = Phase.IGNORE;
                break;
            case DRAG:
            case CURSOR:
                if (pointerId == primaryId) {
                    process(timeMs);
                    releaseLeft();
                    phase = Phase.IGNORE;
                }
                break;
            case TWO_PENDING:
            case THREE_PENDING:
                phase = Phase.LIFTING;
                break;
            case PINCH:
            case PAN:
            case TWO_WHEEL:
            case THREE_WHEEL:
                if (isGesturePointer(pointerId)) {
                    phase = Phase.IGNORE;
                }
                break;
            default:
                break;
        }

        pointers.remove(pointerId);
        if (pointers.isEmpty()) {
            if (phase == Phase.LIFTING) {
                finishMultiTap(timeMs);
            }
            phase = Phase.IDLE;
        }
    }

    public void onCancel() {
        pointers.clear();
        abort();
    }

    /** 새 터치가 시작될 때 부른다. 뗌을 받지 못한 손가락이 있으면 그 동작을 취소한다. */
    public void cancelStalePointers() {
        if (!pointers.isEmpty()) {
            onCancel();
        }
    }

    /** 펜·마우스처럼 이 클래스를 거치지 않은 클릭 위치를 알려 준다(콘텐츠 좌표). */
    public void setLastContent(float x, float y) {
        hasLast = true;
        lastX = x;
        lastY = y;
    }

    /** 영상 자리의 크기가 바뀌면 기억한 위치도 같은 비율로 바꾼다. */
    public void contentResized(float ratioX, float ratioY) {
        lastX *= ratioX;
        lastY *= ratioY;
        tapContentX *= ratioX;
        tapContentY *= ratioY;
        downContentX *= ratioX;
        downContentY *= ratioY;
    }

    // ---- 한 손가락 ----

    private void beginOne(int pointerId, float x, float y, long timeMs) {
        phase = Phase.ONE_PENDING;
        primaryId = pointerId;
        downTime = timeMs;
        downContentX = transform.toContentX(x);
        downContentY = transform.toContentY(y);
        slopExceeded = false;
        followsTap = hasTap
                && timeMs - tapUpTime <= DOUBLE_TAP_GAP_MS
                && distance(x, y, tapScreenX, tapScreenY) <= doubleTapDistance;
        hasTap = hasTap && followsTap;
        outside = !followsTap && isOutside(x, y);
        if (outside) {
            return;
        }

        pendingLongPress = new Runnable() {
            @Override
            public void run() {
                if (pendingLongPress == this) {
                    pendingLongPress = null;
                    longPress();
                }
            }
        };
        output.schedule(pendingLongPress, LONG_PRESS_MS);
    }

    private void processOne(long timeMs) {
        Pointer p = pointers.get(primaryId);
        if (!slopExceeded) {
            float moved = distance(p.x, p.y, p.downX, p.downY);
            if (moved <= slop) {
                return;
            }
            slopExceeded = true;
            cancelLongPress();
            anchorX = p.downX + (p.x - p.downX) * slop / moved;
            anchorY = p.downY + (p.y - p.downY) * slop / moved;
        }
        if (outside) {
            return;
        }
        if (trackpadMode && !followsTap) {
            phase = Phase.CURSOR; // 버튼을 누르지 않으므로 바로 시작한다.
        } else if (timeMs - downTime < DRAG_MIN_MS) {
            return; // 두 번째 손가락이 곧 닿을 수 있다.
        } else {
            phase = Phase.DRAG;
            if (trackpadMode) {
                pressLeft(getLastContentX(), getLastContentY());
            } else {
                pressLeft(downContentX, downContentY);
            }
        }
        hasTap = false;
        processSingleDrag();
    }

    private void processSingleDrag() {
        Pointer p = pointers.get(primaryId);
        if (!trackpadMode) {
            moveMouse(transform.toContentX(p.x), transform.toContentY(p.y));
            return;
        }
        float dx = p.x - anchorX;
        float dy = p.y - anchorY;
        if (dx == 0f && dy == 0f) {
            return;
        }
        anchorX = p.x;
        anchorY = p.y;
        float speed = TRACKPAD_SPEED / transform.getScale();
        moveMouse(clamp(getLastContentX() + dx * speed, transform.getContentWidth()),
                clamp(getLastContentY() + dy * speed, transform.getContentHeight()));

        float oldX = transform.getTranslationX();
        float oldY = transform.getTranslationY();
        transform.ensureVisible(lastX, lastY, cursorEdge);
        if (oldX != transform.getTranslationX() || oldY != transform.getTranslationY()) {
            output.transformChanged();
        }
    }

    private boolean isOutside(float x, float y) {
        return !trackpadMode && transform.isOutside(x, y, outsideMargin);
    }

    private void finishOne(long timeMs) {
        if (outside) {
            return;
        }
        // 트랙패드에서는 300ms를 넘게 누르면 탭이 아니다. 직접 터치는 길게 누르기 전까지 클릭이다.
        if (slopExceeded || (trackpadMode && timeMs - downTime > TAP_MAX_MS)) {
            hasTap = false;
            if (trackpadMode && slopExceeded) {
                processSingleDrag(); // 탭 직후의 빠른 튕김은 누르지 않고 커서만 옮긴다.
            }
            return;
        }
        if (!followsTap) {
            Pointer p = pointers.get(primaryId);
            tapScreenX = p.downX;
            tapScreenY = p.downY;
            tapContentX = downContentX;
            tapContentY = downContentY;
        }
        hasTap = true;
        tapUpTime = timeMs;
        if (trackpadMode) {
            click(getLastContentX(), getLastContentY());
        } else {
            click(tapContentX, tapContentY);
        }
    }

    private void longPress() {
        phase = Phase.IGNORE;
        hasTap = false;
        rightClick(downContentX, downContentY);
    }

    /** 예약 작업이 이벤트보다 늦게 실행되는 경우에도 길게 누르기로 판정한다. */
    private void fireLongPressIfDue(long timeMs) {
        if (pendingLongPress != null && timeMs - downTime >= LONG_PRESS_MS) {
            cancelLongPress();
            longPress();
        }
    }

    private void cancelLongPress() {
        if (pendingLongPress != null) {
            Runnable r = pendingLongPress;
            pendingLongPress = null;
            output.cancel(r);
        }
    }

    // ---- 두·세 손가락 ----

    private void beginMulti(Phase pending, int fingers) {
        phase = pending;
        tapFingers = fingers;
        startCenterX = centerX();
        startCenterY = centerY();
        startDistance = fingerDistance();
    }

    private void processTwoPending() {
        float cx = centerX();
        float cy = centerY();
        float distance = fingerDistance();
        float spread = Math.abs(distance - startDistance);
        float moved = distance(cx, cy, startCenterX, startCenterY);
        if (spread <= slop && moved <= slop) {
            return;
        }
        if (spread >= moved) {
            beginPinch(startDistance, slop);
        } else {
            phase = transform.canPan() && !detachedPad ? Phase.PAN : Phase.TWO_WHEEL;
            if (phase == Phase.TWO_WHEEL) {
                pointWheel();
            }
            beginCenterDrag(moved);
            startDistance = distance; // 이동 중 핀치 전환의 기준
        }
        process(0);
    }

    /** 판정에 쓴 거리(threshold)만큼을 빼고 이어서 배율이 튀지 않게 한다. */
    private void beginPinch(float reference, float threshold) {
        phase = Phase.PINCH;
        prevDistance = fingerDistance() > reference
                ? reference + threshold : reference - threshold;
        prevCenterX = centerX();
        prevCenterY = centerY();
    }

    private void beginCenterDrag(float moved) {
        prevCenterX = startCenterX + (centerX() - startCenterX) * slop / moved;
        prevCenterY = startCenterY + (centerY() - startCenterY) * slop / moved;
    }

    /**
     * 직접 터치에서는 손가락 아래의 창이 스크롤되도록 커서를 옮긴다. 키보드가 화면을 올리는
     * 기준인 마지막 클릭·끌기 위치는 바꾸지 않는다. 영상 밖에서 시작했으면 휠도 보내지 않는다.
     */
    private void pointWheel() {
        outside = isOutside(startCenterX, startCenterY);
        if (!trackpadMode && !outside) {
            flushPendingLeftUp();
            output.moveMouse(transform.toContentX(startCenterX),
                    transform.toContentY(startCenterY));
        }
    }

    private void processPinch() {
        float cx = centerX();
        float cy = centerY();
        float distance = Math.max(1f, fingerDistance());
        if (detachedPad) {
            transform.zoomBy(distance / Math.max(1f, prevDistance),
                    transform.toScreenX(getLastContentX()), transform.toScreenY(getLastContentY()));
            prevDistance = distance;
            output.transformChanged();
            return;
        }
        // 이전 중심에서 확대한 뒤 옮겨야 손가락 아래의 내용이 손가락을 따라온다.
        transform.zoomBy(distance / Math.max(1f, prevDistance), prevCenterX, prevCenterY);
        transform.panBy(cx - prevCenterX, cy - prevCenterY);
        prevDistance = distance;
        prevCenterX = cx;
        prevCenterY = cy;
        output.transformChanged();
    }

    private void processCenterDrag() {
        float cx = centerX();
        float cy = centerY();
        float dx = cx - prevCenterX;
        float dy = cy - prevCenterY;
        if (dx == 0f && dy == 0f) {
            return;
        }
        prevCenterX = cx;
        prevCenterY = cy;
        if (phase == Phase.PAN) {
            transform.panBy(dx, dy);
            output.transformChanged();
        } else if (!outside) {
            flushPendingLeftUp();
            output.scroll(dy, dx);
        }
    }

    private void finishMultiTap(long timeMs) {
        if (multiMoved || timeMs - downTime > TAP_MAX_MS) {
            return;
        }
        if (tapFingers == 3) {
            output.toggleKeyboard();
        } else if (!isOutside(startCenterX, startCenterY)) {
            rightClick(transform.toContentX(startCenterX), transform.toContentY(startCenterY));
        }
    }

    // ---- 공통 ----

    private void process(long timeMs) {
        switch (phase) {
            case ONE_PENDING:
                processOne(timeMs);
                break;
            case DRAG:
            case CURSOR:
                processSingleDrag();
                break;
            case TWO_PENDING:
                processTwoPending();
                break;
            case THREE_PENDING: {
                float moved = distance(centerX(), centerY(), startCenterX, startCenterY);
                if (moved > slop) {
                    phase = Phase.THREE_WHEEL;
                    pointWheel();
                    beginCenterDrag(moved);
                    processCenterDrag();
                }
                break;
            }
            case PINCH:
                processPinch();
                break;
            case PAN:
                if (Math.abs(fingerDistance() - startDistance) > slop * 2f) {
                    // 이번 이벤트의 중심 이동은 이동으로 먼저 반영한다.
                    processCenterDrag();
                    beginPinch(startDistance, slop * 2f);
                    processPinch();
                } else {
                    processCenterDrag();
                }
                break;
            case TWO_WHEEL:
            case THREE_WHEEL:
                processCenterDrag();
                break;
            default:
                break;
        }
    }

    /** 진행 중인 동작을 버린다. 닿아 있는 손가락은 모두 뗄 때까지 무시한다. */
    private void abort() {
        cancelLongPress();
        flushPendingLeftUp();
        releaseLeft();
        hasTap = false;
        phase = pointers.isEmpty() ? Phase.IDLE : Phase.IGNORE;
    }

    private void updatePointer(int id, float x, float y) {
        Pointer p = pointers.get(id);
        if (p == null) {
            return;
        }
        p.x = x;
        p.y = y;
        if (phase != Phase.ONE_PENDING && distance(x, y, p.downX, p.downY) > slop) {
            multiMoved = true;
        }
    }

    /** 이동 이벤트에 없는 손가락은 뗌 이벤트를 놓친 것이므로 지운다. */
    private boolean dropMissingPointers(int[] ids) {
        boolean dropped = false;
        for (Iterator<Integer> it = pointers.keySet().iterator(); it.hasNext(); ) {
            int known = it.next();
            boolean present = false;
            for (int id : ids) {
                present |= id == known;
            }
            if (!present) {
                it.remove();
                dropped = true;
            }
        }
        return dropped;
    }

    /** 동작에 쓰는 손가락은 먼저 닿은 tapFingers개다. 나머지는 무시하는 손가락이다. */
    private boolean isGesturePointer(int id) {
        int index = 0;
        for (int known : pointers.keySet()) {
            if (index++ == tapFingers) {
                return false;
            }
            if (known == id) {
                return true;
            }
        }
        return false;
    }

    private float centerX() {
        float sum = 0f;
        int count = 0;
        for (Pointer p : pointers.values()) {
            if (count == tapFingers) {
                break;
            }
            sum += p.x;
            count++;
        }
        return sum / count;
    }

    private float centerY() {
        float sum = 0f;
        int count = 0;
        for (Pointer p : pointers.values()) {
            if (count == tapFingers) {
                break;
            }
            sum += p.y;
            count++;
        }
        return sum / count;
    }

    /** 먼저 닿은 두 손가락 사이의 거리. */
    private float fingerDistance() {
        Iterator<Pointer> it = pointers.values().iterator();
        Pointer a = it.next();
        Pointer b = it.next();
        return distance(a.x, a.y, b.x, b.y);
    }

    private void moveMouse(float x, float y) {
        flushPendingLeftUp(); // 클릭의 누름이 남은 채 움직이면 끌기가 된다.
        hasLast = true;
        lastX = x;
        lastY = y;
        output.moveMouse(x, y);
    }

    private void pressLeft(float x, float y) {
        moveMouse(x, y);
        leftHeld = true;
        output.leftDown();
    }

    private void releaseLeft() {
        if (leftHeld) {
            leftHeld = false;
            output.leftUp();
        }
    }

    private void click(float x, float y) {
        pressLeft(x, y);
        pendingLeftUp = new Runnable() {
            @Override
            public void run() {
                if (pendingLeftUp == this) {
                    pendingLeftUp = null;
                    releaseLeft();
                    if (pointers.isEmpty()) {
                        output.tapClicked();
                    }
                }
            }
        };
        output.schedule(pendingLeftUp, CLICK_HOLD_MS);
    }

    private void flushPendingLeftUp() {
        if (pendingLeftUp != null) {
            Runnable r = pendingLeftUp;
            pendingLeftUp = null;
            output.cancel(r);
            releaseLeft();
        }
    }

    /** 트랙패드 모드에서는 인자와 상관없이 커서 위치를 쓴다. */
    private void rightClick(float x, float y) {
        if (trackpadMode) {
            moveMouse(getLastContentX(), getLastContentY());
        } else {
            moveMouse(x, y);
        }
        output.rightClick();
    }

    private static float clamp(float value, float max) {
        return Math.max(0f, Math.min(max, value));
    }

    private static float distance(float x1, float y1, float x2, float y2) {
        return (float) Math.hypot(x1 - x2, y1 - y2);
    }
}
