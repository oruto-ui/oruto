package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;

/// Underline shape in SGR subparameter order.
@NotNullByDefault
public enum TerminalUnderlineStyle {
    /// None.
    NONE,
    /// Single.
    SINGLE,
    /// Double.
    DOUBLE,
    /// Curly.
    CURLY,
    /// Dotted.
    DOTTED,
    /// Dashed.
    DASHED
}
