package org.glavo.oruto.image.tests;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.*;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Self-contained test-only format provider backed by a trivial raw wire format.
@NotNullByDefault
public final class TestCodecProvider implements ImageCodecProvider {
    /// Service-only format ID.
    static final ImageFormat FORMAT = new ImageFormat("demo", "image/demo", List.of("demo"));
    /// Four-byte magic prefix.
    private static final byte[] MAGIC = {'D', 'E', 'M', 'O'};

    /// Instantiates a layer-discovered provider.
    public TestCodecProvider() {
    }

    /// Stable test provider identifier.
    @Override
    public String id() {
        return "test-demo";
    }

    /// Standard test priority.
    @Override
    public int priority() {
        return 10;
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

    /// Reads the minimal 1x1 DEMO wire representation (`DEMO` + 4 RGBA bytes).
    @NotNullByDefault
    private static final class Reader implements ImageDecoder {
        @Override
        public ImageFormat format() {
            return FORMAT;
        }

        @Override
        public @Unmodifiable Set<CodecCapability> capabilities() {
            return Set.of();
        }

        @Override
        public int maxSignatureBytes() {
            return 4;
        }

        @Override
        public boolean matchesSignature(MemorySegment prefix) {
            if (prefix.byteSize() < 4) return false;
            for (int i = 0; i < 4; i++) {
                if (prefix.get(java.lang.foreign.ValueLayout.JAVA_BYTE, i) != MAGIC[i]) return false;
            }
            return true;
        }

        @Override
        public ImageHeader readHeader(MemorySegment source) {
            return new ImageHeader(FORMAT, ContainerKind.SINGLE, 1, 1,
                    PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ImageOrientation.NORMAL,
                    ImageColorInfo.SRGB, 1, 0, List.of(), List.of());
        }

        @Override
        public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
            var data = source.asReadOnly();
            var header = readHeader(data);
            return new ImageDecodeSession() {
                private boolean done;
                @Override public ImageHeader header() { return header; }
                @Override public ImageFrame decodeFrame(int index) {
                    if (index != 0) throw new IndexOutOfBoundsException(index);
                    var pixels = options.allocator().allocate(1, 1, PixelFormat.RGBA8_UNORM,
                            AlphaMode.STRAIGHT, ColorSpace.SRGB);
                    MemorySegment.copy(data, 4, pixels.segment(), 0, 4);
                    return new ImageFrame(pixels, 0, 0);
                }
                @Override public ImageFrame decodeNextFrame() {
                    if (done) return null;
                    done = true;
                    return decodeFrame(0);
                }
                @Override public void reset() { done = false; }
                @Override public void close() {}
            };
        }
    }

    /// Writes the minimal 1x1 DEMO wire representation (`DEMO` + 4 RGBA bytes).
    @NotNullByDefault
    private static final class Writer implements ImageEncoder {
        @Override
        public ImageFormat format() {
            return FORMAT;
        }

        @Override
        public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
            byte[] rgba = new byte[4];
            MemorySegment.copy(source.segment(), java.lang.foreign.ValueLayout.JAVA_BYTE, 0, rgba, 0, 4);
            output.write(MAGIC);
            output.write(rgba);
        }
    }
}
