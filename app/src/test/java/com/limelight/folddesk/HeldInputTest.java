package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HeldInputTest {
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
        held.backspace(1);
        held.text("나");
        assertEquals("[가나]", drain(held));
        held.text("다");
        held.backspace(3);
        held.text("라");
        assertEquals("<2[라]", drain(held));
    }
}
