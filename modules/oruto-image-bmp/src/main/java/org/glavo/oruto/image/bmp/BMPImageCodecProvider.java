package org.glavo.oruto.image.bmp;

import java.util.List;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider supplying the deterministic pure-Java BMP decoder and encoder.
@NotNullByDefault
public final class BMPImageCodecProvider implements ImageCodecProvider {
    /// Creates a provider instance for service loading or explicit AOT registration.
    public BMPImageCodecProvider() {}

    /// Stable provider identifier.
    @Override
    public String id() {
        return "bmp";
    }

    /// Standard priority for pure-Java deterministic codecs.
    @Override
    public int priority() {
        return 100;
    }

    /// Returns the pure-Java BMP decoder.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return List.of(BMPImageDecoder.INSTANCE);
    }

    /// Returns the pure-Java BMP encoder.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of(BMPImageEncoder.INSTANCE);
    }
}
