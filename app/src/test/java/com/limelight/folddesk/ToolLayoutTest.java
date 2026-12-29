package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** 기기 모양 × 쪽 × 높이 × 글자 크기 × 키보드를 모두 계산해 겹침, 크기, 화면 밖을 본다. */
public class ToolLayoutTest {
    private static final float EPS = 0.05f;

    /** 이름, 폭, 높이, 키보드, 위·아래·옆 안전 영역, 모양. */
    private static final Object[][] SCREENS = {
            {"cover", 411, 960, 300, 0, 0, 0, ToolLayout.Shape.PHONE},
            {"cover-inset", 411, 960, 300, 36, 24, 0, ToolLayout.Shape.PHONE},
            {"cover-land", 960, 411, 200, 0, 24, 36, ToolLayout.Shape.SHORT},
            {"fold", 750, 832, 316, 0, 0, 0, ToolLayout.Shape.FOLD},
            {"fold-inset", 750, 832, 316, 30, 24, 0, ToolLayout.Shape.FOLD},
            {"fold-land", 832, 750, 316, 0, 24, 30, ToolLayout.Shape.FOLD},
            {"tab", 1480, 924, 372, 0, 0, 0, ToolLayout.Shape.TAB},
            {"tab-inset", 1480, 924, 372, 24, 24, 0, ToolLayout.Shape.TAB},
            {"tab-port", 924, 1480, 372, 0, 24, 0, ToolLayout.Shape.TAB},
            {"split-half-fold", 372, 832, 316, 30, 24, 0, ToolLayout.Shape.PHONE},
            {"split-fold-top", 750, 412, 0, 30, 0, 0, ToolLayout.Shape.SHORT},
            {"split-cover", 411, 470, 0, 0, 24, 0, ToolLayout.Shape.SHORT},
            {"split-tab", 736, 924, 372, 24, 24, 0, ToolLayout.Shape.FOLD},
            {"split-tab-third", 490, 924, 372, 24, 24, 0, ToolLayout.Shape.PHONE},
    };

    private interface Check {
        void on(String name, ToolLayout.Input in, ToolLayout layout);
    }

    private static int forAll(Check check) {
        int count = 0;
        for (Object[] s : SCREENS) {
            for (boolean right : new boolean[]{true, false}) {
                for (int level : new int[]{-1, 0, 1, -9, 9}) {
                    for (float font : new float[]{1f, 1.3f, 2f}) {
                        for (boolean keyboard : new boolean[]{false, true}) {
                            for (int state = 0; state < 3; state++) {
                                for (int modifiers : new int[]{0, 4}) {
                                    ToolLayout.Input in = new ToolLayout.Input();
                                    in.width = (int) s[1];
                                    in.height = (int) s[2];
                                    in.keyboard = keyboard ? (int) s[3] : 0;
                                    in.safeTop = (int) s[4];
                                    in.safeBottom = (int) s[5];
                                    in.safeLeft = in.safeRight = (int) s[6];
                                    in.right = right;
                                    in.offset = level * ToolLayout.levelStep((ToolLayout.Shape) s[7]);
                                    in.fontScale = font;
                                    in.open = state > 0;
                                    in.front = state < 2;
                                    in.modifiers = modifiers;
                                    String name = s[0] + (right ? " 오른쪽" : " 왼쪽") + " 높이" + level + " 글자" + font
                                            + (keyboard ? " 키보드" : "") + (state == 0 ? " 닫힘" : state == 1 ? " 앞" : " 뒤")
                                            + " 조합키" + modifiers;
                                    ToolLayout layout = ToolLayout.compute(in);
                                    assertEquals(name, s[7], layout.shape);
                                    check.on(name, in, layout);
                                    count++;
                                }
                            }
                        }
                    }
                }
            }
        }
        return count;
    }

    private static boolean overlaps(ToolLayout.Box a, ToolLayout.Box b) {
        return a.x < b.right() - EPS && b.x < a.right() - EPS && a.y < b.bottom() - EPS && b.y < a.bottom() - EPS;
    }

    private static void inside(String name, ToolLayout.Box box, float left, float top, float right, float bottom) {
        assertTrue(name + " " + box, box.x >= left - EPS && box.y >= top - EPS
                && box.right() <= right + EPS && box.bottom() <= bottom + EPS);
    }

    @Test
    public void nothingOverlapsOrLeavesTheScreen() {
        int count = forAll((name, in, layout) -> {
            List<ToolLayout.Cell> cells = layout.cells;
            float bottom = Math.min(in.height - in.safeBottom, in.height - in.keyboard);
            List<ToolLayout.Box> fixed = new ArrayList<>();
            for (ToolLayout.Cell cell : cells) {
                String label = name + " " + cell;
                assertTrue(label, cell.box.w >= ToolLayout.MIN_TOUCH - EPS && cell.box.h >= ToolLayout.MIN_TOUCH - EPS);
                inside(label, cell.box, in.safeLeft, in.safeTop, in.width - in.safeRight, bottom);
                for (ToolLayout.Box other : fixed) {
                    assertFalse(label + " / " + other, overlaps(cell.box, other));
                }
                fixed.add(cell.box);
            }
            for (ToolLayout.Box extra : new ToolLayout.Box[]{layout.scroll, layout.pad, layout.status}) {
                if (extra == null) {
                    continue;
                }
                inside(name, extra, in.safeLeft, in.safeTop, in.width - in.safeRight, bottom);
                for (ToolLayout.Box other : fixed) {
                    assertFalse(name + " " + extra + " / " + other, overlaps(extra, other));
                }
                fixed.add(extra);
            }
            if (layout.scroll != null) {
                assertTrue(name, layout.scroll.h >= ToolLayout.MIN_TOUCH - EPS);
                for (int i = 0; i < layout.scrollCells.size(); i++) {
                    ToolLayout.Cell cell = layout.scrollCells.get(i);
                    String label = name + " 스크롤 " + cell;
                    assertTrue(label, cell.box.w >= ToolLayout.MIN_TOUCH - EPS && cell.box.h >= ToolLayout.MIN_TOUCH - EPS);
                    inside(label, cell.box, 0, 0, layout.scroll.w, layout.scrollContentHeight);
                    for (int j = 0; j < i; j++) {
                        assertFalse(label, overlaps(cell.box, layout.scrollCells.get(j).box));
                    }
                }
            }
        });
        assertEquals(SCREENS.length * 2 * 5 * 3 * 2 * 3 * 2, count);
    }

    @Test
    public void openToolsNeverCoverTheVideo() {
        forAll((name, in, layout) -> {
            inside(name, layout.view, 0, 0, in.width, in.height);
            if (layout.strip != null) {
                return; // 닫힌 띠만 영상 위에 뜬다.
            }
            // 키보드가 떴을 때는 영상 틀이 그대로이고, 가린 만큼만 위로 올려 볼 수 있다.
            ToolLayout.Box visible = new ToolLayout.Box(layout.view.x, layout.view.y, layout.view.w,
                    layout.view.h - layout.bottomInset);
            assertTrue(name + " " + visible, visible.h > 0);
            for (ToolLayout.Cell cell : layout.cells) {
                assertFalse(name + " " + cell + " / " + visible, overlaps(cell.box, visible));
                assertTrue(name + " " + cell, layout.covers(cell.box.x + 1, cell.box.y + 1));
            }
            for (ToolLayout.Box box : new ToolLayout.Box[]{layout.scroll, layout.pad, layout.status}) {
                assertFalse(name + " " + box, box != null && overlaps(box, visible));
            }
            assertFalse(name, layout.covers(visible.x + visible.w / 2, visible.y + visible.h / 2));
        });
    }

    @Test
    public void everyToolIsReachable() {
        forAll((name, in, layout) -> {
            if (!in.open || !in.front) {
                return;
            }
            Set<ToolLayout.Key> keys = EnumSet.noneOf(ToolLayout.Key.class);
            collect(layout, keys);
            in.front = false;
            collect(ToolLayout.compute(in), keys);
            for (ToolLayout.Key key : ToolLayout.Key.values()) {
                boolean only = key == ToolLayout.Key.HANDLE || key == ToolLayout.Key.FLIP
                        || key == ToolLayout.Key.LEFT_CLICK || key == ToolLayout.Key.RIGHT_CLICK
                        // 키보드가 없는 낮은 창에서 자리가 모자랄 때만 빠지고, 같은 일을 하는 작업 보기가 남는다.
                        || (key == ToolLayout.Key.NOW && layout.shape == ToolLayout.Shape.SHORT && !layout.keyboardShown);
                assertTrue(name + " " + key, only || keys.contains(key)
                        || (key == ToolLayout.Key.KEYBOARD && layout.shape == ToolLayout.Shape.SHORT));
            }
        });
    }

    /** 가로로 든 커버에서 글을 쓸 때도 창 전환은 스크롤하지 않고 닿는다. */
    @Test
    public void windowSwitchIsFixedAboveTheKeyboardOnALandscapeCover() {
        for (boolean right : new boolean[]{true, false}) {
            ToolLayout layout = ToolLayout.compute(input(960, 411, 200, right, true, 1f));
            assertEquals(ToolLayout.Shape.SHORT, layout.shape);
            assertNotNull(cell(layout, ToolLayout.Key.NOW));
        }
    }

    private static void collect(ToolLayout layout, Set<ToolLayout.Key> keys) {
        for (ToolLayout.Cell cell : layout.cells) {
            keys.add(cell.key);
        }
        for (ToolLayout.Cell cell : layout.scrollCells) {
            keys.add(cell.key);
        }
    }

    @Test
    public void foldedVideoIsAlways16By9AndNeverMoves() {
        for (boolean right : new boolean[]{true, false}) {
            for (float font : new float[]{1f, 2f}) {
                ToolLayout.Box first = null;
                for (int keyboard : new int[]{0, 316, 360}) {
                    ToolLayout layout = ToolLayout.compute(input(750, 832, keyboard, right, false, font));
                    assertEquals(16f / 9f, layout.view.w / layout.view.h, 0.001f);
                    if (first == null) {
                        first = layout.view;
                    }
                    assertEquals(first.toString(), layout.view.toString());
                }
            }
        }
        forAll((name, in, layout) -> {
            if (layout.shape == ToolLayout.Shape.FOLD) {
                assertEquals(name, 16f / 9f, layout.view.w / layout.view.h, 0.001f);
            }
        });
    }

    private static ToolLayout.Input input(float w, float h, float keyboard, boolean right, boolean open, float font) {
        ToolLayout.Input in = new ToolLayout.Input();
        in.width = w;
        in.height = h;
        in.keyboard = keyboard;
        in.right = right;
        in.open = open;
        in.fontScale = font;
        return in;
    }

    private static void box(ToolLayout.Box box, float x, float y, float w, float h) {
        assertNotNull(box);
        assertEquals(x, box.x, 0.5f);
        assertEquals(y, box.y, 0.5f);
        assertEquals(w, box.w, 0.5f);
        assertEquals(h, box.h, 0.5f);
    }

    private static ToolLayout.Box cell(ToolLayout layout, ToolLayout.Key key) {
        for (ToolLayout.Cell cell : layout.cells) {
            if (cell.key == key) {
                return cell.box;
            }
        }
        return null;
    }

    /** 시안 layout()에서 손으로 셈한 자리. */
    @Test
    public void matchesTheMockup() {
        ToolLayout cover = ToolLayout.compute(input(411, 960, 0, true, false, 1f));
        box(cover.strip, 411 - 48 - 16, 726 - 162, 48, 162);
        box(cell(cover, ToolLayout.Key.HANDLE), 347, 564, 48, 66);

        ToolLayout coverOpen = ToolLayout.compute(input(411, 960, 0, true, true, 1f));
        box(cell(coverOpen, ToolLayout.Key.ESC), 411 - 288, 848, 48, 48);
        box(cell(coverOpen, ToolLayout.Key.RIGHT), 411 - 48, 896, 48, 48);
        box(cell(coverOpen, ToolLayout.Key.FLIP), 363, 726, 48, 48);
        box(cell(coverOpen, ToolLayout.Key.UNDO), 363, 564 - 144, 48, 48);
        box(coverOpen.view, 0, 0, 363, 363f / 411 * 960);

        ToolLayout coverBand = ToolLayout.compute(input(411, 960, 300, true, true, 1f));
        box(cell(coverBand, ToolLayout.Key.UNDO), 363 - 192, 498, 48, 54);
        assertEquals(462f, coverBand.bottomInset, EPS);

        ToolLayout fold = ToolLayout.compute(input(750, 832, 0, true, false, 1f));
        box(fold.view, (750 - 746.67f) / 2, 0, 746.67f, 420);
        box(fold.pad, 168, 482, 414, 292);
        box(cell(fold, ToolLayout.Key.KEYBOARD), 666, 762, 84, 70);
        box(cell(fold, ToolLayout.Key.OFF), 674, 426, 76, 56);
        box(cell(fold, ToolLayout.Key.LEFT_CLICK), 168, 774, 207, 58);

        ToolLayout foldBand = ToolLayout.compute(input(750, 832, 316, true, false, 1f));
        box(cell(foldBand, ToolLayout.Key.KEYBOARD), 687.5f, 468, 62.5f, 48);

        ToolLayout tab = ToolLayout.compute(input(1480, 924, 0, false, false, 1f));
        box(tab.strip, 0, 634 - 346, 56, 346);
        ToolLayout tabOpen = ToolLayout.compute(input(1480, 924, 0, false, true, 1f));
        box(tabOpen.view, 56, 0, 1424, 1424f / 1480 * 924);
    }

    @Test
    public void smallBottomObstructionIsNotAKeyboard() {
        ToolLayout layout = ToolLayout.compute(input(411, 960, 56, true, true, 1f));
        assertFalse(layout.keyboardShown);
    }

    /** 터치 좌표는 영상 틀 기준이다. 줄어든 자리의 네 모서리와 확대한 상태에서 왕복한다. */
    @Test
    public void coordinatesRoundTripInEveryLayout() {
        forAll((name, in, layout) -> {
            float d = 2.625f;
            float w = layout.view.w * d;
            float h = layout.view.h * d;
            ViewportTransform t = new ViewportTransform();
            t.setLayout(w, h, 0, 0, w, h, 0, 0);
            t.setBottomInset(layout.bottomInset * d);
            float visible = h - layout.bottomInset * d;
            for (float zoom : new float[]{1f, 2.5f, 6f}) {
                t.zoomBy(zoom / t.getScale(), w * 0.7f, visible * 0.4f);
                for (float x : new float[]{0f, w / 3f, w}) {
                    for (float y : new float[]{0f, visible / 3f, visible}) {
                        assertEquals(name, x, t.toScreenX(t.toContentX(x)), 0.1f);
                        assertEquals(name, y, t.toScreenY(t.toContentY(y)), 0.1f);
                    }
                }
                if (zoom == 1f) {
                    assertEquals(name, 0f, t.toContentX(0f), 0.01f);
                    assertEquals(name, w, t.toContentX(w), 0.1f);
                }
            }
        });
    }

    /** 세로 창에서는 영상이 닫힌 띠, 키보드, 카메라 구멍을 피한다. 자리가 있으면 겹치지 않는다. */
    @Test
    public void videoStaysClearOfTheToolsWheneverThereIsRoom() {
        int[] free = {0};
        forAll((name, in, layout) -> {
            float w = Math.min(layout.view.w, layout.view.h * 16f / 9f);
            float h = w * 9f / 16f;
            float top = layout.videoTop(w, h);
            float y = layout.view.y + top;
            assertTrue(name, top >= -EPS && top + h <= layout.view.h + EPS);
            float end = Math.min(layout.view.bottom() - layout.bottomInset, in.height - in.safeBottom);
            boolean fits = Math.max(layout.view.y, in.safeTop) + h <= end;
            if (!fits) {
                assertEquals(name, (layout.view.h - h) / 2f, top, EPS);
                return;
            }
            assertTrue(name, y >= in.safeTop - EPS && y + h <= end + EPS);
            if (layout.strip != null && Math.max(layout.strip.y - in.safeTop, end - layout.strip.bottom()) >= h) {
                ToolLayout.Box video = new ToolLayout.Box(layout.view.x + (layout.view.w - w) / 2f, y, w, h);
                assertFalse(name + " " + video + " " + layout.strip, overlaps(video, layout.strip));
                free[0]++;
            }
        });
        assertTrue(String.valueOf(free[0]), free[0] > 200);

        // 접은 화면: 띠(564~726) 바로 위에 붙는다. 띠를 위로 옮기면 가운데로 돌아온다.
        float h = 411f * 9f / 16f;
        assertEquals(564f - h, ToolLayout.compute(input(411, 960, 0, true, false, 1f)).videoTop(411, h), 0.5f);
        ToolLayout.Input up = input(411, 960, 0, true, false, 1f);
        up.offset = -400;
        assertEquals((960 - h) / 2f, ToolLayout.compute(up).videoTop(411, h), 0.5f);
    }
}
