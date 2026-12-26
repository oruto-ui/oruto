package org.glavo.oruto.spi.font;

import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Stable location and style of a single face.
@SuppressWarnings("exports")
@NotNullByDefault
public record SystemFontDescriptor(String familyName, int weight, boolean italic, boolean monospace,
                                   Path filePath, int faceIndex, long unicodeRangeLo, long unicodeRangeHi,
                                   long codePageRange, boolean variable, boolean colorOutlines,
                                   boolean colorBitmaps, @Unmodifiable List<String> aliases) {
    /// Describes a face whose coverage and optional features are unknown.
    public SystemFontDescriptor(String familyName, int weight, boolean italic, boolean monospace,
                                Path filePath, int faceIndex) {
        this(familyName, weight, italic, monospace, filePath, faceIndex, 0, 0, 0, false, false, false, List.of());
    }

    /// Rejects invalid locations and weights.
    public SystemFontDescriptor {
        if (familyName.isBlank() || weight < 1 || weight > 1000 || faceIndex < 0) {
            throw new IllegalArgumentException("Invalid font descriptor");
        }
        java.util.Objects.requireNonNull(filePath);
        aliases = List.copyOf(aliases);
    }

    /// Whether the face advertises either color outlines or color bitmap strikes.
    public boolean isColor() { return colorOutlines || colorBitmaps; }
}
