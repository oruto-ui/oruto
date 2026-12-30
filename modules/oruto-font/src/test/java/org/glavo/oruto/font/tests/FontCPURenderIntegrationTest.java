package org.glavo.oruto.font.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.*;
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
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// End-to-end TrueType, display list, sparse strips and PNG verification.
@NotNullByDefault
class FontCPURenderIntegrationTest {
    /// Test-only bridge keeps both production modules independent.
    @NotNullByDefault
    private static final class Resolver implements GlyphOutlineResolver, GlyphOutlineSink {
        /// Synthetic face.
        private final FontFace face = FontFace.parse(new TestFontBuilder().build());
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

    /// The second component is translated by 15 and 5 scaled units before rotation.
    private static GlyphRun run(GlyphOrientation orientation, float x, float y) {
        return GlyphRun.of(new FontResourceId(1), 50, orientation, new int[]{1, 2},
                new float[]{0, x}, new float[]{0, y}, new Rect(0, -25, 33, 55));
    }

    /// Checks every pixel against the four expected rectangles and the PNG round trip.
    @Test
    void rasterize() {
        var list = DisplayList.record(c -> {
            var brush = Brush.solid(Color.WHITE);
            c.drawGlyphRun(run(GlyphOrientation.HORIZONTAL_0, 8, 0), 4, 30, brush);
            c.drawGlyphRun(run(GlyphOrientation.ROTATED_90_CW, 0, 2), 8, 36, brush);
        });
        try (var image = PixelBuffer.allocateHeap(64, 64, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            var target = CPURenderTarget.of(image.segment(), 64, 64, image.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, new Resolver());
            new CPURenderer().renderDisplayList(list, Color.TRANSPARENT, 1, target, resources);
            int area = 0;
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    boolean covered = x >= 4 && x < 14 && y >= 10 && y < 30
                            || x >= 27 && x < 37 && y >= 5 && y < 25
                            || x >= 8 && x < 28 && y >= 36 && y < 46
                            || x >= 13 && x < 33 && y >= 53 && y < 63;
                    int alpha = image.segment().get(ValueLayout.JAVA_BYTE, image.rowOffset(y) + x * 4L + 3) & 255;
                    assertEquals(covered ? 255 : 0, alpha);
                    area += alpha;
                }
            }
            assertEquals(800 * 255, area);
            var codecs = ImageCodecRegistry.createDefault();
            var png = codecs.encodeToBytes(ImageFormat.PNG, image, EncodeOptions.defaults());
            try (var decoded = codecs.decode(MemorySegment.ofArray(png))) {
                assertEquals(-1L, image.segment().mismatch(decoded.segment()));
            }
        }
    }
}
