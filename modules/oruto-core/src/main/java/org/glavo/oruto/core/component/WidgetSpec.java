package org.glavo.oruto.core.component;

import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable UI description that materializes a fresh retained {@link Widget} on every invocation.
/// Structural immutability does not imply concurrent multi-mount safety if the spec captures a
/// single-target controller.
@NotNullByDefault
public non-sealed interface WidgetSpec extends WidgetSource {
    /// Adapts a fresh-instance widget factory into a reusable {@link WidgetSpec}.
    static WidgetSpec fromFactory(Supplier<? extends WidgetSource> factory) {
        return ComponentSpec.of(factory);
    }
}
