package org.glavo.oruto.android;

import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;

/// Bridges Android soft keyboard and CJK IME actions to [OrutoNativeBridge].
public final class OrutoInputConnection extends BaseInputConnection {
    private static final int IME_COMMIT_TEXT = 1;
    private static final int IME_SET_COMPOSING_TEXT = 2;
    private static final int IME_DELETE_SURROUNDING = 3;
    private static final int IME_FINISH_COMPOSING = 4;

    private final OrutoNativeBridge bridge;

    public OrutoInputConnection(View targetView, OrutoNativeBridge bridge) {
        super(targetView, true);
        this.bridge = bridge;
    }

    @Override
    public boolean commitText(CharSequence text, int newCursorPosition) {
        bridge.imeEvent(IME_COMMIT_TEXT, text == null ? "" : text.toString(), newCursorPosition, 0);
        return true;
    }

    @Override
    public boolean setComposingText(CharSequence text, int newCursorPosition) {
        String value = text == null ? "" : text.toString();
        int cursor = newCursorPosition > 0 ? Math.min(value.length(), value.length() + newCursorPosition - 1) : 0;
        bridge.imeEvent(IME_SET_COMPOSING_TEXT, value, cursor, 0);
        return true;
    }

    @Override
    public boolean setComposingRegion(int start, int end) {
        return true;
    }

    @Override
    public boolean finishComposingText() {
        bridge.imeEvent(IME_FINISH_COMPOSING, "", 0, 0);
        return true;
    }

    @Override
    public boolean deleteSurroundingText(int beforeLength, int afterLength) {
        bridge.imeEvent(IME_DELETE_SURROUNDING, "", beforeLength, afterLength);
        return true;
    }

    @Override
    public boolean sendKeyEvent(KeyEvent event) {
        bridge.keyEvent(event.getAction(), event.getKeyCode(), event.getUnicodeChar(),
                event.getMetaState(), event.getRepeatCount(), event.getEventTime() * 1_000_000L);
        return true;
    }

    @Override
    public boolean performEditorAction(int editorAction) {
        if (editorAction == EditorInfo.IME_ACTION_DONE
                || editorAction == EditorInfo.IME_ACTION_SEARCH
                || editorAction == EditorInfo.IME_ACTION_GO
                || editorAction == EditorInfo.IME_ACTION_SEND
                || editorAction == EditorInfo.IME_ACTION_NEXT) {
            long now = System.nanoTime();
            bridge.keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, 0, 0, now);
            bridge.keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0, 0, 0, now);
            return true;
        }
        return super.performEditorAction(editorAction);
    }
}
