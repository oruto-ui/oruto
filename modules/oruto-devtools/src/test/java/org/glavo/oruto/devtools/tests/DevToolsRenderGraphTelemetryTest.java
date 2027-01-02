package org.glavo.oruto.devtools.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.devtools.DevToolsPresenter;
import org.glavo.oruto.devtools.DevToolsTelemetry;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link RenderGraphStats} propagation through {@link DevToolsPresenter} and {@link DevToolsTelemetry}.
@NotNullByDefault
class DevToolsRenderGraphTelemetryTest {
    /// Minimal drawable surface for unit testing presenter forwarding.
    @NotNullByDefault
    private static final class DummySurface implements Surface {
        @Override public long surfaceId() { return 1; }
        @Override public long surfaceGeneration() { return 1; }
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(320, 240), new IntSize(320, 240), 1, Rect.EMPTY);
        }
        @Override public void setFramePacing(FramePacingConfig config) {}
        @Override public void requestWakeup() {}
        @Override public void close() {}
    }

    /// Captures, forwards, and clears {@link RenderGraphStats}.
    @Test
    void forwardsAndClearsRenderGraphStats() {
        var sample = new RenderGraphStats(
                3,
                1,
                3,
                1,
                524_288L,
                List.of("BackdropBlur", "MainScene"),
                List.of("BackdropBlur -> MainScene (tex#0)")
        );
        SurfacePresenter delegate = new SurfacePresenter() {
            @Override
            public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                   @Nullable DamageRegion logicalDamage, long presentationId) {
                return true;
            }

            @Override
            public RenderGraphStats lastRenderGraphStats() {
                return sample;
            }
        };

        var telemetry = new DevToolsTelemetry();
        var presenter = new DevToolsPresenter(delegate, telemetry);
        var scene = Scene.of(1, new Size(320, 240), 1, Color.BLACK, new GroupNode(0, List.of()));

        assertNull(telemetry.renderGraphStats());
        assertEquals(sample, presenter.lastRenderGraphStats());
        assertTrue(presenter.present(new DummySurface(), scene, null, null, 1L));
        assertEquals(sample, telemetry.renderGraphStats());
        assertEquals(2, telemetry.renderGraphStats().executedPasses());
        assertEquals(1, telemetry.renderGraphStats().culledPasses());
        assertEquals(3, telemetry.renderGraphStats().transientTexturesRequested());
        assertEquals(1, telemetry.renderGraphStats().physicalTexturesAllocated());

        telemetry.clear();
        assertNull(telemetry.renderGraphStats());
    }
}
