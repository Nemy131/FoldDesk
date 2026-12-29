package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;

import com.limelight.folddesk.NowSlotRule.Tool;
import com.limelight.folddesk.ToolLayout.Shape;

import org.junit.Test;

public class NowSlotRuleTest {
    private static Tool auto(Shape shape, boolean open, boolean selected, boolean copied, boolean zoomed, boolean kb) {
        return NowSlotRule.choose("auto", shape, open, selected, copied, zoomed, kb);
    }

    @Test
    public void defaultNeverChanges() {
        for (Shape shape : Shape.values()) {
            assertEquals(Tool.SWAP, NowSlotRule.choose("swap", shape, false, true, true, true, true));
            assertEquals(Tool.SWAP, NowSlotRule.choose(null, shape, false, true, true, true, true));
            assertEquals(Tool.SWAP, NowSlotRule.choose("없는 값", shape, false, true, true, true, true));
        }
    }

    @Test
    public void fixedToolStaysWhileClosed() {
        assertEquals(Tool.PASTE, NowSlotRule.choose("paste", Shape.PHONE, false, true, false, true, true));
        assertEquals(Tool.TASK, NowSlotRule.choose("task", Shape.TAB, false, false, false, false, false));
        assertEquals(Tool.SWAP, NowSlotRule.choose("paste", Shape.PHONE, true, true, false, true, true));
    }

    @Test
    public void autoFollowsSignalsInOrder() {
        assertEquals(Tool.COPY, auto(Shape.PHONE, false, true, true, true, true));
        assertEquals(Tool.PASTE, auto(Shape.PHONE, false, false, true, true, true));
        assertEquals(Tool.ZOOM, auto(Shape.PHONE, false, false, false, true, true));
        assertEquals(Tool.UNDO, auto(Shape.PHONE, false, false, false, false, true));
        assertEquals(Tool.SWAP, auto(Shape.PHONE, false, false, false, false, false));
        // 탭에는 복사, 붙여넣기, 실행 취소가 늘 보인다.
        assertEquals(Tool.ZOOM, auto(Shape.TAB, false, true, true, true, true));
        assertEquals(Tool.SWAP, auto(Shape.TAB, false, true, true, false, true));
        assertEquals(Tool.SWAP, auto(Shape.PHONE, true, true, true, true, true));
    }
}
