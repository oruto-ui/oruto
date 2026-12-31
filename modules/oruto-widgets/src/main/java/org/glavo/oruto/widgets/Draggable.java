package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.dnd.DragActivation;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragEffect;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragPreview;
import org.glavo.oruto.core.dnd.DragResult;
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
    /// Optional floating drag preview override.
    private final @Nullable DragPreview preview;
    /// Optional allowed transfer effects override.
    private final @Nullable Set<DragEffect> allowedEffects;
    /// Optional gesture activation trigger.
    private final @Nullable DragActivation activation;
    /// Optional activation threshold in logical units.
    private final @Nullable Float threshold;
    /// Optional opacity-dimming toggle during drag.
    private final @Nullable Boolean dimWhileDragging;
    /// Optional drag completion callback.
    private final @Nullable Consumer<DragResult> onDragEnd;

    /// Full immutable constructor.
    private Draggable(
            WidgetModifiers modifiers,
            WidgetSpec child,
            Supplier<@Nullable DragStartRequest> requestSupplier,
            @Nullable DragPreview preview,
            @Nullable Set<DragEffect> allowedEffects,
            @Nullable DragActivation activation,
            @Nullable Float threshold,
            @Nullable Boolean dimWhileDragging,
            @Nullable Consumer<DragResult> onDragEnd
    ) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.requestSupplier = Objects.requireNonNull(requestSupplier, "requestSupplier");
        this.preview = preview;
        this.allowedEffects = allowedEffects;
        this.activation = activation;
        this.threshold = threshold;
        this.dimWhileDragging = dimWhileDragging;
        this.onDragEnd = onDragEnd;
    }

    /// Creates a draggable wrapper carrying a typed single-entry payload.
    public static <T> Draggable of(WidgetSpec child, DragDataKey<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        var payload = DragPayload.of(key, value);
        return new Draggable(WidgetModifiers.EMPTY, child, () -> DragStartRequest.move(payload, null),
                null, null, null, null, null, null);
    }

    /// Creates a draggable wrapper carrying {@code payload}.
    public static Draggable of(WidgetSpec child, DragPayload payload) {
        Objects.requireNonNull(payload, "payload");
        return new Draggable(WidgetModifiers.EMPTY, child, () -> DragStartRequest.move(payload, null),
                null, null, null, null, null, null);
    }

    /// Creates a draggable wrapper querying {@code requestSupplier} on drag initiation.
    public static Draggable of(WidgetSpec child, Supplier<@Nullable DragStartRequest> requestSupplier) {
        return new Draggable(WidgetModifiers.EMPTY, child, requestSupplier,
                null, null, null, null, null, null);
    }

    @Override
    protected Draggable withModifiers(WidgetModifiers next) {
        return new Draggable(next, child, requestSupplier, preview, allowedEffects,
                activation, threshold, dimWhileDragging, onDragEnd);
    }

    /// Returns a copy overriding the floating drag preview.
    public Draggable preview(@Nullable DragPreview preview) {
        return new Draggable(modifiers, child, requestSupplier, preview, allowedEffects,
                activation, threshold, dimWhileDragging, onDragEnd);
    }

    /// Returns a copy restricting permitted drag transfer effects.
    public Draggable allowedEffects(Set<DragEffect> effects) {
        return new Draggable(modifiers, child, requestSupplier, preview,
                Set.copyOf(Objects.requireNonNull(effects, "effects")),
                activation, threshold, dimWhileDragging, onDragEnd);
    }

    /// Returns a copy selecting the drag activation gesture.
    public Draggable activation(DragActivation activation) {
        return new Draggable(modifiers, child, requestSupplier, preview, allowedEffects,
                Objects.requireNonNull(activation, "activation"), threshold, dimWhileDragging, onDragEnd);
    }

    /// Returns a copy setting the drag activation threshold in logical units.
    public Draggable threshold(float thresholdDp) {
        return new Draggable(modifiers, child, requestSupplier, preview, allowedEffects,
                activation, thresholdDp, dimWhileDragging, onDragEnd);
    }

    /// Returns a copy toggling source opacity dimming while dragging.
    public Draggable dimWhileDragging(boolean enabled) {
        return new Draggable(modifiers, child, requestSupplier, preview, allowedEffects,
                activation, threshold, enabled, onDragEnd);
    }

    /// Returns a copy registering a drag completion callback.
    public Draggable onDragEnd(Consumer<DragResult> listener) {
        return new Draggable(modifiers, child, requestSupplier, preview, allowedEffects,
                activation, threshold, dimWhileDragging, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected Widget createWidget() {
        var draggable = DraggableWidget.of(child.materialize(), requestSupplier);
        if (preview != null) draggable.preview(preview);
        if (allowedEffects != null) draggable.allowedEffects(allowedEffects);
        if (activation != null) draggable.activation(activation);
        if (threshold != null) draggable.threshold(threshold);
        if (dimWhileDragging != null) draggable.dimWhileDragging(dimWhileDragging);
        if (onDragEnd != null) draggable.onDragEnd(onDragEnd);
        return draggable;
    }
}
