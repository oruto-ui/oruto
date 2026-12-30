package org.glavo.oruto.widgets.spec;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.Spinner;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link Spinner}.
@NotNullByDefault
public final class SpinnerSpec extends AbstractWidgetSpec<SpinnerSpec> {
    /// Default spinner spec singleton.
    public static final SpinnerSpec DEFAULT = new SpinnerSpec(WidgetModifiers.EMPTY);

    /// Constructs a spinner spec.
    private SpinnerSpec(WidgetModifiers modifiers) {
        super(modifiers);
    }

    /// Returns the default spinner spec.
    public static SpinnerSpec create() { return DEFAULT; }

    @Override
    protected SpinnerSpec withModifiers(WidgetModifiers next) {
        return new SpinnerSpec(next);
    }

    @Override
    protected Widget createWidget() {
        return Spinner.create();
    }
}
