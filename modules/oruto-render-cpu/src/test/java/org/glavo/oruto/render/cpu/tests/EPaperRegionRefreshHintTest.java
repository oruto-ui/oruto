package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRefreshHint;
import org.glavo.oruto.spi.surface.SoftwareRegion;
import org.glavo.oruto.spi.surface.SoftwareRegionConstraints;
import org.glavo.oruto.spi.surface.SoftwareRegionPresentCapability;
import org.glavo.oruto.spi.surface.SoftwareRegionSession;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link CPUSurfacePresenter} forwards {@code FAST_PARTIAL}, {@code GRAYSCALE_QUALITY},
/// and periodic {@code FULL_CLEAN} waveform hints through {@link SoftwareRegionSession#commitFrame(IntDamageRegion, SoftwareRefreshHint)}.
@NotNullByDefault
final class EPaperRegionRefreshHintTest {
    /// Capturing region surface recording every hint emitted via the 2-arg commitFrame overload.
    @NotNullByDefault
    private static final class HintCapturingRegionSurface implements Surface, SoftwareRegionPresentCapability {
        /// Physical frame width and height.
        private final int width, height;
        /// Region constraints advertised to the presenter.
        private final SoftwareRegionConstraints constraints;
        /// Recorded hints in commit order.
        final List<SoftwareRefreshHint> hints = new ArrayList<>();
        /// Reusable buffer for region writes.
        private final MemorySegment buffer;
        /// Frame counter.
        private long frameId;

        /// Creates a surface backed by a single reusable buffer.
        HintCapturingRegionSurface(int width, int height, SoftwarePixelLayout layout) {
            this.width = width;
            this.height = height;
            this.constraints = new SoftwareRegionConstraints(
                    Math.max(4096, layout.packedRowBytes(width) * height), 0, 0, layout, true, false, true);
            this.buffer = MemorySegment.ofArray(new byte[constraints.maxRegionBytes()]);
        }

        @Override
        public <C> @Nullable C queryCapability(Class<C> type) {
            return type == SoftwareRegionPresentCapability.class ? type.cast(this) : null;
        }

        @Override
        public @Nullable SoftwareRegionSession beginFrame(int physicalWidth, int physicalHeight) {
            long id = ++frameId;
            return new SoftwareRegionSession() {
                @Override public long frameId() { return id; }
                @Override public int width() { return physicalWidth; }
                @Override public int height() { return physicalHeight; }
                @Override public SoftwareRegionConstraints constraints() { return constraints; }

                @Override
                public @Nullable SoftwareRegion acquireRegion(IntRect physicalBounds) {
                    int stride = constraints.pixelLayout().packedRowBytes(physicalBounds.width());
                    MemorySegment slice = buffer.asSlice(0, (long) stride * physicalBounds.height());
                    return new SoftwareRegion() {
                        @Override public IntRect bounds() { return physicalBounds; }
                        @Override public MemorySegment pixels() { return slice; }
                        @Override public int strideBytes() { return stride; }
                        @Override public SoftwarePixelLayout pixelLayout() { return constraints.pixelLayout(); }
                        @Override public void present() {}
                        @Override public void close() {}
                    };
                }

                @Override
                public void commitFrame(@Nullable IntDamageRegion totalPhysicalDamage) {
                    hints.add(SoftwareRefreshHint.AUTO);
                }

                @Override
                public void commitFrame(@Nullable IntDamageRegion totalPhysicalDamage, SoftwareRefreshHint hint) {
                    hints.add(hint);
                }

                @Override public void close() {}
            };
        }

        @Override public long surfaceId() { return 1L; }
        @Override public long surfaceGeneration() { return 1L; }
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(width, height), new IntSize(width, height), 1f, Rect.EMPTY);
        }
        @Override public void setFramePacing(FramePacingConfig config) {}
        @Override public void requestWakeup() {}
        @Override public void close() {}
    }

    /// Multi-level grayscale e-paper (I2/I4/L8) emits FAST_PARTIAL, GRAYSCALE_QUALITY, and FULL_CLEAN.
    @Test
    void grayscaleRegionStreamingForwardsAllWaveformHints() {
        int w = 128, h = 128;
        var scene = Scene.of(1, new Size(w, h), 1f, Color.WHITE, new GroupNode(1, List.of()));
        var tiny = DamageRegion.of(new Rect(4, 4, 8, 8));       // 1 tile = 6.25% -> FAST_PARTIAL
        var tonal = DamageRegion.of(new Rect(0, 0, 128, 48));   // 37.5% -> GRAYSCALE_QUALITY
        var large = DamageRegion.of(new Rect(0, 0, 128, 96));   // 75% -> FULL_CLEAN

        for (var layout : List.of(SoftwarePixelLayout.I2, SoftwarePixelLayout.I4, SoftwarePixelLayout.L8_UNORM)) {
            var surface = new HintCapturingRegionSurface(w, h, layout);
            var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);

            // Non-e-paper stays AUTO.
            assertTrue(presenter.present(surface, scene, tiny));
            assertEquals(SoftwareRefreshHint.AUTO, surface.hints.getLast());

            // E-paper full redraw -> FULL_CLEAN.
            presenter.configureDisplayMedium(DisplayMedium.E_PAPER, 3);
            assertTrue(presenter.present(surface, scene, (DamageRegion) null));
            assertEquals(SoftwareRefreshHint.FULL_CLEAN, surface.hints.getLast());

            // Small edit -> FAST_PARTIAL.
            assertTrue(presenter.present(surface, scene, tiny));
            assertEquals(SoftwareRefreshHint.FAST_PARTIAL, surface.hints.getLast());

            // Medium-large multi-level grayscale edit -> GRAYSCALE_QUALITY (GC16).
            assertTrue(presenter.present(surface, scene, tonal));
            assertEquals(SoftwareRefreshHint.GRAYSCALE_QUALITY, surface.hints.getLast());

            // One more partial hits threshold 3 -> next update auto-promotes to FULL_CLEAN.
            assertTrue(presenter.present(surface, scene, tiny));
            assertEquals(SoftwareRefreshHint.FAST_PARTIAL, surface.hints.getLast());
            assertTrue(presenter.present(surface, scene, tiny));
            assertEquals(SoftwareRefreshHint.FULL_CLEAN, surface.hints.getLast());

            // Large update (>= 60%) -> FULL_CLEAN.
            assertTrue(presenter.present(surface, scene, large));
            assertEquals(SoftwareRefreshHint.FULL_CLEAN, surface.hints.getLast());
        }
    }

    /// Monochrome 1-bit e-paper (I1) never emits GRAYSCALE_QUALITY, only FAST_PARTIAL and FULL_CLEAN.
    @Test
    void monochromeI1EmitsFastPartialAndFullCleanOnly() {
        int w = 128, h = 128;
        var scene = Scene.of(1, new Size(w, h), 1f, Color.WHITE, new GroupNode(1, List.of()));
        var surface = new HintCapturingRegionSurface(w, h, SoftwarePixelLayout.I1);
        var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);
        presenter.configureDisplayMedium(DisplayMedium.E_PAPER, 4);

        var medium = DamageRegion.of(new Rect(0, 0, 128, 48)); // 37.5%
        assertTrue(presenter.present(surface, scene, medium));
        assertEquals(SoftwareRefreshHint.FAST_PARTIAL, surface.hints.getLast());
        assertTrue(presenter.present(surface, scene, (DamageRegion) null));
        assertEquals(SoftwareRefreshHint.FULL_CLEAN, surface.hints.getLast());
    }
}
