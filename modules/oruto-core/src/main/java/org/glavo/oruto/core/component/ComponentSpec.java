package org.glavo.oruto.core.component;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;

/// Bridges factory-supplied widgets or inline scoped builders into repeatable {@link WidgetSpec}s.
@NotNullByDefault
public final class ComponentSpec {
    /// Utility factory only.
    private ComponentSpec() {}

    /// Wraps a factory producing a fresh {@link WidgetSource} on every materialization.
    public static WidgetSpec of(Supplier<? extends WidgetSource> factory) {
        Objects.requireNonNull(factory, "factory");
        return () -> Objects.requireNonNull(factory.get(), "factory result").materialize();
    }

    /// Wraps an inline scoped builder evaluated once per mount.
    public static View build(Function<BuildContext, ? extends WidgetSource> builder) {
        Objects.requireNonNull(builder, "builder");
        return cx -> Objects.requireNonNull(builder.apply(cx), "builder result");
    }
}
