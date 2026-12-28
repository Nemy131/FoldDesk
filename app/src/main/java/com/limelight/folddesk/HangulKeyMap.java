package com.limelight.folddesk;

/** 글자를 US 배열 기준 Windows 가상 키로 바꾼다. 한글 자모는 두벌식 자리로 바꾼다. */
public final class HangulKeyMap {
    public static final class Key {
        public final short vk;
        public final boolean shift;

        private Key(int vk, boolean shift) {
            this.vk = (short) vk;
            this.shift = shift;
        }
    }

    private static final String JAMO =      "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡ";
    private static final String JAMO_KEYS = "QWERTYUIOPASDFGHJKLZXCVBNM";
    private static final String SHIFT_JAMO =      "ㅃㅉㄸㄲㅆㅒㅖ";
    private static final String SHIFT_JAMO_KEYS = "QWERTOP";

    // 같은 위치끼리 대응한다.
    private static final String SYMBOLS =       ";=,-./`[\\]'";
    private static final String SHIFT_SYMBOLS = ":+<_>?~{|}\"";
    private static final int[] SYMBOL_KEYS = {
            0xBA, 0xBB, 0xBC, 0xBD, 0xBE, 0xBF, 0xC0, 0xDB, 0xDC, 0xDD, 0xDE
    };
    private static final String SHIFT_DIGITS = ")!@#$%^&*(";

    private HangulKeyMap() {
    }

    /** 대응하는 키가 없으면 null. */
    public static Key fromChar(int codePoint) {
        if (codePoint >= 'a' && codePoint <= 'z') {
            return new Key(codePoint - 'a' + 'A', false);
        }
        if (codePoint >= 'A' && codePoint <= 'Z') {
            return new Key(codePoint, true);
        }
        if (codePoint == ' ' || (codePoint >= '0' && codePoint <= '9')) {
            return new Key(codePoint, false);
        }

        int i = SHIFT_DIGITS.indexOf(codePoint);
        if (i >= 0) {
            return new Key('0' + i, true);
        }
        i = SYMBOLS.indexOf(codePoint);
        if (i >= 0) {
            return new Key(SYMBOL_KEYS[i], false);
        }
        i = SHIFT_SYMBOLS.indexOf(codePoint);
        if (i >= 0) {
            return new Key(SYMBOL_KEYS[i], true);
        }
        i = JAMO.indexOf(codePoint);
        if (i >= 0) {
            return new Key(JAMO_KEYS.charAt(i), false);
        }
        i = SHIFT_JAMO.indexOf(codePoint);
        if (i >= 0) {
            return new Key(SHIFT_JAMO_KEYS.charAt(i), true);
        }
        return null;
    }
}
