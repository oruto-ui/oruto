package org.glavo.oruto.core.control;

import org.glavo.oruto.spi.ime.ImeInputMode;
import org.glavo.oruto.spi.ime.ImeInputOptions;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.spi.ime.ImeAnchor;
import org.glavo.oruto.spi.ime.ImeEvent;
import org.jetbrains.annotations.NotNullByDefault;

/// A focusable editing control with a versioned native input connection.
@SuppressWarnings("exports")
@NotNullByDefault
public interface TextInputClient {
    /// Whether the document currently accepts edits.
    boolean acceptsEdits();

    /// Whether the displayed revision agrees with its backing store.
    default boolean isSynchronized() { return true; }

    /// Whether this field must suppress platform learning.
    default boolean isPassword() { return false; }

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
    void applyImeEvent(ImeEvent event);

    /// Applies an atomic replacement or rejects a stale operation.
    EditApplyResult applyTextEdit(TextEditTransaction transaction);

    /// Publishes optional context for platform-side replacement operations.
    default void supplySurroundingText(org.glavo.oruto.spi.ime.ImeInputCapability ime) {}

    /// Reports insertion and target clause bounds in window coordinates.
    ImeAnchor imeAnchor();

    /// Keyboard purpose and editing hints for the focused session.
    default ImeInputOptions imeInputOptions() {
        return ImeInputOptions.of(isPassword() ? ImeInputMode.PASSWORD : ImeInputMode.TEXT);
    }
}
