package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragStartRequest;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link DraggableWidget}.
@NotNullByDefault
public final class Draggable extends AbstractWidgetSpec<Draggable> {
    /// Wrapped draggable child description.
    private final WidgetSpec child;
    /// Factory supplying a fresh drag request when a gesture starts.
    private final Supplier<@Nullable DragStartRequest> requestSupplier;

    /// Full immutable constructor.
    private Draggable(WidgetModifiers modifiers, WidgetSpec child,
                      Supplier<@Nullable DragStartRequest> requestSupplier) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.requestSupplier = Objects.requireNonNull(requestSupplier, "requestSupplier");
    }

    /// Creates a draggable wrapper carrying a typed single-entry payload.
    public static <T> Draggable of(WidgetSpec child, DragDataKey<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        var payload = DragPayload.of(key, value);
        return new Draggable(WidgetModifiers.EMPTY, child, () -> DragStartRequest.move(payload, null));
    }

    /// Creates a draggable wrapper carrying {@code payload}.
    public static Draggable of(WidgetSpec child, DragPayload payload) {
        Objects.requireNonNull(payload, "payload");
        return new Draggable(WidgetModifiers.EMPTY, child, () -> DragStartRequest.move(payload, null));
    }

    /// Creates a draggable wrapper querying {@code requestSupplier} on drag initiation.
    public static Draggable of(WidgetSpec child, Supplier<@Nullable DragStartRequest> requestSupplier) {
        return new Draggable(WidgetModifiers.EMPTY, child, requestSupplier);
    }

    @Override
    protected Draggable withModifiers(WidgetModifiers next) {
        return new Draggable(next, child, requestSupplier);
    }

    @Override
    protected Widget createWidget() {
        return DraggableWidget.of(child.materialize(), requestSupplier);
    }
}
