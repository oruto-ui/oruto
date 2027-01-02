package org.glavo.oruto.image.hdr;

import java.util.List;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.glavo.oruto.image.spi.ImageDecoder;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider supplying the deterministic pure-Java Radiance HDR decoder and encoder.
@NotNullByDefault
public final class HDRImageCodecProvider implements ImageCodecProvider {
    /// Creates a provider instance for service loading or explicit AOT registration.
    public HDRImageCodecProvider() {}

    /// Stable provider identifier.
    @Override
    public String id() {
        return "hdr";
    }

    /// Standard priority for pure-Java deterministic codecs.
    @Override
    public int priority() {
        return 100;
    }

    /// Returns the pure-Java Radiance HDR decoder.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return List.of(HDRImageDecoder.INSTANCE);
    }

    /// Returns the pure-Java Radiance HDR encoder.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of(HDRImageEncoder.INSTANCE);
    }
}
