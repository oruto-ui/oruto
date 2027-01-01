package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.jetbrains.annotations.NotNullByDefault;

/// Per-item interaction handle supplied by {@link ReorderableList} and {@link ReorderableListWidget}
/// to each item builder so rows can expose drag grips and react to active dragging.
@NotNullByDefault
public final class ReorderableItemScope {
    /// Current zero-based index of the item within the list.
    private final int index;
    /// Observable flag that becomes {@code true} while this item is being dragged.
    private final ReadableBooleanSignal dragging;
    /// Factory supplying the default 6-dot grip handle widget spec.
    private final java.util.function.Supplier<WidgetSpec> handleSupplier;
    /// Directive that turns any widget into a pointer drag initiator for this item.
    private final WidgetDirective trigger;

    /// Constructs a scope bound to a single keyed item row.
    ReorderableItemScope(int index, ReadableBooleanSignal dragging,
                         java.util.function.Supplier<WidgetSpec> handleSupplier,
                         WidgetDirective trigger) {
        this.index = index;
        this.dragging = Objects.requireNonNull(dragging, "dragging");
        this.handleSupplier = Objects.requireNonNull(handleSupplier, "handleSupplier");
        this.trigger = Objects.requireNonNull(trigger, "trigger");
    }

    /// Current zero-based index of this item in the backing list.
    public int index() {
        return index;
    }

    /// Reactive signal indicating whether this item is currently being dragged.
    public ReadableBooleanSignal isDragging() {
        return dragging;
    }

    /// Returns a declarative 6-dot grip handle configured with a grab cursor and drag trigger.
    public WidgetSpec dragHandle() {
        return handleSupplier.get();
    }

    /// Returns a {@link WidgetDirective} enabling drag initiation on any custom handle widget.
    public WidgetDirective dragTrigger() {
        return trigger;
    }
}
