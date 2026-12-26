package org.glavo.oruto.image;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Encoded dimensions and metadata available before decoding pixels.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImageHeader(ImageFormat format, ContainerKind containerKind, int width, int height,
                          PixelFormat naturalPixelFormat, AlphaMode alphaMode, ImageOrientation orientation,
                          ImageColorInfo colorInfo, int frameCount, int loopCount,
                          @Unmodifiable List<ImageEntryHeader> entries,
                          @Unmodifiable List<AuxiliaryItemDescriptor> auxiliaryItems) {
    /// Checks dimensions and snapshots container entries.
    public ImageHeader {
        Objects.requireNonNull(format);
        Objects.requireNonNull(containerKind);
        Objects.requireNonNull(naturalPixelFormat);
        Objects.requireNonNull(alphaMode);
        Objects.requireNonNull(orientation);
        Objects.requireNonNull(colorInfo);
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid image dimensions");
        }
        entries = List.copyOf(entries);
        auxiliaryItems = List.copyOf(auxiliaryItems);
    }

    /// Returns the oriented width.
    public int displayWidth() {
        return orientation.swapsDimensions() ? height : width;
    }

    /// Returns the oriented height.
    public int displayHeight() {
        return orientation.swapsDimensions() ? width : height;
    }
}
