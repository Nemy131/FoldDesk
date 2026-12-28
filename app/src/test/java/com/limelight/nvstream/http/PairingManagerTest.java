package com.limelight.nvstream.http;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Test;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;

public class PairingManagerTest {
    @Test
    public void quickRefusalIsImmediateRejection() {
        assertTrue(PairingManager.isImmediateRejection(20, MoonBridge.LI_PS_SERVER_ERROR));
        assertTrue(PairingManager.isImmediateRejection(20, MoonBridge.LI_PS_MISSING_RESP));
        assertTrue(PairingManager.isImmediateRejection(20, MoonBridge.LI_PS_ALREADY_IN_PROGRESS));
        assertTrue(PairingManager.isImmediateRejection(20, new IOException("unexpected end of stream")));
        assertTrue(PairingManager.isImmediateRejection(20, new SocketException("Connection reset")));
        assertTrue(PairingManager.isImmediateRejection(20, new HostHttpResponseException(409, "Conflict")));
    }

    @Test
    public void lateRefusalIsNot() {
        assertFalse(PairingManager.isImmediateRejection(3000, MoonBridge.LI_PS_SERVER_ERROR));
        assertFalse(PairingManager.isImmediateRejection(3000, new IOException("unexpected end of stream")));
        assertFalse(PairingManager.isImmediateRejection(Long.MAX_VALUE, MoonBridge.LI_PS_SERVER_ERROR));
    }

    @Test
    public void otherFailuresAreNot() {
        assertFalse(PairingManager.isImmediateRejection(20, MoonBridge.LI_PS_OK));
        assertFalse(PairingManager.isImmediateRejection(20, MoonBridge.LI_PS_INCORRECT_PIN));
        assertFalse(PairingManager.isImmediateRejection(20, MoonBridge.LI_PS_SERVER_ID_MISMATCH));
        assertFalse(PairingManager.isImmediateRejection(20, new ConnectException()));
        assertFalse(PairingManager.isImmediateRejection(20, new SocketTimeoutException()));
        assertFalse(PairingManager.isImmediateRejection(20, new FileNotFoundException()));
    }
}
