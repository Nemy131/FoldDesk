package com.limelight.folddesk;

import com.limelight.LimeLog;

import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * 방금 누른 곳이 글자 입력 칸인지 PC의 도우미에게 묻는다. 네트워크는 전용 스레드 하나에서만
 * 다루고, 도우미가 없거나 끊겨도 조용히 아무 일도 하지 않는다.
 *
 * <p>규약(ASCII 줄): 서로 "FOLDDESK 1"로 인사한 뒤 앱이 "TAP id"를 보내고, 글자 칸이면
 * 서버가 "TEXT id"로 답한다. 글자 칸이 아니면 답이 없다.
 */
public final class TextFieldProbe {
    public static final int PORT = 47920;

    private static final String GREETING = "FOLDDESK 1";
    private static final int MAX_LINE = 64;
    private static final long CONNECT_TIMEOUT_MS = 2000;
    private static final long RETRY_MS = 5000;
    private static final long ANSWER_MAX_MS = 1500;

    private final String host;
    private final int port;
    private final Executor uiExecutor;
    private final Runnable onTextField;

    // 아래 값은 this로 잠근다.
    private int lastId = -1;
    private long lastTapNanos;
    private boolean waiting; // 마지막 탭의 답을 아직 받아들인다.
    private boolean unsent;

    private volatile boolean closed;
    private volatile Selector selector;

    // 아래 값은 네트워크 스레드만 쓴다.
    private final ByteBuffer buffer = ByteBuffer.allocate(256);
    private final StringBuilder line = new StringBuilder();
    private boolean greeted;
    private boolean unsupported;

    /** onTextField는 uiExecutor에서 실행된다. 답이 아직 유효한지도 그때 확인한다. */
    public TextFieldProbe(String host, int port, Executor uiExecutor, Runnable onTextField) {
        this.host = host;
        this.port = port;
        this.uiExecutor = uiExecutor;
        this.onTextField = onTextField;
    }

    public void start() {
        Thread thread = new Thread(this::run, "TextFieldProbe");
        thread.setDaemon(true);
        thread.start();
    }

    /** 클릭을 보낸 직후에 부른다. 아직 보내지 못한 이전 탭은 버린다. */
    public void tap() {
        synchronized (this) {
            lastId++;
            lastTapNanos = System.nanoTime();
            waiting = unsent = true;
        }
        wakeup();
    }

    /** 사용자가 다른 조작을 시작했으므로 마지막 탭의 답을 쓰지 않는다. */
    public synchronized void dismiss() {
        waiting = unsent = false;
    }

    public void close() {
        closed = true;
        dismiss();
        wakeup();
    }

    private void wakeup() {
        Selector s = selector;
        if (s != null) {
            s.wakeup();
        }
    }

    private synchronized boolean isFresh() {
        return System.nanoTime() - lastTapNanos <= TimeUnit.MILLISECONDS.toNanos(ANSWER_MAX_MS);
    }

    private synchronized boolean hasUnsentTap() {
        unsent = unsent && isFresh();
        return unsent;
    }

    private synchronized boolean isLastTap(String id) {
        return waiting && id.equals(Integer.toString(lastId));
    }

    private void deliver(String id) {
        synchronized (this) {
            if (!isLastTap(id) || !isFresh()) {
                return;
            }
            waiting = false;
        }
        onTextField.run();
    }

    // ---- 네트워크 스레드 ----

    private void run() {
        try (Selector s = Selector.open()) {
            selector = s;
            while (!closed) {
                long retryNanos = 0;
                try {
                    connectAndServe();
                } catch (IOException | RuntimeException e) {
                    if (!closed) {
                        LimeLog.info("Text field helper unavailable: " + e);
                    }
                    // 인사까지 마친 연결이 끊긴 것이면 다음 탭에 바로 다시 연결한다.
                    retryNanos = greeted ? 0 : TimeUnit.MILLISECONDS.toNanos(RETRY_MS);
                }
                if (unsupported) {
                    return;
                }
                waitForTap(System.nanoTime(), retryNanos);
            }
        } catch (IOException e) {
            LimeLog.warning("Text field helper stopped: " + e);
        }
    }

    /** 간격이 지나기 전의 탭은 기다렸다 보내도 늦으므로 버린다. */
    private void waitForTap(long since, long intervalNanos) throws IOException {
        while (!closed) {
            if (hasUnsentTap()) {
                if (System.nanoTime() - since >= intervalNanos) {
                    return;
                }
                dismiss();
            }
            selector.select();
        }
    }

    private void connectAndServe() throws IOException {
        greeted = false;
        line.setLength(0);
        IOException failure = null;
        for (InetAddress address : InetAddress.getAllByName(host)) {
            if (closed) {
                return;
            }
            try (SocketChannel channel = SocketChannel.open()) {
                channel.configureBlocking(false);
                channel.setOption(StandardSocketOptions.TCP_NODELAY, true);
                channel.register(selector, SelectionKey.OP_CONNECT);
                try {
                    connect(channel, new InetSocketAddress(address, port));
                    serve(channel);
                } finally {
                    // 선택기에서 먼저 빼야 close()가 소켓을 바로 닫는다.
                    channel.keyFor(selector).cancel();
                    selector.selectNow();
                }
                return;
            } catch (IOException e) {
                if (greeted || unsupported) {
                    throw e;
                }
                failure = e;
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void connect(SocketChannel channel, InetSocketAddress address) throws IOException {
        SelectionKey key = channel.keyFor(selector);
        long start = System.nanoTime();
        boolean connected = channel.connect(address);
        while (!connected && !closed) {
            selectUntil(start);
            connected = channel.finishConnect();
        }
        key.interestOps(SelectionKey.OP_READ);
    }

    private void serve(SocketChannel channel) throws IOException {
        if (closed) {
            return;
        }
        send(channel, GREETING);
        long start = System.nanoTime();
        while (!closed) {
            if (!greeted) {
                selectUntil(start);
            } else {
                sendUnsentTap(channel);
                selector.select();
                selector.selectedKeys().clear();
            }
            receive(channel);
        }
    }

    /** start부터 제한 시간이 지나면 실패한다. */
    private void selectUntil(long start) throws IOException {
        long left = CONNECT_TIMEOUT_MS - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        if (left <= 0) {
            throw new SocketTimeoutException("No answer from " + host);
        }
        selector.select(left);
        selector.selectedKeys().clear();
    }

    private void sendUnsentTap(SocketChannel channel) throws IOException {
        int id;
        synchronized (this) {
            if (!hasUnsentTap()) {
                return;
            }
            unsent = false;
            id = lastId;
        }
        send(channel, "TAP " + id);
    }

    private static void send(SocketChannel channel, String text) throws IOException {
        ByteBuffer data = ByteBuffer.wrap((text + "\n").getBytes(StandardCharsets.US_ASCII));
        channel.write(data);
        if (data.hasRemaining()) {
            throw new IOException("Send buffer is full"); // 상대가 오래 읽지 않은 연결
        }
    }

    private void receive(SocketChannel channel) throws IOException {
        buffer.clear();
        if (channel.read(buffer) < 0) {
            throw new EOFException("Closed by the helper");
        }
        buffer.flip();
        while (buffer.hasRemaining()) {
            char c = (char) (buffer.get() & 0xFF);
            if (c == '\n') {
                String text = line.toString();
                line.setLength(0);
                onLine(text);
            } else if (line.length() < MAX_LINE) {
                line.append(c);
            } else {
                unsupported = !greeted;
                throw new IOException("Line is too long");
            }
        }
    }

    private void onLine(String text) throws IOException {
        if (!greeted) {
            if (!text.equals(GREETING)) {
                unsupported = true;
                throw new IOException("Unexpected greeting");
            }
            greeted = true;
        } else if (text.startsWith("TEXT ")) {
            String id = text.substring(5);
            if (isLastTap(id)) {
                uiExecutor.execute(() -> deliver(id));
            }
        }
    }
}
