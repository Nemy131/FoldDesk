package com.limelight.folddesk;

/**
 * IME 버퍼의 내용과 PC에 이미 보낸 내용을 비교해 차이만 백스페이스와 문자열로 보낸다.
 * 조합 중인 마지막 한글 글자는 확정될 때까지 보류한다. 비교 단위는 코드포인트다.
 */
public final class RemoteTextBuffer {
    public interface Sink {
        void backspace(int count);
        void text(String utf8);
    }

    private final Sink sink;
    private String sent = "";
    private String held = "";

    public RemoteTextBuffer(Sink sink) {
        this.sink = sink;
    }

    /** 조합 구간이 없으면 composingStart와 composingEnd에 -1을 넘긴다. */
    public void update(CharSequence full, int composingStart, int composingEnd) {
        String target = full == null ? "" : full.toString();

        // 짝이 아직 오지 않은 상위 서로게이트는 UTF-8로 보낼 수 없으므로 다음 갱신을 기다린다.
        if (!target.isEmpty() && Character.isHighSurrogate(target.charAt(target.length() - 1))) {
            target = target.substring(0, target.length() - 1);
        }

        String newHeld = "";
        // 이미 보낸 글자에 조합 구간만 다시 잡힌 경우에는 지웠다가 보류할 필요가 없다.
        if (!sent.startsWith(target) && isComposingAtEnd(target, composingStart, composingEnd)) {
            int lastStart = target.offsetByCodePoints(target.length(), -1);
            if (isHangul(target.codePointAt(lastStart))) {
                newHeld = target.substring(lastStart);
                target = target.substring(0, lastStart);
            }
        }

        held = newHeld;
        sendDifference(target);
    }

    /** 보류 중인 글자를 보낸다. */
    public void flush() {
        if (held.isEmpty()) {
            return;
        }
        String text = held;
        held = "";
        sent += text;
        sink.text(text);
    }

    /** 기억한 내용만 비운다. PC로는 아무것도 보내지 않는다. */
    public void reset() {
        sent = "";
        held = "";
    }

    public String getHeld() {
        return held;
    }

    private void sendDifference(String target) {
        String old = sent;
        int common = commonPrefix(old, target);
        int backspaces = old.codePointCount(common, old.length());
        String added = target.substring(common);

        sent = target;
        if (backspaces > 0) {
            sink.backspace(backspaces);
        }
        if (!added.isEmpty()) {
            sink.text(added);
        }
    }

    private static int commonPrefix(String a, String b) {
        int i = 0;
        while (i < a.length() && i < b.length()) {
            int cp = a.codePointAt(i);
            if (cp != b.codePointAt(i)) {
                break;
            }
            i += Character.charCount(cp);
        }
        return i;
    }

    private static boolean isComposingAtEnd(String text, int start, int end) {
        return start >= 0 && end >= 0 && start != end && Math.max(start, end) == text.length();
    }

    private static boolean isHangul(int cp) {
        return (cp >= 0xAC00 && cp <= 0xD7A3)   // 음절
                || (cp >= 0x3130 && cp <= 0x318F) // 호환 자모
                || (cp >= 0x1100 && cp <= 0x11FF) // 첫가끝 자모
                || (cp >= 0xA960 && cp <= 0xA97F)
                || (cp >= 0xD7B0 && cp <= 0xD7FF);
    }
}
