package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.*;
/// Optional compositor material for the window background.
@NotNullByDefault
public interface WindowBackdropCapability {
    /// Requests a material and returns whether it was accepted.
    boolean setBackdrop(WindowBackdrop backdrop);
    /// Current accepted material.
    WindowBackdrop backdrop();
    /// Reports platform support.
    boolean isBackdropSupported(WindowBackdrop backdrop);
}
