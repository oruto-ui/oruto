package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.render.gpu.internal.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.strips.GlyphOutlineStrategy;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies phase separation and repeated monochrome draws.
@NotNullByDefault
class GPUGlyphAtlasTest {
    /// Both cached and direct paths use the physical outline exactly once.
    @Test void nativeKeysAndPaths() {
        var id = new FontResourceId(1);
        var keys = new java.util.HashSet<GlyphCacheKey>();
        for (var strategy : GlyphOutlineStrategy.values()) {
            var key = new GlyphCacheKey(id, 1, 12, 0, VariationCoordinates.DEFAULT, SubpixelLayout.NONE,
                    strategy, GlyphOrientation.HORIZONTAL_0);
            assertTrue(keys.add(key));
            assertEquals(strategy, key.strategy());
        }
        assertTrue(keys.contains(new GlyphCacheKey(id, 1, 12, 0, VariationCoordinates.DEFAULT, SubpixelLayout.NONE,
                GlyphOutlineStrategy.AUTO, GlyphOrientation.HORIZONTAL_0)));
        var run = GlyphRun.of(id, 12, new int[]{1}, new float[]{0}, new float[]{0}, new Rect(0, -12, 12, 12));
        var scene = GPUBatchingTest.scene(DisplayList.record(c -> {
            c.drawGlyphRun(run, 10.25f, 20.625f, Brush.solid(Color.BLACK));
            c.drawGlyphRun(run, 30.25f, 20.75f, Brush.solid(Color.BLACK));
            c.drawGlyphRun(run, 50.25f, 20.75f, Gradient.linearOklab(0, 0, 100, 0, Color.WHITE, Color.BLACK));
        }));
        int[] calls = {0};
        var resolver = new GlyphOutlineResolver() {
            /// The light policy can use the same native outlines.
            @Override public boolean supportsNativeLightHinting(FontResourceId font) { return true; }

            /// All sizes of this face support native fitting.
            @Override public boolean supportsNativeHinting(FontResourceId font, float size) { return true; }

            /// The design path must be bypassed.
            @Override public boolean emitOutline(FontResourceId font, int glyph, float size, PathSink sink) {
                return fail();
            }

            /// Native fitting and auto-hinting are mutually exclusive.
            @Override public void beginHinting(FontResourceId font, float size, float baseline, GlyphBlueZones zones) {
                fail();
            }

            /// Emits a triangle in device space.
            @Override public boolean emitHintedOutline(FontResourceId font, int glyph, float size,
                                                       VariationCoordinates coords, PathSink sink) {
                assertEquals(12, size);
                calls[0]++;
                sink.moveTo(0, 0);
                sink.lineTo(6, -10);
                sink.lineTo(10, 0);
                sink.closePath();
                return true;
            }
        };
        for (var mode : new GlyphHintingMode[]{GlyphHintingMode.NATIVE, GlyphHintingMode.AUTO_VERTICAL}) {
            calls[0] = 0;
            try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
                renderer.configureText(SubpixelLayout.NONE, mode);
                renderer.renderToTexture(scene, d.target(512, 512), new GPURenderResources(key -> null, resolver), null);
                assertEquals(2, calls[0]);
            }
        }
    }

    /// An unhinted atlas miss and a direct gradient draw both use device coordinates.
    @Test void unhintedRasterOutlines() {
        var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[1], new float[1],
                new Rect(0, -12, 12, 12));
        var scene = GPUBatchingTest.scene(DisplayList.record(c -> {
            c.drawGlyphRun(run, 10.25f, 20, Brush.solid(Color.BLACK));
            c.drawGlyphRun(run, 30.25f, 20, Brush.solid(Color.BLACK));
            c.drawGlyphRun(run, 50.25f, 20, Gradient.linearOklab(0, 0, 100, 0, Color.WHITE, Color.BLACK));
        }));
        int[] calls = {0};
        var resolver = new GlyphOutlineResolver() {
            /// Opts into device-space coverage.
            @Override public boolean supportsUnhintedRasterOutlines() { return true; }

            /// No design-space path is needed for these upright glyphs.
            @Override public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
                return fail();
            }

            /// Emits a device-space triangle.
            @Override public boolean emitUnhintedRasterOutline(FontResourceId id, int glyph, float size,
                                                               VariationCoordinates coords, PathSink sink) {
                calls[0]++;
                assertEquals(12, size);
                sink.moveTo(0, 0);
                sink.lineTo(6, -10);
                sink.lineTo(10, 0);
                sink.closePath();
                return true;
            }
        };
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.configureText(SubpixelLayout.NONE, GlyphHintingMode.NONE);
            renderer.renderToTexture(scene, d.target(512, 512), new GPURenderResources(key -> null, resolver), null);
            assertEquals(2, calls[0]);
        }
    }

    /// Warm glyphs reuse coverage across frames.
    @Test void phases() {
        int[] count = {0};
        var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        var scene = GPUBatchingTest.scene(DisplayList.record(c -> {
            for (int i = 0; i < 8; i++) c.drawGlyphRun(run, 10 + i * 13.25f, 20, Brush.solid(Color.BLACK));
        }));
        var resources = new GPURenderResources(id -> null, (id, gid, size, sink) -> {
            count[0]++;
            sink.moveTo(0, 0);
            sink.lineTo(6, -10);
            sink.lineTo(10, 0);
            sink.closePath();
            return true;
        });
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            var target = d.target(512, 512);
            for (int i = 0; i < 2; i++) {
                renderer.renderToTexture(scene, target, resources, null);
                assertEquals(GPUPipelineKind.GLYPH_QUAD, d.encoder.kinds[0]);
                assertEquals(4, count[0]);
            }
            renderer.hibernate();
            renderer.renderToTexture(scene, target, resources, null);
            assertEquals(8, count[0]);
        }
    }

    /// Nonuniform sampling or vector paint must preserve the original outline path.
    @Test void fallback() {
        var scene = GPUBatchingTest.scene(DisplayList.record(c -> {
            var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0},
                    new Rect(0, 0, 12, 12));
            c.drawGlyphRun(run, 10, 20, Gradient.linearOklab(0, 0, 30, 0, Color.WHITE, Color.BLACK));
            c.withTransform(Affine.rotate(0.1f), d -> d.drawGlyphRun(run, 40, 50, Brush.solid(Color.BLACK)));
            c.drawGlyphRun(GlyphRun.of(new FontResourceId(1), 136, new int[]{1}, new float[]{0}, new float[]{0},
                    new Rect(0, 0, 136, 136)), 200, 20, Brush.solid(Color.WHITE));
        }));
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            renderer.renderToTexture(scene, d.target(512, 512), GPUBatchingTest.resources(), null);
            assertTrue(d.encoder.count > 0);
            for (int i = 0; i < d.encoder.count; i++) assertEquals(GPUPipelineKind.SPARSE_STRIP, d.encoder.kinds[i]);
        }
    }

    /// Rotated glyphs quantize the inline Y axis and reuse cached coverage.
    @Test void verticalPhases() {
        int[] count = {0};
        var run = GlyphRun.of(new FontResourceId(1), 12, GlyphOrientation.ROTATED_90_CW, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        var scene = GPUBatchingTest.scene(DisplayList.record(c -> {
            for (int i = 0; i < 8; i++) c.drawGlyphRun(run, 20, 10 + i * 13.25f, Brush.solid(Color.BLACK));
        }));
        var resources = new GPURenderResources(id -> null, (id, gid, size, sink) -> {
            count[0]++;
            sink.moveTo(0, 0);
            sink.lineTo(6, -10);
            sink.lineTo(10, 0);
            sink.closePath();
            return true;
        });
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            var target = d.target(512, 512);
            for (int i = 0; i < 2; i++) {
                renderer.renderToTexture(scene, target, resources, null);
                assertEquals(GPUPipelineKind.GLYPH_QUAD, d.encoder.kinds[0]);
                assertEquals(4, count[0]);
            }
            renderer.hibernate();
            renderer.renderToTexture(scene, target, resources, null);
            assertEquals(8, count[0]);
        }
    }
}
