package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.render.gpu.internal.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.strips.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Checks shader operands, coverage sharing and draw order.
@NotNullByDefault
class GPUBatchingTest {
    /// A single resource and glyph can have distinct outlines in adjacent runs.
    @Test
    void variableOutlines() {
        var seen = new java.util.ArrayList<VariationCoordinates>();
        var light = VariationCoordinates.ofF2Dot14((short) -8192);
        var bold = VariationCoordinates.ofF2Dot14((short) 16384);
        var resolver = new GlyphOutlineResolver() {
            @Override public boolean emitOutline(FontResourceId font, int glyph, float size, PathSink sink) {
                throw new AssertionError("Missing design coordinates");
            }

            @Override public boolean emitOutline(FontResourceId font, int glyph, float size,
                                                 VariationCoordinates variations, PathSink sink) {
                seen.add(variations);
                sink.moveTo(0, 0);
                sink.lineTo(size + variations.coordFloat(0), 0);
                sink.lineTo(0, size);
                sink.closePath();
                return true;
            }
        };
        var scene = scene(DisplayList.record(c -> {
            for (var design : java.util.List.of(light, bold)) {
                var run = GlyphRun.of(new FontResourceId(1), 12, GlyphOrientation.HORIZONTAL_0,
                        new int[]{1}, new float[]{0}, new float[]{0}, new Rect(0, 0, 14, 14), design);
                c.drawGlyphRun(run, design == light ? 10 : 30, 20, Brush.solid(Color.BLACK));
            }
        }));
        try (var device = new RecordingGPUDevice(); var renderer = new GPURenderer(device)) {
            renderer.renderToTexture(scene, device.target(512, 512), new GPURenderResources(id -> null, resolver), null);
            assertEquals(java.util.List.of(light, bold), seen);
        }
    }

    /// Wraps a fragment in a single retained node.
    static Scene scene(DisplayList list) {
        return Scene.of(7, new Size(512, 512), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
    }

    /// Builds a multi-stage scene with a transformed primitive, two vector paints, text and a masked image.
    static Scene complex() {
        var p = Path.builder();
        p.moveTo(10, 10);
        p.cubicTo(40, 0, 30, 80, 60, 60);
        p.lineTo(10, 60);
        p.closePath();
        Path path = p.build();
        var box = RoundedRect.of(24, 12, 48, 24, 5);
        var glyph = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0}, box.bounds());
        return scene(DisplayList.record(c -> {
            c.drawShadow(box, Shadow.outer(1, 2, 3, Color.BLACK));
            c.fillRoundedRect(box, Gradient.linearOklab(24, 12, 72, 36, Color.BLACK, Color.WHITE));
            c.strokeRoundedRect(box, 2, Brush.solid(Color.BLACK));
            c.withTransform(Affine.rotate(0.1f), d -> d.fillRoundedRect(box, Brush.solid(Color.WHITE)));
            c.fillPath(path, FillRule.EVEN_ODD, Gradient.radial(30, 30, 20, Color.WHITE, Color.BLACK));
            c.strokePath(path, Stroke.width(2).dashed(3, 4), Brush.solid(Color.BLACK));
            c.drawGlyphRun(glyph, 110, 20, Brush.solid(Color.WHITE));
            c.withClip(path, FillRule.NON_ZERO, d ->
                    d.withLayer(new LayerSpec(0.6f, BlendMode.SCREEN, box.bounds(), 4),
                            e -> e.drawImage(new ImageResourceId(5), box.bounds())));
        }));
    }

    /// Provides a stable raster and a nonempty glyph outline.
    static GPURenderResources resources() {
        var image = new SceneImageView(MemorySegment.ofArray(new byte[64]), 4, 4, 16,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        return new GPURenderResources(id -> image, (id, glyph, size, sink) -> {
            sink.moveTo(0, 0);
            sink.lineTo(size, 0);
            sink.lineTo(size, size);
            sink.closePath();
            return true;
        });
    }

    /// Disjoint shadows can move across earlier cards. The last solid tests linear premultiplication.
    @Test
    void disjointCards() {
        var ramp = Gradient.linearOklab(0, 0, 20, 0, Color.BLACK, Color.WHITE);
        var scene = scene(DisplayList.record(c -> {
            for (int j = 0; j < 100; j++) {
                var card = RoundedRect.of(4 + j % 10 * 48, 5 + j / 10 * 48, 20, 24, 3);
                c.drawShadow(card, Shadow.outer(0, 2, 3, Color.BLACK));
                c.fillRoundedRect(card, ramp);
            }
            c.fillRect(new Rect(1, 1, 2, 2), Brush.solid(Color.srgb(0.5f, 0, 1, 0.5f)));
        }));
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.renderToTexture(scene, d.target(512, 512), GPURenderResources.EMPTY, null);
            assertEquals(3, d.encoder.count);
            assertEquals(GPUPipelineKind.SDF_SHADOW, d.encoder.kinds[0]);
            assertEquals(GPUPipelineKind.SDF_BOX, d.encoder.kinds[1]);
            assertEquals(100, d.encoder.sizes[0]);
            assertEquals(100, d.encoder.sizes[1]);
            assertEquals(4, d.lane(100, 0));
            assertEquals(5, d.lane(100, 1));
            assertEquals(20, d.lane(100, 2));
            assertEquals(24, d.lane(100, 3));
            for (int i = 4; i < 8; i++) assertEquals(3, d.lane(100, i));
            assertEquals(0.5f / 256, d.lane(100, 13));
            assertEquals(GPUInstanceLayout.LINEAR, d.lane(100, 14));
            assertEquals(255, d.ramps.get(ValueLayout.JAVA_BYTE, 1020) & 255);
            assertEquals(Color.srgbToLinear(0.5f) / 2, d.lane(200, 8));
            assertEquals(0.5f, d.lane(200, 10));
            assertEquals(0.5f, d.lane(200, 11));
        }
    }

    /// Compares all coverage bytes and offsets with a direct invocation of the shared front end.
    @Test
    void equalCoverage() {
        Path path = Path.builder().addCircle(40, 40, 31).build();
        var lines = new LineBuffer();
        lines.reset(0, 0, 512, 512);
        PathFlattener.flatten(path, Affine.IDENTITY, 0.003f, true, lines);
        var strips = new StripRasterizer();
        strips.append(lines, FillRule.NON_ZERO);
        var expected = MemorySegment.ofArray(new byte[strips.alphaByteCount()]);
        strips.copyAlphasTo(expected, 0);
        var scene = scene(DisplayList.record(c -> c.fillPath(path, FillRule.NON_ZERO, Brush.solid(Color.BLACK))));
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.renderToTexture(scene, d.target(512, 512), GPURenderResources.EMPTY, null);
            assertEquals(1, d.encoder.count);
            assertEquals(GPUPipelineKind.SPARSE_STRIP, d.encoder.kinds[0]);
            assertEquals(GPUTextureFormat.R8_UNORM, d.encoder.images[0].format());
            assertEquals(strips.size(), d.encoder.sizes[0]);
            assertTrue(strips.size() > 0);
            assertEquals(-1, expected.mismatch(d.coverage.asSlice(0, expected.byteSize())));
            for (int i = 0; i < strips.size(); i++) {
                assertEquals(strips.alphaOffset(i), d.lane(i, 4));
                assertEquals(strips.alphaPitch(i), d.lane(i, 5));
            }
        }
    }

    /// Checks rotated boxes, curves, strokes, glyphs, masks and image sampling.
    @Test
    void mixedPrimitives() {
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.renderToTexture(complex(), d.target(512, 512), resources(), null);
            int draws = 0;
            boolean glyph = false, mask = false, image = false;
            for (int j = 0; j < d.encoder.count; j++) {
                if (d.encoder.kinds[j] == GPUPipelineKind.IMAGE_QUAD) image = true;
                if (d.encoder.kinds[j] == GPUPipelineKind.LAYER_COMPOSITE && d.encoder.masks[j] != null) mask = true;
                if (d.encoder.kinds[j] != GPUPipelineKind.SPARSE_STRIP
                        && d.encoder.kinds[j] != GPUPipelineKind.GLYPH_QUAD) continue;
                draws++;
                if (d.encoder.kinds[j] != GPUPipelineKind.GLYPH_QUAD) continue;
                for (int k = 0; k < d.encoder.sizes[j]; k++) {
                    if (d.lane(d.encoder.first[j] + k, 0) >= 108) glyph = true;
                }
            }
            assertTrue(draws >= 4 && glyph && mask && image);
        }
    }

    /// Overlapping shadows must not move underneath earlier opaque boxes.
    @Test
    void overlappingCards() {
        var card = RoundedRect.of(10, 10, 40, 30, 5);
        var scene = scene(DisplayList.record(c -> {
            for (int i = 0; i < 2; i++) {
                c.drawShadow(card, Shadow.outer(0, 1, 4, Color.BLACK));
                c.fillRoundedRect(card, Brush.solid(Color.WHITE));
            }
        }));
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.renderToTexture(scene, d.target(512, 512), GPURenderResources.EMPTY, null);
            assertEquals(4, d.encoder.count);
            assertEquals(GPUPipelineKind.SDF_BOX, d.encoder.kinds[1]);
            assertEquals(GPUPipelineKind.SDF_SHADOW, d.encoder.kinds[2]);
        }
    }

    /// Checks premultiplied midpoints for each supported ramp space.
    @Test
    void gradientRows() {
        var scene = scene(DisplayList.record(c -> {
            for (var space : GradientInterpolation.values()) {
                var gradient = Gradient.radial(new Point(10, 10), 5, java.util.List.of(
                        new ColorStop(0, Color.BLACK), new ColorStop(1, Color.WHITE)), GradientSpread.REFLECT, space);
                c.fillRect(new Rect(0, 0, 20, 20), gradient);
            }
        }));
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.renderToTexture(scene, d.target(512, 512), GPURenderResources.EMPTY, null);
            assertEquals(1, d.encoder.count);
            for (int i = 0; i < 3; i++) {
                assertEquals((i + 0.5f) / 256, d.lane(i, 13));
                assertEquals(GPUInstanceLayout.RADIAL | GPUInstanceLayout.REFLECT, d.lane(i, 14));
            }
            assertEquals(55, d.ramps.get(ValueLayout.JAVA_BYTE, 512) & 255);
            assertEquals(128, d.ramps.get(ValueLayout.JAVA_BYTE, 1536) & 255);
            assertEquals(32, d.ramps.get(ValueLayout.JAVA_BYTE, 2560) & 255);
        }
    }

    /// Large scroll offsets cancel before the first float conversion.
    @Test
    void subpixelScroll() {
        var list = DisplayList.record(c -> c.fillRect(new Rect(1, 0, 5, 5), Brush.solid(Color.WHITE)));
        var scroll = new ScrollNode(2, new Rect(7, 8, 40, 40), 20_000_000.5, 0,
                new DisplayListNode(1, new Point(20_000_000, 0), list));
        var scene = Scene.of(5, new Size(100, 100), 2, Color.BLACK, scroll);
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.renderToTexture(scene, d.target(200, 200), GPURenderResources.EMPTY, null);
            assertEquals(15, d.lane(0, 0));
            assertEquals(16, d.lane(0, 1));
            assertEquals(14, d.encoder.x);
            assertEquals(80, d.encoder.w);
        }
    }

    /// Clamps out-of-bounds image source rectangles to the resident atlas region and avoids
    /// double-blending translucent backdrop-blurred layers.
    @Test
    void clampsSourceRectAndInterpolatesBackdropBlur() {
        var scene = scene(DisplayList.record(c -> {
            c.drawImage(new ImageResourceId(1), new Rect(0, 0, 40, 40),
                    new Rect(-2, -2, 100, 100), ImageSampling.LINEAR, 1f);
            c.withLayer(new LayerSpec(0.5f, BlendMode.SRC_OVER, new Rect(0, 0, 32, 32), 4),
                    inner -> inner.fillRect(new Rect(0, 0, 32, 32), Brush.solid(Color.srgb(1, 0, 0, 0.5f))));
        }));
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.renderToTexture(scene, d.target(512, 512), resources(), null);
            int imgInst = d.encoder.first[0];
            // 4x4 image region must stay within its own normalized UV bounds [0, 4/pageW].
            float pageW = d.encoder.images[0].width();
            float pageH = d.encoder.images[0].height();
            assertEquals(0f, d.lane(imgInst, 4), 1e-5f);
            assertEquals(0f, d.lane(imgInst, 5), 1e-5f);
            assertEquals(4f / pageW, d.lane(imgInst, 6), 1e-5f);
            assertEquals(4f / pageH, d.lane(imgInst, 7), 1e-5f);
            boolean sawDstOut = false, sawPlus = false;
            for (int i = 0; i < d.encoder.count; i++) {
                if (d.encoder.blends[i] == GPUBlendState.DST_OUT) sawDstOut = true;
                if (d.encoder.blends[i] == GPUBlendState.PLUS) sawPlus = true;
            }
            assertTrue(sawDstOut && sawPlus, "Translucent backdrop blur must fade parent with DST_OUT then PLUS");
        }
    }
}
