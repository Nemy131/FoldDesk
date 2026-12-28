package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class HangulKeyMapTest {
    private static void check(int cp, int vk, boolean shift) {
        HangulKeyMap.Key key = HangulKeyMap.fromChar(cp);
        String name = new String(Character.toChars(cp));
        assertNotNull(name, key);
        assertEquals(name, vk, key.vk);
        assertEquals(name, shift, key.shift);
    }

    @Test
    public void lettersDigitsAndSpace() {
        for (int c = 'A'; c <= 'Z'; c++) {
            check(c, c, true);
            check(Character.toLowerCase(c), c, false);
        }
        for (int c = '0'; c <= '9'; c++) {
            check(c, c, false);
        }
        check(' ', 0x20, false);
    }

    @Test
    public void usSymbols() {
        String plain = "`-=[]\\;',./";
        String shifted = "~_+{}|:\"<>?";
        int[] vks = {0xC0, 0xBD, 0xBB, 0xDB, 0xDD, 0xDC, 0xBA, 0xDE, 0xBC, 0xBE, 0xBF};
        for (int i = 0; i < vks.length; i++) {
            check(plain.charAt(i), vks[i], false);
            check(shifted.charAt(i), vks[i], true);
        }
        String digits = "1234567890";
        String shiftedDigits = "!@#$%^&*()";
        for (int i = 0; i < digits.length(); i++) {
            check(shiftedDigits.charAt(i), digits.charAt(i), true);
        }
    }

    @Test
    public void everyPrintableAsciiHasKey() {
        for (int c = 0x20; c < 0x7F; c++) {
            assertNotNull(String.valueOf((char) c), HangulKeyMap.fromChar(c));
        }
    }

    @Test
    public void jamoUseDubeolsikPositions() {
        String[] rows = {"ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"};
        String[] keys = {"QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"};
        for (int r = 0; r < rows.length; r++) {
            assertEquals(keys[r].length(), rows[r].length());
            for (int i = 0; i < rows[r].length(); i++) {
                check(rows[r].charAt(i), keys[r].charAt(i), false);
            }
        }
    }

    @Test
    public void doubledJamoUseShift() {
        String jamo = "ㅃㅉㄸㄲㅆㅒㅖ";
        String keys = "QWERTOP";
        for (int i = 0; i < jamo.length(); i++) {
            check(jamo.charAt(i), keys.charAt(i), true);
        }
    }

    @Test
    public void unmappedCharactersReturnNull() {
        for (char c : "ㅘㅙㅚㅝㅞㅟㅢㄳㄵㅄ가힣é\n".toCharArray()) {
            assertNull(String.valueOf(c), HangulKeyMap.fromChar(c));
        }
        assertNull(HangulKeyMap.fromChar(0x1F600));
        assertNull(HangulKeyMap.fromChar(-1));
    }
}
