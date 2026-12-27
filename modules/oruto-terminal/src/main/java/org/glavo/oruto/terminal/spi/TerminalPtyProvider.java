package org.glavo.oruto.terminal.spi;

import org.jetbrains.annotations.NotNullByDefault;
import java.io.IOException;

/// Optional local pseudo-terminal backend discovered on the module path.
@SuppressWarnings("exports")
@NotNullByDefault
public interface TerminalPtyProvider {
    /// Stable provider identifier.
    String id();

    /// Higher priorities are preferred.
    int priority();

    /// Whether this host can create a pseudo-terminal.
    boolean isAvailable();

    /// Creates one guest and its controlling terminal.
    TerminalTransport spawn(TerminalPtyConfig config) throws IOException;
}
