package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.Random;

public class ViewportTransformTest {
    private static final float EPS = 0.01f;
    private final ViewportTransform t = new ViewportTransform();

    @Before
    public void setUp() {
        t.setViewport(1000, 2000);
        t.setContent(0, 0, 1000, 2000);
    }

    private void assertTranslation(float x, float y) {
        assertEquals(x, t.getTranslationX(), EPS);
        assertEquals(y, t.getTranslationY(), EPS);
    }

    @Test
    public void startsAtIdentity() {
        assertEquals(1f, t.getScale(), 0f);
        assertTranslation(0, 0);
        assertFalse(t.isZoomed());
        assertFalse(t.canPan());
    }

    @Test
    public void zoomKeepsContentUnderFocus() {
        t.zoomBy(2f, 300, 700);
        assertEquals(300, t.toContentX(300), EPS);
        assertEquals(700, t.toContentY(700), EPS);
        float x = t.toContentX(620);
        float y = t.toContentY(1100);
        t.zoomBy(1.7f, 620, 1100);
        assertEquals(x, t.toContentX(620), EPS);
        assertEquals(y, t.toContentY(1100), EPS);
        assertTrue(t.isZoomed());
        assertTrue(t.canPan());
    }

    @Test
    public void zoomKeepsFocusWithLayoutOffset() {
        t.setContent(0, 500, 1000, 1000);
        t.zoomBy(3f, 400, 900);
        assertEquals(400, t.toContentX(400), EPS);
        assertEquals(400, t.toContentY(900), EPS);
    }

    @Test
    public void coordinatesRoundTripWhenZoomed() {
        t.setContent(0, 100, 1000, 1800);
        t.zoomBy(3.3f, 420, 910);
        t.panBy(-37, 55);
        for (float sx = 5; sx < 1000; sx += 90) {
            float cx = t.toContentX(sx);
            assertEquals(sx, t.getTranslationX() + cx * t.getScale(), EPS);
        }
        for (float sy = 5; sy < 2000; sy += 90) {
            float cy = t.toContentY(sy);
            assertEquals(sy, 100 + t.getTranslationY() + cy * t.getScale(), EPS);
        }
    }

    @Test
    public void contentCoordinatesAreClamped() {
        t.setContent(100, 0, 800, 2000);
        assertEquals(0, t.toContentX(50), 0f);
        assertEquals(800, t.toContentX(990), 0f);
        assertEquals(0, t.toContentY(-5), 0f);
        assertEquals(2000, t.toContentY(2500), 0f);
    }

    @Test
    public void scaleIsLimitedAndInvalidFactorsIgnored() {
        t.zoomBy(100f, 500, 500);
        assertEquals(6f, t.getScale(), 0f);
        t.zoomBy(Float.NaN, 500, 500);
        t.zoomBy(0f, 500, 500);
        t.zoomBy(-1f, 500, 500);
        assertEquals(6f, t.getScale(), 0f);
        t.zoomBy(0.0001f, 100, 1900);
        assertEquals(1f, t.getScale(), 0f);
        assertTranslation(0, 0);
    }

    @Test
    public void panLeavesNoGap() {
        t.panBy(50, -50);
        assertTranslation(0, 0);
        t.zoomBy(2f, 500, 1000);
        t.panBy(9999, 9999);
        assertTranslation(0, 0);
        t.panBy(-9999, -9999);
        assertTranslation(-1000, -2000);
    }

    @Test
    public void smallerAxisStaysCentered() {
        t.setContent(0, 750, 1000, 500);
        t.zoomBy(2f, 0, 750);
        // 세로 1000 < 2000이므로 가운데(500~1500)
        assertTranslation(0, -250);
        t.panBy(0, 300);
        assertTranslation(0, -250);
    }

    @Test
    public void insetAloneDoesNotMoveAndRemovalRestores() {
        t.setBottomInset(800);
        assertEquals(800, t.getBottomInset(), 0f);
        assertTranslation(0, 0);
        assertFalse(t.isZoomed());
        assertTrue(t.canPan());

        t.ensureVisible(500, 600, 50); // 이미 보임
        assertTranslation(0, 0);
        t.ensureVisible(500, 1500, 50); // 1200-50에 오도록
        assertTranslation(0, -350);
        t.panBy(0, -9999);
        assertTranslation(0, -800);
        t.panBy(0, 9999);
        assertTranslation(0, 0);

        t.ensureVisible(500, 2000, 50);
        assertTranslation(0, -800);
        t.setBottomInset(0);
        assertTranslation(0, 0);
        assertFalse(t.canPan());
    }

    @Test
    public void insetWithLetterboxedContent() {
        t.setContent(0, 750, 1000, 500); // 750~1250
        t.setBottomInset(700); // 보이는 끝 1300: 가려지지 않음
        t.panBy(0, -100);
        assertTranslation(0, 0);
        t.setBottomInset(1000);
        assertTranslation(0, 0);
        t.ensureVisible(0, 480, 20);
        assertTranslation(0, -250);
        t.setBottomInset(0);
        assertTranslation(0, 0);
    }

    @Test
    public void ensureVisibleMovesMinimallyWhenZoomed() {
        t.zoomBy(2f, 0, 0);
        t.ensureVisible(600, 100, 24);
        assertTranslation(-(1200 - 976), 0);
        t.ensureVisible(600, 100, 24);
        assertTranslation(-224, 0);
        t.ensureVisible(1000, 2000, 24); // 구석에서는 끝까지만
        assertTranslation(-1000, -2000);
    }

    @Test
    public void resetAndRelayout() {
        t.zoomBy(3f, 700, 900);
        t.reset();
        assertEquals(1f, t.getScale(), 0f);
        assertTranslation(0, 0);

        t.setBottomInset(400);
        t.panBy(0, -400);
        t.setViewport(2000, 1000);
        t.setContent(0, 0, 2000, 1000);
        assertTranslation(0, 0);
    }

    @Test
    public void sameLayoutKeepsPosition() {
        t.setBottomInset(400);
        t.panBy(0, -300);
        t.setViewport(1000, 2000);
        t.setContent(0, 0, 1000, 2000);
        assertTranslation(0, -300);
    }

    @Test
    public void usableBeforeLayout() {
        ViewportTransform empty = new ViewportTransform();
        assertEquals(0f, empty.toContentX(100), 0f);
        empty.setBottomInset(100);
        empty.setContent(100, 0, 800, 1000);
        empty.setViewport(1000, 1000);
        assertEquals(0f, empty.getTranslationX(), 0f);
        assertEquals(0f, empty.getTranslationY(), 0f);
    }

    @Test
    public void randomOperationsNeverLeaveGap() {
        Random random = new Random(7);
        for (int i = 0; i < 20000; i++) {
            switch (random.nextInt(4)) {
                case 0:
                    t.zoomBy(0.5f + random.nextFloat() * 1.5f,
                            random.nextFloat() * 1000, random.nextFloat() * 2000);
                    break;
                case 1:
                    t.panBy(random.nextFloat() * 800 - 400, random.nextFloat() * 800 - 400);
                    break;
                case 2:
                    t.setBottomInset(random.nextBoolean() ? 0 : random.nextFloat() * 1500);
                    break;
                default:
                    t.ensureVisible(random.nextFloat() * 1000, random.nextFloat() * 2000, 24);
                    break;
            }
            float x = t.getTranslationX();
            float y = t.getTranslationY();
            assertTrue(x <= 0.1f && x + 1000 * t.getScale() >= 999.9f);
            assertTrue(y <= 0.1f
                    && y + 2000 * t.getScale() >= 2000 - t.getBottomInset() - 0.1f);
        }
    }

    @Test
    public void shrinkingKeepsTheCenterWhileZoomed() {
        t.zoomBy(3f, 500, 900);
        float x = t.toContentX(500) / 1000;
        float y = t.toContentY(1000) / 2000;
        t.setLayout(880, 1760, 0, 0, 880, 1760, 0, 0);
        assertEquals(3f, t.getScale(), EPS);
        assertEquals(x, t.toContentX(440) / 880, 0.001f);
        assertEquals(y, t.toContentY(880) / 1760, 0.001f);
        t.setLayout(1000, 2000, 0, 0, 1000, 2000, 0, 0);
        assertEquals(x, t.toContentX(500) / 1000, 0.001f);
    }

    /** 가림이 자리와 함께 바뀌어도, 가운데는 사용자가 보던 옛 자리의 것이다. */
    @Test
    public void centerIsTakenFromWhatWasVisibleBeforeTheInsetChanged() {
        t.setBottomInset(800);
        t.restore(6f, 0.5f, 0.3f);
        assertEquals(600, t.toContentY(600), EPS);
        t.setLayout(1900, 1000, 0, 0, 1900, 1000, 0, 0);
        assertEquals(300, t.toContentY(500), EPS);
        assertEquals(950, t.toContentX(950), EPS);
        t.setLayout(1000, 2000, 0, 0, 1000, 2000, 800, 0);
        assertEquals(600, t.toContentY(600), EPS);
        // 자리가 그대로면 가림만 바뀌고 움직이지 않는다.
        float y = t.getTranslationY();
        t.setLayout(1000, 2000, 0, 0, 1000, 2000, 300, 0);
        assertEquals(300, t.getBottomInset(), 0f);
        assertEquals(y, t.getTranslationY(), 0f);
    }

    @Test
    public void unzoomedVideoFillsTheNewFrame() {
        t.setLayout(880, 1760, 0, 0, 880, 1760, 0, 0);
        assertTranslation(0, 0);
        assertEquals(0, t.toContentX(0), EPS);
        assertEquals(880, t.toContentX(880), EPS);
        assertEquals(1760, t.toContentY(1760), EPS);
    }

    @Test
    public void restoreShowsTheSamePart() {
        t.restore(2f, 0.4f, 0.6f);
        assertEquals(400, t.toContentX(500), EPS);
        assertEquals(1200, t.toContentY(1000), EPS);
    }

    @Test
    public void leftInsetMovesOnlyWhenTheTargetIsHidden() {
        t.setBottomInset(800);
        t.setLeftInset(130);
        t.ensureVisible(500, 600, 40);
        assertTranslation(0, 0);
        t.ensureVisible(10, 600, 40);
        assertEquals(130, t.getTranslationX(), EPS);
        assertEquals(10, t.toContentX(140), EPS);
        t.setLeftInset(0);
        assertTranslation(0, 0);
    }

    @Test
    public void positionScaleFitsTheProtocol() {
        for (float w : new float[]{1, 300, 1080, 2960, 7680, 20000}) {
            int scale = ViewportTransform.positionScale(w, w / 2);
            assertTrue(scale >= 1 && w * scale <= Short.MAX_VALUE);
        }
        assertTrue(ViewportTransform.positionScale(953, 2226) > 1);
    }

    @Test
    public void narrowVideoZoomsUntilItsDetailIsVisible() {
        t.setDetailWidth(9000);
        t.zoomBy(100f, 500, 1000);
        assertEquals(9f, t.getScale(), EPS);
        assertEquals(500, t.toContentX(500), EPS);
        // 넓은 자리에서는 전과 같은 6배이고, 넘친 배율은 가운데를 지키며 줄인다.
        t.setLayout(2000, 2000, 0, 0, 2000, 1125, 0, 0);
        assertEquals(ViewportTransform.MAX_SCALE, t.getScale(), 0f);
        assertEquals(1000, t.toContentX(1000), EPS);
        t.setLayout(1000, 2000, 0, 0, 1000, 562, 0, 0);
        assertEquals("다시 좁아져도 저절로 커지지 않는다", 6f, t.getScale(), 0f);
        t.restore(20f, 0.5f, 0.5f);
        assertEquals(9f, t.getScale(), 0f);
    }

    @Test
    public void outsideMeansFarFromTheVideo() {
        t.setContent(0, 700, 1000, 560);
        assertFalse(t.isOutside(500, 900, 24));
        assertFalse(t.isOutside(500, 680, 24));
        assertTrue(t.isOutside(500, 670, 24));
        assertTrue(t.isOutside(500, 1290, 24));
        t.zoomBy(3f, 500, 900);
        assertFalse(t.isOutside(500, 670, 24));
    }
}
