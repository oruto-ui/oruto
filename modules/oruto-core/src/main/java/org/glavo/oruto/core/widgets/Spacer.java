package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link SpacerWidget}.
@NotNullByDefault
public final class Spacer extends AbstractWidgetSpec<Spacer> {
    /// Default spacer singleton (`flex = 1`, `minExtent = 0`).
    public static final Spacer DEFAULT = new Spacer(WidgetModifiers.EMPTY, 1f, 0f);
    private final float flex;
    private final float minExtent;

    private Spacer(WidgetModifiers modifiers, float flex, float minExtent) {
        super(modifiers);
        this.flex = flex;
        this.minExtent = minExtent;
    }

    /// Creates a flexible whitespace spacer (`flex = 1`, `minExtent = 0`).
    public static Spacer create() {
        return DEFAULT;
    }

    /// Creates a flexible whitespace spacer with explicit positive {@code flex} weight.
    public static Spacer flex(float factor) {
        return new Spacer(WidgetModifiers.EMPTY, factor, 0f);
    }

    /// Creates a flexible whitespace spacer reserving at least {@code extent} logical dp.
    public static Spacer minExtent(float extent) {
        return new Spacer(WidgetModifiers.EMPTY, 1f, extent);
    }

    @Override
    protected Spacer withModifiers(WidgetModifiers next) {
        return new Spacer(next, flex, minExtent);
    }

    /// Returns a copy adjusting the minimum extent.
    public Spacer withMinExtent(float extent) {
        return new Spacer(modifiers, flex, extent);
    }

    @Override
    protected Widget createWidget() {
        return SpacerWidget.flex(flex).setMinExtent(minExtent);
    }
}
