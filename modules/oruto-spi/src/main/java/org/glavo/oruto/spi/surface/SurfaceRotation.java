package org.glavo.oruto.spi.surface;

import java.util.ArrayList;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Point;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Clockwise visual rotation applied when writing rendered scene pixels into a physical scanout buffer.
@NotNullByDefault
public enum SurfaceRotation {
    /// Unrotated identity orientation.
    DEGREES_0(0),
    /// Rotated 90 degrees clockwise in the physical scanout buffer.
    DEGREES_90(90),
    /// Rotated 180 degrees clockwise in the physical scanout buffer.
    DEGREES_180(180),
    /// Rotated 270 degrees clockwise in the physical scanout buffer.
    DEGREES_270(270);

    /// Clockwise rotation angle in degrees.
    private final int degrees;

    /// Associates a clockwise degree angle with an orientation.
    SurfaceRotation(int degrees) {
        this.degrees = degrees;
    }

    /// Clockwise rotation angle in degrees (`0`, `90`, `180`, or `270`).
    public int degrees() {
        return degrees;
    }

    /// Whether this rotation swaps rendered width and height in physical scanout space.
    public boolean swapsAxes() {
        return this == DEGREES_90 || this == DEGREES_270;
    }

    /// Physical scanout buffer width for the given rendered scene dimensions.
    public int scanoutWidth(int renderedWidth, int renderedHeight) {
        if (renderedWidth < 0 || renderedHeight < 0) {
            throw new IllegalArgumentException("Negative rendered dimensions");
        }
        return swapsAxes() ? renderedHeight : renderedWidth;
    }

    /// Physical scanout buffer height for the given rendered scene dimensions.
    public int scanoutHeight(int renderedWidth, int renderedHeight) {
        if (renderedWidth < 0 || renderedHeight < 0) {
            throw new IllegalArgumentException("Negative rendered dimensions");
        }
        return swapsAxes() ? renderedWidth : renderedHeight;
    }

    /// Maps a rectangle in rendered pixel coordinates into physical scanout pixel coordinates.
    public IntRect toScanoutRect(IntRect renderedRect, int renderedWidth, int renderedHeight) {
        if (renderedWidth < 0 || renderedHeight < 0) {
            throw new IllegalArgumentException("Negative rendered dimensions");
        }
        if (renderedRect.isEmpty()) {
            return IntRect.EMPTY;
        }
        if (renderedRect.x() < 0 || renderedRect.y() < 0
                || renderedRect.right() > renderedWidth || renderedRect.bottom() > renderedHeight) {
            throw new IllegalArgumentException("Rectangle outside rendered bounds");
        }
        return switch (this) {
            case DEGREES_0 -> renderedRect;
            case DEGREES_90 -> new IntRect(renderedHeight - renderedRect.bottom(), renderedRect.x(),
                    renderedRect.height(), renderedRect.width());
            case DEGREES_180 -> new IntRect(renderedWidth - renderedRect.right(), renderedHeight - renderedRect.bottom(),
                    renderedRect.width(), renderedRect.height());
            case DEGREES_270 -> new IntRect(renderedRect.y(), renderedWidth - renderedRect.right(),
                    renderedRect.height(), renderedRect.width());
        };
    }

    /// Maps a damage region in rendered pixel coordinates into physical scanout pixel coordinates.
    /// Returns `null` for `null` (full repaint) and `EMPTY` for an empty region.
    public @Nullable IntDamageRegion toScanoutDamage(@Nullable IntDamageRegion renderedDamage,
                                                     int renderedWidth, int renderedHeight) {
        if (renderedDamage == null) {
            return null;
        }
        if (renderedDamage.isEmpty()) {
            return IntDamageRegion.EMPTY;
        }
        if (this == DEGREES_0) {
            return renderedDamage;
        }
        var rects = renderedDamage.rects();
        var mapped = new ArrayList<IntRect>(rects.size());
        for (var rect : rects) {
            mapped.add(toScanoutRect(rect, renderedWidth, renderedHeight));
        }
        return IntDamageRegion.of(mapped);
    }

    /// Applies the inverse rotation to normalized physical panel coordinates in `[0, 1] x [0, 1]`
    /// to obtain logical coordinates within the rotated surface.
    public Point mapNormalizedInputToLogical(float normX, float normY, float logicalWidth, float logicalHeight) {
        if (!Float.isFinite(normX) || !Float.isFinite(normY)
                || !Float.isFinite(logicalWidth) || !Float.isFinite(logicalHeight)
                || logicalWidth < 0f || logicalHeight < 0f) {
            throw new IllegalArgumentException("Invalid normalized input or logical dimensions");
        }
        float nx = Math.clamp(normX, 0f, 1f);
        float ny = Math.clamp(normY, 0f, 1f);
        return switch (this) {
            case DEGREES_0 -> new Point(nx * logicalWidth, ny * logicalHeight);
            case DEGREES_90 -> new Point(ny * logicalWidth, (1f - nx) * logicalHeight);
            case DEGREES_180 -> new Point((1f - nx) * logicalWidth, (1f - ny) * logicalHeight);
            case DEGREES_270 -> new Point((1f - ny) * logicalWidth, nx * logicalHeight);
        };
    }

    /// Rotates a physical relative pointer motion delta into the logical viewport orientation.
    public Point rotateRelativeDelta(float dx, float dy) {
        return switch (this) {
            case DEGREES_0 -> new Point(dx, dy);
            case DEGREES_90 -> new Point(dy, -dx);
            case DEGREES_180 -> new Point(-dx, -dy);
            case DEGREES_270 -> new Point(-dy, dx);
        };
    }

    /// Resolves a rotation from an exact clockwise angle (`0`, `90`, `180`, or `270`).
    public static SurfaceRotation fromDegrees(int degrees) {
        return switch (degrees) {
            case 0 -> DEGREES_0;
            case 90 -> DEGREES_90;
            case 180 -> DEGREES_180;
            case 270 -> DEGREES_270;
            default -> throw new IllegalArgumentException("Unsupported rotation degrees: " + degrees);
        };
    }
}
