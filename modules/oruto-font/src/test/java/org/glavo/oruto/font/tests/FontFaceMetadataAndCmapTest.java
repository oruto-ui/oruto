package org.glavo.oruto.font.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.font.*;
import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

/// Directory, metadata, character mapping and compressed metric tests.
@NotNullByDefault
class FontFaceMetadataAndCmapTest {
    /// Selects TTC faces and verifies the borrowed, read-only table identity.
    @Test
    void containers() {
        for (boolean v2 : new boolean[]{false, true}) {
            var a = new TestFontBuilder();
            var b = new TestFontBuilder();
            b.version = 0x74727565;
            b.table(HMTX)[3] = 18;
            var data = collection(v2, a, b);
            var fonts = FontCollection.parse(data);
            assertEquals(2, fonts.faceCount());
            assertEquals(0, fonts.face(0).leftSideBearing(0));
            var face = FontFace.parse(data, 1);
            assertEquals(1, face.faceIndex());
            assertEquals(18, face.leftSideBearing(0));
            var head = Objects.requireNonNull(face.tableData(HEAD));
            assertTrue(head.isReadOnly());
            assertEquals(54, head.byteSize());
            assertTrue(data.asOverlappingSlice(head).isPresent());
            assertNull(face.tableData(CFF));
            assertThrows(IndexOutOfBoundsException.class, () -> fonts.face(2));
        }
        var cff = new TestFontBuilder();
        cff.version = 0x4f54544f;
        cff.tables.remove("glyf");
        cff.tables.remove("loca");
        var face = FontFace.parse(cff.put(CFF, bytes(1)).put(COLR, bytes(1)).put(CPAL, bytes(1))
                .put(SBIX, bytes(1)).build());
        assertTrue(face.hasCFFOutlines() && face.hasColorOutlines() && face.hasBitmapStrikes());
        assertFalse(face.hasTrueTypeOutlines());
        assertThrows(CorruptFontException.class, () -> face.emitOutline(1, 10, true, new OutlineProbe()));
    }

    /// Readers share a single native face but retain independent outline workspaces.
    @Test
    void sharedFace() throws Exception {
        var bytes = new TestFontBuilder().build();
        try (var arena = Arena.ofShared(); var pool = Executors.newFixedThreadPool(4)) {
            var face = FontFace.parse(arena.allocate(bytes.byteSize()).copyFrom(bytes));
            var tasks = new ArrayList<Future<?>>();
            for (int i = 0; i < 8; i++) {
                tasks.add(pool.submit(() -> {
                    var scratch = new GlyphOutlineScratch();
                    var probe = new OutlineProbe();
                    for (int j = 0; j < 200; j++) {
                        probe.reset();
                        assertEquals(1, face.glyphId('A'));
                        assertEquals(1000, face.verticalAdvance(3));
                        assertTrue(face.emitOutline(9, 1000, true, probe, scratch));
                        assertEquals(2, probe.contours);
                        assertEquals(-400, probe.coords[9]);
                    }
                }));
            }
            for (var task : tasks) task.get();
        }
    }

    /// Validates scalar design metadata, priorities and style fallbacks.
    @Test
    void metadata() {
        var b = new TestFontBuilder();
        var face = FontFace.parse(b.build());
        assertEquals("OS/2", OS2.toAscii());
        assertEquals("CFF ", CFF.toString());
        assertEquals(0x68656164, HEAD.value());
        assertThrows(IllegalArgumentException.class, () -> TableTag.of("abc"));
        assertThrows(IllegalArgumentException.class, () -> TableTag.of("abc\n"));
        assertEquals(12, face.glyphCount());
        assertEquals(1000, face.unitsPerEm());
        assertEquals(new FontMetrics(1000, 800, -200, 20, 680, 480, -80, 50, 300, 40,
                new Rect(-100, -200, 1000, 1000)), face.metrics());
        var scaled = face.metrics().scale(100);
        assertEquals(80, scaled.ascent());
        assertEquals(-20, scaled.descent());
        assertEquals(68, scaled.capHeight());
        assertEquals(new Rect(-10, -20, 100, 100), scaled.boundingBox());
        assertThrows(IllegalArgumentException.class, () -> face.metrics().scale(Float.NaN));
        assertEquals(new FontStyle(600, 5, true, true, true), face.style());
        assertTrue(face.embeddingLicense().isPreviewAndPrint());
        assertEquals("Family", face.familyName());
        assertEquals("Book", face.subfamilyName());
        assertEquals("Full Name", face.fullName());
        assertEquals("Family-Regular", face.postScriptName());
        assertEquals("Legacy", face.name(1));
        assertNull(face.name(99));
        var names = ByteBuffer.wrap(b.table(NAME));
        for (int i : new int[]{0, 1, 2, 7}) names.putShort(12 + i * 12, (short) 99);
        var fallback = FontFace.parse(b.build());
        assertEquals("Legacy", fallback.familyName());
        assertEquals("Regular", fallback.subfamilyName());
    }

    /// Each permission flag remains independent of all other bits.
    @Test
    void license() {
        var installable = new FontEmbeddingLicense(0);
        assertTrue(installable.isInstallable());
        assertFalse(installable.isRestrictedLicense());
        assertFalse(installable.isPreviewAndPrint());
        assertFalse(installable.isEditable());
        assertTrue(installable.isSubsettingAllowed());
        assertFalse(installable.isBitmapOnly());
        assertTrue(installable.allowsEmbedding());

        var restricted = new FontEmbeddingLicense(2);
        assertFalse(restricted.isInstallable());
        assertTrue(restricted.isRestrictedLicense());
        assertFalse(restricted.allowsEmbedding());

        var preview = new FontEmbeddingLicense(4);
        assertFalse(preview.isInstallable());
        assertTrue(preview.isPreviewAndPrint());
        assertTrue(preview.allowsEmbedding());

        var editable = new FontEmbeddingLicense(8);
        assertFalse(editable.isInstallable());
        assertTrue(editable.isEditable());
        assertTrue(editable.allowsEmbedding());

        var noSubset = new FontEmbeddingLicense(256);
        assertTrue(noSubset.isInstallable());
        assertFalse(noSubset.isSubsettingAllowed());
        assertTrue(noSubset.allowsEmbedding());

        var bitmapOnly = new FontEmbeddingLicense(512);
        assertTrue(bitmapOnly.isInstallable());
        assertTrue(bitmapOnly.isBitmapOnly());
        assertFalse(bitmapOnly.allowsEmbedding());
    }

    /// Exercises all selected formats and unmapped scalar handling.
    @Test
    void mappings() {
        var face = FontFace.parse(new TestFontBuilder().build());
        assertEquals(1, face.glyphId('A'));
        assertEquals(2, face.glyphId('B'));
        assertEquals(0, face.glyphId('C'));
        assertEquals(3, face.glyphId(0x1f600));
        assertEquals(4, face.glyphId(0x20000));
        assertEquals(5, face.glyphId('A', 0xfe0f));
        assertEquals(2, face.glyphId('B', 0xfe0f));
        assertEquals(1, face.glyphId('A', 0x180b));
        for (int cp : new int[]{-1, 0x110000, 0xd800, 0x1ffff}) assertEquals(0, face.glyphId(cp));
        var legacy = new byte[256];
        legacy[90] = 5;
        var map = cat(words(0, 2, 0, 0), ints(20), words(0, 0), ints(282),
                words(0, 262, 0), legacy, words(6, 14, 0, 100, 2, 6, 7));
        var other = FontFace.parse(new TestFontBuilder().put(CMAP, map).build());
        assertEquals(5, other.glyphId(90));
        assertEquals(7, other.glyphId(101));
        // Legacy Mac Roman subtables must not leak into Unicode lookups when a Unicode cmap exists.
        var macTable = new byte[256];
        macTable[0xE9] = 9;
        var mixed = cat(words(0, 2, 1, 0), ints(20), words(3, 1), ints(282),
                words(0, 262, 0), macTable,
                words(4, 32, 0, 4, 4, 1, 0, 'A', 0xffff, 0, 'A', 0xffff, 1 - 'A', 1, 0, 0));
        var unicodeFace = FontFace.parse(new TestFontBuilder().put(CMAP, mixed).build());
        assertEquals(1, unicodeFace.glyphId('A'));
        assertEquals(0, unicodeFace.glyphId(0xE9));
    }

    /// Verifies final advance reuse, signed bearings and pair lookup.
    @Test
    void metrics() {
        var b = new TestFontBuilder();
        var face = FontFace.parse(b.build());
        assertEquals(500, face.horizontalAdvance(0));
        assertEquals(600, face.horizontalAdvance(11));
        assertEquals(12, face.leftSideBearing(1));
        assertEquals(-7, face.leftSideBearing(2));
        assertEquals(60, face.scaledHorizontalAdvance(2, 100));
        assertTrue(face.hasVerticalMetrics());
        assertEquals(900, face.verticalAdvance(0));
        assertEquals(1000, face.verticalAdvance(11));
        assertEquals(-3, face.topSideBearing(2));
        assertEquals(-45, face.kerning(1, 2));
        assertEquals(30, face.kerning(2, 3));
        assertEquals(0, face.kerning(2, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> face.horizontalAdvance(12));
        b.tables.remove("vhea");
        b.tables.remove("vmtx");
        b.tables.remove("kern");
        var fallback = FontFace.parse(b.build());
        assertEquals(1000, fallback.verticalAdvance(1));
        assertEquals(0, fallback.topSideBearing(1));
        assertEquals(0, fallback.kerning(1, 2));
    }

    /// Oversized final pair tables may wrap or saturate their length, but must contain every pair.
    @Test
    void oversizedKerningPairs() {
        var glyphs = new byte[164][];
        Arrays.fill(glyphs, new byte[0]);
        var font = new TestFontBuilder().glyphs(false, glyphs);
        for (int pairs : new int[]{10921, 26706}) {
            int length = 14 + pairs * 6;
            int power = Integer.highestOneBit(pairs);
            var data = ByteBuffer.allocate(4 + length);
            data.put(words(0, 1, 0, length, 1, pairs, power * 6,
                    Integer.numberOfTrailingZeros(power), (pairs - power) * 6));
            for (int i = 0; i < pairs; i++) {
                data.putShort((short) (i / glyphs.length)).putShort((short) (i % glyphs.length)).putShort((short) -i);
            }
            for (int declared : new int[]{length & 0xffff, 0xffff}) {
                data.putShort(6, (short) declared);
                var face = FontFace.parse(font.put(KERN, data.array()).build());
                int last = pairs - 1;
                assertEquals(-last, face.kerning(last / glyphs.length, last % glyphs.length));
                assertEquals(0, face.kerning(163, 163));

                var truncated = Arrays.copyOf(data.array(), data.capacity() - 1);
                var incomplete = FontFace.parse(font.put(KERN, truncated).build());
                assertThrows(CorruptFontException.class, () -> incomplete.kerning(0, 1));
            }
        }
    }

    /// Directory offsets and lengths are unsigned and must fit the supplied span.
    @Test
    void corrupt() {
        var data = new TestFontBuilder().build();
        for (int n : new int[]{0, 1, 11, 15, 120, (int)data.byteSize() - 5}) {
            assertThrows(CorruptFontException.class, () -> FontFace.parse(data.asSlice(0, n)));
        }
        data.asByteBuffer().putInt(20, -1);
        assertThrows(CorruptFontException.class, () -> FontCollection.parse(data));
        var b = new TestFontBuilder();
        ByteBuffer.wrap(b.table(HEAD)).putShort(18, (short) 0);
        assertThrows(CorruptFontException.class, () -> FontFace.parse(b.build()));
        var map = new TestFontBuilder();
        ByteBuffer.wrap(map.table(CMAP)).putInt(8, -1);
        assertThrows(CorruptFontException.class, () -> FontFace.parse(map.build()));
        // Format 12 group ending beyond Unicode max must be rejected during reverse lookup.
        var badF12 = FontFace.parse(new TestFontBuilder().put(CMAP,
                cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(28, 0, 1), ints(0, 0x7fffffff, 1))).build());
        assertThrows(CorruptFontException.class, () -> badF12.unicodeMappingsForGlyphs(java.util.List.of(1)));
        // Truncated GDEF 1.3 (14 bytes instead of 18) must be rejected.
        var badGdef = new TestFontBuilder().put(GDEF, words(1, 3, 0, 0, 0, 0, 0));
        assertThrows(CorruptFontException.class, () -> FontFace.parse(badGdef.build()));
        // MarkBasePos with NULL mark anchor offset returns false instead of throwing.
        var nullMarkAnchor = LayoutFixtures.lookup(4, 0, words(1, 12, 18, 1, 24, 30,
                1, 1, 2, 1, 1, 1, 1, 0, 0, 1, 6, 1, 0, 0));
        var gposFace = FontFace.parse(new TestFontBuilder().put(GPOS, LayoutFixtures.layout("mark", nullMarkAnchor)).build());
        var gpos = Objects.requireNonNull(gposFace.gpos());
        assertFalse(gpos.lookupMarkBasePos(gpos.subtableOffset(0, 0), 1, 2, (bx, by, mx, my) -> fail("Unexpected match")));
    }

    /// Without vertical metrics the origin centers each glyph independently.
    @Test
    void synthesizedVerticalOrigins() {
        var builder = new TestFontBuilder();
        builder.tables.remove("vhea");
        builder.tables.remove("vmtx");
        var face = FontFace.parse(builder.build());
        assertFalse(face.hasVerticalOrigin());
        assertEquals(1000, face.verticalAdvance(1));
        assertEquals(700, face.verticalOriginY(1));
        assertEquals(800, face.verticalOriginY(0));
    }

    /// Explicit, default, outline-derived, and truncated VORG vertical origins.
    @Test
    void verticalOrigins() {
        var face = FontFace.parse(new TestFontBuilder().put(VORG, words(1, 0, 810, 2, 1, 900, 3, -21)).build());
        assertTrue(face.hasVerticalOrigin());
        assertEquals(900, face.verticalOriginY(1));
        assertEquals(810, face.verticalOriginY(2));
        assertEquals(-21, face.verticalOriginY(3));
        assertThrows(IndexOutOfBoundsException.class, () -> face.verticalOriginY(-1));
        var outline = FontFace.parse(new TestFontBuilder().build());
        assertEquals(440, outline.verticalOriginY(1));
        assertEquals(800, outline.verticalOriginY(0));
        var truncated = new TestFontBuilder().put(VORG, words(1, 0, 810, 1)).build();
        assertThrows(CorruptFontException.class, () -> FontFace.parse(truncated));
    }
}
