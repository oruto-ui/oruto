package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.SplitPane;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link SplitPane}.
@NotNullByDefault
public final class SplitPaneSpec extends AbstractWidgetSpec<SplitPaneSpec> {
    /// Split axis.
    private final SplitOrientation orientation;
    /// Leading pane spec.
    private final WidgetSpec first;
    /// Trailing pane spec.
    private final WidgetSpec second;

    /// Constructs a split pane spec.
    private SplitPaneSpec(WidgetModifiers modifiers, SplitOrientation orientation,
                          WidgetSpec first, WidgetSpec second) {
        super(modifiers);
        this.orientation = Objects.requireNonNull(orientation, "orientation");
        this.first = Objects.requireNonNull(first, "first");
        this.second = Objects.requireNonNull(second, "second");
    }

    /// Creates a horizontal split pane spec.
    public static SplitPaneSpec horizontal(WidgetSpec first, WidgetSpec second) {
        return new SplitPaneSpec(WidgetModifiers.EMPTY, SplitOrientation.HORIZONTAL, first, second);
    }

    /// Creates a vertical split pane spec.
    public static SplitPaneSpec vertical(WidgetSpec first, WidgetSpec second) {
        return new SplitPaneSpec(WidgetModifiers.EMPTY, SplitOrientation.VERTICAL, first, second);
    }

    @Override
    protected SplitPaneSpec withModifiers(WidgetModifiers next) {
        return new SplitPaneSpec(next, orientation, first, second);
    }

    @Override
    protected Widget createWidget() {
        return orientation == SplitOrientation.HORIZONTAL
                ? SplitPane.horizontal(first.materialize(), second.materialize())
                : SplitPane.vertical(first.materialize(), second.materialize());
    }
}
