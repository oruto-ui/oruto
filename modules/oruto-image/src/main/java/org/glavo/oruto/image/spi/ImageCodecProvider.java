package org.glavo.oruto.image.spi;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider of reusable codecs.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ImageCodecProvider {
    /// Available readers.
    @Unmodifiable List<ImageDecoder> decoders();

    /// Available writers.
    @Unmodifiable List<ImageEncoder> encoders();
}
