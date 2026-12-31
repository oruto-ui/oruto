package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link SplitPaneWidget}.
@NotNullByDefault
public final class SplitPane extends AbstractWidgetSpec<SplitPane> {
    /// Split axis.
    private final SplitOrientation orientation;
    /// Optional leading pane spec for two-pane convenience factories.
    private final @Nullable WidgetSpec first;
    /// Optional trailing pane spec for two-pane convenience factories.
    private final @Nullable WidgetSpec second;
    /// Optional explicit pane descriptors when constructed with {@link #of(SplitOrientation, List)}.
    private final @Nullable @Unmodifiable List<SplitPaneItem> items;
    /// Optional initial split ratio for the leading divider.
    private final @Nullable Float ratio;

    /// Constructs a split pane spec.
    private SplitPane(
            WidgetModifiers modifiers,
            SplitOrientation orientation,
            @Nullable WidgetSpec first,
            @Nullable WidgetSpec second,
            @Nullable @Unmodifiable List<SplitPaneItem> items,
            @Nullable Float ratio
    ) {
        super(modifiers);
        this.orientation = Objects.requireNonNull(orientation, "orientation");
        this.first = first;
        this.second = second;
        this.items = items;
        this.ratio = ratio;
    }

    /// Creates a horizontal split pane spec.
    public static SplitPane horizontal(WidgetSpec first, WidgetSpec second) {
        return new SplitPane(WidgetModifiers.EMPTY, SplitOrientation.HORIZONTAL,
                Objects.requireNonNull(first, "first"), Objects.requireNonNull(second, "second"), null, null);
    }

    /// Creates a vertical split pane spec.
    public static SplitPane vertical(WidgetSpec first, WidgetSpec second) {
        return new SplitPane(WidgetModifiers.EMPTY, SplitOrientation.VERTICAL,
                Objects.requireNonNull(first, "first"), Objects.requireNonNull(second, "second"), null, null);
    }

    /// Creates a split pane spec from explicit {@link SplitPaneItem} descriptors.
    public static SplitPane of(SplitOrientation orientation, List<SplitPaneItem> items) {
        return new SplitPane(WidgetModifiers.EMPTY, orientation, null, null,
                List.copyOf(Objects.requireNonNull(items, "items")), null);
    }

    @Override
    protected SplitPane withModifiers(WidgetModifiers next) {
        return new SplitPane(next, orientation, first, second, items, ratio);
    }

    /// Returns a copy setting the initial split ratio.
    public SplitPane ratio(float ratio) {
        return new SplitPane(modifiers, orientation, first, second, items, ratio);
    }

    @Override
    protected Widget createWidget() {
        SplitPaneWidget pane;
        if (items != null) {
            pane = SplitPaneWidget.of(orientation, items);
        } else {
            pane = orientation == SplitOrientation.HORIZONTAL
                    ? SplitPaneWidget.horizontal(Objects.requireNonNull(first).materialize(),
                            Objects.requireNonNull(second).materialize())
                    : SplitPaneWidget.vertical(Objects.requireNonNull(first).materialize(),
                            Objects.requireNonNull(second).materialize());
        }
        if (ratio != null) pane.ratio(ratio);
        return pane;
    }
}
