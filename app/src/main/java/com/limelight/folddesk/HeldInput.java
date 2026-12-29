package com.limelight.folddesk;

/** 새 화면을 기다리는 동안 친 글을 붙잡아 둔다. 보낼 때는 지우고 남은 글만 보낸다. */
public final class HeldInput {
    public interface Sink {
        void backspaces(int count);

        void text(String text);

        void enter();
    }

    private static final int MAX_LENGTH = 4000;
    private final StringBuilder text = new StringBuilder();
    private int backspaces;

    public void text(String added) {
        if (text.length() + added.length() <= MAX_LENGTH) {
            text.append(added);
        }
    }

    public void enter() {
        text("\n");
    }

    /** 붙잡은 글을 먼저 지우고, 모자라면 PC에 이미 있는 글을 지울 몫으로 센다. */
    public void backspace(int count) {
        for (int i = 0; i < count; i++) {
            if (text.length() > 0) {
                text.setLength(text.offsetByCodePoints(text.length(), -1));
            } else {
                backspaces++;
            }
        }
    }

    public boolean isEmpty() {
        return text.length() == 0 && backspaces == 0;
    }

    /** 붙잡고 있는 글. 없으면 null. */
    public String peekText() {
        return text.length() == 0 ? null : text.toString();
    }

    public void drainTo(Sink sink) {
        String pending = text.toString();
        int count = backspaces;
        text.setLength(0);
        backspaces = 0;
        if (count > 0) {
            sink.backspaces(count);
        }
        String[] lines = pending.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                sink.enter();
            }
            if (!lines[i].isEmpty()) {
                sink.text(lines[i]);
            }
        }
    }
}
