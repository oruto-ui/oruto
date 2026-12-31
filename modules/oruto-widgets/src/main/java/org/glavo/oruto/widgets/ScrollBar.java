package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link ScrollBarWidget}.
@NotNullByDefault
public final class ScrollBar extends AbstractWidgetSpec<ScrollBar> {
    /// Orientation flag (`true` = vertical, `false` = horizontal).
    private final boolean vertical;
    /// Total content extent signal.
    private final ReadableSignal<Double> content;
    /// Visible viewport extent signal.
    private final ReadableSignal<Double> viewport;
    /// Current scroll offset signal.
    private final ReadableSignal<Double> offset;
    /// Scroll offset change callback.
    private final Consumer<Double> onChange;

    /// Full immutable constructor.
    private ScrollBar(
            WidgetModifiers modifiers,
            boolean vertical,
            ReadableSignal<Double> content,
            ReadableSignal<Double> viewport,
            ReadableSignal<Double> offset,
            Consumer<Double> onChange
    ) {
        super(modifiers);
        this.vertical = vertical;
        this.content = Objects.requireNonNull(content, "content");
        this.viewport = Objects.requireNonNull(viewport, "viewport");
        this.offset = Objects.requireNonNull(offset, "offset");
        this.onChange = Objects.requireNonNull(onChange, "onChange");
    }

    /// Creates a vertical scrollbar description using primitive double signals.
    public static ScrollBar vertical(
            ReadableDoubleSignal content,
            ReadableDoubleSignal viewport,
            ReadableDoubleSignal offset,
            DoubleConsumer onChange
    ) {
        return vertical(box(content), box(viewport), box(offset), Objects.requireNonNull(onChange)::accept);
    }

    /// Creates a vertical scrollbar description.
    public static ScrollBar vertical(
            ReadableSignal<Double> content,
            ReadableSignal<Double> viewport,
            ReadableSignal<Double> offset,
            Consumer<Double> onChange
    ) {
        return new ScrollBar(WidgetModifiers.EMPTY, true, content, viewport, offset, onChange);
    }

    /// Creates a horizontal scrollbar description using primitive double signals.
    public static ScrollBar horizontal(
            ReadableDoubleSignal content,
            ReadableDoubleSignal viewport,
            ReadableDoubleSignal offset,
            DoubleConsumer onChange
    ) {
        return horizontal(box(content), box(viewport), box(offset), Objects.requireNonNull(onChange)::accept);
    }

    /// Creates a horizontal scrollbar description.
    public static ScrollBar horizontal(
            ReadableSignal<Double> content,
            ReadableSignal<Double> viewport,
            ReadableSignal<Double> offset,
            Consumer<Double> onChange
    ) {
        return new ScrollBar(WidgetModifiers.EMPTY, false, content, viewport, offset, onChange);
    }

    /// Adapts a primitive double signal for {@link ScrollBarWidget}.
    private static ReadableSignal<Double> box(ReadableDoubleSignal signal) {
        Objects.requireNonNull(signal, "signal");
        return new ReadableSignal<>() {
            @Override public Double get() { return signal.get(); }
            @Override public Double peek() { return signal.peek(); }
        };
    }

    @Override
    protected ScrollBar withModifiers(WidgetModifiers next) {
        return new ScrollBar(next, vertical, content, viewport, offset, onChange);
    }

    @Override
    protected Widget createWidget() {
        return vertical
                ? ScrollBarWidget.vertical(content, viewport, offset, onChange)
                : ScrollBarWidget.horizontal(content, viewport, offset, onChange);
    }
}
