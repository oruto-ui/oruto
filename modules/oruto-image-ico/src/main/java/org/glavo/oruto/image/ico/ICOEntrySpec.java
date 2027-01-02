package org.glavo.oruto.image.ico;

import java.util.Objects;
import org.glavo.oruto.image.PixelBuffer;
import org.jetbrains.annotations.NotNullByDefault;

/// Specification for one resolution entry packed into a multi-image ICO or CUR container.
@NotNullByDefault
public record ICOEntrySpec(PixelBuffer pixels, int hotspotX, int hotspotY, boolean preferPNG) {
    /// Validates image dimensions ({@code 1..256}) and hotspot coordinate pairing.
    public ICOEntrySpec {
        Objects.requireNonNull(pixels, "pixels");
        int width = pixels.width();
        int height = pixels.height();
        if (width < 1 || width > ICOContainer.MAX_DIMENSION
                || height < 1 || height > ICOContainer.MAX_DIMENSION) {
            throw new IllegalArgumentException(
                    "ICO/CUR entry dimensions must be in [1, 256], got " + width + "x" + height);
        }
        boolean absentHotspot = hotspotX == -1 && hotspotY == -1;
        boolean validHotspot = hotspotX >= 0 && hotspotX <= 0xFFFF && hotspotY >= 0 && hotspotY <= 0xFFFF;
        if (!absentHotspot && !validHotspot) {
            throw new IllegalArgumentException(
                    "Hotspot coordinates must both be -1 or both be within [0, 65535]");
        }
    }

    /// Creates an icon entry using PNG compression automatically for {@code >= 256px} dimensions.
    public static ICOEntrySpec ofIcon(PixelBuffer pixels) {
        Objects.requireNonNull(pixels, "pixels");
        boolean autoPNG = pixels.width() >= ICOContainer.MAX_DIMENSION
                || pixels.height() >= ICOContainer.MAX_DIMENSION;
        return new ICOEntrySpec(pixels, -1, -1, autoPNG);
    }

    /// Creates an icon entry with explicit PNG encoding preference.
    public static ICOEntrySpec ofIcon(PixelBuffer pixels, boolean preferPNG) {
        return new ICOEntrySpec(pixels, -1, -1, preferPNG);
    }

    /// Creates a cursor entry with explicit hotspot coordinates (defaulting to DIB payload for compatibility).
    public static ICOEntrySpec ofCursor(PixelBuffer pixels, int hotspotX, int hotspotY) {
        if (hotspotX < 0 || hotspotY < 0) {
            throw new IllegalArgumentException("Cursor hotspot coordinates must be non-negative");
        }
        return new ICOEntrySpec(pixels, hotspotX, hotspotY, false);
    }
}
