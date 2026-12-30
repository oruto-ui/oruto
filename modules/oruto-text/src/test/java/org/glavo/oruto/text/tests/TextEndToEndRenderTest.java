package org.glavo.oruto.text.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.GlyphOutlineScratch;
import org.glavo.oruto.font.GlyphOutlineSink;
import org.glavo.oruto.image.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies layout origins and outline transforms independently at every physical pixel.
@NotNullByDefault
final class TextEndToEndRenderTest {
    /// Test-only bridge keeps both production modules independent.
    @NotNullByDefault
    private static final class Resolver implements GlyphOutlineResolver, GlyphOutlineSink {
        /// Synthetic face.
        private final FontFace face;

        /// Keeps layout and outline extraction on the same in-memory face.
        Resolver(FontFace face) {
            this.face = face;
        }
        /// Reused per render thread.
        private final GlyphOutlineScratch scratch = new GlyphOutlineScratch();
        /// Destination valid only during an active callback.
        private @Nullable PathSink destination;

        /// Emits screen coordinates relative to the run baseline.
        @Override
        public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
            destination = sink;
            try {
                return face.emitOutline(glyph, size, true, this, scratch);
            } finally {
                destination = null;
            }
        }

        /// Starts a contour.
        @Override
        public void moveTo(float x, float y) {
            destination.moveTo(x, y);
        }

        /// Forwards a line.
        @Override
        public void lineTo(float x, float y) {
            destination.lineTo(x, y);
        }

        /// Forwards a quadratic.
        @Override
        public void quadTo(float cx, float cy, float x, float y) {
            destination.quadTo(cx, cy, x, y);
        }

        /// Forwards a cubic.
        @Override
        public void cubicTo(float a, float b, float c, float d, float x, float y) {
            destination.cubicTo(a, b, c, d, x, y);
        }

        /// Ends a contour.
        @Override
        public void closePath() {
            destination.closePath();
        }
    }

    /// Horizontal ligature and a second style share the card with two vertical columns.
    @Test
    void renderAndDecode() {
        var style = TestFontBuilder.style();
        var other = TextStyle.builder(style.fonts(), 20).styleTag(8).build();
        var paragraph = TextParagraph.builder().append("fi\n", style).append("A", other).build();
        var engine = new TextLayoutEngine();
        var rows = engine.layout(paragraph, new TextLayoutConstraints(32, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, 1, 8));
        var columns = engine.layout(TextParagraph.of("\u1820\u1821\u1822", style),
                new TextLayoutConstraints(24, WritingMode.VERTICAL_LR, TextDirection.LTR, TextAlign.START, 2, 8));
        assertEquals(160, rows.glyphRuns().getFirst().glyphId(0));
        assertEquals(GlyphOrientation.ROTATED_90_CW, columns.glyphRuns().getFirst().orientation());
        var display = DisplayList.record(canvas -> {
            var card = RoundedRect.of(4, 4, 88, 56, 4);
            canvas.drawShadow(card, Shadow.outer(0, 1, 4, Color.BLACK));
            canvas.fillRoundedRect(card, Brush.solid(Color.BLACK));
            canvas.drawGlyphRuns(rows.glyphRuns(), 10, 6, Brush.solid(Color.WHITE));
            canvas.drawGlyphRuns(columns.glyphRuns(), 44, 10, Brush.solid(Color.WHITE));
        });
        var resolver = new Resolver(style.fonts().entries().getFirst().face());
        try (var pixels = PixelBuffer.allocateHeap(96, 64, PixelFormat.RGBA8_UNORM,
                AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            var target = CPURenderTarget.of(pixels.segment(), 96, 64, pixels.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            new CPURenderer().renderDisplayList(display, Color.TRANSPARENT, 1, target,
                    new SceneRenderResources(ImageResourceResolver.EMPTY, resolver));
            var codecs = ImageCodecRegistry.createDefault();
            var png = codecs.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
            try (var decoded = codecs.decode(MemorySegment.ofArray(png))) {
                assertEquals(-1L, pixels.segment().mismatch(decoded.segment()));
                int area = 0;
                for (int y = 0; y < 64; y++) {
                    for (int x = 0; x < 96; x++) {
                        boolean ink = x >= 10 && x < 14 && (y >= 16 && y < 24 || y >= 40 && y < 48)
                                || x >= 50 && x < 58 && (y >= 10 && y < 14 || y >= 22 && y < 26)
                                || x >= 74 && x < 82 && y >= 10 && y < 14;
                        long p = decoded.rowOffset(y) + 4L * x;
                        int red = decoded.segment().get(ValueLayout.JAVA_BYTE, p) & 255;
                        assertEquals(ink ? 255 : 0, red);
                        if (ink) {
                            assertEquals(255, decoded.segment().get(ValueLayout.JAVA_BYTE, p + 3) & 255);
                            area++;
                        }
                    }
                }
                assertEquals(160, area);
                int shadow = decoded.segment().get(ValueLayout.JAVA_BYTE, decoded.rowOffset(61) + 195) & 255;
                assertTrue(shadow > 0 && shadow < 255);
            }
        }
    }
}
