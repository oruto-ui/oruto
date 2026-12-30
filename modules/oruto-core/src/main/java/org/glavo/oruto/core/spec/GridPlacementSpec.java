package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.GridPlacement;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable wrapper attaching a {@link GridPlacement} to a materialized child spec.
@NotNullByDefault
public final class GridPlacementSpec implements WidgetSpec {
    /// Wrapped child specification.
    private final WidgetSpec child;
    /// Placement metadata applied upon materialization.
    private final GridPlacement placement;

    /// Constructs a grid placement wrapper.
    private GridPlacementSpec(WidgetSpec child, GridPlacement placement) {
        this.child = Objects.requireNonNull(child, "child");
        this.placement = Objects.requireNonNull(placement, "placement");
    }

    /// Wraps {@code child} with {@code placement}.
    public static GridPlacementSpec of(WidgetSpec child, GridPlacement placement) {
        return new GridPlacementSpec(child, placement);
    }

    @Override
    public Widget materialize() {
        Widget widget = child.materialize();
        placement.applyTo(widget);
        return widget;
    }
}
