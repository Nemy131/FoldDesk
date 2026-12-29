package com.limelight.folddesk;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

public class StreamSizingTest {
    private static void check(int w, int h, int expectedW, int expectedH) {
        assertArrayEquals(w + "x" + h, new int[]{expectedW, expectedH}, StreamSizing.choose(w, h));
    }

    @Test
    public void registeredSizesAreExact() {
        int[][] sizes = {{2184, 1968}, {1968, 2184}, {2520, 1080}, {1080, 2520},
                {2960, 1848}, {1848, 2960}};
        for (int[] s : sizes) {
            check(s[0], s[1], s[0], s[1]);
        }
    }

    @Test
    public void splitScreenUsesNearestAspectInSameOrientation() {
        check(984, 2184, 1080, 2520);  // 폴드7 메인 세로를 좌우로 나눔
        check(1968, 1092, 2960, 1848); // 폴드7 메인 세로를 위아래로 나눔
        check(1480, 1848, 1968, 2184); // 탭 가로를 좌우로 나눔
        check(1080, 1260, 1968, 2184); // 커버를 위아래로 나눔
        check(2960, 924, 2520, 1080);
        check(1200, 1100, 2184, 1968);
        check(1100, 1200, 1968, 2184);
    }

    @Test
    public void resultIsIndependentCopy() {
        StreamSizing.choose(2184, 1968)[0] = 1;
        check(2184, 1968, 2184, 1968);
        StreamSizing.choose(1200, 1100)[0] = 1;
        check(2184, 1968, 2184, 1968);
    }

    @Test
    public void degenerateWindowDoesNotFail() {
        check(0, 0, 2184, 1968);
        check(1000, 1000, 2184, 1968);
    }

    @Test
    public void unfoldedPhoneUsesTheSetting() {
        // 폴드7 메인 화면(배율 2.625)은 750x832dp다.
        assertArrayEquals(new int[]{3840, 2160}, StreamSizing.chooseForWindow(1968, 2184, 2.625f, "monitor"));
        assertArrayEquals(new int[]{3840, 2160}, StreamSizing.chooseForWindow(2184, 1968, 2.625f, null));
        assertArrayEquals(new int[]{1920, 1080}, StreamSizing.chooseForWindow(1968, 2184, 2.625f, "large"));
        assertArrayEquals(new int[]{1080, 2520}, StreamSizing.chooseForWindow(1080, 2520, 2.625f, "large"));
        assertArrayEquals(new int[]{2960, 1848}, StreamSizing.chooseForWindow(2960, 1848, 2f, "large"));
    }
}
