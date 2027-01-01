package org.glavo.oruto.widgets;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.core.UIRuntime;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Coordinates transient hints across themes without extending a window or widget lifetime.
@NotNullByDefault
public final class TooltipRegistry {
    /// One hint owner. Keep the handle alive as long as the hint can be shown.
    @NotNullByDefault
    public static final class Handle {
        /// Whether focus or a persistent presentation prevents automatic handoff.
        private final BooleanSupplier pinned;
        /// Closes a visible hint and cancels its pending alarm.
        private final Runnable dismiss;

        /// Creates an identity for both pointer and programmatic activation.
        public Handle(BooleanSupplier pinned, Runnable dismiss) {
            this.pinned = Objects.requireNonNull(pinned);
            this.dismiss = Objects.requireNonNull(dismiss);
        }
    }

    /// Windows on different UI threads have independent handoff clocks.
    private static final WeakHashMap<UIRuntime, TooltipRegistry> WINDOWS = new WeakHashMap<>();
    /// Adjacent hints open immediately during this interval after dismissal.
    private static final long WARM_NANOS = 300_000_000L;
    /// The hint visible in this window, if still mounted.
    private WeakReference<@Nullable Handle> active = new WeakReference<>(null);
    /// Last dismissal on this window's monotonic clock.
    private @Nullable Long closedAt;

    /// Created lazily on the window's UI thread.
    private TooltipRegistry() {}

    /// Acquires per-window state without retaining the runtime through its hint.
    private static synchronized TooltipRegistry state(UIRuntime runtime) {
        runtime.checkThread();
        return WINDOWS.computeIfAbsent(runtime, _ -> new TooltipRegistry());
    }

    /// Lets an unpinned previous hint release its slot before opening or scheduling another.
    private boolean handoff(Handle next) {
        @Nullable var previous = active.get();
        if (previous == null || previous == next) return true;
        if (previous.pinned.getAsBoolean()) return false;
        previous.dismiss.run();
        return true;
    }

    /// Dismisses an adjacent unpinned hint and returns the effective hover delay in milliseconds.
    public static long hoverDelayMillis(UIRuntime runtime, Handle next, long coldDelay) {
        var registry = state(runtime);
        if (!registry.handoff(next) || registry.closedAt == null) return coldDelay;
        long age = runtime.deadlines().nowNanos() - registry.closedAt;
        return age >= 0 && age <= WARM_NANOS ? 0 : coldDelay;
    }

    /// Claims the visible slot unless another hint is pinned by focus or persistence.
    public static boolean activate(UIRuntime runtime, Handle next) {
        var registry = state(runtime);
        if (!registry.handoff(next)) return false;
        registry.active = new WeakReference<>(next);
        return true;
    }

    /// Releases only the current owner and starts the warm handoff interval.
    public static void dismissed(UIRuntime runtime, Handle owner) {
        var registry = state(runtime);
        if (registry.active.get() != owner) return;
        registry.active.clear();
        registry.closedAt = runtime.deadlines().nowNanos();
    }
}
