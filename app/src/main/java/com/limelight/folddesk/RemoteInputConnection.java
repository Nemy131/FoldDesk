package com.limelight.folddesk;

import android.content.Context;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.Selection;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;

/**
 * IME 편집을 내부 버퍼에 적용하고, 바뀐 부분만 PC로 보내는 입력 연결.
 * 모든 호출은 UI 스레드에서 온다.
 */
public final class RemoteInputConnection extends BaseInputConnection {
    public interface Host {
        void sendBackspaces(int count);
        void sendText(String text);
        /** 누름과 뗌을 함께 보낸다. */
        void sendKey(short vk, boolean shift);
        void sendEnter();
        /** 도구 막대의 조합키가 켜져 있는가. */
        boolean hasActiveModifiers();
        /** 빈 문자열이면 미리보기를 숨긴다. */
        void onPreviewChanged(String held);
        void requestRestartInput();
        /** 이 클래스가 처리하지 않는 키. */
        boolean handleKeyEvent(KeyEvent event);
    }

    private static final int MAX_BUFFER_LENGTH = 200;
    /** 빈 버퍼에서 한 번에 보낼 백스페이스의 상한. 일부 IME는 아주 큰 값을 넘긴다. */
    private static final int MAX_BLIND_BACKSPACES = 64;
    /** 이미 처리한 조합 글자가 다시 들어오는 것을 걸러 내는 시간. */
    private static final long CONSUMED_TIMEOUT_MS = 500;
    private static final short VK_BACK = 0x08;

    private final View view;
    private final Host host;
    private final RemoteTextBuffer buffer;

    private boolean valid = true;
    private int batchDepth;
    private boolean restartPending;
    private boolean restartOnKeyUp;
    private String preview = "";

    /** 이미 보냈지만 IME는 아직 조합 중이라고 여길 수 있는 글자. 없으면 빈 문자열. */
    private String consumed = "";
    private long consumedAt;

    public RemoteInputConnection(View view, Host host) {
        super(view, true);
        this.view = view;
        this.host = host;
        this.buffer = new RemoteTextBuffer(new RemoteTextBuffer.Sink() {
            @Override
            public void backspace(int count) {
                RemoteInputConnection.this.host.sendBackspaces(count);
            }

            @Override
            public void text(String utf8) {
                sendTextWithEnters(utf8);
            }
        });
    }

    public static void configure(EditorInfo info) {
        info.inputType = InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN;
        info.initialSelStart = 0;
        info.initialSelEnd = 0;
    }

    /** 보류 글자를 보내고 버퍼를 비운 뒤 미리보기를 숨긴다. */
    public void flushAndReset() {
        if (!valid) {
            return;
        }

        // 배치 도중이면 아직 보내지 않은 편집이 있을 수 있다.
        syncBuffer();
        buffer.flush();

        Editable content = getEditable();
        int start = getComposingSpanStart(content);
        int end = getComposingSpanEnd(content);
        if (start >= 0 && end >= 0 && start != end) {
            markConsumed(content.subSequence(Math.min(start, end), Math.max(start, end)).toString());
        }

        boolean hadContent = content.length() > 0;
        removeComposingSpans(content);
        content.clear();
        Selection.setSelection(content, 0);
        buffer.reset();
        updatePreview();
        if (hadContent) {
            notifySelection();
        }
    }

    /** 이후에 오는 IME 호출을 모두 무시한다. 보류 글자를 보내려면 먼저 flushAndReset()을 부른다. */
    public void invalidate() {
        if (!valid) {
            return;
        }
        valid = false;
        buffer.reset();
        updatePreview();
    }

    @Override
    public boolean beginBatchEdit() {
        if (!valid) {
            return false;
        }
        batchDepth++;
        return true;
    }

    @Override
    public boolean endBatchEdit() {
        if (!valid || batchDepth == 0) {
            return false;
        }
        if (--batchDepth > 0) {
            return true;
        }

        syncBuffer();
        Editable content = getEditable();
        if (content.length() > MAX_BUFFER_LENGTH && getComposingSpanStart(content) < 0) {
            restartPending = true;
        }
        if (restartPending) {
            restartPending = false;
            flushAndReset();
            host.requestRestartInput();
        } else {
            notifySelection();
        }
        return false;
    }

    @Override
    public boolean commitText(CharSequence text, int newCursorPosition) {
        if (!valid) {
            return false;
        }
        beginBatchEdit();
        String original = text == null ? "" : text.toString();
        String rest = takeNewText(original, false);
        // 이미 처리한 글자뿐이면 버퍼에 할 일이 없다.
        if (!rest.isEmpty() || original.isEmpty()) {
            commitLines(rest, newCursorPosition);
        }
        endBatchEdit();
        return true;
    }

    @Override
    public boolean setComposingText(CharSequence text, int newCursorPosition) {
        if (!valid) {
            return false;
        }
        beginBatchEdit();
        String original = text == null ? "" : text.toString();
        String rest = takeNewText(original, true);
        if (!rest.isEmpty() || original.isEmpty()) {
            super.setComposingText(rest, newCursorPosition);
        }
        endBatchEdit();
        return true;
    }

    @Override
    public boolean setComposingRegion(int start, int end) {
        if (!valid) {
            return false;
        }
        beginBatchEdit();
        super.setComposingRegion(start, end);
        endBatchEdit();
        return true;
    }

    @Override
    public boolean finishComposingText() {
        if (!valid) {
            return false;
        }
        beginBatchEdit();
        consumed = "";
        super.finishComposingText();
        endBatchEdit();
        return true;
    }

    @Override
    public boolean setSelection(int start, int end) {
        if (!valid) {
            return false;
        }
        beginBatchEdit();
        super.setSelection(start, end);
        endBatchEdit();
        return true;
    }

    @Override
    public boolean deleteSurroundingText(int beforeLength, int afterLength) {
        return deleteSurrounding(beforeLength, afterLength, false);
    }

    @Override
    public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
        return deleteSurrounding(beforeLength, afterLength, true);
    }

    @Override
    public boolean sendKeyEvent(KeyEvent event) {
        if (!valid) {
            return false;
        }

        int keyCode = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;

        if (keyCode == KeyEvent.KEYCODE_DEL) {
            if (down) {
                deleteBeforeCursor();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (down) {
                enter();
            }
            return true;
        }
        if (KeyEvent.isModifierKey(keyCode) || event.isSystem()) {
            return host.handleKeyEvent(event);
        }

        if (down && getEditable().length() > 0) {
            flushAndReset();
            restartOnKeyUp = true;
        }
        boolean handled = host.handleKeyEvent(event);
        // 누름에서 다시 시작하면 뗌이 옛 연결로 와서 버려지고 키가 눌린 채 남는다.
        if (event.getAction() == KeyEvent.ACTION_UP && restartOnKeyUp) {
            restartOnKeyUp = false;
            requestRestart();
        }
        return handled;
    }

    @Override
    public boolean performEditorAction(int actionCode) {
        if (!valid) {
            return false;
        }
        enter();
        return true;
    }

    private boolean deleteSurrounding(int before, int after, boolean codePoints) {
        if (!valid) {
            return false;
        }
        if (before > 0 && host.hasActiveModifiers()) {
            sendModifiedBackspace();
            return true;
        }

        beginBatchEdit();
        if (getEditable().length() == 0) {
            if (before > 0) {
                syncBuffer();
                host.sendBackspaces(Math.min(before, MAX_BLIND_BACKSPACES));
            }
        } else if (codePoints) {
            super.deleteSurroundingTextInCodePoints(before, after);
        } else {
            super.deleteSurroundingText(before, after);
        }
        endBatchEdit();
        return true;
    }

    private void deleteBeforeCursor() {
        if (host.hasActiveModifiers()) {
            sendModifiedBackspace();
            return;
        }

        beginBatchEdit();
        Editable content = getEditable();
        if (content.length() == 0) {
            syncBuffer();
            host.sendBackspaces(1);
        } else {
            int a = Selection.getSelectionStart(content);
            int b = Selection.getSelectionEnd(content);
            int start = Math.min(a, b);
            int end = Math.max(a, b);
            if (start < 0) {
                start = end = content.length();
            }
            if (start == end && start > 0) {
                start = Character.offsetByCodePoints(content, end, -1);
            }
            content.delete(start, end);
        }
        endBatchEdit();
    }

    private void sendModifiedBackspace() {
        flushAndReset();
        host.sendKey(VK_BACK, false);
        requestRestart();
    }

    private void enter() {
        flushAndReset();
        host.sendEnter();
        requestRestart();
    }

    /** 줄바꿈마다 엔터를 보내고 나머지는 버퍼에 확정한다. */
    private void commitLines(String text, int newCursorPosition) {
        String[] lines = splitLines(text);
        for (int i = 0; i < lines.length; i++) {
            boolean last = i == lines.length - 1;
            if (!last || i == 0 || !lines[i].isEmpty()) {
                super.commitText(lines[i], last ? newCursorPosition : 1);
            }
            if (!last) {
                flushAndReset();
                host.sendEnter();
                restartPending = true;
            }
        }
    }

    /**
     * 이미 처리한 앞부분을 빼고, 조합키가 켜져 있으면 글자를 키로 보낸다.
     * 버퍼에 넣을 나머지를 돌려준다.
     */
    private String takeNewText(String text, boolean composing) {
        boolean modified = !text.isEmpty() && host.hasActiveModifiers();
        if (modified && getEditable().length() > 0) {
            flushAndReset();
        }

        String known = "";
        if (!consumed.isEmpty()) {
            if (SystemClock.uptimeMillis() - consumedAt <= CONSUMED_TIMEOUT_MS
                    && text.startsWith(consumed)) {
                known = consumed;
            }
            if (!composing || known.isEmpty()) {
                consumed = "";
            }
        }

        int pos = known.length();
        boolean sentKey = false;
        while (modified && pos < text.length() && host.hasActiveModifiers()) {
            int cp = text.codePointAt(pos);
            HangulKeyMap.Key key = HangulKeyMap.fromChar(cp);
            if (key == null) {
                break;
            }
            host.sendKey(key.vk, key.shift);
            sentKey = true;
            pos += Character.charCount(cp);
        }

        if (sentKey) {
            if (composing) {
                // 같은 글자가 commitText로 한 번 더 와도 키를 다시 보내지 않는다.
                consumed = text.substring(0, pos);
                consumedAt = SystemClock.uptimeMillis();
            }
            restartPending = true;
        }
        return text.substring(pos);
    }

    private void markConsumed(String composingText) {
        consumed += composingText;
        consumedAt = SystemClock.uptimeMillis();
    }

    private void requestRestart() {
        if (batchDepth > 0) {
            restartPending = true;
        } else if (valid) {
            flushAndReset();
            host.requestRestartInput();
        }
    }

    private void syncBuffer() {
        Editable content = getEditable();
        buffer.update(content, getComposingSpanStart(content), getComposingSpanEnd(content));
        updatePreview();
    }

    private void updatePreview() {
        String held = buffer.getHeld();
        if (!held.equals(preview)) {
            preview = held;
            host.onPreviewChanged(held);
        }
    }

    private void notifySelection() {
        InputMethodManager imm = (InputMethodManager)
                view.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm == null) {
            return;
        }
        Editable content = getEditable();
        imm.updateSelection(view,
                Selection.getSelectionStart(content), Selection.getSelectionEnd(content),
                getComposingSpanStart(content), getComposingSpanEnd(content));
    }

    private void sendTextWithEnters(String text) {
        String[] lines = splitLines(text);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                host.sendEnter();
            }
            if (!lines[i].isEmpty()) {
                host.sendText(lines[i]);
            }
        }
    }

    private static String[] splitLines(String text) {
        return text.split("\r\n|\r|\n", -1);
    }
}
