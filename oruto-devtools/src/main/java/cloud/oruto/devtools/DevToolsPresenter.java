package cloud.oruto.devtools;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.host.SurfacePresenter;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.surface.Surface;
import org.jetbrains.annotations.*;

/// Measures synchronous presentation including optional simulated latency.
@SuppressWarnings("exports")
@NotNullByDefault
public final class DevToolsPresenter implements SurfacePresenter {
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
        if (!enabled) return delegate.present(surface, scene, logicalDamage);
        long start = System.nanoTime();
        if (delay > 0) {
            try { Thread.sleep(delay); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        boolean success = delegate.present(surface, scene, logicalDamage);
        if (success && enabled) {
            telemetry.present(scene, logicalDamage, System.nanoTime() - start, flash);
            // Dedicated presentation can finish after the UI has already gone idle.
            if (flash && telemetry.flashing()) surface.requestWakeup();
        }
        return success;
    }

    /// Preserves the presenter's thread affinity.
    @Override public void hibernate() { delegate.hibernate(); }
}
