package org.glavo.oruto.image.system.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.system.SystemImageCodecProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/// Live OS-backend decode test using pure-Java in-memory BMP, ICO, and 2-frame animated GIF fixtures.
final class SystemImageLiveDecodeTest {
    /// Builds a valid 2x2 32-bit BGRA BMP (top-down) in memory.
    private static byte[] buildBmp2x2() {
        int pixelBytes = 2 * 2 * 4;
        int fileSize = 14 + 40 + pixelBytes;
        var buf = ByteBuffer.allocate(fileSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 'B').put((byte) 'M').putInt(fileSize).putShort((short) 0).putShort((short) 0).putInt(54);
        buf.putInt(40).putInt(2).putInt(-2).putShort((short) 1).putShort((short) 32).putInt(0).putInt(pixelBytes)
                .putInt(0).putInt(0).putInt(0).putInt(0);
        // Pixels: red, green, blue, white (BGRA order)
        buf.put(new byte[]{0, 0, (byte) 255, (byte) 255});
        buf.put(new byte[]{0, (byte) 255, 0, (byte) 255});
        buf.put(new byte[]{(byte) 255, 0, 0, (byte) 255});
        buf.put(new byte[]{(byte) 255, (byte) 255, (byte) 255, (byte) 255});
        return buf.array();
    }

    /// Builds a valid 1-entry 1x1 32-bit ICO wrapping a DIB with AND mask.
    private static byte[] buildIco1x1() {
        int dibLen = 40 + 4 + 4; // header + 1 BGRA pixel + 4-byte padded AND mask row
        var buf = ByteBuffer.allocate(6 + 16 + dibLen).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort((short) 0).putShort((short) 1).putShort((short) 1);
        buf.put((byte) 1).put((byte) 1).put((byte) 0).put((byte) 0)
                .putShort((short) 1).putShort((short) 32).putInt(dibLen).putInt(22);
        buf.putInt(40).putInt(1).putInt(2).putShort((short) 1).putShort((short) 32).putInt(0).putInt(8)
                .putInt(0).putInt(0).putInt(0).putInt(0);
        buf.put(new byte[]{0, 0, (byte) 255, (byte) 255}); // red pixel
        buf.putInt(0); // AND mask
        return buf.array();
    }

    /// Builds a minimal valid 2-frame 1x1 animated GIF89a (red frame 0, blue frame 1).
    private static byte[] buildGif2Frame1x1() {
        var out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{'G', 'I', 'F', '8', '9', 'a'});
        // LSD: 1x1, GCT flag=1, size=0 (2 colors)
        out.writeBytes(new byte[]{1, 0, 1, 0, (byte) 0x80, 0, 0});
        // GCT: color 0 = red, color 1 = blue
        out.writeBytes(new byte[]{(byte) 255, 0, 0, 0, 0, (byte) 255});
        // Frame 0 GCE + Image Descriptor + LZW min=2, 1 pixel code=0
        out.writeBytes(new byte[]{0x21, (byte) 0xF9, 4, 0, 10, 0, 0, 0});
        out.writeBytes(new byte[]{0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0});
        // LZW stream (minCodeSize=2): clear(4=100), pixel0(0=000), end(5=101) -> 0b101_000_100 = 0x44, 0x01
        out.writeBytes(new byte[]{2, 2, 0x44, 0x01, 0});
        // Frame 1 GCE + Image Descriptor + LZW pixel code=1
        out.writeBytes(new byte[]{0x21, (byte) 0xF9, 4, 0, 10, 0, 0, 0});
        out.writeBytes(new byte[]{0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0});
        // LZW stream (minCodeSize=2): clear(4=100), pixel1(1=001), end(5=101) -> 0b101_001_100 = 0x4C, 0x01
        out.writeBytes(new byte[]{2, 2, 0x4C, 0x01, 0});
        out.write(0x3B); // Trailer
        return out.toByteArray();
    }

    @Test
    void decodesBmpIcoAndAnimatedGifThroughActiveOsBackend() {
        var sys = new SystemImageCodecProvider();
        Assumptions.assumeFalse(sys.decoders().isEmpty(), "No OS image backend available on this host");
        var registry = ImageCodecRegistry.builder().register(sys).build();

        // BMP 2x2
        var bmp = MemorySegment.ofArray(buildBmp2x2());
        assertEquals(ImageFormat.BMP, registry.probe(bmp));
        try (var px = registry.decode(bmp)) {
            assertEquals(2, px.width());
            assertEquals(2, px.height());
            assertEquals(255, px.segment().get(ValueLayout.JAVA_BYTE, px.rowOffset(0)) & 255); // R
            assertEquals(0, px.segment().get(ValueLayout.JAVA_BYTE, px.rowOffset(0) + 1) & 255); // G
            assertEquals(255, px.segment().get(ValueLayout.JAVA_BYTE, px.rowOffset(0) + 5) & 255); // (1,0) G
        }

        // ICO 1x1
        var ico = MemorySegment.ofArray(buildIco1x1());
        assertEquals(ImageFormat.ICO, registry.probe(ico));
        try (var px = registry.decode(ico)) {
            assertEquals(1, px.width());
            assertEquals(1, px.height());
            assertEquals(255, px.segment().get(ValueLayout.JAVA_BYTE, px.rowOffset(0)) & 255);
        }

        // Animated GIF 2-frame 1x1
        var gif = MemorySegment.ofArray(buildGif2Frame1x1());
        assertEquals(ImageFormat.GIF, registry.probe(gif));
        try (var session = registry.open(gif, DecodeOptions.defaults())) {
            assertEquals(ContainerKind.ANIMATED, session.header().containerKind());
            assertEquals(2, session.header().frameCount());
            try (var f0 = Objects.requireNonNull(session.decodeNextFrame());
                 var f1 = Objects.requireNonNull(session.decodeNextFrame())) {
                assertEquals(255, f0.pixels().segment().get(ValueLayout.JAVA_BYTE, f0.pixels().rowOffset(0)) & 255);
                assertEquals(255, f1.pixels().segment().get(ValueLayout.JAVA_BYTE, f1.pixels().rowOffset(0) + 2) & 255);
            }
            assertNull(session.decodeNextFrame());
        }
    }
}
