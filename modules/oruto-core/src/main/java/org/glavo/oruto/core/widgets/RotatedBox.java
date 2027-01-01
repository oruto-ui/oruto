package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link RotatedBoxWidget}.
@NotNullByDefault
public final class RotatedBox extends AbstractWidgetSpec<RotatedBox> {
    /// Normalized clockwise quarter-turn count in {@code 0..3}.
    private final int quarterTurns;
    /// Wrapped child specification.
    private final @Nullable WidgetSpec child;

    /// Constructs a rotated box spec snapshot.
    private RotatedBox(WidgetModifiers modifiers, int quarterTurns, @Nullable WidgetSpec child) {
        super(modifiers);
        this.quarterTurns = Math.floorMod(quarterTurns, 4);
        this.child = child;
    }

    /// Creates a rotated box wrapping {@code child} by {@code quarterTurns} 90-degree clockwise steps.
    public static RotatedBox of(int quarterTurns, WidgetSpec child) {
        return new RotatedBox(WidgetModifiers.EMPTY, quarterTurns, Objects.requireNonNull(child, "child"));
    }

    /// Returns a copy rotated clockwise by {@code quarterTurns} 90-degree steps.
    public RotatedBox quarterTurns(int quarterTurns) {
        return new RotatedBox(modifiers, quarterTurns, child);
    }

    @Override
    protected RotatedBox withModifiers(WidgetModifiers next) {
        return new RotatedBox(next, quarterTurns, child);
    }

    @Override
    protected Widget createWidget() {
        var widget = RotatedBoxWidget.create(quarterTurns);
        if (child != null) widget.child(child);
        return widget;
    }
}
