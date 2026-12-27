package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Ownership policy for a captured pointer.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PointerCaptureMode {
    /// A winning recognizer or ancestor drag cancels this press with {@link PointerAction#CANCEL}.
    INTERRUPTIBLE,
    /// Protects direct manipulation from competing gestures and drag takeovers.
    EXCLUSIVE
}
