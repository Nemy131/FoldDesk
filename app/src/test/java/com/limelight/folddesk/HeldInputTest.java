package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HeldInputTest {
    private static final short BACK = (short) 0x8008;

    private static String drain(HeldInput held) {
        StringBuilder log = new StringBuilder();
        held.drainTo(new HeldInput.Sink() {
            @Override
            public void backspaces(int count) {
                log.append("<").append(count);
            }

            @Override
            public void text(String text) {
                log.append("[").append(text).append("]");
            }

            @Override
            public void enter() {
                log.append("|");
            }

            @Override
            public void key(short code, byte modifiers, byte flags) {
                log.append("{").append(Integer.toHexString(code & 0xFF)).append("+").append(modifiers).append("}");
            }
        });
        assertTrue(held.isEmpty());
        return log.toString();
    }

    @Test
    public void keepsOrderAndLines() {
        HeldInput held = new HeldInput();
        held.text("안녕");
        held.enter();
        held.enter();
        held.text("하세요");
        assertEquals("안녕\n\n하세요", held.peekText());
        assertEquals("[안녕]||[하세요]", drain(held));
        assertEquals("", drain(held));
        assertNull(held.peekText());
    }

    @Test
    public void backspaceRemovesHeldTextFirst() {
        HeldInput held = new HeldInput();
        held.text("가\uD83D\uDE00");
        held.backspace(1, BACK);
        held.text("나");
        assertEquals("[가나]", drain(held));
        held.text("다");
        held.backspace(3, BACK);
        held.text("라");
        assertEquals("<2[라]", drain(held));
    }

    @Test
    public void keysStayInPlaceBetweenText() {
        HeldInput held = new HeldInput();
        held.text("가");
        held.key((short) 0x8041, (byte) 1, (byte) 0, "A");
        held.key((short) 0x800D, (byte) 0, (byte) 0, "\n");
        held.text("나다");
        held.backspace(1, BACK);
        assertEquals("가A\n나", held.peekText());
        assertEquals("[가]{41+1}{d+0}[나]", drain(held));
    }

    /** PC가 한글로 조합 중이면 지우는 키는 자모 하나만 지운다. 그래서 붙잡은 키를 우리가 지우지 않는다. */
    @Test
    public void backspaceAfterAKeyIsReplayed() {
        HeldInput held = new HeldInput();
        held.key((short) 0x8041, (byte) 0, (byte) 0, "a");
        held.key((short) 0x8042, (byte) 0, (byte) 0, "b");
        held.text("가");
        held.backspace(2, BACK);
        assertEquals("a", held.peekText());
        assertEquals("{41+0}{42+0}{8+0}", drain(held));
    }

    @Test
    public void heldInputIsLimited() {
        HeldInput held = new HeldInput();
        held.text(new String(new char[4000]).replace('\0', 'x'));
        held.text("y");
        held.key((short) 0x8041, (byte) 0, (byte) 0, "a");
        assertEquals(4000, held.peekText().length());
    }
}
