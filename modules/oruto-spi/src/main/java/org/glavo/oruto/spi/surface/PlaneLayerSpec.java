package org.glavo.oruto.spi.surface;

import java.util.Objects;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable instruction assigning one logical layer buffer to a hardware scanout or compositor plane.
///
/// @param layerId stable logical identity of the promoted layer
/// @param role plane stacking role
/// @param sourceRect crop rectangle in buffer pixel coordinates
/// @param destinationRect destination rectangle in physical display coordinates
/// @param zOrder stacking order (negative values lie beneath the primary UI plane)
/// @param opacity per-plane opacity multiplier in `[0, 1]`
/// @param rotation clockwise rotation applied during scanout
/// @param format pixel format matching {@code buffer}
/// @param buffer backing buffer handle
@NotNullByDefault
public record PlaneLayerSpec(
        long layerId,
        PlaneRole role,
        Rect sourceRect,
        IntRect destinationRect,
        int zOrder,
        float opacity,
        SurfaceRotation rotation,
        PlanePixelFormat format,
        PlaneBufferHandle buffer
) {
    /// Validates opacity bounds, non-empty destination geometry, and format parity.
    public PlaneLayerSpec {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(sourceRect, "sourceRect");
        Objects.requireNonNull(destinationRect, "destinationRect");
        Objects.requireNonNull(rotation, "rotation");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(buffer, "buffer");
        if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
            throw new IllegalArgumentException("Plane opacity must be finite and within [0, 1]");
        }
        if (sourceRect.isEmpty()) {
            throw new IllegalArgumentException("Plane sourceRect must be non-empty");
        }
        if (destinationRect.isEmpty()) {
            throw new IllegalArgumentException("Plane destinationRect must be non-empty");
        }
        if (buffer.format() != format) {
            throw new IllegalArgumentException("Plane format " + format + " does not match buffer format " + buffer.format());
        }
    }
}
