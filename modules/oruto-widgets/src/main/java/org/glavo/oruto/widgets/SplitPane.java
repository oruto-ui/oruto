package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link SplitPaneWidget}.
@NotNullByDefault
public final class SplitPane extends AbstractWidgetSpec<SplitPane> {
    /// Split axis.
    private final SplitOrientation orientation;
    /// Leading pane spec.
    private final WidgetSpec first;
    /// Trailing pane spec.
    private final WidgetSpec second;

    /// Constructs a split pane spec.
    private SplitPane(WidgetModifiers modifiers, SplitOrientation orientation,
                          WidgetSpec first, WidgetSpec second) {
        super(modifiers);
        this.orientation = Objects.requireNonNull(orientation, "orientation");
        this.first = Objects.requireNonNull(first, "first");
        this.second = Objects.requireNonNull(second, "second");
    }

    /// Creates a horizontal split pane spec.
    public static SplitPane horizontal(WidgetSpec first, WidgetSpec second) {
        return new SplitPane(WidgetModifiers.EMPTY, SplitOrientation.HORIZONTAL, first, second);
    }

    /// Creates a vertical split pane spec.
    public static SplitPane vertical(WidgetSpec first, WidgetSpec second) {
        return new SplitPane(WidgetModifiers.EMPTY, SplitOrientation.VERTICAL, first, second);
    }

    @Override
    protected SplitPane withModifiers(WidgetModifiers next) {
        return new SplitPane(next, orientation, first, second);
    }

    @Override
    protected Widget createWidget() {
        return orientation == SplitOrientation.HORIZONTAL
                ? SplitPaneWidget.horizontal(first.materialize(), second.materialize())
                : SplitPaneWidget.vertical(first.materialize(), second.materialize());
    }
}
