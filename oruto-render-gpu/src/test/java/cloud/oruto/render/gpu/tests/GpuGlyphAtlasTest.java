package cloud.oruto.render.gpu.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.base.resource.*;
import cloud.oruto.render.gpu.*;
import cloud.oruto.scene.*;
import cloud.oruto.scene.geometry.PathFlattener;
import cloud.oruto.scene.strips.*;
import cloud.oruto.scene.tree.*;
import cloud.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies phase separation and repeated monochrome draws.
@NotNullByDefault
class GpuGlyphAtlasTest {
    /// Warm glyphs reuse coverage across frames.
    @Test void phases() {
        int[] count = {0};
        var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        var scene = GpuBatchingTest.scene(DisplayList.record(c -> {
            for (int i = 0; i < 8; i++) c.drawGlyphRun(run, 10 + i * 13.25f, 20, Brush.solid(Color.BLACK));
        }));
        var resources = new GpuRenderResources(id -> null, (id, gid, size, sink) -> {
            count[0]++;
            sink.moveTo(0, 0);
            sink.lineTo(6, -10);
            sink.lineTo(10, 0);
            sink.closePath();
            return true;
        });
        try (var d = new RecordingGpuDevice(); var renderer = new GpuRenderer(d)) {
            var target = d.target(512, 512);
            for (int i = 0; i < 2; i++) {
                renderer.renderToTexture(scene, target, resources, null);
                assertEquals(GpuPipelineKind.GLYPH_QUAD, d.encoder.kinds[0]);
                assertEquals(4, count[0]);
            }
            renderer.hibernate();
            renderer.renderToTexture(scene, target, resources, null);
            assertEquals(8, count[0]);
        }
    }

    /// Nonuniform sampling or vector paint must preserve the original outline path.
    @Test void fallback() {
        var scene = GpuBatchingTest.scene(DisplayList.record(c -> {
            var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0},
                    new Rect(0, 0, 12, 12));
            c.drawGlyphRun(run, 10, 20, Gradient.linearOklab(0, 0, 30, 0, Color.WHITE, Color.BLACK));
            c.withTransform(Affine.rotate(0.1f), d -> d.drawGlyphRun(run, 40, 50, Brush.solid(Color.BLACK)));
            c.drawGlyphRun(GlyphRun.of(new FontResourceId(1), 136, new int[]{1}, new float[]{0}, new float[]{0},
                    new Rect(0, 0, 136, 136)), 200, 20, Brush.solid(Color.WHITE));
        }));
        try (var d = new RecordingGpuDevice(); var renderer = new GpuRenderer(d)) {
            renderer.renderToTexture(scene, d.target(512, 512), GpuBatchingTest.resources(), null);
            assertTrue(d.encoder.count > 0);
            for (int i = 0; i < d.encoder.count; i++) assertEquals(GpuPipelineKind.SPARSE_STRIP, d.encoder.kinds[i]);
        }
    }

    /// Rotated glyphs quantize the inline Y axis and reuse cached coverage.
    @Test void verticalPhases() {
        int[] count = {0};
        var run = GlyphRun.of(new FontResourceId(1), 12, GlyphOrientation.ROTATED_90_CW, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        var scene = GpuBatchingTest.scene(DisplayList.record(c -> {
            for (int i = 0; i < 8; i++) c.drawGlyphRun(run, 20, 10 + i * 13.25f, Brush.solid(Color.BLACK));
        }));
        var resources = new GpuRenderResources(id -> null, (id, gid, size, sink) -> {
            count[0]++;
            sink.moveTo(0, 0);
            sink.lineTo(6, -10);
            sink.lineTo(10, 0);
            sink.closePath();
            return true;
        });
        try (var d = new RecordingGpuDevice(); var renderer = new GpuRenderer(d)) {
            var target = d.target(512, 512);
            for (int i = 0; i < 2; i++) {
                renderer.renderToTexture(scene, target, resources, null);
                assertEquals(GpuPipelineKind.GLYPH_QUAD, d.encoder.kinds[0]);
                assertEquals(4, count[0]);
            }
            renderer.hibernate();
            renderer.renderToTexture(scene, target, resources, null);
            assertEquals(8, count[0]);
        }
    }

    /// Nonuniform sampling or vector paint must preserve the original outline path.

}
