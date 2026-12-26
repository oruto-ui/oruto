package org.glavo.oruto.spi.tray;

import org.jetbrains.annotations.*;
/// Optional host status area.
@NotNullByDefault
public interface TrayCapability {
    /// Creates an entry on the platform thread. Check readiness before hiding a window.
    TrayHandle createTrayIcon(TrayIconSpec spec);
}
