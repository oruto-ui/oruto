package org.glavo.oruto.platform.android.internal;

import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.ime.ImeAnchor;
import org.glavo.oruto.spi.ime.ImeCompositionClause;
import org.glavo.oruto.spi.ime.ImeEvent;
import org.glavo.oruto.spi.ime.ImeEventKind;
import org.glavo.oruto.spi.ime.ImeInputCapability;
import org.glavo.oruto.spi.ime.ImeInputMode;
import org.glavo.oruto.spi.ime.ImeInputOptions;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adapts Android `InputConnection` edits to Oruto's [ImeInputCapability].
@NotNullByDefault
public final class AndroidIme implements ImeInputCapability {
    /// Outgoing bridge driving soft keyboard visibility and selection state.
    private final AndroidHostBridge bridge;
    /// Fallback sink delivering password commits as key events without composition.
    private final Consumer<HostKeyEvent> passwordTextSink;
    /// Current editor callback registered by `WindowHostSession`.
    private @Nullable Consumer<ImeEvent> listener;
    /// Active editor configuration.
    private ImeInputOptions options = ImeInputOptions.of(ImeInputMode.TEXT);
    /// Whether an editable field currently owns IME focus.
    private boolean active;
    /// Whether an uncommitted composing region is open.
    private boolean composing;
    /// Latest committed composing text.
    private String composingText = "";
    /// Bounded surrounding document snapshot.
    private String surroundingText = "";
    /// Document offset of index 0 in [surroundingText].
    private int documentOffset;
    /// Selection start/end relative to [surroundingText].
    private int selStart;
    /// Selection end relative to [surroundingText].
    private int selEnd;

    /// Creates an IME adapter backed by [bridge].
    public AndroidIme(AndroidHostBridge bridge, Consumer<HostKeyEvent> passwordTextSink) {
        this.bridge = bridge;
        this.passwordTextSink = passwordTextSink;
    }

    /// Activates or deactivates the soft keyboard for [mode].
    @Override
    public void setActive(boolean value, ImeInputMode mode) {
        setActive(value, ImeInputOptions.of(mode));
    }

    /// Activates or deactivates the soft keyboard with explicit editing hints.
    @Override
    public void setActive(boolean value, ImeInputOptions next) {
        boolean wasActive = active;
        var prevOptions = options;
        if (!value) {
            cancelComposition();
            surroundingText = "";
            documentOffset = selStart = selEnd = 0;
        }
        active = value;
        options = next;
        if (value) {
            if (!wasActive || !next.equals(prevOptions)) bridge.showSoftKeyboard(next);
        } else if (wasActive) {
            bridge.hideSoftKeyboard();
        }
    }

    /// Surrounding text is requested only for non-password editors.
    @Override
    public boolean needsSurroundingText() {
        return active && options.mode() != ImeInputMode.PASSWORD;
    }

    /// Updates the local surrounding text slice and notifies the Android input connection.
    @Override
    public void updateSurroundingText(String text, int offset, int start, int end) {
        if (!needsSurroundingText()) return;
        surroundingText = text;
        documentOffset = offset;
        selStart = Math.clamp(start, 0, text.length());
        selEnd = Math.clamp(end, selStart, text.length());
        int docStart = offset + selStart;
        int docEnd = offset + selEnd;
        int compStart = composing ? docEnd : -1;
        int compEnd = composing ? docEnd + composingText.length() : -1;
        bridge.updateImeSelection(docStart, docEnd, compStart, compEnd);
    }

    /// Soft keyboards on Android manage their own viewport placement.
    @Override
    public void updateAnchor(ImeAnchor anchor) {}

    /// Discards any pending composing string once.
    @Override
    public void cancelComposition() {
        boolean wasComposing = composing;
        composing = false;
        composingText = "";
        if (wasComposing && listener != null && options.mode() != ImeInputMode.PASSWORD) {
            listener.accept(new ImeEvent(ImeEventKind.CANCEL, "", -1, -1, List.of(), 0, 0));
        }
    }

    /// Installs or clears the editor event consumer.
    @Override
    public void setListener(@Nullable Consumer<ImeEvent> next) {
        listener = next;
    }

    /// Handles Android `InputConnection.commitText`.
    public void onCommitText(String text, long timestampNanos) {
        if (!active) return;
        if (options.mode() == ImeInputMode.PASSWORD) {
            for (int i = 0; i < text.length();) {
                int cp = text.codePointAt(i);
                passwordTextSink.accept(new HostKeyEvent(
                        HostKeyAction.DOWN, 0, 0, Character.toString(cp), 0, timestampNanos));
                i += Character.charCount(cp);
            }
            return;
        }
        composing = false;
        composingText = "";
        applyLocalReplacement(selStart, selEnd, text);
        if (listener != null) {
            listener.accept(new ImeEvent(
                    ImeEventKind.COMMIT, text, -1, -1, List.of(), text.length(), text.length()));
        }
    }

    /// Handles Android `InputConnection.setComposingText`.
    public void onSetComposingText(String text, int cursorUtf16) {
        if (!active || options.mode() == ImeInputMode.PASSWORD) return;
        if (text.isEmpty()) {
            cancelComposition();
            return;
        }
        boolean started = !composing;
        composing = true;
        composingText = text;
        int cursor = Math.clamp(cursorUtf16, 0, text.length());
        if (listener != null) {
            if (started) {
                listener.accept(new ImeEvent(ImeEventKind.START_COMPOSITION, "", -1, -1, List.of(), 0, 0));
            }
            var clauses = List.of(new ImeCompositionClause(0, text.length(), true));
            listener.accept(new ImeEvent(ImeEventKind.UPDATE_PREEDIT, text, -1, -1, clauses, cursor, cursor));
        }
    }

    /// Handles Android `InputConnection.deleteSurroundingText`, clamping cleanly to UTF-16 scalar boundaries.
    public void onDeleteSurrounding(int beforeLength, int afterLength) {
        if (!active || options.mode() == ImeInputMode.PASSWORD || listener == null) return;
        int before = Math.max(0, beforeLength);
        int after = Math.max(0, afterLength);
        if (before == 0 && after == 0) return;
        if (surroundingText.isEmpty()) return;
        int localStart = clampBack(surroundingText, selStart, before);
        int localEnd = clampForward(surroundingText, selEnd, after);
        if (localStart == selStart && localEnd == selEnd) return;
        int docStart = documentOffset + localStart;
        int docEnd = documentOffset + localEnd;
        applyLocalReplacement(localStart, localEnd, "");
        listener.accept(new ImeEvent(ImeEventKind.COMMIT, "", docStart, docEnd, List.of(), 0, 0));
    }

    /// Handles Android `InputConnection.finishComposingText`, committing the active preedit string.
    public void onFinishComposing() {
        if (!active || !composing || options.mode() == ImeInputMode.PASSWORD) return;
        String text = composingText;
        composing = false;
        composingText = "";
        applyLocalReplacement(selStart, selEnd, text);
        if (listener != null && !text.isEmpty()) {
            listener.accept(new ImeEvent(
                    ImeEventKind.COMMIT, text, -1, -1, List.of(), text.length(), text.length()));
        }
    }

    /// Optimistically mirrors replacements inside the local slice so consecutive deletions remain aligned.
    private void applyLocalReplacement(int localStart, int localEnd, String replacement) {
        if (surroundingText.isEmpty() && localStart == 0 && localEnd == 0) {
            surroundingText = replacement;
            selStart = selEnd = replacement.length();
            return;
        }
        int a = Math.clamp(localStart, 0, surroundingText.length());
        int b = Math.clamp(localEnd, a, surroundingText.length());
        surroundingText = surroundingText.substring(0, a) + replacement + surroundingText.substring(b);
        selStart = selEnd = a + replacement.length();
    }

    /// Clamps a backward deletion offset without splitting a surrogate pair.
    private static int clampBack(String text, int start, int count) {
        int pos = Math.max(0, start - count);
        if (pos > 0 && pos < text.length()
                && Character.isLowSurrogate(text.charAt(pos))
                && Character.isHighSurrogate(text.charAt(pos - 1))) {
            pos--;
        }
        return pos;
    }

    /// Clamps a forward deletion offset without splitting a surrogate pair.
    private static int clampForward(String text, int end, int count) {
        int pos = Math.min(text.length(), end + count);
        if (pos > 0 && pos < text.length()
                && Character.isLowSurrogate(text.charAt(pos))
                && Character.isHighSurrogate(text.charAt(pos - 1))) {
            pos++;
        }
        return pos;
    }
}
