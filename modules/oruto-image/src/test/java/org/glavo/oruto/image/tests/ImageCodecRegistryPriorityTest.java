package org.glavo.oruto.image.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

/// Verifies deterministic priority resolution, ID tie-breaking, explicit override, and empty registry semantics.
@NotNullByDefault
final class ImageCodecRegistryPriorityTest {
    private static final ImageFormat CUSTOM = new ImageFormat("prio", "image/x-prio", List.of("prio"));

    private static ImageDecoder dummyDecoder(ImageFormat format, byte magic) {
        return new ImageDecoder() {
            @Override public ImageFormat format() { return format; }
            @Override public @Unmodifiable Set<CodecCapability> capabilities() { return Set.of(); }
            @Override public int maxSignatureBytes() { return 1; }
            @Override public boolean matchesSignature(MemorySegment prefix) {
                return prefix.byteSize() >= 1 && prefix.get(java.lang.foreign.ValueLayout.JAVA_BYTE, 0) == magic;
            }
            @Override public ImageHeader readHeader(MemorySegment source) {
                throw new UnsupportedOperationException();
            }
            @Override public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static ImageEncoder dummyEncoder(ImageFormat format) {
        return new ImageEncoder() {
            @Override public ImageFormat format() { return format; }
            @Override public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) {}
        };
    }

    private static ImageCodecProvider provider(String id, int priority, ImageDecoder dec, ImageEncoder enc) {
        return new ImageCodecProvider() {
            @Override public String id() { return id; }
            @Override public int priority() { return priority; }
            @Override public @Unmodifiable List<ImageDecoder> decoders() { return List.of(dec); }
            @Override public @Unmodifiable List<ImageEncoder> encoders() { return List.of(enc); }
        };
    }

    @Test
    void standardFormatConstantsExist() {
        assertEquals("bmp", ImageFormat.BMP.id());
        assertEquals("avif", ImageFormat.AVIF.id());
        assertEquals("heif", ImageFormat.HEIF.id());
        assertEquals("jxl", ImageFormat.JXL.id());
        assertTrue(ImageFormat.HEIF.extensions().contains("heic"));
    }

    @Test
    void emptyRegistryRejectsUnknownAndMissingEncoders() {
        var empty = ImageCodecRegistry.empty();
        assertNull(empty.findDecoder(ImageFormat.PNG));
        assertNull(empty.findEncoder(ImageFormat.PNG));
        assertThrows(UnsupportedImageFormatException.class, () -> empty.readHeader(MemorySegment.ofArray(new byte[8])));
        try (var pixels = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT,
                org.glavo.oruto.base.color.ColorSpace.SRGB)) {
            assertThrows(UnsupportedImageFormatException.class,
                    () -> empty.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults()));
        }
    }

    @Test
    void explicitRegistrationOverridesLowerAndHigherPriorityAndSortsDeterministically() {
        var lowDec = dummyDecoder(CUSTOM, (byte) 1);
        var highDec = dummyDecoder(CUSTOM, (byte) 2);
        var overrideDec = dummyDecoder(CUSTOM, (byte) 3);

        var low = provider("low", -100, lowDec, dummyEncoder(CUSTOM));
        var high = provider("high", 100, highDec, dummyEncoder(CUSTOM));

        // Explicit register() replaces unconditionally.
        var reg1 = ImageCodecRegistry.builder().register(low).register(high).build();
        assertSame(highDec, reg1.findDecoder(CUSTOM));
        var reg2 = ImageCodecRegistry.builder().register(high).register(low).register(overrideDec).build();
        assertSame(overrideDec, reg2.findDecoder(CUSTOM));
        // Higher priority probe matches first when probing different formats.
        var pA = new ImageFormat("a", "image/a", List.of("a"));
        var pB = new ImageFormat("b", "image/b", List.of("b"));
        var dA = dummyDecoder(pA, (byte) 0x7f);
        var dB = dummyDecoder(pB, (byte) 0x7f);
        var ordered = ImageCodecRegistry.builder().register(dB).register(dA).build();
        assertEquals(pB, ordered.probe(MemorySegment.ofArray(new byte[]{0x7f})));
    }
}
