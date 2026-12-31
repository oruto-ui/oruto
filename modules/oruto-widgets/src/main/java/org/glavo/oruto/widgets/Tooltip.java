package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link TooltipWidget}.
@NotNullByDefault
public final class Tooltip extends AbstractWidgetSpec<Tooltip> {
    /// Target widget wrapped by the tooltip.
    private final WidgetSpec target;
    /// Static text when {@link #textSignal} is null.
    private final String text;
    /// Optional reactive text source.
    private final @Nullable ReadableSignal<String> textSignal;
    /// Optional flag to show keyboard accelerator hint.
    private final @Nullable Boolean showAccelerator;
    /// Optional preferred tooltip placement.
    private final @Nullable TooltipPlacement placement;
    /// Optional explicit keyboard shortcut hint.
    private final @Nullable String shortcut;
    /// Optional cold hover open delay in milliseconds.
    private final @Nullable Long openDelayMillis;
    /// Optional exit close delay in milliseconds.
    private final @Nullable Long closeDelayMillis;

    /// Full immutable constructor.
    private Tooltip(WidgetModifiers modifiers, WidgetSpec target, String text,
                        @Nullable ReadableSignal<String> textSignal, @Nullable Boolean showAccelerator,
                        @Nullable TooltipPlacement placement, @Nullable String shortcut,
                        @Nullable Long openDelayMillis, @Nullable Long closeDelayMillis) {
        super(modifiers);
        this.target = Objects.requireNonNull(target, "target");
        this.text = text;
        this.textSignal = textSignal;
        this.showAccelerator = showAccelerator;
        this.placement = placement;
        this.shortcut = shortcut;
        this.openDelayMillis = openDelayMillis;
        this.closeDelayMillis = closeDelayMillis;
    }

    /// Creates a tooltip spec with static text.
    public static Tooltip of(WidgetSpec target, String text) {
        return new Tooltip(WidgetModifiers.EMPTY, target, Objects.requireNonNull(text, "text"),
                null, null, null, null, null, null);
    }

    /// Creates a tooltip spec with reactive text.
    public static Tooltip of(WidgetSpec target, ReadableSignal<String> text) {
        return new Tooltip(WidgetModifiers.EMPTY, target, "", Objects.requireNonNull(text, "text"),
                null, null, null, null, null);
    }

    @Override
    protected Tooltip withModifiers(WidgetModifiers next) {
        return new Tooltip(next, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, closeDelayMillis);
    }

    /// Returns a copy toggling accelerator hint display.
    public Tooltip showAccelerator(boolean enabled) {
        return new Tooltip(modifiers, target, text, textSignal, enabled, placement,
                shortcut, openDelayMillis, closeDelayMillis);
    }

    /// Returns a copy setting the preferred tooltip {@code placement}.
    public Tooltip placement(TooltipPlacement placement) {
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator,
                Objects.requireNonNull(placement, "placement"), shortcut, openDelayMillis, closeDelayMillis);
    }

    /// Returns a copy setting an explicit keyboard {@code shortcut} hint.
    public Tooltip shortcut(@Nullable String shortcut) {
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, closeDelayMillis);
    }

    /// Returns a copy setting the cold hover delay in milliseconds.
    public Tooltip openDelayMillis(long millis) {
        if (millis < 0 || millis > Long.MAX_VALUE / 1_000_000) throw new IllegalArgumentException("Invalid delay");
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, millis, closeDelayMillis);
    }

    /// Returns a copy setting the exit delay in milliseconds.
    public Tooltip closeDelayMillis(long millis) {
        if (millis < 0 || millis > Long.MAX_VALUE / 1_000_000) throw new IllegalArgumentException("Invalid delay");
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, millis);
    }

    @Override
    protected Widget createWidget() {
        var tooltip = textSignal != null
                ? TooltipWidget.of(target.materialize(), textSignal::get)
                : TooltipWidget.of(target.materialize(), text);
        if (showAccelerator != null) tooltip.showAccelerator(showAccelerator);
        if (placement != null) tooltip.placement(placement);
        if (shortcut != null) tooltip.shortcut(shortcut);
        if (openDelayMillis != null) tooltip.openDelayMillis(openDelayMillis);
        if (closeDelayMillis != null) tooltip.closeDelayMillis(closeDelayMillis);
        return tooltip;
    }
}
