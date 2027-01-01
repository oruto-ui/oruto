package org.glavo.oruto.spi.surface;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable capability summary advertised by a display controller or OS compositor for plane composition.
///
/// @param roles supported plane roles
/// @param formats supported plane pixel formats
/// @param maxUnderlays maximum simultaneous auxiliary underlay planes
/// @param maxOverlays maximum simultaneous auxiliary overlay planes
/// @param supportsScaling whether hardware scaling between source and destination rectangles is supported
/// @param supportsRotation90 whether 90-degree incremental hardware rotation is supported
/// @param supportsRectClip whether rectangular clipping is supported in hardware
/// @param supportsRoundedClip whether rounded-rectangle clipping is supported in hardware
/// @param supportsPerPlaneAlpha whether per-plane opacity multipliers are supported in hardware
/// @param minScaleRatio minimum allowed destination-to-source scale ratio
/// @param maxScaleRatio maximum allowed destination-to-source scale ratio
@NotNullByDefault
public record PlaneCapabilities(
        @Unmodifiable Set<PlaneRole> roles,
        @Unmodifiable Set<PlanePixelFormat> formats,
        int maxUnderlays,
        int maxOverlays,
        boolean supportsScaling,
        boolean supportsRotation90,
        boolean supportsRectClip,
        boolean supportsRoundedClip,
        boolean supportsPerPlaneAlpha,
        float minScaleRatio,
        float maxScaleRatio
) {
    /// Conservative baseline representing single-plane primary scanout with no auxiliary planes.
    public static final PlaneCapabilities NONE = new PlaneCapabilities(
            Set.of(PlaneRole.PRIMARY),
            Set.of(PlanePixelFormat.XRGB8888, PlanePixelFormat.ARGB8888),
            0, 0,
            false, false, false, false, false,
            1.0f, 1.0f
    );

    /// Validates counts, scale bounds, and copies sets into immutable snapshots.
    public PlaneCapabilities {
        roles = Set.copyOf(Objects.requireNonNull(roles, "roles"));
        formats = Set.copyOf(Objects.requireNonNull(formats, "formats"));
        if (maxUnderlays < 0 || maxOverlays < 0) {
            throw new IllegalArgumentException("Plane counts must be non-negative");
        }
        if (!Float.isFinite(minScaleRatio) || !Float.isFinite(maxScaleRatio)
                || minScaleRatio <= 0f || maxScaleRatio < minScaleRatio) {
            throw new IllegalArgumentException("Invalid scale ratio bounds");
        }
    }

    /// Returns whether the given plane role is supported.
    public boolean supportsRole(PlaneRole role) {
        return roles.contains(role);
    }

    /// Returns whether the given pixel format is supported.
    public boolean supportsFormat(PlanePixelFormat format) {
        return formats.contains(format);
    }

    /// Returns whether at least one planar YUV format (`NV12` or `P010`) is supported.
    public boolean supportsYUV() {
        return formats.contains(PlanePixelFormat.NV12) || formats.contains(PlanePixelFormat.P010);
    }

    /// Returns whether any underlay or overlay plane slot is available.
    public boolean supportsAuxiliaryPlanes() {
        return (supportsRole(PlaneRole.UNDERLAY) && maxUnderlays > 0)
                || (supportsRole(PlaneRole.OVERLAY) && maxOverlays > 0);
    }

    /// Returns whether the ratio {@code destination / source} is supported by hardware scaling.
    public boolean supportsScale(float sourceExtent, float destinationExtent) {
        if (!Float.isFinite(sourceExtent) || !Float.isFinite(destinationExtent)
                || sourceExtent <= 0f || destinationExtent <= 0f) {
            return false;
        }
        float ratio = destinationExtent / sourceExtent;
        if (!supportsScaling) {
            return Math.abs(ratio - 1.0f) <= 1e-3f;
        }
        return ratio >= minScaleRatio - 1e-4f && ratio <= maxScaleRatio + 1e-4f;
    }

    /// Returns a compact immutable role set copy helper for backend builders.
    public static @Unmodifiable Set<PlaneRole> immutableRoles(EnumSet<PlaneRole> roles) {
        return Set.copyOf(roles);
    }

    /// Returns a compact immutable format set copy helper for backend builders.
    public static @Unmodifiable Set<PlanePixelFormat> immutableFormats(EnumSet<PlanePixelFormat> formats) {
        return Set.copyOf(formats);
    }
}
