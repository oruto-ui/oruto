package org.glavo.oruto.image.png.tests;

import static org.glavo.oruto.image.png.tests.PNGFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.ContainerKind;
import org.glavo.oruto.image.png.internal.PNGChunks;
import org.junit.jupiter.api.Test;

/// Verifies W3C PNG Third Edition HDR static metadata ({@code cICP}, {@code mDCv}, {@code cLLi}),
/// {@code pHYs} pixel density, and {@code tEXt}/{@code zTXt}/{@code iTXt} parsing.
final class PNGThirdEditionMetadataTest {
    @Test
    void parsesHDRStaticMetadataAndPhysicalDimensionsAndTextChunks() {
        byte[] cicp = chunk("cICP", bytes(9, 16, 0, 1)); // BT.2020 + PQ + full range
        byte[] mdcv = chunk("mDCv", ByteBuffer.allocate(24)
                .putShort((short) 35400).putShort((short) 14600) // BT.2020 R
                .putShort((short) 8500).putShort((short) 39850)  // G
                .putShort((short) 6550).putShort((short) 2300)   // B
                .putShort((short) 15635).putShort((short) 16450) // D65
                .putInt(10_000_000) // 1000.0 cd/m²
                .putInt(50)         // 0.005 cd/m²
                .array());
        byte[] clli = chunk("cLLi", ByteBuffer.allocate(8)
                .putInt(10_000_000) // 1000.0 cd/m²
                .putInt(4_000_000)  // 400.0 cd/m²
                .array());
        byte[] phys = chunk("pHYs", ByteBuffer.allocate(9)
                .putInt(2835).putInt(2835).put((byte) 1).array()); // ~72 DPI in pixels/meter
        byte[] text = chunk("tEXt", join("Software".getBytes(StandardCharsets.ISO_8859_1), bytes(0),
                "Oruto".getBytes(StandardCharsets.ISO_8859_1)));
        byte[] ztxt = chunk("zTXt", join("Author".getBytes(StandardCharsets.ISO_8859_1), bytes(0, 0),
                zip("Glavo".getBytes(StandardCharsets.ISO_8859_1))));
        byte[] itxt = chunk("iTXt", join("Title".getBytes(StandardCharsets.ISO_8859_1), bytes(0, 0, 0, 0, 0),
                "Oruto PNG 3rd Ed".getBytes(StandardCharsets.UTF_8)));

        byte[] wire = image(1, 1, 6, 8, bytes(0, 255, 128, 64, 255), cicp, mdcv, clli, phys, text, ztxt, itxt);
        var chunks = PNGChunks.scan(MemorySegment.ofArray(wire), CancellationToken.none());
        var header = chunks.info.header();
        assertEquals(ContainerKind.SINGLE, header.containerKind());
        assertEquals(1, header.frameCount());

        var hdr = header.colorInfo().hdrStaticMetadata();
        assertNotNull(hdr);
        assertEquals(1000f, hdr.maxCLL(), 1e-2f);
        assertEquals(400f, hdr.maxFALL(), 1e-2f);
        var md = hdr.masteringDisplay();
        assertNotNull(md);
        assertEquals(0.708f, md.redX(), 1e-4f);
        assertEquals(0.292f, md.redY(), 1e-4f);
        assertEquals(1000f, md.maxLuminanceNits(), 1e-2f);
        assertEquals(0.005f, md.minLuminanceNits(), 1e-5f);

        var p = chunks.info.physicalDimensions();
        assertNotNull(p);
        assertEquals(2835L, p.pixelsPerUnitX());
        assertEquals(2835L, p.pixelsPerUnitY());
        assertTrue(p.meters());

        assertEquals("Oruto", chunks.info.textEntries().get("Software"));
        assertEquals("Glavo", chunks.info.textEntries().get("Author"));
        assertEquals("Oruto PNG 3rd Ed", chunks.info.textEntries().get("Title"));
        assertTrue(header.auxiliaryItems().stream().anyMatch(item -> "pHYs".equals(item.label())));
    }
}
