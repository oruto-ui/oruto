package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.render.gpu.GPURenderResources;
import org.glavo.oruto.render.gpu.GPURenderer;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.resource.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import static org.glavo.oruto.scene.strips.GlyphOutlineStrategy.*;
import static org.junit.jupiter.api.Assertions.*;

/// Checks that cached masks and direct draws request the same outlines from both renderers.
@NotNullByDefault
final class GlyphOutlineStrategyTest {
    /// Active fitting wins over LCD, which in turn excludes unhinted device masks.
    @Test void thresholds() {
        var rgb = SubpixelLayout.RGB_HORIZONTAL;
        var gray = SubpixelLayout.NONE;
        assertEquals(AUTO, resolve(GlyphHintingMode.AUTO_VERTICAL, rgb, 1, 24));
        assertEquals(DESIGN, resolve(GlyphHintingMode.AUTO_VERTICAL, rgb, 1, 25));
        assertEquals(NATIVE, resolve(GlyphHintingMode.NATIVE, rgb, 1, 32));
        assertEquals(RASTER, resolve(GlyphHintingMode.NATIVE, gray, 1, 33));
        assertEquals(RASTER, resolve(GlyphHintingMode.NATIVE, gray, 1.5f, 12));
        assertEquals(RASTER, resolve(GlyphHintingMode.NONE, gray, 1, 128));
        assertEquals(DESIGN, resolve(GlyphHintingMode.NONE, gray, 1, 129));
        assertEquals(DESIGN, RASTER.forLayout(SubpixelLayout.BGR_HORIZONTAL));
    }

    /// Each test face advertises exactly one fitting capability or none.
    @NotNullByDefault
    private static final class Faces implements GlyphOutlineResolver {
        /// Outline and blue-zone requests in draw order.
        final List<String> calls = new ArrayList<>();
        /// Whether CPU mask reuse is enabled for this pass.
        boolean cached;

        /// Supplies a stable identity only for the cache pass.
        @Override public @Nullable Object glyphCacheKey() { return cached ? this : null; }
        /// All faces support unhinted physical outlines.
        @Override public boolean supportsUnhintedRasterOutlines() { return true; }
        /// Face one supports full native fitting.
        @Override public boolean supportsNativeHinting(FontResourceId font, float size) { return font.value() == 1; }
        /// Face two supports native light fitting.
        @Override public boolean supportsNativeLightHinting(FontResourceId font) { return font.value() == 2; }
        /// Face three supports automatic light fitting.
        @Override public boolean supportsAutoLightHinting(FontResourceId font) { return font.value() == 3; }

        /// Records post-flattening fitting independently of the design outline.
        @Override public void beginHinting(FontResourceId font, float size, float baseline, GlyphBlueZones zones) {
            calls.add("zones");
            GlyphOutlineResolver.super.beginHinting(font, size, baseline, zones);
        }

        /// Emits a small triangle through the selected path.
        private boolean draw(String source, PathSink sink) {
            calls.add(source);
            sink.moveTo(0, 0);
            sink.lineTo(5, -10);
            sink.lineTo(10, 0);
            sink.closePath();
            return true;
        }

        /// Records a design-space request.
        @Override public boolean emitOutline(FontResourceId font, int glyph, float size, PathSink sink) {
            return draw("design", sink);
        }

        /// Records a native request.
        @Override public boolean emitHintedOutline(FontResourceId font, int glyph, float size,
                                                   VariationCoordinates coords, PathSink sink) {
            return draw("native", sink);
        }

        /// Records an automatic light request.
        @Override public boolean emitAutoLightOutline(FontResourceId font, int glyph, float size,
                                                      VariationCoordinates coords, PathSink sink) {
            return draw("light", sink);
        }

        /// Records an unhinted physical request.
        @Override public boolean emitUnhintedRasterOutline(FontResourceId font, int glyph, float size,
                                                           VariationCoordinates coords, PathSink sink) {
            return draw("raster", sink);
        }
    }

    /// Verifies fallback priorities and the upper bound for unhinted raster geometry.
    @Test void backendParity() {
        var target = CPURenderTarget.of(MemorySegment.ofArray(new byte[256 * 256 * 4]), 256, 256, 1024,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        for (var brush : List.of(Brush.solid(Color.BLACK), Gradient.linearOklab(0, 0, 200, 0, Color.WHITE, Color.BLACK))) {
            var list = DisplayList.record(c -> {
                for (int face = 1; face <= 6; face++) {
                    int size = face == 6 ? 129 : face == 5 ? 33 : 12;
                    var run = GlyphRun.of(new FontResourceId(face), size, new int[]{1}, new float[1], new float[1],
                            new Rect(0, -size, size, size));
                    c.drawGlyphRun(run, 20 * face, 150, brush);
                }
            });
            for (var mode : GlyphHintingMode.values()) {
                var expected = switch (mode) {
                    case NATIVE -> List.of("native", "zones", "design", "light", "zones", "design", "raster", "design");
                    case AUTO_VERTICAL -> List.of("zones", "design", "native", "light", "zones", "design", "raster", "design");
                    case NONE -> List.of("raster", "raster", "raster", "raster", "raster", "design");
                };
                var faces = new Faces();
                faces.cached = brush instanceof SolidBrush;
                var cpu = new CPURenderer();
                cpu.configureText(SubpixelLayout.NONE, mode);
                cpu.renderDisplayList(list, Color.WHITE, 1, target, new SceneRenderResources(id -> null, faces));
                assertEquals(expected, faces.calls, "CPU " + mode);
                faces.calls.clear();
                try (var device = new RecordingGPUDevice(); var gpu = new GPURenderer(device)) {
                    gpu.configureText(SubpixelLayout.NONE, mode);
                    gpu.renderToTexture(GPUBatchingTest.scene(list), device.target(512, 512),
                            new GPURenderResources(id -> null, faces), null);
                    assertEquals(expected, faces.calls, "GPU " + mode);
                }
            }
        }
    }
}
