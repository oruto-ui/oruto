package org.glavo.oruto.image.tests;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import java.lang.foreign.*;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.base.color.ColorSpace.SRGB;
import static org.glavo.oruto.image.AlphaMode.STRAIGHT;
import static org.glavo.oruto.image.PixelFormat.RGBA8_UNORM;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// Storage ownership and registry boundaries.
@NotNullByDefault
class ImageApiTest {
    /// Padded rows copy only their active bytes across storage kinds.
    @Test
    void storage() throws InterruptedException {
        var nativeBuffer = PixelBufferAllocator.offHeapAligned(16).allocate(3, 2, RGBA8_UNORM, STRAIGHT, SRGB);
        var segment = nativeBuffer.segment();
        try (nativeBuffer; var heap = PixelBuffer.allocateHeap(3, 2, 15, RGBA8_UNORM, STRAIGHT, SRGB)) {
            assertTrue(nativeBuffer.isOwned());
            assertTrue(segment.isNative());
            assertFalse(heap.segment().isNative());
            assertEquals(16, nativeBuffer.strideBytes());
            heap.segment().fill((byte) 9);
            heap.copyTo(nativeBuffer);
            assertEquals(9, segment.get(JAVA_BYTE, 16));
            assertEquals(0, segment.get(JAVA_BYTE, 12));
            Thread.startVirtualThread(() -> segment.set(JAVA_BYTE, 17, (byte) 7)).join();
            nativeBuffer.copyTo(heap);
            assertEquals(7, heap.segment().get(JAVA_BYTE, 16));
            assertThrows(IndexOutOfBoundsException.class, () -> heap.rowOffset(2));
        }
        nativeBuffer.close();
        assertFalse(segment.scope().isAlive());
        assertThrows(IllegalStateException.class, nativeBuffer::segment);
        assertThrows(IllegalArgumentException.class, () -> PixelBufferAllocator.offHeapAligned(3));
        assertThrows(IllegalArgumentException.class, () -> PixelBuffer.allocateHeap(2, 2, 7, RGBA8_UNORM, STRAIGHT, SRGB));
    }

    /// Borrowing never releases the caller's arena.
    @Test
    void borrowing() {
        try (var arena = Arena.ofShared()) {
            var segment = arena.allocate(8);
            try (var buffer = PixelBuffer.wrapBorrowed(segment, 2, 1, 8, RGBA8_UNORM, STRAIGHT, SRGB)) {
                assertFalse(buffer.isOwned());
            }
            segment.fill((byte) 4);
            assertThrows(IllegalArgumentException.class,
                    () -> PixelBuffer.wrapBorrowed(segment, 2, 2, 8, RGBA8_UNORM, STRAIGHT, SRGB));
            assertTrue(new ImageColorInfo(null, null, segment, false).iccProfile().isReadOnly());
        }
    }

    /// Both loader strategies see JPMS services. Explicit replacements leave earlier snapshots unchanged.
    @Test
    void discovery() {
        var format = new ImageFormat("DEMO", "image/test", List.of());
        assertEquals(TestCodecProvider.FORMAT, format);
        assertNull(ImageCodecRegistry.withBuiltins().findDecoder(format));
        assertNotNull(ImageCodecRegistry.createDefault().findEncoder(format));
        var builder = ImageCodecRegistry.builder().discoverServiceProviders(ModuleLayer.boot());
        var discovered = builder.build();
        assertNotNull(discovered.findEncoder(format));
        assertNotNull(discovered.findDecoder(format));
        var provider = new TestCodecProvider();
        var reader = provider.decoders().getFirst();
        var writer = provider.encoders().getFirst();
        var replaced = builder.register(provider).register(reader).register(writer).build();
        assertSame(reader, replaced.findDecoder(format));
        assertSame(writer, replaced.findEncoder(format));
        assertNotSame(reader, discovered.findDecoder(format));
        try (var pixels = PixelBuffer.allocateHeap(1, 1, RGBA8_UNORM, STRAIGHT, ColorSpace.SRGB)) {
            var data = MemorySegment.ofArray(discovered.encodeToBytes(format, pixels, EncodeOptions.defaults()));
            assertEquals(format, discovered.probe(data));
            try (var result = discovered.decode(data)) {
                assertEquals(-1, pixels.segment().mismatch(result.segment()));
            }
        }
    }

    /// Invalid configuration is rejected before use.
    @Test
    void metadata() {
        assertThrows(IllegalArgumentException.class, () -> DecodeOptions.builder().maxPixelBytes(0).build());
        assertThrows(IllegalArgumentException.class, () -> EncodeOptions.builder().quality(101).build());
        assertEquals(256L << 20, DecodeOptions.defaults().maxPixelBytes());
        assertEquals(90, EncodeOptions.defaults().quality());
        for (int i = 1; i <= 8; i++) {
            var orientation = ImageOrientation.fromExif(i);
            var header = new ImageHeader(ImageFormat.QOI, ContainerKind.SINGLE, 2, 3, RGBA8_UNORM, STRAIGHT,
                    orientation, ImageColorInfo.SRGB, 1, 0, List.of(), List.of());
            assertEquals(i, orientation.exifValue());
            assertEquals(i >= 5 ? 3 : 2, header.displayWidth());
            assertEquals(i >= 5 ? 2 : 3, header.displayHeight());
        }
    }
}
