package org.glavo.oruto.core.task;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Host-supplied execution dispatchers for {@link UITask} and {@link RestartableTask}.
///
/// Desktop apps inject this automatically from {@code AppContext} (virtual threads + platform UI loop).
///
/// @param backgroundExecutor    executor running worker bodies
/// @param uiDispatcher          marshals coalesced updates and completion onto the UI writer thread
/// @param defaultProgressPolicy default delivery policy when callers do not specify one
@NotNullByDefault
public record TaskDispatchers(
        Executor backgroundExecutor,
        Consumer<Runnable> uiDispatcher,
        ProgressDeliveryPolicy defaultProgressPolicy
) {
    /// Environment binding supplying default task dispatchers for mounted subtrees.
    public static final EnvironmentKey<@Nullable TaskDispatchers> KEY = EnvironmentKey.of(() -> null);

    /// Validates non-null dispatcher components.
    public TaskDispatchers {
        Objects.requireNonNull(backgroundExecutor, "backgroundExecutor");
        Objects.requireNonNull(uiDispatcher, "uiDispatcher");
        Objects.requireNonNull(defaultProgressPolicy, "defaultProgressPolicy");
    }

    /// Creates dispatchers defaulting to {@link ProgressDeliveryPolicy#FRAME_PACED}.
    public TaskDispatchers(Executor backgroundExecutor, Consumer<Runnable> uiDispatcher) {
        this(backgroundExecutor, uiDispatcher, ProgressDeliveryPolicy.FRAME_PACED);
    }
}
