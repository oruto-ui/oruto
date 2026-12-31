package org.glavo.oruto.core.component;

import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative view (for example a Java record) whose {@link #build(BuildContext)}
/// runs once per mount inside the materialized component's lifetime scope.
@NotNullByDefault
public interface View extends WidgetSpec {
    /// Adapts a {@link BuildContext} builder lambda into a reusable {@link View}.
    static View of(Function<BuildContext, ? extends WidgetSource> builder) {
        Objects.requireNonNull(builder, "builder");
        return cx -> Objects.requireNonNull(builder.apply(cx), "builder result");
    }

    /// Builds the view's subtree once per mount.
    WidgetSource build(BuildContext cx);

    /// Materializes an independent retained {@link Component} bound to this view.
    @Override
    default Widget materialize() {
        return new ViewComponent(this);
    }
}
