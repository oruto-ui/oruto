package org.glavo.oruto.image.tests;

import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.*;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Test-only alternate ID backed by the built-in codecs.
@NotNullByDefault
public final class TestCodecProvider implements ImageCodecProvider {
    /// Service-only format ID.
    static final ImageFormat FORMAT = new ImageFormat("demo", "image/demo", List.of("demo"));

    /// Instantiates a layer-discovered provider.
    public TestCodecProvider() {
    }

    /// Returns one service reader.
    @Override
    public @Unmodifiable List<ImageDecoder> decoders() {
        return List.of(new Reader());
    }

    /// Returns one service writer.
    @Override
    public @Unmodifiable List<ImageEncoder> encoders() {
        return List.of(new Writer());
    }

    /// Reuses the QOI wire format for discovery tests.
    @NotNullByDefault
    private static final class Reader implements ImageDecoder {
        /// Underlying built-in reader.
        private final ImageDecoder reader =
                java.util.Objects.requireNonNull(ImageCodecRegistry.withBuiltins().findDecoder(ImageFormat.QOI));

        /// Uses the service ID.
        @Override
        public ImageFormat format() {
            return FORMAT;
        }

        /// Delegates capabilities.
        @Override
        public @Unmodifiable Set<CodecCapability> capabilities() {
            return reader.capabilities();
        }

        /// Delegates signature length.
        @Override
        public int maxSignatureBytes() {
            return reader.maxSignatureBytes();
        }

        /// Checks the wire signature.
        @Override
        public boolean matchesSignature(MemorySegment prefix) {
            return reader.matchesSignature(prefix);
        }

        /// Inspects QOI metadata.
        @Override
        public ImageHeader readHeader(MemorySegment source) {
            return reader.readHeader(source);
        }

        /// Opens the QOI cursor.
        @Override
        public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
            return reader.open(source, options);
        }
    }

    /// Encodes the alternate format.
    @NotNullByDefault
    private static final class Writer implements ImageEncoder {
        /// Uses the service ID.
        @Override
        public ImageFormat format() {
            return FORMAT;
        }

        /// Uses QOI as the wire representation.
        @Override
        public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
            ImageCodecRegistry.withBuiltins().encode(ImageFormat.QOI, source, options, output);
        }
    }
}
