package org.glavo.oruto.core.control;

import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A focusable editing control with a versioned native input connection.
@NotNullByDefault
public interface TextInputClient {
    /// Whether the document currently accepts edits.
    boolean acceptsEdits();

    /// Whether the displayed revision agrees with its backing store.
    default boolean isSynchronized() { return true; }

    /// Whether this field must suppress platform learning.
    default boolean isPassword() { return false; }

    /// Whether this field is read-only (allows copy and select-all, rejects cut and paste).
    default boolean isReadOnly() { return !acceptsEdits(); }

    /// Whether this client participates in host-routed primary clipboard shortcuts ({@code A/C/X/V}).
    default boolean supportsHostClipboardShortcuts() { return false; }

    /// Whether pasted text collapses line breaks to spaces (default {@code true} for single-line fields).
    default boolean stripsNewlinesOnPaste() { return true; }

    /// Returns the full plain text for host clipboard shortcuts, or {@code null} when unsupported.
    default @Nullable String plainText() { return null; }

    /// Returns the UTF-16 selection start offset.
    default int selectionStartUTF16() { return 0; }

    /// Returns the UTF-16 selection end offset.
    default int selectionEndUTF16() { return 0; }

    /// Selects {@code [start, end)} in UTF-16 code units.
    default void select(int start, int end) {}

    /// Replaces {@code [start, end)} if {@code connection}, {@code revision}, and selection still match.
    default boolean applyClipboardReplacement(long connection, long revision, int start, int end, String text) {
        return false;
    }

    /// Whether candidate selection owns Enter, Space and Escape.
    boolean hasPreedit();

    /// Receives keys reserved for the active composition.
    void handleKey(RoutedEventContext<KeyEvent> context);

    /// Retires the active input session on focus loss.
    void focusLost();

    /// Current input connection identity.
    long sessionId();

    /// Current committed edit revision.
    long editRevision();

    /// Receives a host composition event.
    void applyIMEEvent(IMEEvent event);

    /// Applies an atomic replacement or rejects a stale operation.
    EditApplyResult applyTextEdit(TextEditTransaction transaction);

    /// Publishes optional context for platform-side replacement operations.
    default void supplySurroundingText(org.glavo.oruto.spi.ime.IMEInputCapability ime) {}

    /// Reports insertion and target clause bounds in window coordinates.
    IMEAnchor imeAnchor();

    /// Keyboard purpose and editing hints for the focused session.
    default IMEInputOptions imeInputOptions() {
        return IMEInputOptions.of(isPassword() ? IMEInputMode.PASSWORD : IMEInputMode.TEXT);
    }
}
