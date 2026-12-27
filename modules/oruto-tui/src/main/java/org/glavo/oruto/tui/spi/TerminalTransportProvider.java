package org.glavo.oruto.tui.spi;

import java.io.IOException;
import org.jetbrains.annotations.NotNullByDefault;

/// Service provider supplying a platform-native or custom {@link TerminalTransport}.
@SuppressWarnings("exports")
@NotNullByDefault
public interface TerminalTransportProvider {
    /// Stable selection identifier. Existing unnamed providers remain eligible for automatic selection.
    default String id() { return ""; }

    /// Selection preference; higher values win among supported providers.
    int priority();

    /// Fast probe indicating whether this transport can be used on the current host.
    boolean isSupported();

    /// Opens a transport bound to the active terminal session.
    TerminalTransport open() throws IOException;
}
