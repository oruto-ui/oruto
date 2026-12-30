package org.glavo.oruto.core.task;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Background work executed by a {@link UITask} or {@link RestartableTask}.
@FunctionalInterface
@NotNullByDefault
public interface UITaskBody<T extends @Nullable Object> {
    /// Executes work on a background executor thread.
    T run(UITaskContext cx) throws Exception;
}
