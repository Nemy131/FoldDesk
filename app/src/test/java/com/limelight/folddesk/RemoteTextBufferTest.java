package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class RemoteTextBufferTest {
    /** PC의 입력 칸을 흉내 낸다. 백스페이스 한 번에 코드포인트 하나를 지운다. */
    private static final class FakePc implements RemoteTextBuffer.Sink {
        final StringBuilder text = new StringBuilder();
        int backspaces;
        int calls;

        @Override
        public void backspace(int count) {
            calls++;
            backspaces += count;
            for (int i = 0; i < count && text.length() > 0; i++) {
                text.setLength(text.offsetByCodePoints(text.length(), -1));
            }
        }

        @Override
        public void text(String utf8) {
            calls++;
            text.append(utf8);
        }
    }

    private final FakePc pc = new FakePc();
    private final RemoteTextBuffer buffer = new RemoteTextBuffer(pc);

    private void compose(String committed, String composing) {
        String full = committed + composing;
        buffer.update(full, committed.length(), full.length());
    }

    private void commit(String full) {
        buffer.update(full, -1, -1);
    }

    private void check(String expected, int backspaces) {
        assertEquals(expected, pc.text.toString());
        assertEquals(backspaces, pc.backspaces);
    }

    @Test
    public void composesHelloSyllableBySyllable() {
        String[][] steps = {
                {"", "ㅇ"}, {"", "아"}, {"", "안"},
                {"안", "ㄴ"}, {"안", "녀"}, {"안", "녕"},
                {"안녕", "ㅎ"}, {"안녕", "하"}, {"안녕", "핫"},
                {"안녕하", "세"}, {"안녕하", "셍"},
                {"안녕하세", "요"},
        };
        for (String[] step : steps) {
            compose(step[0], step[1]);
            check(step[0], 0);
            assertEquals(step[1], buffer.getHeld());
        }
        commit("안녕하세요");
        check("안녕하세요", 0);
        assertEquals("", buffer.getHeld());
    }

    @Test
    public void composesHelloWhenWholeWordIsComposing() {
        String[] steps = {"ㅇ", "아", "안", "안ㄴ", "안녀", "안녕", "안녕ㅎ", "안녕하", "안녕핫",
                "안녕하세", "안녕하셍", "안녕하세요"};
        for (String step : steps) {
            compose("", step);
            check(step.substring(0, step.length() - 1), 0);
        }
        commit("안녕하세요");
        check("안녕하세요", 0);
    }

    @Test
    public void finalConsonantMovesToNextSyllable() {
        compose("", "안");
        compose("아", "나");
        check("아", 0);
        assertEquals("나", buffer.getHeld());
        commit("아나");
        check("아나", 0);
    }

    @Test
    public void flushSendsHeldOnce() {
        compose("", "한");
        check("", 0);
        buffer.flush();
        buffer.flush();
        check("한", 0);
        assertEquals("", buffer.getHeld());
        commit("한");
        check("한", 0);
        assertEquals(1, pc.calls);
    }

    @Test
    public void compositionContinuesAfterFlush() {
        compose("", "하");
        buffer.flush();
        compose("", "한");
        assertEquals("한", buffer.getHeld());
        commit("한");
        check("한", 1);
    }

    @Test
    public void autoCorrectReplacesPreviousWord() {
        commit("teh");
        commit("the ");
        check("the ", 2);
    }

    @Test
    public void deletesEmojiAsOneCodePoint() {
        commit("a😀");
        commit("a");
        check("a", 1);
    }

    @Test
    public void emojiSharingHighSurrogateIsReplacedWhole() {
        commit("😀");
        commit("😁");
        check("😁", 1);
    }

    @Test
    public void loneHighSurrogateWaitsForItsPair() {
        commit("a\uD83D");
        check("a", 0);
        commit("a\uD83D\uDE00");
        check("a😀", 0);
    }

    @Test
    public void combiningMarksAndJoinedEmojiSurvive() {
        commit("e");
        commit("e\u0301");
        check("e\u0301", 0);
        commit("e\u0301👨\u200D👩");
        check("e\u0301👨\u200D👩", 0);
        commit("e\u0301");
        check("e\u0301", 3);
    }

    @Test
    public void latinCompositionIsSentImmediately() {
        compose("", "h");
        check("h", 0);
        compose("", "he");
        compose("", "hel");
        check("hel", 0);
        assertEquals("", buffer.getHeld());
        commit("help ");
        check("help ", 0);
    }

    @Test
    public void updateAfterResetDoesNotTouchOldText() {
        commit("abc");
        compose("abc", "가");
        buffer.reset();
        assertEquals("", buffer.getHeld());
        check("abc", 0);
        commit("");
        commit("x");
        check("abcx", 0);
    }

    @Test
    public void deletingHeldSyllableSendsNothing() {
        compose("가", "나");
        commit("가");
        check("가", 0);
        assertEquals("", buffer.getHeld());
    }

    @Test
    public void composingRegionOverSentTextDoesNotFlicker() {
        commit("가나");
        compose("", "가나");
        compose("", "가");
        check("가", 1);
        compose("", "각");
        check("", 2);
        commit("각");
        check("각", 2);
    }

    @Test
    public void composingRegionAwayFromEndIsNotHeld() {
        buffer.update("가나", 0, 1);
        check("가나", 0);
        assertEquals("", buffer.getHeld());
    }
}
