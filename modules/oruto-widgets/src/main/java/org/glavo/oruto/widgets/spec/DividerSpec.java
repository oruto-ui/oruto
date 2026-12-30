package org.glavo.oruto.widgets.spec;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.Divider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Divider}.
@NotNullByDefault
public final class DividerSpec extends AbstractWidgetSpec<DividerSpec> {
    /// Auto-oriented divider singleton.
    public static final DividerSpec AUTO = new DividerSpec(WidgetModifiers.EMPTY, null);
    /// Horizontal divider singleton.
    public static final DividerSpec HORIZONTAL = new DividerSpec(WidgetModifiers.EMPTY, false);
    /// Vertical divider singleton.
    public static final DividerSpec VERTICAL = new DividerSpec(WidgetModifiers.EMPTY, true);

    /// {@code null} for auto, {@code true} for vertical, {@code false} for horizontal.
    private final @Nullable Boolean vertical;

    /// Constructs a divider spec.
    private DividerSpec(WidgetModifiers modifiers, @Nullable Boolean vertical) {
        super(modifiers);
        this.vertical = vertical;
    }

    /// Returns an orientation-adaptive divider spec.
    public static DividerSpec auto() { return AUTO; }

    /// Returns a horizontal divider spec.
    public static DividerSpec horizontal() { return HORIZONTAL; }

    /// Returns a vertical divider spec.
    public static DividerSpec vertical() { return VERTICAL; }

    @Override
    protected DividerSpec withModifiers(WidgetModifiers next) {
        return new DividerSpec(next, vertical);
    }

    @Override
    protected Widget createWidget() {
        if (vertical == null) return Divider.auto();
        return vertical ? Divider.vertical() : Divider.horizontal();
    }
}
