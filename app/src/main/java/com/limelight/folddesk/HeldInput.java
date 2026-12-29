package com.limelight.folddesk;

import java.util.ArrayList;
import java.util.List;

/**
 * 새 화면을 기다리는 동안 친 글과 글자 키를 친 순서대로 붙잡아 둔다. 물리 키는 PC의 한/영 상태에 따라
 * 다른 글자가 되므로 글로 바꾸지 않고 키로 되풀이한다.
 */
public final class HeldInput {
    public interface Sink {
        void backspaces(int count);

        void text(String text);

        void enter();

        /** 키를 눌렀다 뗀다. */
        void key(short code, byte modifiers, byte flags);
    }

    private static final class Key {
        final short code;
        final byte modifiers, flags;
        final String text;

        Key(short code, byte modifiers, byte flags, String text) {
            this.code = code;
            this.modifiers = modifiers;
            this.flags = flags;
            this.text = text;
        }
    }

    private static final int MAX_LENGTH = 4000;
    /** 이어진 글은 StringBuilder 하나, 키는 {@link Key} 하나. */
    private final List<Object> items = new ArrayList<>();
    private int length;
    private int backspaces;

    public void text(String added) {
        if (added.isEmpty() || length + added.length() > MAX_LENGTH) {
            return;
        }
        if (!(last() instanceof StringBuilder)) {
            items.add(new StringBuilder());
        }
        ((StringBuilder) last()).append(added);
        length += added.length();
    }

    public void enter() {
        text("\n");
    }

    /** @param text 이 키가 적는 글자. 지우는 키는 "\b", 글자가 없는 키(한/영 등)는 빈 문자열 */
    public void key(short code, byte modifiers, byte flags, String text) {
        if (length < MAX_LENGTH) {
            items.add(new Key(code, modifiers, flags, text));
            length++;
        }
    }

    /**
     * 붙잡은 글을 먼저 지우고, 모자라면 PC에 이미 있는 글을 지울 몫으로 센다. 앞이 키이면 글자 하나가 될지
     * 자모 하나가 될지 PC가 정하므로 지우는 것도 키로 붙잡는다.
     */
    public void backspace(int count, short code) {
        for (int i = 0; i < count; i++) {
            Object last = last();
            if (last instanceof StringBuilder) {
                StringBuilder text = (StringBuilder) last;
                int before = text.length();
                text.setLength(text.offsetByCodePoints(before, -1));
                length -= before - text.length();
                if (text.length() == 0) {
                    items.remove(items.size() - 1);
                }
            } else if (last != null) {
                key(code, (byte) 0, (byte) 0, "\b");
            } else {
                backspaces++;
            }
        }
    }

    private Object last() {
        return items.isEmpty() ? null : items.get(items.size() - 1);
    }

    public boolean isEmpty() {
        return items.isEmpty() && backspaces == 0;
    }

    /** 붙잡고 있는 글. 키는 자판에 적힌 글자로 적는다. 없으면 null. */
    public String peekText() {
        StringBuilder text = new StringBuilder();
        for (Object item : items) {
            if (!(item instanceof Key)) {
                text.append((StringBuilder) item);
            } else if (!((Key) item).text.equals("\b")) {
                text.append(((Key) item).text);
            } else if (text.length() > 0) {
                text.setLength(text.offsetByCodePoints(text.length(), -1));
            }
        }
        return text.length() == 0 ? null : text.toString();
    }

    public void drainTo(Sink sink) {
        List<Object> pending = new ArrayList<>(items);
        int count = backspaces;
        items.clear();
        length = 0;
        backspaces = 0;
        if (count > 0) {
            sink.backspaces(count);
        }
        for (Object item : pending) {
            if (item instanceof Key) {
                Key key = (Key) item;
                sink.key(key.code, key.modifiers, key.flags);
            } else {
                sendLines(item.toString(), sink);
            }
        }
    }

    /** 줄바꿈마다 엔터를 보낸다. */
    public static void sendLines(String text, Sink sink) {
        String[] lines = text.split("\n", -1);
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
