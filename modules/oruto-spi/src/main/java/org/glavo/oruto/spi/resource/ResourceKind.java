package org.glavo.oruto.spi.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Namespace of a logical resource identifier.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ResourceKind {
    /// Image data.
    IMAGE,
    /// Font face.
    FONT,
    /// Externally supplied surface.
    EXTERNAL_SURFACE,
    /// Backend-specific resource.
    CUSTOM
}
