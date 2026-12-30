package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import com.sun.management.ThreadMXBean;
import java.lang.foreign.MemorySegment;
import java.lang.management.ManagementFactory;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Compares cacheable outlines with direct strip rendering and counts provider calls.
@NotNullByDefault
class GlyphMaskTest {
    /// Small, precisely positioned test shapes.
    @NotNullByDefault
    private static final class Outlines implements GlyphOutlineResolver, GlyphColorResolver {
        /// Current design generation.
        @Nullable Object key = new Object();
        /// Number of frame-level provider queries.
        int keys, bounds;
        /// Number of outlines emitted.
        int calls;
        /// Native and automatic fitting callbacks.
        int nativeCalls, autoCalls;
        /// Whether native outlines are available for this run.
        boolean nativeAvailable;
        /// Whether this resolver can fit curves before flattening.
        boolean lightAvailable;
        /// Whether the light policy uses native masks.
        boolean nativeLight;
        /// Number of physical light requests.
        int lightCalls;
        /// Last requested device size.
        float ppem;
        /// Additional width after a font change.
        float extra;
        /// Optional unavailability on first use.
        boolean missing;

        /// The provider can replace a font under the same logical ID.
        @Override public @Nullable Object glyphCacheKey() {
            keys++;
            return key;
        }

        /// The synthetic font never supplies independent artwork.
        @Override public boolean mayDrawOutsideRun() {
            bounds++;
            return false;
        }

        /// Falls back to the outline for every glyph.
        @Override public @Nullable DisplayList resolve(FontResourceId font, int id, float size, Color foreground) {
            return null;
        }

        /// Enables unhinted raster outlines for selected tests.
        boolean rasterAvailable;
        /// Counts unhinted device outlines.
        int rasterCalls;

        /// Opts into the physical mask path.
        @Override public boolean supportsUnhintedRasterOutlines() { return rasterAvailable; }

        /// Records the physical size of each mask.
        @Override public boolean emitUnhintedRasterOutline(FontResourceId id, int glyph, float size,
                                                            VariationCoordinates coords, PathSink sink) {
            rasterCalls++;
            ppem = size;
            return emitOutline(id, glyph, size, sink);
        }

        /// Selects the native device path for compact outlines.
        @Override public boolean supportsNativeLightHinting(FontResourceId id) { return nativeLight; }

        /// Enables font-aware light hinting for selected tests.
        @Override public boolean supportsAutoLightHinting(FontResourceId id) { return lightAvailable; }

        /// Tracks the pre-fitted path separately from post-flattening hints.
        @Override public boolean emitAutoLightOutline(FontResourceId id, int glyph, float size,
                                                      VariationCoordinates coords, PathSink sink) {
            assertInstanceOf(org.glavo.oruto.scene.geometry.HintedGlyphPath.class, sink);
            lightCalls++;
            ppem = size;
            return emitOutline(id, glyph, size, sink);
        }

        /// Advertises native fitting on demand.
        @Override public boolean supportsNativeHinting(FontResourceId id, float size) {
            return nativeAvailable;
        }

        /// Distinguishes native coverage from the design outline.
        @Override public boolean emitHintedOutline(FontResourceId id, int glyph, float size,
                                                   VariationCoordinates coords, PathSink sink) {
            nativeCalls++;
            ppem = size;
            return emitOutline(id, glyph, size - 2, sink);
        }

        /// Counts vertical auto-hinting requests.
        @Override public void beginHinting(FontResourceId id, float size, float baseline, GlyphBlueZones zones) {
            autoCalls++;
            zones.beginHinting(baseline, 0, 0);
        }

        /// Gives each design a slightly different footprint.
        @Override public boolean emitOutline(FontResourceId font, int glyph, float size, PathSink sink) {
            calls++;
            if (missing) return false;
            float w = 2.5f + (glyph % 5) + extra;
            sink.moveTo(0, 0.25f);
            sink.lineTo(0, -size + 0.25f);
            sink.lineTo(w, -size + 0.25f);
            sink.lineTo(w, 0.25f);
            sink.closePath();
            return true;
        }
    }

    /// Repeats one glyph with integer translation and a second horizontal phase.
    private static GlyphRun run(VariationCoordinates variation) {
        return GlyphRun.of(FONT, 12, GlyphOrientation.HORIZONTAL_0, new int[]{1, 1, 1, 1},
                new float[]{0, 17, 24.5f, 49.5f}, new float[4], new Rect(0, -12, 54, 13), variation);
    }

    /// Renders into an opaque surface to enable per-channel coverage.
    private static byte[] draw(CPURenderer renderer, DisplayList list, GlyphOutlineResolver resolver) {
        byte[] data = new byte[96 * 96 * 4];
        renderer.renderDisplayList(list, Color.BLACK, 1, target(MemorySegment.ofArray(data), 96, 96),
                new SceneRenderResources(id -> null, resolver));
        return data;
    }

    /// No font callbacks are needed on text-free frames, even between uses of a cached font.
    @Test
    void fontQueries() {
        var renderer = new CPURenderer();
        var provider = new Outlines();
        var resources = new SceneRenderResources(id -> null, provider, provider);
        var output = target(MemorySegment.ofArray(new byte[96 * 96 * 4]), 96, 96);
        var list = DisplayList.record(c -> c.drawGlyphRun(run(VariationCoordinates.DEFAULT), 14, 20, WHITE));
        var page = DisplayList.record(c -> c.drawDisplayList(list));
        for (int i = 1; i <= 2; i++) {
            renderer.renderDisplayList(page, Color.BLACK, 1, output, resources);
            renderer.renderDisplayList(DisplayList.EMPTY, Color.BLACK, 1, output, resources);
            assertEquals(i, provider.keys);
            assertEquals(i, provider.bounds);
            assertEquals(2, provider.calls);
        }
    }

    /// Unhinted coverage preserves the fractional baseline in the cache and on a direct draw.
    @Test void unhintedMasks() {
        var renderer = new CPURenderer();
        renderer.configureText(SubpixelLayout.NONE, GlyphHintingMode.NONE);
        var provider = new Outlines();
        provider.rasterAvailable = true;
        var glyphs = run(VariationCoordinates.DEFAULT);
        var list = DisplayList.record(c -> c.drawGlyphRun(glyphs, 13.25f, 21.25f, WHITE));
        var cached = draw(renderer, list, provider);
        assertEquals(2, provider.rasterCalls);
        assertArrayEquals(cached, draw(renderer, list, provider));
        assertEquals(2, provider.rasterCalls);
        provider.key = null;
        assertArrayEquals(cached, draw(renderer, list, provider));
        assertEquals(6, provider.rasterCalls);
        var shifted = DisplayList.record(c -> c.drawGlyphRun(glyphs, 13.25f, 21, WHITE));
        assertFalse(java.util.Arrays.equals(cached, draw(renderer, shifted, provider)));
        assertEquals(0, provider.autoCalls + provider.nativeCalls);
    }

    /// Native light fitting shares the same cache and direct mask as smooth fitting.
    @Test void nativeLightMasks() {
        var renderer = new CPURenderer();
        var list = DisplayList.record(c -> c.drawGlyphRun(run(VariationCoordinates.DEFAULT), 13.25f, 21, WHITE));
        var provider = new Outlines();
        provider.nativeLight = provider.lightAvailable = true;
        renderer.configureText(SubpixelLayout.NONE, GlyphHintingMode.AUTO_VERTICAL);
        var cached = draw(renderer, list, provider);
        assertEquals(2, provider.nativeCalls);
        provider.key = null;
        assertArrayEquals(cached, draw(renderer, list, provider));
        assertEquals(6, provider.nativeCalls);
        assertEquals(0, provider.lightCalls + provider.autoCalls);
    }

    /// Native LCD coverage is resolved once for both cached and directly emitted glyphs.
    @Test void nativeSubpixels() {
        var renderer = new CPURenderer();
        var list = DisplayList.record(c -> c.drawGlyphRun(run(VariationCoordinates.DEFAULT), 13.25f, 21, WHITE));
        var provider = new Outlines();
        provider.nativeAvailable = true;
        renderer.configureText(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NATIVE);
        var cached = draw(renderer, list, provider);
        assertEquals(2, provider.nativeCalls);
        provider.key = null;
        assertArrayEquals(cached, draw(renderer, list, provider));
        renderer.configureText(SubpixelLayout.BGR_HORIZONTAL, GlyphHintingMode.NATIVE);
        assertFalse(java.util.Arrays.equals(cached, draw(renderer, list, provider)));
    }

    /// Switching policies never reuses the wrong mask and uncached baselines agree.
    @Test void nativeMasks() {
        var renderer = new CPURenderer();
        var provider = new Outlines();
        var run = run(VariationCoordinates.DEFAULT);
        var list = DisplayList.record(c -> c.drawGlyphRun(run, 13.25f, 20.625f, WHITE));
        var aligned = DisplayList.record(c -> c.drawGlyphRun(run, 13.25f, 21, WHITE));
        renderer.configureText(SubpixelLayout.NONE, GlyphHintingMode.NONE);
        draw(renderer, list, provider);
        renderer.configureText(SubpixelLayout.NONE, GlyphHintingMode.NATIVE);
        draw(renderer, list, provider);
        assertEquals(2, provider.autoCalls);
        assertEquals(0, provider.nativeCalls);
        provider.nativeAvailable = true;
        var fitted = draw(renderer, list, provider);
        assertEquals(2, provider.nativeCalls);
        assertEquals(2, provider.autoCalls);
        assertEquals(12, provider.ppem);
        assertArrayEquals(fitted, draw(renderer, aligned, provider));
        assertEquals(2, provider.nativeCalls);
        provider.key = null;
        assertArrayEquals(fitted, draw(renderer, list, provider));
        assertEquals(6, provider.nativeCalls);
        var scaled = DisplayList.record(c -> c.withTransform(Affine.scale(1.25f, 1.25f),
                v -> v.drawGlyphRun(run, 4, 21, WHITE)));
        draw(renderer, scaled, provider);
        assertEquals(15, provider.ppem);
        assertFalse(GlyphHintingMode.NATIVE.active(1.5f, 12));
        assertTrue(GlyphHintingMode.NATIVE.prefersNative(1, 32));
        assertFalse(GlyphHintingMode.NATIVE.prefersNative(1, 33));
    }

    /// Native fallback and explicit light fitting share device-space coverage.
    @Test void lightMasks() {
        var renderer = new CPURenderer();
        var provider = new Outlines();
        provider.lightAvailable = true;
        var run = run(VariationCoordinates.DEFAULT);
        var list = DisplayList.record(c -> c.drawGlyphRun(run, 13.25f, 20.625f, WHITE));
        renderer.configureText(SubpixelLayout.NONE, GlyphHintingMode.NATIVE);
        var pixels = draw(renderer, list, provider);
        assertEquals(2, provider.lightCalls);
        provider.key = null;
        renderer.configureText(SubpixelLayout.NONE, GlyphHintingMode.AUTO_VERTICAL);
        assertArrayEquals(pixels, draw(renderer, list, provider));
        assertEquals(6, provider.lightCalls);
        assertEquals(0, provider.autoCalls);
    }

    /// Sharing is independent of paint, order and tile boundaries.
    @Test
    void paintAndPhases() {
        var glyphs = run(VariationCoordinates.DEFAULT);
        var list = DisplayList.record(c -> {
            c.drawGlyphRun(glyphs, 13.25f, 20.5f, WHITE);
            c.withClip(RoundedRect.of(9, 30, 54, 24, 5), v -> v.drawGlyphRun(glyphs, 13.25f, 48.5f,
                    Gradient.linearOklab(12, 0, 71, 0, Color.WHITE, Color.BLACK)));
            c.withLayer(new LayerSpec(1, BlendMode.CLEAR, new Rect(0, 55, 96, 18), 0), v -> {});
            c.drawGlyphRun(glyphs, 13.25f, 68.5f, WHITE);
            c.drawGlyphRun(glyphs, 13.25f, 88.5f, WHITE);
        });
        var renderer = new CPURenderer();
        var provider = new Outlines();
        for (var layout : SubpixelLayout.values()) {
            for (var hinting : GlyphHintingMode.values()) {
                renderer.configureText(layout, hinting);
                byte[] expected = draw(renderer, list, new Outlines()::emitOutline);
                byte[] actual = draw(renderer, list, provider);
                assertArrayEquals(expected, actual);
                int calls = provider.calls;
                assertArrayEquals(expected, draw(renderer, list, provider));
                assertEquals(calls, provider.calls);
            }
        }
    }

    /// Long runs may revisit earlier tiles, overlap across groups and change direction.
    @Test
    void longPositionedRun() {
        int[] ids = new int[97];
        float[] x = new float[ids.length], y = new float[ids.length];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = 1 + i % 5;
            x[i] = ((i / 17 & 1) == 0 ? i % 17 : 16 - i % 17) * 5.25f;
            y[i] = i / 17 * 11;
        }
        var run = GlyphRun.of(FONT, 12, ids, x, y, new Rect(0, -12, 91, 68));
        var list = DisplayList.record(c -> {
            c.drawGlyphRun(run, 2, 18, Brush.solid(Color.srgb(1, 0.4f, 0.1f, 0.72f)));
            c.withClip(RoundedRect.of(6, 6, 71, 73, 11), v ->
                    v.drawGlyphRun(run, 2, 26, Gradient.linear(5, 7, 76, 91, Color.WHITE, Color.BLACK)));
        });
        var renderer = new CPURenderer();
        var provider = new Outlines();
        for (var layout : SubpixelLayout.values()) {
            renderer.configureText(layout, GlyphHintingMode.NONE);
            assertArrayEquals(draw(renderer, list, new Outlines()::emitOutline), draw(renderer, list, provider));
        }
    }

    /// A cache identity must not change the rounding of fractional device coordinates.
    @Test
    void fractionalCoverageRounding() {
        var text = GlyphRun.of(FONT, 12, new int[]{1}, new float[]{0}, new float[]{0}, new Rect(0, -12, 5, 13));
        var renderer = new CPURenderer();
        var provider = new Outlines();
        var cached = new SceneRenderResources(id -> null, provider);
        var direct = new SceneRenderResources(id -> null, new Outlines()::emitOutline);
        byte[] expected = new byte[192 * 192 * 4], actual = new byte[expected.length];
        var source = target(MemorySegment.ofArray(expected), 192, 192);
        var result = target(MemorySegment.ofArray(actual), 192, 192);
        for (var layout : SubpixelLayout.values()) {
            renderer.configureText(layout, GlyphHintingMode.NONE);
            for (int j = 0; j < 33; j++) {
                float phase = j / 33f;
                var list = DisplayList.record(c -> {
                    c.drawGlyphRun(text, 15 + phase, 23 + phase, WHITE);
                    c.drawGlyphRun(text, 96 + phase, 96 + phase, WHITE);
                    c.drawGlyphRun(text, 159 + phase, 170 + phase, WHITE);
                });
                renderer.renderDisplayList(list, Color.BLACK, 1, source, direct);
                renderer.renderDisplayList(list, Color.BLACK, 1, result, cached);
                assertArrayEquals(expected, actual);
            }
        }
    }

    /// Oversized bearings remain visible and the provider observes the physical baseline once.
    @Test
    void negativeBearings() {
        var text = GlyphRun.of(FONT, 12, new int[]{1}, new float[1], new float[1], new Rect(-114, -108, 8, 9));
        var list = DisplayList.record(c -> c.drawGlyphRun(text, 147.25f, 138.75f, WHITE));
        var renderer = new CPURenderer();
        renderer.configureText(SubpixelLayout.NONE, GlyphHintingMode.AUTO_VERTICAL);
        int[] calls = new int[2];
        /// The supplied outline exceeds the canonical glyph grid.
        @NotNullByDefault
        class OversizedGlyph implements GlyphOutlineResolver {
            /// Receives the device-space baseline.
            @Override public void beginHinting(FontResourceId id, float ppem, float baseline, GlyphBlueZones zones) {
                calls[0]++;
                assertEquals(138.75f, baseline);
                zones.beginHinting(baseline, 0, 0);
            }

            /// Produces a box far above and to the left of the pen.
            @Override public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
                calls[1]++;
                sink.moveTo(-113.25f, -107.75f);
                sink.lineTo(-107.25f, -107.75f);
                sink.lineTo(-107.25f, -99.75f);
                sink.lineTo(-113.25f, -99.75f);
                sink.closePath();
                return true;
            }
        }
        byte[] pixels = new byte[192 * 192 * 4];
        renderer.renderDisplayList(list, Color.TRANSPARENT, 1, target(MemorySegment.ofArray(pixels), 192, 192),
                new SceneRenderResources(id -> null, new OversizedGlyph()));
        assertArrayEquals(new int[]{1, 1}, calls);
        assertEquals(255, pixels[(31 * 192 + 34) * 4 + 3] & 255);
        assertEquals(0, pixels[(31 * 192 + 33) * 4 + 3] & 255);
        assertEquals(0, pixels[(39 * 192 + 34) * 4 + 3] & 255);
    }

    /// A full cache must preserve the same fractional coverage as a retained glyph.
    @Test
    void cachePressure() {
        int n = 8192;
        int[] ids = new int[n + 1];
        float[] x = new float[n + 1];
        for (int i = 0; i < n; i++) {
            ids[i] = i + 2;
            x[i] = -32;
        }
        ids[n] = 1;
        var crowded = GlyphRun.of(FONT, 12, ids, x, new float[n + 1], new Rect(-32, -12, 39, 13));
        var single = GlyphRun.of(FONT, 12, new int[]{1}, new float[1], new float[1], new Rect(0, -12, 4, 13));
        float px = 15 + 1 / 3f, py = 23 + 1 / 3f;
        var reference = DisplayList.record(c -> c.drawGlyphRun(single, px, py, WHITE));
        var full = DisplayList.record(c -> c.drawGlyphRun(crowded, px, py, WHITE));
        for (var layout : SubpixelLayout.values()) {
            var renderer = new CPURenderer();
            renderer.configureText(layout, GlyphHintingMode.NONE);
            var provider = new Outlines();
            assertArrayEquals(draw(renderer, reference, provider), draw(renderer, full, provider));
        }
    }

    /// A visible mask larger than one cache slot is rasterized just once per frame.
    @Test
    void oversizedMask() {
        var run = GlyphRun.of(FONT, 56, new int[]{1}, new float[1], new float[1], new Rect(0, -56, 76, 57));
        var list = DisplayList.record(c -> c.drawGlyphRun(run, 8, 64, WHITE));
        var provider = new Outlines();
        provider.extra = 72;
        var renderer = new CPURenderer();
        byte[] expected = draw(renderer, list, provider::emitOutline);
        provider.calls = 0;
        for (int i = 1; i <= 2; i++) {
            assertArrayEquals(expected, draw(renderer, list, provider));
            assertEquals(i, provider.calls);
        }
    }

    /// Missing outlines are retried and live fonts can invalidate cached results.
    @Test
    void lifetimeAndVariations() {
        var renderer = new CPURenderer();
        var provider = new Outlines();
        var list = DisplayList.record(c -> c.drawGlyphRun(run(VariationCoordinates.DEFAULT), 14, 20, WHITE));
        provider.missing = true;
        draw(renderer, list, provider);
        provider.missing = false;
        provider.calls = 0;
        var a = draw(renderer, list, provider);
        assertEquals(2, provider.calls);
        assertArrayEquals(a, draw(renderer, list, provider));
        assertEquals(2, provider.calls);
        var variant = DisplayList.record(c -> c.drawGlyphRun(
                run(VariationCoordinates.ofF2Dot14((short) 500)), 14, 20, WHITE));
        draw(renderer, variant, provider);
        assertEquals(4, provider.calls);
        provider.extra = 2;
        provider.key = new Object();
        var b = draw(renderer, list, provider);
        assertEquals(6, provider.calls);
        assertNotEquals(a[(18 * 96 + 18) * 4], b[(18 * 96 + 18) * 4]);
        renderer.trimScratchMemory();
        assertArrayEquals(b, draw(renderer, list, provider));
        assertEquals(8, provider.calls);
    }

    /// A colored glyph separates two monochrome batches even if the subsequent ink is unchanged.
    @Test
    void colorGlyphOrder() {
        var glyphs = GlyphRun.of(FONT, 12, new int[]{1, 2, 1}, new float[]{0, 0, 0}, new float[3],
                new Rect(0, -12, 8, 14));
        var list = DisplayList.record(c -> c.drawGlyphRun(glyphs, 10, 24, WHITE));
        var artwork = DisplayList.record(c -> c.fillRect(new Rect(0, -12, 8, 12),
                Brush.solid(Color.srgb(1, 0, 0))));
        var provider = new Outlines();
        var resources = new SceneRenderResources(id -> null, provider,
                (font, id, size, foreground) -> id == 2 ? artwork : null);
        byte[] data = new byte[96 * 96 * 4];
        new CPURenderer().renderDisplayList(list, Color.BLACK, 1, target(MemorySegment.ofArray(data), 96, 96), resources);
        assertEquals(1, provider.calls);
        assertEquals(255, data[(16 * 96 + 11) * 4 + 1] & 255);
        assertEquals(0, data[(16 * 96 + 15) * 4 + 1] & 255);
    }

    /// Warm cache lookups, instance storage and mask reads do not allocate per frame.
    @Test
    void warmedPage() {
        var glyphs = run(VariationCoordinates.DEFAULT);
        var page = DisplayList.record(c -> {
            for (int y = 16; y < 96; y += 16) c.drawGlyphRun(glyphs, 13.25f, y, WHITE);
        });
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        var provider = new Outlines();
        var resources = new SceneRenderResources(id -> null, provider);
        var renderer = new CPURenderer();
        var output = target(MemorySegment.ofArray(new byte[96 * 96 * 4]), 96, 96);
        for (int i = 0; i < 1200; i++) renderer.renderDisplayList(page, Color.BLACK, 1, output, resources);
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 30; i++) renderer.renderDisplayList(page, Color.BLACK, 1, output, resources);
        assertEquals(0L, bean.getCurrentThreadAllocatedBytes() - before);
        assertEquals(2, provider.calls);
    }

    /// A full cache must not overwrite masks already referenced by another command.
    @Test
    void pressureAndFallbacks() {
        int n = 2200;
        int[] ids = new int[n];
        float[] offsets = new float[n];
        for (int i = 0; i < n; i++) {
            ids[i] = i;
            offsets[i] = i == 0 ? 0 : 28;
        }
        var batch = GlyphRun.of(FONT, 12, ids, offsets, new float[n], new Rect(0, -12, 40, 13));
        var list = DisplayList.record(c -> {
            c.drawGlyphRun(batch, 10, 18, WHITE);
            c.drawGlyphRun(run(VariationCoordinates.DEFAULT), -1, 34, WHITE);
            c.withTransform(Affine.skew(0.1f, 0), v -> v.drawGlyphRun(run(VariationCoordinates.DEFAULT), 10, 60, WHITE));
        });
        var renderer = new CPURenderer();
        assertArrayEquals(draw(renderer, list, new Outlines()::emitOutline), draw(renderer, list, new Outlines()));
    }
}
