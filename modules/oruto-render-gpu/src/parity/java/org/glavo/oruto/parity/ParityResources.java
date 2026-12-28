package org.glavo.oruto.parity;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.*;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.scene.GlyphBlueZones;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.render.cpu.GlyphOutlineResolver;
import org.glavo.oruto.render.gpu.GpuGlyphOutlineResolver;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import org.jetbrains.annotations.NotNullByDefault;

/// Deterministic texture and in-memory TrueType contours shared by both renderers.
@NotNullByDefault
final class ParityResources implements GlyphOutlineResolver, GpuGlyphOutlineResolver {
    /// A single F-shaped glyph encoded with signed 16-bit coordinate deltas.
    private static FontFace font() {
        var sfnt = ByteBuffer.allocate(320);
        sfnt.putInt(0x10000).putShort((short) 6).putShort((short) 64).putShort((short) 2).putShort((short) 32);
        String[] tags = {"glyf", "head", "hhea", "hmtx", "loca", "maxp"};
        int[] sizes = {64, 54, 36, 8, 6, 32};
        int offset = 108;
        for (int i = 0; i < tags.length; i++) {
            sfnt.putInt(TableTag.of(tags[i]).value()).putInt(0).putInt(offset).putInt(sizes[i]);
            offset += (sizes[i] + 3) & ~3;
        }
        for (int n : new int[] {1, 0, 0, 500, 700, 9, 8}) sfnt.putShort((short) n);
        // Fit the top and baseline, then interpolate untouched points. Repeat the on-curve flag.
        sfnt.put(new byte[]{0, (byte) 0xb1, 0, 1, 0x2f, 0x2f, 0x30, 0x31, 9, 9});
        for (int n : new int[] {0, 0, 500, 0, -350, 0, 250, 0, -250, 0,
                               0, 700, 0, -150, 0, -150, 0, -150, 0, -250}) sfnt.putShort((short) n);
        sfnt.putInt(172, 0x10000).putInt(184, 0x5f0f3cf5).putShort(190, (short) 1000);
        sfnt.putInt(212, 500 << 16 | 700);
        sfnt.putInt(228, 0x10000).putShort(232, (short) 800).putShort(234, (short) -200).putShort(262, (short) 2);
        sfnt.putInt(264, 600 << 16).putInt(268, 600 << 16).putShort(276, (short) 32);
        sfnt.putInt(280, 0x10000).putShort(284, (short) 2);
        return FontFace.parse(MemorySegment.ofArray(sfnt.array()));
    }

    /// Straight-alpha sRGB texels with contrasting borders around the crop.
    final MemorySegment pixels = MemorySegment.ofArray(new byte[] {
            -1, 0, 0, -1,  20, 40, -1, -1,  20, -1, 50, -128,  -1, 0, 0, -1,
            -1, 0, 0, -1,  -1, 50, 80, 0,  -1, -1, 50, -1,  -1, 0, 0, -1});
    /// Real font parser and contour decoder.
    private final FontFace face = font();
    /// Per-test outline scratch.
    private final GlyphOutlineScratch scratch = new GlyphOutlineScratch();

    /// Supplies identical outlines to both renderers.
    @Override public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
        return face.emitOutline(glyph, size, true, new Outline(sink), scratch);
    }

    /// Uses the only design in the synthetic font.
    @Override public boolean emitOutline(FontResourceId id, int glyph, float size,
                                         VariationCoordinates coords, PathSink sink) {
        return emitOutline(id, glyph, size, sink);
    }

    /// Enables the same device raster path on both backends.
    @Override public boolean supportsUnhintedRasterOutlines() { return true; }

    /// Supplies unhinted screen coordinates for the grayscale fixture.
    @Override public boolean emitUnhintedRasterOutline(FontResourceId id, int glyph, float ppem,
                                                       VariationCoordinates coords, PathSink sink) {
        return face.emitRasterOutline(glyph, ppem, OutlineHinting.NONE, new Outline(sink), scratch);
    }

    /// The synthetic TrueType font uses automatic light fitting.
    @Override public boolean supportsNativeLightHinting(FontResourceId id) { return false; }

    /// Reports support for pre-flattening light hinting.
    @Override public boolean supportsAutoLightHinting(FontResourceId id) {
        return true;
    }

    /// Emits a fitted outline at the requested physical size.
    @Override public boolean emitAutoLightOutline(FontResourceId id, int gid, float ppem,
                                                  VariationCoordinates coords, PathSink sink) {
        return face.emitOutline(gid, ppem, true, OutlineHinting.AUTO_LIGHT, new Outline(sink), scratch);
    }

    /// Confirms the synthetic glyph carries bytecode.
    @Override public boolean supportsNativeHinting(FontResourceId id, float ppem) {
        return face.hasTrueTypeInstructions();
    }

    /// Runs the same bytecode for both backends.
    @Override public boolean emitHintedOutline(FontResourceId id, int glyph, float ppem,
                                               VariationCoordinates coords, PathSink sink) {
        return face.emitOutline(glyph, ppem, true, OutlineHinting.SMOOTH, new Outline(sink), scratch);
    }

    /// No blue zones in the synthetic fixture.
    @Override public void beginHinting(FontResourceId id, float size, float baseline, GlyphBlueZones zones) {
        zones.beginHinting(baseline, 0, 0);
    }

    /// Forwards font-space commands into scene geometry.
    @NotNullByDefault
    private record Outline(PathSink sink) implements GlyphOutlineSink {
        /// Begins a contour.
        @Override
        public void moveTo(float x, float y) {
            sink.moveTo(x, y);
        }

        /// Draws a line.
        @Override
        public void lineTo(float x, float y) {
            sink.lineTo(x, y);
        }

        /// Draws a quadratic segment.
        @Override
        public void quadTo(float cx, float cy, float x, float y) {
            sink.quadTo(cx, cy, x, y);
        }

        /// Draws a cubic segment.
        @Override
        public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) {
            sink.cubicTo(x1, y1, x2, y2, x, y);
        }

        /// Closes the current contour.
        @Override
        public void closePath() {
            sink.closePath();
        }
    }
}
