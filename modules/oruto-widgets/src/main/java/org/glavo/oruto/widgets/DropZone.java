package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link DropZoneWidget}.
@NotNullByDefault
public final class DropZone<T> extends AbstractWidgetSpec<DropZone<T>> {
    /// Wrapped child widget description.
    private final WidgetSpec child;
    /// Accepted payload data key.
    private final DragDataKey<T> key;

    /// Full immutable constructor.
    private DropZone(WidgetModifiers modifiers, WidgetSpec child, DragDataKey<T> key) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.key = Objects.requireNonNull(key, "key");
    }

    /// Creates a drop zone accepting payloads keyed by {@code key}.
    public static <T> DropZone<T> of(WidgetSpec child, DragDataKey<T> key) {
        return new DropZone<>(WidgetModifiers.EMPTY, child, key);
    }

    @Override
    protected DropZone<T> withModifiers(WidgetModifiers next) {
        return new DropZone<>(next, child, key);
    }

    @Override
    protected Widget createWidget() {
        return DropZoneWidget.of(child.materialize(), key);
    }
}
