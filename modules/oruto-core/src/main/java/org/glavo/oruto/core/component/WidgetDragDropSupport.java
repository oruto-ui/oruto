package org.glavo.oruto.core.component;

import org.glavo.oruto.core.dnd.DragActivation;
import org.glavo.oruto.core.dnd.DragSourceHandler;
import org.glavo.oruto.core.dnd.WidgetDropHandler;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stores drag source policies and drop targets in sparse widget properties.
@NotNullByDefault
final class WidgetDragDropSupport {
    /// Optional in-app drag source handler.
    static final PropertyKey<DragSourceHandler> DRAG_SOURCE = new PropertyKey<>();
    /// Optional custom drag activation distance in logical units.
    private static final PropertyKey<Float> DRAG_THRESHOLD = new PropertyKey<>();
    /// Non-default drag initiation policy.
    private static final PropertyKey<DragActivation> DRAG_ACTIVATION = new PropertyKey<>();
    /// Optional in-app drop target handler.
    static final PropertyKey<WidgetDropHandler> DROP_TARGET = new PropertyKey<>();

    /// Static operations on the owning widget.
    private WidgetDragDropSupport() {}

    /// Sets the activation distance or long-press tolerance. Negative values use pointer defaults.
    static Widget dragSource(Widget widget, @Nullable DragSourceHandler handler, float thresholdDp, DragActivation activation) {
        widget.checkMutation();
        Objects.requireNonNull(activation);
        if (handler != null && Float.isNaN(thresholdDp)) {
            throw new IllegalArgumentException("Drag threshold must not be NaN");
        }
        widget.setProperty(DRAG_SOURCE, handler);
        widget.store(DRAG_ACTIVATION, handler == null || activation == DragActivation.DRAG ? null : activation);
        widget.store(DRAG_THRESHOLD, handler == null || thresholdDp < 0f ? null : thresholdDp);
        return widget;
    }

    /// Drag initiation policy, defaulting to movement.
    static DragActivation dragActivation(Widget widget) {
        return Objects.requireNonNullElse(widget.property(DRAG_ACTIVATION), DragActivation.DRAG);
    }

    /// Returns the explicit drag activation threshold in dp, or {@code -1f} when using defaults.
    static float dragThresholdDp(Widget widget) {
        @Nullable Float value = widget.property(DRAG_THRESHOLD);
        return value == null ? -1f : value;
    }
}
