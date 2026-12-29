package com.limelight.folddesk.front;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** 화면 없이 확인하는 규칙: 여는 방법, 바로 연결, 실패 짝짓기, 주소 읽기. */
public class FrontRulesTest {
    private static final int REQUEST = MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989;

    @Test
    public void desktopIsFoundByNameOnly() {
        NvApp steam = new NvApp("Steam Big Picture", 1, false), desktop = new NvApp("desktop", 2, false);
        assertSame(desktop, HomeRules.findDesktop(Arrays.asList(steam, desktop)));
        assertNull(HomeRules.findDesktop(Collections.singletonList(steam)));
        assertNull(HomeRules.findDesktop(null));
    }

    @Test
    public void runningAppIsNotReplacedWithoutAsking() {
        NvApp desktop = new NvApp("Desktop", 2, false);
        assertEquals(HomeRules.Open.START, HomeRules.decide(desktop, 0));
        assertEquals(HomeRules.Open.START, HomeRules.decide(desktop, 2));
        assertEquals(HomeRules.Open.ASK_QUIT, HomeRules.decide(desktop, 1));
        assertEquals(HomeRules.Open.APP_LIST, HomeRules.decide(null, 0));
    }

    @Test
    public void lastPcIsPickedWhenStillRegistered() {
        assertEquals("b", HomeRules.pickPc(Arrays.asList("a", "b"), "b"));
        assertEquals("a", HomeRules.pickPc(Arrays.asList("a", "b"), "gone"));
        assertEquals("a", HomeRules.pickPc(Arrays.asList("a", "b"), null));
        assertNull(HomeRules.pickPc(Collections.emptyList(), "b"));
    }

    @Test
    public void autoConnectOnlyOnFreshLaunch() {
        assertTrue(HomeRules.autoConnect(true, true, false, false));
        assertFalse(HomeRules.autoConnect(false, true, false, false));
        assertFalse(HomeRules.autoConnect(true, false, false, false));
        assertFalse(HomeRules.autoConnect(true, true, true, false));
        assertFalse(HomeRules.autoConnect(true, true, false, true));
    }

    @Test
    public void everyPairResultHasItsOwnGuide() {
        assertNull(Failure.ofPairing(PairState.PAIRED));
        assertEquals(Failure.Kind.PAIR_WRONG_PIN, Failure.ofPairing(PairState.PIN_WRONG));
        assertEquals(Failure.Kind.PAIR_REJECTED, Failure.ofPairing(PairState.REJECTED_IMMEDIATELY));
        assertEquals(Failure.Kind.PAIR_BUSY, Failure.ofPairing(PairState.ALREADY_IN_PROGRESS));
        assertEquals(Failure.Kind.PAIR_FAILED, Failure.ofPairing(PairState.FAILED));
        assertEquals(Failure.Kind.PAIR_FAILED, Failure.ofPairing(PairState.NOT_PAIRED));
        assertEquals(Failure.Kind.PAIR_FAILED, Failure.ofPairing(null));
    }

    @Test
    public void startFailuresAreToldApart() {
        assertEquals(Failure.Kind.UNPAIRED, Failure.ofStage(0, 0, "Device not paired with computer"));
        assertEquals(Failure.Kind.OFFLINE, Failure.ofStage(REQUEST, 0, "Failed to connect to /192.168.0.24:47989"));
        assertEquals(Failure.Kind.OFFLINE, Failure.ofStage(REQUEST, 0, "timeout"));
        // PC가 답은 했거나, 답했는지 알 수 없는 것을 응답 없음이라고 하지 않는다
        assertEquals(Failure.Kind.NO_START, Failure.ofStage(REQUEST, 0, "Certificate mismatch"));
        assertEquals(Failure.Kind.NO_START, Failure.ofStage(REQUEST, 0, null));
        assertEquals(Failure.Kind.NO_START, Failure.ofStage(0, 503, "timeout"));
        assertEquals(Failure.Kind.NO_START, Failure.ofStage(MoonBridge.ML_PORT_FLAG_TCP_48010, 110, null));
    }

    @Test
    public void terminationsAreToldApart() {
        assertNull(Failure.ofTermination(MoonBridge.ML_ERROR_GRACEFUL_TERMINATION, true));
        assertEquals(Failure.Kind.DROPPED, Failure.ofTermination(-1, true));
        assertEquals(Failure.Kind.NO_START, Failure.ofTermination(-1, false));
        assertEquals(Failure.Kind.NO_START, Failure.ofTermination(MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC, true));
        assertEquals(Failure.Kind.NO_START, Failure.ofTermination(MoonBridge.ML_ERROR_PROTECTED_CONTENT, true));
        assertEquals("503", Failure.codeText(503));
        assertEquals("80030023", Failure.codeText(0x80030023));
    }

    @Test
    public void stagesMoveForward() {
        assertEquals(1, ConnectingScreen.stepOf("Desktop"));
        assertEquals(2, ConnectingScreen.stepOf("RTSP handshake"));
        assertEquals(2, ConnectingScreen.stepOf("control stream establishment"));
        assertEquals(3, ConnectingScreen.stepOf("video stream establishment"));
        assertEquals(3, ConnectingScreen.stepOf("input stream establishment"));
    }

    @Test
    public void addressesAreRead() {
        assertEquals(new ComputerDetails.AddressTuple("192.168.0.24", 47989), PcAdder.parse("192.168.0.24"));
        assertEquals(new ComputerDetails.AddressTuple("my-pc", 48000), PcAdder.parse("my-pc:48000"));
        assertEquals(47989, PcAdder.parse("fe80::1").port);
        assertEquals(47000, PcAdder.parse("[fe80::1]:47000").port);
        assertNull(PcAdder.parse("my pc"));
        assertNull(PcAdder.parse("[::1"));
    }

    @Test
    public void subnetsAreCompared() {
        byte[] a = {(byte) 192, (byte) 168, 0, 24}, b = {(byte) 192, (byte) 168, 1, 5};
        assertTrue(PcAdder.samePrefix(a, b, 16));
        assertFalse(PcAdder.samePrefix(a, b, 24));
        assertTrue(PcAdder.samePrefix(a, a, 32));
    }

    @Test
    public void shapesFollowWidth() {
        assertEquals(DeviceShape.COVER, DeviceShape.layout(411));
        assertEquals(DeviceShape.FOLD, DeviceShape.layout(749));
        assertEquals(DeviceShape.TAB, DeviceShape.layout(1480));
        assertEquals(DeviceShape.COVER, DeviceShape.device(411, true));
        assertEquals(DeviceShape.FOLD, DeviceShape.device(749, true));
        assertEquals(DeviceShape.TAB, DeviceShape.device(924, false));
    }
}
