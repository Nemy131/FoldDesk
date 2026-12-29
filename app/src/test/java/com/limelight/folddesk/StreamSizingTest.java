package com.limelight.folddesk;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

public class StreamSizingTest {
    private static final int[] MONITOR = {3840, 2160}, SMALLER = {1920, 1080};

    @Test
    public void theMonitorIsSentAsItIs() {
        assertArrayEquals(MONITOR, StreamSizing.monitor(3840));
        assertArrayEquals("폭을 모르면 줄이지 않는다", MONITOR, StreamSizing.monitor(0));
    }

    @Test
    public void smallDecodersGetASmallerPicture() {
        assertArrayEquals(SMALLER, StreamSizing.monitor(1920));
        assertArrayEquals(SMALLER, StreamSizing.monitor(1280));
    }

    @Test
    public void resultIsIndependentCopy() {
        StreamSizing.monitor(3840)[0] = 1;
        assertArrayEquals(MONITOR, StreamSizing.monitor(3840));
    }
}
