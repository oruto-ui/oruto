package org.glavo.oruto.image.spi;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider of reusable codecs.
///
/// Higher {@link #priority()} values win deterministically when multiple providers register the
/// same {@link org.glavo.oruto.image.ImageFormat}. Pure-Java deterministic codecs conventionally
/// use priority {@code 100}, OS/system fallback codecs use {@code -100}, and application overrides
/// may use values above {@code 100} or explicit {@code Builder.register(...)} calls.
@NotNullByDefault
public interface ImageCodecProvider {
    /// Stable identifier used to break priority ties deterministically.
    default String id() {
        return getClass().getName();
    }

    /// Selection priority; higher values take precedence during discovery.
    default int priority() {
        return 0;
    }

    /// Available readers.
    @Unmodifiable List<ImageDecoder> decoders();

    /// Available writers.
    @Unmodifiable List<ImageEncoder> encoders();
}
