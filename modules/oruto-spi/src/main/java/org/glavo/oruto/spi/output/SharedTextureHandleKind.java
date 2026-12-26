package org.glavo.oruto.spi.output;

import org.jetbrains.annotations.*;

/// Transport-specific handle namespace.
@SuppressWarnings("exports")
@NotNullByDefault
public enum SharedTextureHandleKind {
    /// Legacy IDXGIResource shared handle, never passed to CloseHandle.
    DXGI_SHARED_HANDLE,
    /// Unsigned IOSurface ID.
    MACOS_IOSURFACE_ID,
    /// Borrowed DMA-BUF descriptor. Duplicate or pass via SCM_RIGHTS before target close.
    LINUX_DMA_BUF_FD
}
