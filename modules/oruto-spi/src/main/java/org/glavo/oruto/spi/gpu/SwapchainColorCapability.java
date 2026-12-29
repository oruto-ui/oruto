package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional swapchain capability for probing and switching wide-gamut or HDR presentation modes.
@NotNullByDefault
public interface SwapchainColorCapability {
    /// Returns whether this swapchain and its display surface support {@code mode}.
    boolean supportsMode(SwapchainColorMode mode);

    /// Returns the currently active presentation color mode.
    SwapchainColorMode activeMode();

    /// Reconfigures backbuffers synchronously on the presenting thread.
    ///
    /// Returns {@code true} on success or {@code false} if unsupported or reconfiguration failed
    /// while leaving the previous valid mode intact. Callers should repaint the full frame on success.
    boolean setMode(SwapchainColorMode mode);
}
