package com.limelight.folddesk;

import android.view.MotionEvent;

/**
 * 창에 닿은 손가락을 도구 쪽과 영상 쪽으로 나눈다. 뷰의 터치 분배는 이미 터치를 받고 있는 뷰에 새 손가락을
 * 붙이므로, 창을 꽉 채운 도구에 엄지가 닿아 있으면 영상을 만진 손가락까지 도구로 간다. 손가락은 처음 닿은
 * 쪽에 뗄 때까지 속하고, 두 쪽은 서로의 손가락을 보지 못한다.
 */
public final class TouchSplitter {
    public interface Side {
        boolean dispatch(MotionEvent event);
    }

    private final Side[] sides;
    /** 쪽마다 닿아 있는 포인터 ID의 비트. */
    private final int[] pointers = new int[2];
    private final long[] downTimes = new long[2];

    public TouchSplitter(Side tools, Side video) {
        sides = new Side[]{tools, video};
    }

    /** @param onTools 지금 닿은 손가락이 도구 위에 있는가. 닿는 이벤트에서만 본다 */
    public boolean dispatch(MotionEvent event, boolean onTools) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        int id = 1 << event.getPointerId(index);
        if (action == MotionEvent.ACTION_DOWN) {
            pointers[0] = pointers[1] = 0;
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int side = onTools ? 0 : 1;
            if (pointers[side] == 0) {
                downTimes[side] = event.getEventTime();
            }
            pointers[side] |= id;
        }
        boolean single = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN
                || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP;

        boolean handled = false;
        for (int side = 0; side < 2; side++) {
            int mine = pointers[side];
            // 다른 쪽 손가락이 닿거나 떨어진 것은 알리지 않는다.
            if (mine != 0 && (!single || (mine & id) != 0)) {
                handled |= send(side, event, action, index);
            }
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pointers[0] = pointers[1] = 0;
        } else if (action == MotionEvent.ACTION_POINTER_UP) {
            pointers[0] &= ~id;
            pointers[1] &= ~id;
        }
        return handled;
    }

    private boolean send(int side, MotionEvent event, int action, int index) {
        int count = event.getPointerCount();
        int[] kept = new int[count];
        int size = 0;
        int newIndex = 0;
        for (int i = 0; i < count; i++) {
            if ((pointers[side] & 1 << event.getPointerId(i)) != 0) {
                newIndex = i == index ? size : newIndex;
                kept[size++] = i;
            }
        }
        if (size == 0) {
            return false;
        }
        if (size == count && downTimes[side] == event.getDownTime()) {
            return sides[side].dispatch(event);
        }

        int newAction = action;
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            boolean down = action == MotionEvent.ACTION_POINTER_DOWN;
            newAction = size > 1 ? action | newIndex << MotionEvent.ACTION_POINTER_INDEX_SHIFT
                    : down ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP;
        }
        MotionEvent part = copy(event, newAction, downTimes[side], kept, size);
        try {
            return sides[side].dispatch(part);
        } finally {
            part.recycle();
        }
    }

    /** 고른 손가락만 담은 이벤트. 지난 움직임과 화면 좌표(getRawX)도 그대로다. */
    private static MotionEvent copy(MotionEvent event, int action, long downTime, int[] kept, int size) {
        // 새로 만든 이벤트는 넣은 좌표를 화면 좌표로 기억하므로, 화면 좌표로 만든 뒤 제자리로 옮긴다.
        float dx = event.getRawX() - event.getX();
        float dy = event.getRawY() - event.getY();
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[size];
        for (int i = 0; i < size; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            event.getPointerProperties(kept[i], properties[i]);
        }
        MotionEvent result = null;
        int history = event.getHistorySize();
        for (int h = 0; h <= history; h++) {
            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[size];
            for (int i = 0; i < size; i++) {
                coords[i] = new MotionEvent.PointerCoords();
                if (h < history) {
                    event.getHistoricalPointerCoords(kept[i], h, coords[i]);
                } else {
                    event.getPointerCoords(kept[i], coords[i]);
                }
                coords[i].x += dx;
                coords[i].y += dy;
            }
            long time = h < history ? event.getHistoricalEventTime(h) : event.getEventTime();
            if (result == null) {
                result = MotionEvent.obtain(downTime, time, action, size, properties, coords, event.getMetaState(),
                        event.getButtonState(), event.getXPrecision(), event.getYPrecision(), event.getDeviceId(),
                        event.getEdgeFlags(), event.getSource(), event.getFlags());
            } else {
                result.addBatch(time, coords, event.getMetaState());
            }
        }
        result.offsetLocation(-dx, -dy);
        return result;
    }
}
