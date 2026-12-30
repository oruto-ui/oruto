package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link SpinnerWidget}.
@NotNullByDefault
public final class Spinner extends AbstractWidgetSpec<Spinner> {
    /// Default spinner spec singleton.
    public static final Spinner DEFAULT = new Spinner(WidgetModifiers.EMPTY);

    /// Constructs a spinner spec.
    private Spinner(WidgetModifiers modifiers) {
        super(modifiers);
    }

    /// Returns the default spinner spec.
    public static Spinner create() { return DEFAULT; }

    @Override
    protected Spinner withModifiers(WidgetModifiers next) {
        return new Spinner(next);
    }

    @Override
    protected Widget createWidget() {
        return SpinnerWidget.create();
    }
}
