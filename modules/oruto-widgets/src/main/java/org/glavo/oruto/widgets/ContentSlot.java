package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link ContentSlotWidget}.
@NotNullByDefault
public final class ContentSlot extends AbstractWidgetSpec<ContentSlot> {
    /// Wrapped child widget description.
    private final WidgetSpec child;

    /// Full immutable constructor.
    private ContentSlot(WidgetModifiers modifiers, WidgetSpec child) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Creates a content slot wrapping {@code child}.
    public static ContentSlot of(WidgetSpec child) {
        return new ContentSlot(WidgetModifiers.EMPTY, child);
    }

    @Override
    protected ContentSlot withModifiers(WidgetModifiers next) {
        return new ContentSlot(next, child);
    }

    @Override
    protected Widget createWidget() {
        return new ContentSlotWidget(child.materialize());
    }
}
