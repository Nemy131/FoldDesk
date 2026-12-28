package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** 테스트가 가짜 도우미 노릇을 한다. */
public class TextFieldProbeTest {
    // Windows의 로컬 연결은 드물게 몇 초씩 멈춘다.
    private static final int TIMEOUT_MS = 15000;

    private final Semaphore answers = new Semaphore(0);
    private ServerSocket server;
    private Socket client;
    private BufferedReader in;
    private TextFieldProbe probe;

    @Before
    public void setUp() throws IOException {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        server.setSoTimeout(TIMEOUT_MS);
        probe = new TextFieldProbe("127.0.0.1", server.getLocalPort(), Runnable::run, answers::release);
    }

    @After
    public void tearDown() throws IOException {
        probe.close();
        if (client != null) {
            client.close();
        }
        server.close();
    }

    private void accept() throws IOException {
        client = server.accept();
        client.setSoTimeout(TIMEOUT_MS);
        in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
        assertEquals("FOLDDESK 1", in.readLine());
    }

    private void send(String text) throws IOException {
        client.getOutputStream().write(text.getBytes(StandardCharsets.US_ASCII));
    }

    private void connect() throws IOException {
        probe.start();
        accept();
        send("FOLDDESK 1\n");
    }

    private void assertAnswered() throws InterruptedException {
        assertTrue(answers.tryAcquire(2, TimeUnit.SECONDS));
    }

    private void assertNotAnswered() throws InterruptedException {
        assertFalse(answers.tryAcquire(300, TimeUnit.MILLISECONDS));
    }

    private void assertClosedByApp() throws IOException {
        try {
            assertNull(in.readLine());
        } catch (SocketException expected) {
            // Windows는 정상적으로 닫은 연결도 재설정으로 알릴 때가 있다.
        }
    }

    private void assertNoConnection() throws IOException {
        server.setSoTimeout(500);
        try {
            server.accept().close();
        } catch (SocketTimeoutException expected) {
            return;
        }
        throw new AssertionError("연결하면 안 되는데 연결함");
    }

    @Test
    public void answersOncePerTap() throws Exception {
        connect();
        probe.tap();
        assertEquals("TAP 0", in.readLine());
        send("TEXT 0\nTEXT 0\n");
        assertAnswered();
        assertNotAnswered();

        probe.tap();
        assertEquals("TAP 1", in.readLine());
        send("TE");
        Thread.sleep(50);
        send("XT 1\n");
        assertAnswered();
    }

    @Test
    public void ipv6Works() throws Exception {
        server.close();
        server = new ServerSocket(0, 5, InetAddress.getByName("::1"));
        server.setSoTimeout(TIMEOUT_MS);
        probe = new TextFieldProbe("::1", server.getLocalPort(), Runnable::run, answers::release);
        connect();
        probe.tap();
        assertEquals("TAP 0", in.readLine());
        send("TEXT 0\n");
        assertAnswered();
    }

    @Test
    public void otherIdsAreIgnored() throws Exception {
        connect();
        probe.tap();
        assertEquals("TAP 0", in.readLine());
        probe.tap();
        assertEquals("TAP 1", in.readLine());
        send("TEXT 0\nTEXT 2\nTEXT\nTEXT x\nHELLO\n");
        assertNotAnswered();
        send("TEXT 1\n");
        assertAnswered();
    }

    @Test
    public void lateAnswerIsIgnored() throws Exception {
        connect();
        probe.tap();
        assertEquals("TAP 0", in.readLine());
        Thread.sleep(1600);
        send("TEXT 0\n");
        assertNotAnswered();
    }

    @Test
    public void dismissedTapIsIgnored() throws Exception {
        connect();
        probe.tap();
        assertEquals("TAP 0", in.readLine());
        probe.dismiss();
        send("TEXT 0\n");
        assertNotAnswered();
    }

    @Test
    public void onlyNewestTapIsSentAfterConnecting() throws Exception {
        probe.start();
        accept();
        probe.tap();
        probe.tap();
        probe.tap();
        send("FOLDDESK 1\n");
        assertEquals("TAP 2", in.readLine());
        probe.tap();
        assertEquals("TAP 3", in.readLine());
    }

    @Test
    public void wrongGreetingDisables() throws Exception {
        probe.start();
        accept();
        send("FOLDDESK 2\n");
        assertClosedByApp();
        probe.tap();
        assertNoConnection();
    }

    @Test
    public void overlongGreetingDisables() throws Exception {
        probe.start();
        accept();
        send("x".repeat(65));
        assertClosedByApp();
        probe.tap();
        assertNoConnection();
    }

    @Test
    public void nextTapReconnects() throws Exception {
        connect();
        probe.tap();
        assertEquals("TAP 0", in.readLine());
        client.close();
        assertNoConnection(); // 탭이 없으면 다시 연결하지 않는다.
        server.setSoTimeout(TIMEOUT_MS);
        probe.tap();
        accept();
        send("FOLDDESK 1\n");
        assertEquals("TAP 1", in.readLine());
        send("TEXT 1\n");
        assertAnswered();
    }

    @Test
    public void missingServerIsQuietAndNotRetriedAtOnce() throws Exception {
        int port = server.getLocalPort();
        server.close();
        probe.start();
        Thread.sleep(2500); // Windows는 거절된 연결을 2초쯤 다시 시도한다.
        server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", port));
        probe.tap();
        assertNoConnection();
        assertNotAnswered();
    }

    @Test
    public void closeEndsConnection() throws Exception {
        connect();
        probe.tap();
        assertEquals("TAP 0", in.readLine());
        probe.close();
        assertClosedByApp();
        probe.tap();
        assertNoConnection();
        assertNotAnswered();
    }
}
