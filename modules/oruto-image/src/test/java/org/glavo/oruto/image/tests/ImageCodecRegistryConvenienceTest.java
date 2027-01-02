package org.glavo.oruto.image.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Tests Slice 220 core contract additions and {@link ImageCodecRegistry} standalone convenience overloads.
@NotNullByDefault
public final class ImageCodecRegistryConvenienceTest {
    /// Format shared by the low-priority and high-priority service providers.
    private static final ImageFormat PRIORITY_FORMAT =
            new ImageFormat("prio-win", "image/x-prio-win", List.of("pw"));
    /// Decoder owned by the low-priority provider.
    private static final ImageDecoder LOW_DECODER = dummyDecoder(PRIORITY_FORMAT, (byte) 0x24);
    /// Decoder owned by the high-priority provider.
    private static final ImageDecoder HIGH_DECODER = dummyDecoder(PRIORITY_FORMAT, (byte) 0x42);
    /// Verifies {@link ImageFormat#CUR} and {@link ImageFormat#HDR} metadata constants.
    @Test
    void curAndHdrFormatConstantsExposeExpectedMetadata() {
        assertEquals("cur", ImageFormat.CUR.id());
        assertEquals("image/x-win-cursor", ImageFormat.CUR.mimeType());
        assertEquals(List.of("cur"), ImageFormat.CUR.extensions());

        assertEquals("hdr", ImageFormat.HDR.id());
        assertEquals("image/vnd.radiance", ImageFormat.HDR.mimeType());
        assertEquals(List.of("hdr", "pic"), ImageFormat.HDR.extensions());
    }

    /// Verifies backward-compatible 6-arg default hotspot, 8-arg hotspot, and invalid hotspot rejection.
    @Test
    void imageEntryHeaderValidatesOptionalHotspot() {
        var withoutHotspot = new ImageEntryHeader(0, 32, 32, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, 32);
        assertFalse(withoutHotspot.hasHotspot());
        assertEquals(-1, withoutHotspot.hotspotX());
        assertEquals(-1, withoutHotspot.hotspotY());

        var withHotspot = new ImageEntryHeader(1, 32, 32, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, 32, 4, 12);
        assertTrue(withHotspot.hasHotspot());
        assertEquals(4, withHotspot.hotspotX());
        assertEquals(12, withHotspot.hotspotY());

        var originHotspot = new ImageEntryHeader(2, 16, 16, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, 32, 0, 0);
        assertTrue(originHotspot.hasHotspot());

        assertThrows(IllegalArgumentException.class,
                () -> new ImageEntryHeader(0, 32, 32, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, 32, -2, -2));
        assertThrows(IllegalArgumentException.class,
                () -> new ImageEntryHeader(0, 32, 32, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, 32, -1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new ImageEntryHeader(0, 32, 32, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, 32, 5, -1));
    }

    /// Verifies defaults, builder updates, and bounds validation for {@code maxFrameCount} and {@code maxEncodedBytes}.
    @Test
    void decodeOptionsValidatesMaxFrameCountAndMaxEncodedBytes() {
        var defaults = DecodeOptions.defaults();
        assertEquals(10_000, defaults.maxFrameCount());
        assertEquals(64L * 1024 * 1024, defaults.maxEncodedBytes());

        var custom = DecodeOptions.builder()
                .maxFrameCount(12)
                .maxEncodedBytes(4096)
                .build();
        assertEquals(12, custom.maxFrameCount());
        assertEquals(4096L, custom.maxEncodedBytes());

        assertThrows(IllegalArgumentException.class, () -> DecodeOptions.builder().maxFrameCount(0).build());
        assertThrows(IllegalArgumentException.class, () -> DecodeOptions.builder().maxFrameCount(-5).build());
        assertThrows(IllegalArgumentException.class, () -> DecodeOptions.builder().maxEncodedBytes(0).build());
        assertThrows(IllegalArgumentException.class, () -> DecodeOptions.builder().maxEncodedBytes(-1).build());
    }

    /// Verifies {@link ImageDecodeSession#decodeEntry(int)} delegates to {@link ImageDecodeSession#decodeFrame(int)}.
    @Test
    void decodeSessionDefaultDecodeEntryDelegatesToDecodeFrame() {
        var registry = ImageCodecRegistry.builder().register(new TestCodecProvider()).build();
        byte[] encoded = {'D', 'E', 'M', 'O', 10, 20, 30, (byte) 255};
        try (var session = registry.open(MemorySegment.ofArray(encoded), DecodeOptions.defaults())) {
            var frame = session.decodeEntry(0);
            try (var pixels = frame.pixels()) {
                assertEquals(10, Byte.toUnsignedInt(pixels.segment().get(ValueLayout.JAVA_BYTE, 0)));
                assertEquals(20, Byte.toUnsignedInt(pixels.segment().get(ValueLayout.JAVA_BYTE, 1)));
                assertEquals(30, Byte.toUnsignedInt(pixels.segment().get(ValueLayout.JAVA_BYTE, 2)));
                assertEquals(255, Byte.toUnsignedInt(pixels.segment().get(ValueLayout.JAVA_BYTE, 3)));
            }
        }
    }

    /// Verifies byte array, file path, and streaming convenience overloads end-to-end.
    @Test
    void registryConvenienceOverloadsRoundTripBytesPathAndStream(@TempDir Path tempDir) throws IOException {
        var registry = ImageCodecRegistry.builder().register(new TestCodecProvider()).build();
        byte[] sourceBytes = {12, 34, 56, (byte) 200};
        Path outputPath = tempDir.resolve("sample.demo");

        try (var source = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            MemorySegment.copy(sourceBytes, 0, source.segment(), ValueLayout.JAVA_BYTE, 0, 4);
            registry.encode(TestCodecProvider.FORMAT, source, EncodeOptions.defaults(), outputPath);
        }

        byte[] encoded = Files.readAllBytes(outputPath);
        assertEquals(TestCodecProvider.FORMAT, registry.probe(encoded));
        assertNull(registry.probe(new byte[]{1, 2, 3}));

        var headerFromBytes = registry.readHeader(encoded);
        var headerFromPath = registry.readHeader(outputPath);
        assertEquals(TestCodecProvider.FORMAT, headerFromBytes.format());
        assertEquals(TestCodecProvider.FORMAT, headerFromPath.format());
        assertEquals(1, headerFromPath.width());
        assertEquals(1, headerFromPath.height());

        try (var fromBytes = registry.decode(encoded);
             var fromBytesWithOpts = registry.decode(encoded, DecodeOptions.defaults());
             var fromPath = registry.decode(outputPath);
             var fromPathWithOpts = registry.decode(outputPath, DecodeOptions.defaults());
             var fromStream = registry.decode(new ByteArrayInputStream(encoded), DecodeOptions.defaults())) {
            assertPixelEquals(sourceBytes, fromBytes);
            assertPixelEquals(sourceBytes, fromBytesWithOpts);
            assertPixelEquals(sourceBytes, fromPath);
            assertPixelEquals(sourceBytes, fromPathWithOpts);
            assertPixelEquals(sourceBytes, fromStream);
        }
    }

    /// Verifies {@code maxEncodedBytes} enforcement across byte array, path, and input stream inputs.
    @Test
    void registryEnforcesMaxEncodedBytesWithoutUnboundedAllocation(@TempDir Path tempDir) throws IOException {
        var registry = ImageCodecRegistry.builder().register(new TestCodecProvider()).build();
        byte[] encoded = {'D', 'E', 'M', 'O', 1, 2, 3, 4};
        Path file = tempDir.resolve("too-large.demo");
        Files.write(file, encoded);

        var tight = DecodeOptions.builder().maxEncodedBytes(4).build();
        assertThrows(ImageLimitExceededException.class, () -> registry.decode(encoded, tight));
        assertThrows(ImageLimitExceededException.class, () -> registry.decode(file, tight));
        assertThrows(ImageLimitExceededException.class,
                () -> registry.decode(new ByteArrayInputStream(encoded), tight));

        // Infinite stream must abort cleanly once the limit is exceeded.
        var infinite = new InputStream() {
            @Override
            public int read() {
                return 'X';
            }

            @Override
            public int read(byte[] b, int off, int len) {
                for (int i = 0; i < len; i++) {
                    b[off + i] = 'X';
                }
                return len;
            }
        };
        assertThrows(ImageLimitExceededException.class,
                () -> registry.decode(infinite, DecodeOptions.builder().maxEncodedBytes(1024).build()));
    }

    /// Verifies cooperative cancellation stops streaming and byte array decoding cleanly.
    @Test
    void registryEnforcesCancellationToken(@TempDir Path tempDir) throws IOException {
        var registry = ImageCodecRegistry.builder().register(new TestCodecProvider()).build();
        byte[] encoded = {'D', 'E', 'M', 'O', 1, 2, 3, 4};
        Path file = tempDir.resolve("cancel.demo");
        Files.write(file, encoded);

        var cancelled = new CancellationSource();
        cancelled.cancel();
        var cancelledOptions = DecodeOptions.builder().cancellationToken(cancelled.token()).build();

        assertThrows(ImageDecodeCancelledException.class, () -> registry.decode(encoded, cancelledOptions));
        assertThrows(ImageDecodeCancelledException.class, () -> registry.decode(file, cancelledOptions));
        assertThrows(ImageDecodeCancelledException.class,
                () -> registry.decode(new ByteArrayInputStream(encoded), cancelledOptions));

        // Cancel mid-stream after the first read chunk.
        var midStreamSource = new CancellationSource();
        var cancellingStream = new InputStream() {
            private int calls;

            @Override
            public int read() {
                return -1;
            }

            @Override
            public int read(byte[] b, int off, int len) {
                calls++;
                if (calls == 1) {
                    b[off] = 'D';
                    midStreamSource.cancel();
                    return 1;
                }
                return -1;
            }
        };
        var midOptions = DecodeOptions.builder().cancellationToken(midStreamSource.token()).build();
        assertThrows(ImageDecodeCancelledException.class, () -> registry.decode(cancellingStream, midOptions));
    }

    /// Verifies higher-priority {@link ImageCodecProvider} wins deterministically over lower-priority providers
    /// regardless of {@link java.util.ServiceLoader} discovery order.
    @Test
    void discoveredProviderPriorityOverridesLowerPriorityRegardlessOfOrder() {
        // LowPriorityTestProvider is listed before HighPriorityTestProvider in module-info.java.
        var registry = ImageCodecRegistry.createDefault();
        assertSame(HIGH_DECODER, registry.findDecoder(PRIORITY_FORMAT));
        assertEquals(PRIORITY_FORMAT, registry.probe(new byte[]{0x42}));
        assertNull(registry.probe(new byte[]{0x24}));
    }

    /// Low-priority service provider registered before {@link HighPriorityTestProvider}.
    @NotNullByDefault
    public static final class LowPriorityTestProvider implements ImageCodecProvider {
        /// Instantiates the low-priority test provider.
        public LowPriorityTestProvider() {
        }

        @Override
        public String id() {
            return "z-low";
        }

        @Override
        public int priority() {
            return -100;
        }

        @Override
        public @Unmodifiable List<ImageDecoder> decoders() {
            return List.of(LOW_DECODER);
        }

        @Override
        public @Unmodifiable List<ImageEncoder> encoders() {
            return List.of();
        }
    }

    /// High-priority service provider registered after {@link LowPriorityTestProvider}.
    @NotNullByDefault
    public static final class HighPriorityTestProvider implements ImageCodecProvider {
        /// Instantiates the high-priority test provider.
        public HighPriorityTestProvider() {
        }

        @Override
        public String id() {
            return "a-high";
        }

        @Override
        public int priority() {
            return 100;
        }

        @Override
        public @Unmodifiable List<ImageDecoder> decoders() {
            return List.of(HIGH_DECODER);
        }

        @Override
        public @Unmodifiable List<ImageEncoder> encoders() {
            return List.of();
        }
    }

    /// Asserts that the first 4 bytes of a decoded buffer match the expected RGBA bytes.
    private static void assertPixelEquals(byte[] expected, PixelBuffer actual) {
        for (int i = 0; i < 4; i++) {
            assertEquals(expected[i], actual.segment().get(ValueLayout.JAVA_BYTE, i));
        }
    }

    /// Minimal decoder stub for priority tests.
    private static ImageDecoder dummyDecoder(ImageFormat format, byte magic) {
        return new ImageDecoder() {
            @Override
            public ImageFormat format() {
                return format;
            }

            @Override
            public @Unmodifiable Set<CodecCapability> capabilities() {
                return Set.of();
            }

            @Override
            public int maxSignatureBytes() {
                return 1;
            }

            @Override
            public boolean matchesSignature(MemorySegment prefix) {
                return prefix.byteSize() >= 1 && prefix.get(ValueLayout.JAVA_BYTE, 0) == magic;
            }

            @Override
            public ImageHeader readHeader(MemorySegment source) {
                throw new UnsupportedOperationException();
            }

            @Override
            public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
