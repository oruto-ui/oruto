package org.glavo.oruto.app;

import java.util.Objects;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared swapchain demotion-timer and retired external-3D resource cleanup helper reused by
/// {@link AppPresenter} and {@code WasmPresenter}.
@NotNullByDefault
public final class SwapchainColorLifecycle {
    /// Armed demotion deadline handle owned by the UI thread.
    private @Nullable DeadlineHandle demotionHandle;

    /// Creates a new lifecycle helper with no armed deadline.
    public SwapchainColorLifecycle() {}

    /// Schedules or replaces the UI-thread demotion wakeup on {@code session} at {@code deadlineNanos}.
    public void scheduleDemotion(WindowHostSession session, long deadlineNanos, Runnable onDue) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(onDue, "onDue");
        cancelDemotion();
        if (session.runtime().isClosed()) return;
        demotionHandle = session.runtime().deadlines().scheduleAt(deadlineNanos, () -> {
            demotionHandle = null;
            if (!session.runtime().isClosed()) {
                session.runtime().requestCommit(DirtyDomain.PAINT);
                onDue.run();
            }
        });
    }

    /// Cancels any currently armed demotion deadline.
    public void cancelDemotion() {
        if (demotionHandle != null) {
            demotionHandle.cancel();
            demotionHandle = null;
        }
    }

    /// Drains retired external-3D resources for an active device generation.
    public static void drainRetiredExternal3D(WindowHostSession.@Nullable External3DResources registry,
                                              @Nullable GPUDevice device) {
        if (registry != null && device != null) {
            registry.drainRetiredExternal3D(device.deviceGeneration());
        }
    }

    /// Releases external-3D resources for a closing device only if the device has not been lost.
    public static void releaseExternal3DIfLive(WindowHostSession.@Nullable External3DResources registry,
                                               @Nullable GPUDevice device) {
        if (registry != null && device != null && !device.isLost()) {
            registry.releaseExternal3DResources(device.deviceGeneration());
        }
    }
}
