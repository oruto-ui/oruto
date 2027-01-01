package org.glavo.oruto.image.png.tests;

import org.glavo.oruto.base.color.CICP;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.image.AlphaMode.*;
import static org.glavo.oruto.image.PixelFormat.*;
import static org.glavo.oruto.image.png.tests.PNGFixtures.*;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// PNG color precedence and borrowed metadata.
@NotNullByDefault
class PNGMetadataTest {
    /// Reads a one-pixel fixture with the supplied metadata.
    private static ImageColorInfo inspect(byte[]... chunks) {
        return CODECS.readHeader(MemorySegment.ofArray(image(1, 1, 0, 8, bytes(0, 42), chunks))).colorInfo();
    }

    /// The strongest tag determines encoding while ICC bytes remain accessible.
    @Test
    void precedence() {
        var gamma = chunk("gAMA", ByteBuffer.allocate(4).putInt(100000).array());
        var srgb = chunk("sRGB", bytes(1));
        var profile = bytes(21, 45, 36, 78, 0, 0, 0, 24);
        var icc = chunk("iCCP", join(bytes('i', 'c', 'c', 0, 0), zip(profile)));
        var cicp = chunk("cICP", bytes(12, 13, 0, 1));
        assertEquals(ImageColorInfo.SRGB, inspect());
        assertEquals(ImageColorInfo.LINEAR_SRGB, inspect(gamma, chunk("cHRM", new byte[32])));
        assertEquals(ImageColorInfo.SRGB, inspect(gamma, srgb));
        var tagged = inspect(gamma, srgb, icc);
        assertNull(tagged.colorSpace());
        var readOnly = Objects.requireNonNull(tagged.iccProfile());
        assertTrue(readOnly.isReadOnly());
        assertArrayEquals(profile, readOnly.toArray(JAVA_BYTE));
        var p3 = inspect(cicp, icc, srgb, gamma);
        assertEquals(ColorSpace.DISPLAY_P3, p3.colorSpace());
        assertEquals(CICP.DISPLAY_P3, p3.cicp());
        assertNotNull(p3.iccProfile());
        var unknown = chunk("cICP", bytes(70, 80, 0, 1));
        assertNull(inspect(unknown).colorSpace());
        assertEquals(new CICP(70, 80, 0, true), inspect(unknown).cicp());
        try (var pixels = CODECS.decode(MemorySegment.ofArray(image(1, 1, 0, 8, bytes(0, 1), unknown)))) {
            assertEquals(ColorSpace.SRGB, pixels.colorSpace());
        }
    }

    /// The encoder writes color tags only when requested.
    @Test
    void encoding() {
        for (var space : List.of(ColorSpace.SRGB, ColorSpace.LINEAR_SRGB, ColorSpace.DISPLAY_P3,
                ColorSpace.REC2020, ColorSpace.REC2100_PQ, ColorSpace.REC2100_HLG)) {
            try (var pixels = PixelBuffer.allocateHeap(1, 1, RGBA8_UNORM, OPAQUE, space)) {
                var tagged = CODECS.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
                assertEquals(space, CODECS.readHeader(MemorySegment.ofArray(tagged)).colorInfo().colorSpace());
                assertEquals(space == ColorSpace.SRGB ? 0x73524742 : 0x63494350, ByteBuffer.wrap(tagged).getInt(37));
                var plain = CODECS.encodeToBytes(ImageFormat.PNG, pixels,
                        EncodeOptions.builder().preserveMetadata(false).build());
                assertEquals(0x49444154, ByteBuffer.wrap(plain).getInt(37));
            }
        }
        for (var space : List.of(ColorSpace.DISPLAY_P3, ColorSpace.REC2020,
                ColorSpace.REC2100_PQ, ColorSpace.REC2100_HLG)) {
            try (var pixels = PixelBuffer.allocateHeap(1, 1, RGBA16_UNORM, OPAQUE, space)) {
                var tagged = CODECS.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
                var header = CODECS.readHeader(MemorySegment.ofArray(tagged));
                assertEquals(RGBA16_UNORM, header.naturalPixelFormat());
                assertEquals(space, header.colorInfo().colorSpace());
                assertEquals(space.cicp(), header.colorInfo().cicp());
                assertEquals(0x63494350, ByteBuffer.wrap(tagged).getInt(37));
            }
        }
        try (var ext = PixelBuffer.allocateHeap(1, 1, RGBA8_UNORM, OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB)) {
            assertThrows(org.glavo.oruto.image.UnsupportedImageFormatException.class,
                    () -> CODECS.encodeToBytes(ImageFormat.PNG, ext, EncodeOptions.defaults()));
        }
    }

    /// Both pre- and post-IDAT Exif ranges are borrowed from the original segment.
    @Test
    void exif() {
        var payload = bytes(73, 73, 42, 0, 43, 23);
        var exif = chunk("eXIf", payload);
        var data = chunk("IDAT", zip(bytes(0, 3)));
        for (var middle : List.of(join(exif, data), join(data, exif))) {
            var input = MemorySegment.ofArray(join(start(1, 1, 0, 8, 0), middle, end()));
            var session = CODECS.open(input, DecodeOptions.defaults());
            var item = session.header().auxiliaryItems().getFirst();
            try (session; var other = CODECS.open(input, DecodeOptions.defaults())) {
                assertEquals(AuxiliaryKind.RAW_METADATA, item.kind());
                assertEquals("application/x-exif", item.mimeType());
                assertEquals(-1, item.presentationTimestampNanos());
                assertThrows(IllegalArgumentException.class, () -> other.openAuxiliaryData(item));
                var view = session.openAuxiliaryData(item);
                assertTrue(view.isReadOnly());
                assertArrayEquals(payload, view.toArray(JAVA_BYTE));
                input.set(JAVA_BYTE, item.byteOffset(), (byte) 9);
                assertEquals(9, view.get(JAVA_BYTE, 0));
            }
            assertThrows(IllegalStateException.class, () -> session.openAuxiliaryData(item));
        }
    }
}
