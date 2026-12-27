package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;

/// Allowed guest clipboard operations. Local user actions are independent.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TerminalClipboardPolicy {
    /// Disabled.
    DISABLED,
    /// Write only.
    WRITE_ONLY,
    /// Read write.
    READ_WRITE
}
