package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// Contextual joining behavior.
@SuppressWarnings("exports")
@NotNullByDefault
public enum JoiningType {
    /// Join Causing.
    C,
    /// Dual Joining.
    D,
    /// Left Joining.
    L,
    /// Right Joining.
    R,
    /// Transparent.
    T,
    /// Non Joining.
    U
}
