package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.font.tests.VariableFontAxisAndMetricsTest.variable;

/// Packed tuple runs, circular interpolation and phantom point metrics.
@NotNullByDefault
class TrueTypeGvarAndIupTest {
    /// Long offsets with one shared peak. Glyph two translates glyph one.
    static FontFace face(byte[] simple) {
        return face(variable(), simple);
    }

    /// Attaches glyph deltas to a fixture with custom metrics.
    private static FontFace face(TestFontBuilder builder, byte[] simple) {
        var composite=cat(words(1,8,7,0x2000),bytes(1,0,0,0,30,0,10));
        int[] offsets=new int[13];
        offsets[2]=simple.length;
        java.util.Arrays.fill(offsets,3,13,simple.length+composite.length);
        // The general GSUB fixture substitutes glyph four for our variable glyph one.
        builder.tables.remove("GSUB");
        return FontFace.parse(builder.put(GVAR,cat(words(1,0,1,1),ints(72),words(12,1),ints(74),
                ints(offsets),words(16384),simple,composite)).build());
    }

    /// Indices 1 and 3 bound both sides of the contour. Index 5 is the right phantom.
    static FontFace iup() {
        return face(cat(words(0x8001,8,5,0),bytes(3,2,1,2,2,2,100,0,50,0x82)));
    }

    /// Unseen points 0 and 2 get the delta of the matching X endpoint.
    @Test void wrapAndComposite() {
        var font=iup().withVariations(VariationSetting.weight(800));
        assertEquals(650,font.horizontalAdvance(1));
        var sink=new OutlineProbe();
        font.emitOutline(1,1000,false,sink);
        assertArrayEquals(new float[]{0,0,300,0,300,400,0,400},java.util.Arrays.copyOf(sink.coords,8));
        sink.reset();
        font.emitOutline(2,1000,false,sink);
        assertArrayEquals(new float[]{330,110,630,110,630,510,330,510},java.util.Arrays.copyOf(sink.coords,8));
    }

    /// The automatic hinter rounds component offsets independently of their varied child vertices.
    @Test void lightCompositeGrid() {
        var font = iup().withVariations(VariationSetting.weight(605));
        var sink = new OutlineProbe();
        font.emitOutline(2, 1000, false, OutlineHinting.AUTO_LIGHT, sink);
        // The fixture's composite has xMin = -400 and a left bearing of -7.
        assertEquals(708, sink.coords[0]);
        assertEquals(959, sink.coords[2]);
        sink.reset();
        font.emitOutline(2, 1000, false, OutlineHinting.NONE, sink);
        assertEquals(566.625, sink.coords[2], 0.01);
    }

    /// MD reads 200.495 as 200 design units while the scaled endpoint retains its fraction.
    @Test void independentPointRounding() {
        byte[] code = bytes(0x01, 0xb2, 0, 1, 0, 0x4a, 0x00, 0x48);
        byte[] glyph = cat(words(1, 0, 0, 200, 400, 3, code.length), code,
                java.util.Arrays.copyOfRange(rectangle(), 14, rectangle().length));
        var builder = variable().glyphs(false, bytes(), glyph, composite(3, 1, 0, 0),
                        bytes(), bytes(), bytes(), bytes(), bytes(), bytes(), bytes(), bytes(), bytes())
                .put(MAXP, cat(ints(65536), words(12, 4, 1, 8, 2, 2, 8, 16, 16, 8, 256, 256, 2, 2)));
        var font = face(builder, cat(words(0x8001, 8, 4, 0), bytes(2, 1, 0, 1, 1, 0, 1, 0x81)))
                .withVariations(VariationSetting.weight(598));
        var outline = TrueTypeHintingVmTest.probe(font, 1, 20, OutlineHinting.SMOOTH);
        assertEquals(256, outline.y * 64);
        assertEquals(257, (outline.right - outline.x) * 64);
    }

    /// A composite can inherit its component's varied phantom-point advance without HVAR.
    @Test void inheritedPhantomAdvance() {
        var builder = variable();
        builder.glyphs(false, bytes(), rectangle(), composite(0x203, 1, 0, 0),
                bytes(), bytes(), bytes(), bytes(), bytes(), bytes(), bytes(), bytes(), bytes());
        var font = face(builder, cat(words(0x8001,8,5,0),bytes(3,2,1,2,2,2,100,0,50,0x82)));
        assertEquals(650, font.withVariations(VariationSetting.weight(800)).horizontalAdvance(2));
    }

    /// A missing vmtx centers the varied glyph including component translation.
    @Test void variedVerticalOrigin() {
        var builder = variable();
        builder.tables.remove("vmtx");
        builder.tables.remove("vhea");
        var font = face(builder, cat(words(1,14,7,0xe000,8192,4096,12288),bytes(1,0,1,0,30,0,50)));
        assertEquals(700, font.verticalOriginY(1));
        assertEquals(750, font.withVariations(VariationSetting.weight(600)).verticalOriginY(1));
        assertEquals(810, font.withVariations(VariationSetting.weight(800)).verticalOriginY(2));
    }

    /// A single touched point translates its contour only within the intermediate region.
    @Test void intermediate() {
        var f=face(cat(words(1,14,7,0xe000,8192,4096,12288),bytes(1,0,1,0,30,0,50)));
        for (int w : new int[]{500,550,600,700,800}) {
            var sink=new OutlineProbe();
            f.withVariations(VariationSetting.weight(w)).emitOutline(1,1000,false,sink);
            float k=w==600 ? 1 : w==550 ? .5f : 0;
            assertEquals(30*k,sink.coords[0]);
            assertEquals(400+50*k,sink.coords[7]);
        }
    }

    /// Halfword offsets and sparse deltas interpolate across index zero and clamp beyond the endpoints.
    @Test void circularInterpolation() {
        var shape = cat(words(1,0,0,250,400,4,0), bytes(1,1,1,1,1),
                words(100,-100,50,150,50,0,0,200,100,100));
        var gvar = cat(words(1,0,1,0), ints(0), words(3,0), ints(28), words(0,0,9,9),
                words(1,10,8,0xa000,16384), bytes(2,1,1,2,1,0,100,0x81));
        var face = FontFace.parse(variable().glyphs(false,bytes(),shape,rectangle()).put(GVAR,gvar).build());
        var sink = new OutlineProbe();
        face.withVariations(VariationSetting.weight(800)).emitOutline(1,1000,false,sink);
        assertArrayEquals(new float[]{150,0,0,0,75,200,300,300,350,400}, java.util.Arrays.copyOf(sink.coords,10));
    }

    /// All points, signed word deltas and malformed run length.
    @Test void packed() {
        var font=face(cat(words(1,8,21,0),bytes(0x47),words(10,20,30,40,50,60,70,80),bytes(0x85,1,70,80)))
                .withVariations(VariationSetting.weight(800));
        assertEquals(610,font.horizontalAdvance(1));
        assertEquals(990,font.verticalAdvance(1));
        assertThrows(CorruptFontException.class,() -> face(cat(words(1,8,1,0),bytes(0x48)))
                .withVariations(VariationSetting.weight(800)).emitOutline(1,12,true,new OutlineProbe()));
    }

    /// Equal bounding coordinates with disagreeing deltas interpolate to zero.
    @Test void equalBoundsWithDifferentDeltasZeroOut() {
        var shape = cat(words(1,100,0,100,100,2,0), bytes(1,1,1),
                words(100,0,0,0,50,50));
        var gvar = cat(words(1,0,1,0), ints(0), words(3,0), ints(28), words(0,0,9,9),
                words(1,10,8,0xa000,16384), bytes(2,1,0,2,1,10,40,0x81));
        var face = FontFace.parse(variable().glyphs(false,bytes(),shape,rectangle()).put(GVAR,gvar).build());
        var sink = new OutlineProbe();
        face.withVariations(VariationSetting.weight(800)).emitOutline(1,1000,false,sink);
        assertEquals(100f, sink.coords[2]);
    }
}
