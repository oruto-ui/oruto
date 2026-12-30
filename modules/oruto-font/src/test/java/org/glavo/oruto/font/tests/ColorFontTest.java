package org.glavo.oruto.font.tests;

import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.*;
import org.glavo.oruto.font.color.*;
import org.glavo.oruto.font.table.GlyphPositionAdjustment;
import org.glavo.oruto.image.*;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Paint graph order, palette decoding and zero-copy PNG payloads.
@NotNullByDefault
class ColorFontTest implements COLRPainter {
    /// Nested callback trace.
    private final StringBuilder trace = new StringBuilder();
    /// Palette with an orange entry.
    private static byte[] palette(int version) {
        return cat(words(version,1,1,1), ints(14+version*12), words(0),
                version == 1 ? ints(30,0,0) : bytes(), bytes(0,128,255,255), ints(3));
    }

    /// Both CPAL versions and the foreground sentinel.
    @Test void layers() {
        for (int version = 0; version <= 1; version++) {
            var colr = cat(words(0,1), ints(14,20), words(2,1,0,2,2,0,3,65535));
            var face = FontFace.parse(new TestFontBuilder().put(CPAL, palette(version)).put(COLR, colr).build());
            assertEquals(1, face.colorPaletteCount());
            var palette = Objects.requireNonNull(face.colorPalette());
            assertEquals(Color.srgb8(255,128,0,255), palette.color(0,0));
            assertEquals(version == 1, palette.isUsableWithLightBackground(0));
            assertEquals(version == 1, palette.isUsableWithDarkBackground(0));
            assertTrue(face.hasColorGlyph(1));
            assertFalse(face.hasColorGlyph(4));
            assertTrue(face.paintColorGlyph(1,0,Color.WHITE,this));
            assertEquals("2O]3W]", trace.toString());
            trace.setLength(0);
        }
    }

    /// Embeds one root, optional layer list and clip list.
    private static FontFace graph(byte[] root, byte[] layers, byte[] clip) {
        int layerOffset = 44+root.length;
        var colr = cat(words(1,0), ints(0,0), words(0), ints(34, layers.length == 0 ? 0 : layerOffset,
                clip.length == 0 ? 0 : layerOffset+layers.length, 0,0), ints(1), words(1), ints(10), root, layers, clip);
        return FontFace.parse(new TestFontBuilder().put(CPAL, palette(1)).put(COLR,colr).build());
    }

    /// Nontrivial graph with a matrix, nested glyph clip and isolated composite.
    @Test void paints() {
        var line = cat(bytes(1), words(2,0,0,16384,16384,65535,8192));
        var linear = cat(bytes(4,0,0,16), words(0,0,100,0,0,100), line);
        var radial = cat(bytes(6,0,0,16), words(0,0,0,100,100,90), line);
        var sweep = cat(bytes(8,0,0,12), words(0,0,-16384,16384), line);
        var transform = cat(bytes(12,0,0,31,0,0,7), ints(65536,0,0,65536,65536,0),
                bytes(10,0,0,6,0,2), linear);
        var composite = cat(bytes(32,0,0,13,23,0,0,8,2,0,0,64,0), radial);
        var layers = cat(ints(3,16,16+transform.length,16+transform.length+composite.length),
                transform,composite,sweep);
        var clip = cat(bytes(1), ints(1), words(1,1), bytes(0,0,12,1), words(0,0,500,600));
        assertTrue(graph(bytes(1,3,0,0,0,0),layers,clip).paintColorGlyph(1,0,Color.WHITE,this));
        assertEquals("[T2L]t(OMR))S]", trace.toString());
        var cyclic = graph(bytes(11,0,1), bytes(), bytes());
        assertThrows(CorruptFontException.class, () -> cyclic.paintColorGlyph(1,0,Color.WHITE,this));
    }

    /// Generates a real opaque red PNG.
    private static byte[] png() {
        var rgba = MemorySegment.ofArray(bytes(255,0,0,255));
        try (var image = PixelBuffer.wrapBorrowed(rgba,1,1,4,PixelFormat.RGBA8_UNORM,
                AlphaMode.STRAIGHT,ColorSpace.SRGB)) {
            return ImageCodecRegistry.createDefault().encodeToBytes(ImageFormat.PNG,image,EncodeOptions.defaults());
        }
    }

    /// Verifies payload and borrowed storage identity.
    private static void check(FontFace face, int glyph, int ppem, byte[] png, TableTag table) {
        var bitmap = Objects.requireNonNull(face.findBitmapGlyph(glyph, table == SBIX ? 22 : 19));
        assertEquals(ppem, bitmap.ppem());
        assertEquals(1, bitmap.width());
        assertEquals(1, bitmap.height());
        assertEquals(-1, bitmap.originOffsetX());
        assertEquals(1, bitmap.originOffsetY());
        assertTrue(bitmap.data().isReadOnly());
        assertTrue(bitmap.data().asOverlappingSlice(Objects.requireNonNull(face.tableData(table))).isPresent());
        assertEquals(-1, bitmap.data().mismatch(MemorySegment.ofArray(png)));
        try (var decoded = ImageCodecRegistry.createDefault().decode(bitmap.data())) {
            assertEquals(-1, decoded.segment().mismatch(MemorySegment.ofArray(bytes(255,0,0,255))));
        }
    }

    /// Only glyphs covered by the SVG directory get color preference in a mixed face.
    @Test void svgPresentationFallback() {
        var svg = cat(words(0), ints(10,0), words(1,3,3), ints(14,1), bytes(1));
        var plain = new FontEntry(new FontResourceId(1), FontFace.parse(new TestFontBuilder().build()));
        var mixed = new FontEntry(new FontResourceId(2), FontFace.parse(new TestFontBuilder().put(SVG,svg).build()));
        assertTrue(mixed.face().hasColorArtwork());
        assertFalse(plain.face().hasColorArtwork());
        var chain = FontFallbackChain.of(plain, mixed);
        assertSame(mixed, chain.resolve(0x1f600));
        assertSame(plain, chain.resolve(0x1f600, false));
        assertSame(plain, chain.resolve('A', true));
    }

    /// Vector layers take priority over SVG, which can decline in favor of a PNG strike.
    @Test void artworkOrder() {
        var png = png();
        var record = cat(bytes(1,1,-1,1,1), ints(png.length), png);
        var table = cat(ints(0x30000,1,56,24,1,0), new byte[24], words(2,2),
                bytes(24,24,32,1), words(2,2), ints(8), words(1,17), ints(4,0,record.length));
        var svg = cat(words(0), ints(10,0), words(1,1,2), ints(14,1), bytes(1));
        var cpal = cat(words(1,1,2,2), ints(28), words(0,1), ints(36,0,0),
                bytes(0,0,0,255,255,255,255,255), ints(1,2));
        var colr = cat(words(0,1), ints(14,20), words(2,1,0,2,2,0,3,65535));
        var face = FontFace.parse(new TestFontBuilder().put(SVG,svg).put(CPAL,cpal).put(COLR,colr)
                .put(CBLC,table).put(CBDT,cat(ints(0x30000), record)).build());
        var provider = new org.glavo.oruto.spi.font.SystemFontCatalog(java.util.List.of(), java.util.Map.of());
        try (var fonts = new org.glavo.oruto.core.font.FontManager(provider)) {
            var id = fonts.registerFace(face);
            var resolver = fonts.colorResolver();
            var calls = new java.util.ArrayList<Color>();
            fonts.setSVGGlyphRenderer((font, doc, gid, units, size, fg, colors) -> {
                assertEquals(2, gid);
                calls.add(colors.getFirst());
                return org.glavo.oruto.scene.DisplayList.record(canvas -> {});
            });
            assertNotNull(resolver.resolve(id, 1, 24, Color.BLACK));
            var vector = resolver.resolve(id, 2, 24, Color.BLACK);
            assertNotNull(vector);
            assertSame(vector, resolver.resolve(id, 2, 24, Color.BLACK));
            assertNotNull(resolver.resolve(id, 2, 24, Color.WHITE));
            assertEquals(java.util.List.of(Color.BLACK, Color.WHITE), calls);
            fonts.setSVGGlyphRenderer(null);
            var strike = resolver.resolve(id, 2, 24, Color.BLACK);
            assertNotNull(strike);
            assertNotSame(vector, strike);
        }
    }

    /// Exercises all three location formats and three bitmap metric layouts.
    @Test void bitmap() {
        var png = png();
        for (int format = 17; format <= 19; format++) {
            var metrics = bytes(1,1,-1,1,1,0,0,0);
            var record = cat(Arrays.copyOf(metrics, format == 17 ? 5 : format == 18 ? 8 : 0), ints(png.length), png);
            int index = format == 17 ? 1 : format == 18 ? 3 : 2;
            var offsets = switch (index) {
                case 1 -> ints(0,record.length);
                case 2 -> cat(ints(record.length), metrics);
                default -> words(0,record.length);
            };
            var table = cat(ints(0x30000,1,56,16+offsets.length,1,0), new byte[24], words(1,1),
                    bytes(24,24,32,1), words(1,1), ints(8), words(index,format), ints(4), offsets);
            var face = FontFace.parse(new TestFontBuilder().put(CBLC,table)
                    .put(CBDT,cat(ints(0x30000), record)).build());
            check(face,1,24,png,CBDT);
        }
    }

    /// Two strikes and a one-hop duplicate with independent placement.
    @Test void apple() {
        var png = png();
        int end = 56 + 8 + png.length;
        var strike = cat(words(18,72), ints(56,56,end), repeated(end+10),
                words(-1,1), ints(0x706e6720), png, words(-1,1), ints(0x64757065), words(1));
        var large = strike.clone();
        large[1] = 24;
        var table = cat(words(1,1),ints(2,16,16+strike.length),strike,large);
        var face = FontFace.parse(new TestFontBuilder().put(SBIX,table).build());
        check(face,1,24,png,SBIX);
        check(face,2,24,png,SBIX);
        assertTrue(face.hasBitmapGlyph(1));
        assertTrue(face.hasBitmapGlyph(2));
        assertFalse(face.hasBitmapGlyph(3));
        assertEquals(18, Objects.requireNonNull(face.findBitmapGlyph(1,19)).ppem());
        table[table.length-1] = 2;
        var cycle = FontFace.parse(new TestFontBuilder().put(SBIX,table).build());
        assertThrows(CorruptFontException.class, () -> cycle.findBitmapGlyph(2,24));
    }

    /// Checks variable CPAL/COLR paints and GDEF/GPOS variation deltas at default and peak weight.
    @Test void colrAndGposVariation() {
        var fvar = cat(words(1, 0, 16, 2, 1, 20, 0, 8), ints(VariationAxis.WGHT.value(),
                100 << 16, 400 << 16, 900 << 16), words(0, 256));
        var palette = cat(words(1, 1, 2, 2), ints(28), words(0, 1), ints(36, 0, 0, -1, 255, 1, 2));
        var store = cat(words(1), ints(12), words(1), ints(22),
                words(1, 1, 0, 16384, 16384, 3, 1, 1, 0, 30, 0, 8192));
        var solid = cat(bytes(3), words(65535, 4096), ints(2));
        var translate = cat(bytes(15, 0, 0, 12), words(1, 2), ints(0));
        var graph = cat(words(1, 0), ints(0, 0), words(0), ints(34, 0, 0, 0, 65),
                ints(1), words(1), ints(10), translate, solid, store);
        var gdef = cat(words(1, 3, 0, 0, 0, 0, 0), ints(18), store);
        var value = words(1, 8, 64, 14, 1, 1, 1, 0, 0, 0x8000);
        var mark = words(1, 12, 18, 1, 24, 36, 1, 1, 2, 1, 1, 1,
                1, 0, 6, 1, 0, 0, 1, 4, 3, 100, 200, 10, 0, 0, 0, 0x8000);
        var gpos = LayoutFixtures.layout("mark", LayoutFixtures.lookup(1, 0, value), LayoutFixtures.lookup(4, 0, mark));
        var base = FontFace.parse(new TestFontBuilder().put(CPAL, palette).put(COLR, graph)
                .put(FVAR, fvar).put(GDEF, gdef).put(GPOS, gpos).build());
        float[] observed = new float[2];
        var painter = new ColorFontTest() {
            @Override public void pushTransform(Affine matrix) { observed[0] = matrix.m02(); }
            @Override public void fillSolid(Color color) { observed[1] = color.alpha(); }
        };
        assertEquals(0, base.selectColorPalette(false));
        assertEquals(1, base.selectColorPalette(true));
        assertEquals(2, base.colorPaletteCount());
        assertTrue(base.paintColorGlyph(1, 0, Color.WHITE, painter));
        assertEquals(1, observed[0]);
        assertEquals(.25f, observed[1]);
        var heavy = base.withVariations(VariationSetting.weight(900));
        assertEquals(30, heavy.gdefVariationDelta(0, 0));
        assertEquals(0, heavy.gdefVariationDelta(0, 99));
        assertTrue(heavy.paintColorGlyph(1, 1, Color.WHITE, painter));
        assertEquals(31, observed[0]);
        assertEquals(.75f, observed[1]);
        var table = Objects.requireNonNull(heavy.gpos());
        var adjustment = new GlyphPositionAdjustment();
        assertTrue(table.lookupSinglePos(table.subtableOffset(0, 0), 1, adjustment));
        assertEquals(30, adjustment.xAdvance());
        assertTrue(table.lookupMarkBasePos(table.subtableOffset(1, 0), 1, 2,
                (x, y, mx, my) -> assertEquals(130, x)));
    }

    /// Empty trailing glyph records.
    private static byte[] repeated(int end) {
        var a = new int[10];
        Arrays.fill(a,end);
        return ints(a);
    }

    /// Checks a transform.
    public void pushTransform(Affine m) { assertEquals(1,m.m02()); trace.append('T'); }
    /// Restores transform.
    public void popTransform() { trace.append('t'); }
    /// Begins a glyph.
    public void pushClipGlyph(int id) { trace.append(id); }
    /// Begins a clip box.
    public void pushClipRect(Rect r) { assertEquals(600,r.height()); trace.append('['); }
    /// Restores clip.
    public void popClip() { trace.append(']'); }
    /// Begins a composite.
    public void pushLayer(COLRCompositeMode mode) { trace.append(mode == COLRCompositeMode.MULTIPLY ? 'M' : '('); }
    /// Ends a composite.
    public void popLayer() { trace.append(')'); }
    /// Identifies foreground and palette fills.
    public void fillSolid(Color color) { trace.append(color.equals(Color.WHITE) ? 'W' : 'O'); }
    /// Checks linear color stops.
    public void fillLinearGradient(Point a, Point b, Point c, COLRExtend e, COLRColorLine l) {
        assertEquals(COLRExtend.REPEAT,e);
        assertEquals(2,l.stopCount());
        assertEquals(1,l.stopOffset(1));
        assertEquals(0.5f,l.stopColor(1).alpha());
        trace.append('L');
    }
    /// Checks radial geometry.
    public void fillRadialGradient(Point a, float r, Point b, float s, COLRExtend e, COLRColorLine l) {
        assertEquals(90,s);
        trace.append('R');
    }
    /// Checks angular units.
    public void fillSweepGradient(Point a, float start, float end, COLRExtend e, COLRColorLine l) {
        assertEquals(360,end);
        trace.append('S');
    }
}
