package org.glavo.oruto.devtools;

import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.*;

/// Measures synchronous presentation including optional simulated latency.
@NotNullByDefault
public final class DevToolsPresenter implements SurfacePresenter {
    /// Reports whether the selected backend depends on platform dispatch.
    @Override public boolean supportsIndependentPresentation(Surface surface) {
        return delegate.supportsIndependentPresentation(surface);
    }

    /// Real presenter and shared telemetry.
    private final SurfacePresenter delegate;
    /// Session history.
    private final DevToolsTelemetry telemetry;
    /// Writer-thread settings published to the renderer.
    private volatile boolean enabled = true, flash;
    /// Delay in milliseconds.
    private volatile int delay;

    /// Wraps either a synchronous or dedicated-thread presenter.
    public DevToolsPresenter(SurfacePresenter delegate, DevToolsTelemetry telemetry) {
        this.delegate = delegate;
        this.telemetry = telemetry;
    }

    /// Enables collection for the lifetime of the inspector.
    void enabled(boolean value) { enabled = value; }

    /// Enables recording logical rectangles.
    public void setDirtyFlashEnabled(boolean value) { flash = value; }

    /// Simulates a bounded slow consumer.
    public void setSimulatedDelayMillis(int millis) {
        if (millis < 0 || millis > 150) throw new IllegalArgumentException("Presentation delay");
        delay = millis;
    }

    /// Records successful presents only.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : DamageRegion.of(logicalDamage));
    }

    /// Preserves individual rectangles through the instrumentation layer.
    @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, null, logicalDamage);
    }

    /// Presents sampled values with the default submission identity.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion logicalDamage) {
        return present(surface, scene, pose, logicalDamage, scene.commitVersion());
    }

    /// Preserves the submission identity across backend boundaries.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion logicalDamage, long presentationId) {
        if (!enabled) return delegate.present(surface, scene, pose, logicalDamage, presentationId);
        long start = System.nanoTime();
        if (delay > 0) {
            try { Thread.sleep(delay); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        boolean success = delegate.present(surface, scene, pose, logicalDamage, presentationId);
        if (success && enabled) {
            telemetry.present(scene, logicalDamage, lastPresentationMetrics(), System.nanoTime() - start, flash, presentationId);
            // Dedicated presentation can finish after the UI has already gone idle.
            if (flash && telemetry.flashing()) surface.requestWakeup();
        }
        return success;
    }

    /// Passes through measured work for other instrumentation.
    @Override public @Nullable PresentationMetrics lastPresentationMetrics() {
        return delegate.lastPresentationMetrics();
    }

    /// Forwards text rasterization policy to the wrapped presenter.
    @Override public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        delegate.configureText(layout, hinting);
    }

    /// Forwards display color configuration to the wrapped presenter.
    @Override public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                                         ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        delegate.configureColor(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
    }

    /// Preserves the presenter's thread affinity.
    @Override public void hibernate() { delegate.hibernate(); }
}
