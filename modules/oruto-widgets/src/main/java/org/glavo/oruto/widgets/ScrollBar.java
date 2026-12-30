package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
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

    /// Creates a vertical scrollbar description.
    public static ScrollBar vertical(
            ReadableSignal<Double> content,
            ReadableSignal<Double> viewport,
            ReadableSignal<Double> offset,
            Consumer<Double> onChange
    ) {
        return new ScrollBar(WidgetModifiers.EMPTY, true, content, viewport, offset, onChange);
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
