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
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link ScrollBarWidget}.
@NotNullByDefault
public final class ScrollBar extends AbstractWidgetSpec<ScrollBar> {
    /// Orientation flag (`true` = vertical, `false` = horizontal).
    private final boolean vertical;
    /// Optional unboxed content extent signal.
    private final @Nullable ReadableDoubleSignal contentDouble;
    /// Optional unboxed viewport extent signal.
    private final @Nullable ReadableDoubleSignal viewportDouble;
    /// Optional unboxed scroll offset signal.
    private final @Nullable ReadableDoubleSignal offsetDouble;
    /// Optional unboxed offset change callback.
    private final @Nullable DoubleConsumer onDoubleChange;
    /// Optional boxed content extent signal.
    private final @Nullable ReadableSignal<Double> content;
    /// Optional boxed viewport extent signal.
    private final @Nullable ReadableSignal<Double> viewport;
    /// Optional boxed scroll offset signal.
    private final @Nullable ReadableSignal<Double> offset;
    /// Optional boxed offset change callback.
    private final @Nullable Consumer<Double> onChange;

    /// Full immutable constructor.
    private ScrollBar(
            WidgetModifiers modifiers,
            boolean vertical,
            @Nullable ReadableDoubleSignal contentDouble,
            @Nullable ReadableDoubleSignal viewportDouble,
            @Nullable ReadableDoubleSignal offsetDouble,
            @Nullable DoubleConsumer onDoubleChange,
            @Nullable ReadableSignal<Double> content,
            @Nullable ReadableSignal<Double> viewport,
            @Nullable ReadableSignal<Double> offset,
            @Nullable Consumer<Double> onChange
    ) {
        super(modifiers);
        this.vertical = vertical;
        this.contentDouble = contentDouble;
        this.viewportDouble = viewportDouble;
        this.offsetDouble = offsetDouble;
        this.onDoubleChange = onDoubleChange;
        this.content = content;
        this.viewport = viewport;
        this.offset = offset;
        this.onChange = onChange;
    }

    /// Creates a vertical scrollbar description using primitive double signals.
    public static ScrollBar vertical(
            ReadableDoubleSignal content,
            ReadableDoubleSignal viewport,
            ReadableDoubleSignal offset,
            DoubleConsumer onChange
    ) {
        return new ScrollBar(WidgetModifiers.EMPTY, true,
                Objects.requireNonNull(content, "content"),
                Objects.requireNonNull(viewport, "viewport"),
                Objects.requireNonNull(offset, "offset"),
                Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null);
    }

    /// Creates a vertical scrollbar description.
    public static ScrollBar vertical(
            ReadableSignal<Double> content,
            ReadableSignal<Double> viewport,
            ReadableSignal<Double> offset,
            Consumer<Double> onChange
    ) {
        return new ScrollBar(WidgetModifiers.EMPTY, true, null, null, null, null,
                Objects.requireNonNull(content, "content"),
                Objects.requireNonNull(viewport, "viewport"),
                Objects.requireNonNull(offset, "offset"),
                Objects.requireNonNull(onChange, "onChange"));
    }

    /// Creates a horizontal scrollbar description using primitive double signals.
    public static ScrollBar horizontal(
            ReadableDoubleSignal content,
            ReadableDoubleSignal viewport,
            ReadableDoubleSignal offset,
            DoubleConsumer onChange
    ) {
        return new ScrollBar(WidgetModifiers.EMPTY, false,
                Objects.requireNonNull(content, "content"),
                Objects.requireNonNull(viewport, "viewport"),
                Objects.requireNonNull(offset, "offset"),
                Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null);
    }

    /// Creates a horizontal scrollbar description.
    public static ScrollBar horizontal(
            ReadableSignal<Double> content,
            ReadableSignal<Double> viewport,
            ReadableSignal<Double> offset,
            Consumer<Double> onChange
    ) {
        return new ScrollBar(WidgetModifiers.EMPTY, false, null, null, null, null,
                Objects.requireNonNull(content, "content"),
                Objects.requireNonNull(viewport, "viewport"),
                Objects.requireNonNull(offset, "offset"),
                Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected ScrollBar withModifiers(WidgetModifiers next) {
        return new ScrollBar(next, vertical, contentDouble, viewportDouble, offsetDouble, onDoubleChange,
                content, viewport, offset, onChange);
    }

    @Override
    protected Widget createWidget() {
        if (contentDouble != null) {
            return vertical
                    ? ScrollBarWidget.vertical(contentDouble, Objects.requireNonNull(viewportDouble),
                            Objects.requireNonNull(offsetDouble), Objects.requireNonNull(onDoubleChange))
                    : ScrollBarWidget.horizontal(contentDouble, Objects.requireNonNull(viewportDouble),
                            Objects.requireNonNull(offsetDouble), Objects.requireNonNull(onDoubleChange));
        }
        return vertical
                ? ScrollBarWidget.vertical(Objects.requireNonNull(content), Objects.requireNonNull(viewport),
                        Objects.requireNonNull(offset), Objects.requireNonNull(onChange))
                : ScrollBarWidget.horizontal(Objects.requireNonNull(content), Objects.requireNonNull(viewport),
                        Objects.requireNonNull(offset), Objects.requireNonNull(onChange));
    }
}
