package org.glavo.oruto.particles.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.particles.ParticleAtlas;
import org.glavo.oruto.particles.ParticleLayer;
import org.glavo.oruto.particles.ParticlePresets;
import org.glavo.oruto.particles.ParticleSystemController;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.sync.SceneDeltaEngine;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Lifecycle, Zero Idle Cost, accessibility suppression, off-screen pausing, and CPU render tests.
@NotNullByDefault
class ParticleLayerLifecycleAndRenderTest {
    /// Creates a blank RGBA8 straight-alpha CPU render target backed by a heap byte array.
    private static CPURenderTarget target(byte[] pixels, int width, int height) {
        return CPURenderTarget.of(
                MemorySegment.ofArray(pixels), width, height, width * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
    }

    /// Idle layers must have zero active tickers, wake on burst, and return to zero when particles expire.
    @Test
    void zeroIdleCostBeforeAndAfterBurst() {
        var controller = new ParticleSystemController(128).seed(1L);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320, 240), 1f, Color.BLACK);
            ui.mount(ParticleLayer.of(controller));
            ui.commitFrame(0L);
            assertEquals(0, ui.activeTickers());

            controller.burst(64, 100f, 100f, p -> p
                    .velocity(p.range(-40f, 40f), p.range(-40f, 40f))
                    .size(8f)
                    .lifetime(0.2f)
                    .color(Color.srgb(1f, 0.2f, 0.2f)));
            assertEquals(1, ui.activeTickers());
            assertTrue(ui.hasPendingWork());

            // Advance from t=0 to t=0.35s in 25ms increments (starting at t=0ms exercises zero-origin clocks).
            long stepNanos = 25_000_000L;
            for (int i = 0; i <= 16; i++) {
                ui.commitFrame(i * stepNanos);
            }
            assertEquals(0, controller.activeCount());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Reduced motion and e-paper display medium both suppress bursts and keep activeTickers at zero.
    @Test
    void reducedMotionAndEPaperSuppressParticles() {
        var reducedController = new ParticleSystemController(64);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.BLACK);
            ui.mount(EnvironmentScope.with(Environment.REDUCED_MOTION, true,
                    ParticleLayer.of(reducedController)));
            ui.commitFrame(1_000_000L);
            reducedController.burst(32, 100f, 100f, p -> p.size(10f).lifetime(1f).color(Color.WHITE));
            assertEquals(0, reducedController.activeCount());
            assertEquals(0, ui.activeTickers());
        }

        var ePaperController = new ParticleSystemController(64);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.WHITE);
            ui.mount(EnvironmentScope.with(Environment.DISPLAY_MEDIUM, DisplayMedium.E_PAPER,
                    ParticleLayer.of(ePaperController)));
            ui.commitFrame(1_000_000L);
            ePaperController.burst(32, 100f, 100f, p -> p.size(10f).lifetime(1f).color(Color.BLACK));
            assertEquals(0, ePaperController.activeCount());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Continuous emitters pause when scrolled completely outside an enclosing ScrollView and resume on return.
    @Test
    void offscreenScrollPausesAndResumesTicker() {
        var controller = new ParticleSystemController(64);
        controller.addEmitter(ParticlePresets.snowEmitter(10f));
        var scrollController = new ScrollController(0.0);
        var visible = new AtomicBoolean(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.BLACK);
            var content = Flex.block(
                    Box.create().size(200f, 500f),
                    ParticleLayer.wrap(controller, Box.create().size(200f, 180f))
                            .use(WidgetDirectives.observeViewport(viewport -> visible.set(viewport.isVisible()))));
            ui.mount(ScrollView.vertical(content).verticalController(scrollController));
            ui.commitFrame(1_000_000L);
            // Allow post-commit effective-viewport notification to run.
            ui.commitFrame(2_000_000L);
            assertFalse(visible.get());
            assertEquals(0, ui.activeTickers(), "Off-screen emitter must pause ticker");

            scrollController.jumpTo(520.0);
            ui.commitFrame(16_000_000L);
            ui.commitFrame(32_000_000L);
            assertTrue(visible.get());
            assertEquals(1, ui.activeTickers(), "Visible emitter must resume ticker");

            scrollController.jumpTo(0.0);
            ui.commitFrame(48_000_000L);
            ui.commitFrame(64_000_000L);
            assertFalse(visible.get());
            assertEquals(0, ui.activeTickers(), "Scrolling back off-screen must pause ticker again");
        }
    }

    /// Verifies CPU rasterization parity for both untextured geometric primitives and procedural additive sprites.
    @Test
    void cpuRendererRendersGeometricAndAdditiveSpriteAtlas() {
        // Untextured red square particle at (100, 100).
        var geomController = new ParticleSystemController(16);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.BLACK);
            ui.mount(ParticleLayer.of(geomController)
                    .atlas(new ParticleAtlas.Geometric(ParticleAtlas.Shape.RECT))
                    .blendMode(BlendMode.SRC_OVER));
            geomController.burst(1, 100f, 100f, p -> p
                    .size(24f)
                    .lifetime(2f)
                    .color(Color.srgb(1f, 0f, 0f)));
            ui.commitFrame(1_000_000L);
            var scene = Objects.requireNonNull(ui.lastScene());
            byte[] pixels = new byte[200 * 200 * 4];
            new CPURenderer().render(scene, target(pixels, 200, 200), SceneRenderResources.EMPTY);
            int center = ((100 * 200) + 100) * 4;
            assertTrue((pixels[center] & 0xFF) > 200, "Expected red channel at particle center");
            assertTrue((pixels[center + 1] & 0xFF) < 20, "Expected low green channel at particle center");
            assertTrue((pixels[center + 2] & 0xFF) < 20, "Expected low blue channel at particle center");
            // Distant pixel stays untouched black.
            int corner = ((10 * 200) + 10) * 4;
            assertEquals(0, pixels[corner] & 0xFF);
        }

        // Procedural 2x2 sprite atlas rendered with BlendMode.PLUS.
        ImageResourceId atlasId = new ImageResourceId(42_001L);
        SceneImageView atlasView = ParticleAtlas.ProceduralSprites.createDefaultAtlas();
        ImageResourceResolver resolver = id -> id.equals(atlasId) ? atlasView : null;
        var resources = new SceneRenderResources(resolver, GlyphOutlineResolver.EMPTY);

        var spriteController = new ParticleSystemController(16);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.BLACK);
            ui.mount(ParticleLayer.of(spriteController)
                    .atlas(ParticleAtlas.ProceduralSprites.defaultAtlasSpec(atlasId))
                    .blendMode(BlendMode.PLUS));
            spriteController.burst(3, 100f, 100f, p -> p
                    .size(40f)
                    .lifetime(2f)
                    .color(Color.srgb(0.45f, 0.35f, 0.1f))
                    .spriteIndex(ParticleAtlas.ProceduralSprites.SLOT_GLOW));
            ui.commitFrame(1_000_000L);
            var scene = Objects.requireNonNull(ui.lastScene());
            byte[] pixels = new byte[200 * 200 * 4];
            new CPURenderer().render(scene, target(pixels, 200, 200), resources);
            int center = ((100 * 200) + 100) * 4;
            int r = pixels[center] & 0xFF;
            int g = pixels[center + 1] & 0xFF;
            assertTrue(r > 180, "Additive blending of 3 overlapping warm glows should brighten red: " + r);
            assertTrue(g > 140, "Additive blending of 3 overlapping warm glows should brighten green: " + g);
            // Far corner remains black.
            assertEquals(0, pixels[0] & 0xFF);
        }
    }

    /// Bursting in the top-left corner keeps both controller bounds and painted pixels localized.
    @Test
    void burstProducesLocalizedBoundsAndSceneDamage() {
        var controller = new ParticleSystemController(64);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800, 600), 1f, Color.BLACK);
            ui.mount(ParticleLayer.of(controller));
            ui.commitFrame(1_000_000L);
            var baseline = Objects.requireNonNull(ui.lastScene());

            controller.burst(16, 40f, 40f, p -> p
                    .offset(p.range(-6f, 6f), p.range(-6f, 6f))
                    .size(8f)
                    .lifetime(1f)
                    .color(Color.srgb(0.2f, 0.9f, 0.4f)));
            ui.commitFrame(16_000_000L);
            var afterBurst = Objects.requireNonNull(ui.lastScene());

            Rect active = controller.activeBounds();
            assertFalse(active.isEmpty());
            assertTrue(active.maxX() < 100f && active.maxY() < 100f,
                    "Expected particles localized near (40, 40), got " + active);
            float areaRatio = (active.width() * active.height()) / (800f * 600f);
            assertTrue(areaRatio < 0.01f, "Expected tight localized bounds (<1%), got " + areaRatio);

            var delta = SceneDeltaEngine.diff(1L, baseline, afterBurst, java.util.List.of());
            assertNotNull(delta);
            assertTrue(!delta.operations().isEmpty() || delta.fullSnapshot() != null);

            byte[] pixels = new byte[800 * 600 * 4];
            new CPURenderer().render(afterBurst, target(pixels, 800, 600), SceneRenderResources.EMPTY);
            int farPixel = ((500 * 800) + 700) * 4;
            assertEquals(0, pixels[farPixel] & 0xFF);
            assertEquals(0, pixels[farPixel + 1] & 0xFF);
            assertEquals(0, pixels[farPixel + 2] & 0xFF);
        }
    }
}
