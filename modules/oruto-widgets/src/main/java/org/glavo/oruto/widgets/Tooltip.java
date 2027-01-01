package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for plain and rich {@link TooltipWidget}.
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
    /// Whether rich mode is enabled.
    private final boolean rich;
    /// Optional subhead for rich tooltips.
    private final @Nullable String subhead;
    /// Optional interactive actions for rich tooltips.
    private final @Unmodifiable List<TooltipAction> actions;
    /// Whether a rich tooltip persists until explicitly dismissed.
    private final boolean persistent;

    /// Full immutable constructor.
    private Tooltip(WidgetModifiers modifiers, WidgetSpec target, String text,
                    @Nullable ReadableSignal<String> textSignal, @Nullable Boolean showAccelerator,
                    @Nullable TooltipPlacement placement, @Nullable String shortcut,
                    @Nullable Long openDelayMillis, @Nullable Long closeDelayMillis,
                    boolean rich, @Nullable String subhead, @Unmodifiable List<TooltipAction> actions,
                    boolean persistent) {
        super(modifiers);
        this.target = Objects.requireNonNull(target, "target");
        this.text = text;
        this.textSignal = textSignal;
        this.showAccelerator = showAccelerator;
        this.placement = placement;
        this.shortcut = shortcut;
        this.openDelayMillis = openDelayMillis;
        this.closeDelayMillis = closeDelayMillis;
        this.rich = rich;
        this.subhead = subhead;
        this.actions = actions;
        this.persistent = persistent;
    }

    /// Creates a plain tooltip spec with static text.
    public static Tooltip of(WidgetSpec target, String text) {
        return new Tooltip(WidgetModifiers.EMPTY, target, Objects.requireNonNull(text, "text"),
                null, null, null, null, null, null, false, null, List.of(), false);
    }

    /// Creates a plain tooltip spec with reactive text.
    public static Tooltip of(WidgetSpec target, ReadableSignal<String> text) {
        return new Tooltip(WidgetModifiers.EMPTY, target, "", Objects.requireNonNull(text, "text"),
                null, null, null, null, null, false, null, List.of(), false);
    }

    /// Creates a rich tooltip spec with static body copy.
    public static Tooltip rich(WidgetSpec target, String body) {
        return new Tooltip(WidgetModifiers.EMPTY, target, Objects.requireNonNull(body, "body"),
                null, null, null, null, null, null, true, null, List.of(), false);
    }

    /// Creates a rich tooltip spec with reactive body copy.
    public static Tooltip rich(WidgetSpec target, ReadableSignal<String> body) {
        return new Tooltip(WidgetModifiers.EMPTY, target, "", Objects.requireNonNull(body, "body"),
                null, null, null, null, null, true, null, List.of(), false);
    }

    @Override
    protected Tooltip withModifiers(WidgetModifiers next) {
        return new Tooltip(next, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, closeDelayMillis, rich, subhead, actions, persistent);
    }

    /// Returns a copy toggling accelerator hint display.
    public Tooltip showAccelerator(boolean enabled) {
        return new Tooltip(modifiers, target, text, textSignal, enabled, placement,
                shortcut, openDelayMillis, closeDelayMillis, rich, subhead, actions, persistent);
    }

    /// Returns a copy setting the preferred tooltip {@code placement}.
    public Tooltip placement(TooltipPlacement placement) {
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator,
                Objects.requireNonNull(placement, "placement"), shortcut, openDelayMillis, closeDelayMillis,
                rich, subhead, actions, persistent);
    }

    /// Returns a copy setting an explicit keyboard {@code shortcut} hint.
    public Tooltip shortcut(@Nullable String shortcut) {
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, closeDelayMillis, rich, subhead, actions, persistent);
    }

    /// Returns a copy setting the cold hover delay in milliseconds.
    public Tooltip openDelayMillis(long millis) {
        if (millis < 0 || millis > Long.MAX_VALUE / 1_000_000) throw new IllegalArgumentException("Invalid delay");
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, millis, closeDelayMillis, rich, subhead, actions, persistent);
    }

    /// Returns a copy setting the exit delay in milliseconds.
    public Tooltip closeDelayMillis(long millis) {
        if (millis < 0 || millis > Long.MAX_VALUE / 1_000_000) throw new IllegalArgumentException("Invalid delay");
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, millis, rich, subhead, actions, persistent);
    }

    /// Returns a copy setting an optional subhead for rich tooltips.
    public Tooltip subhead(@Nullable String value) {
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, closeDelayMillis,
                rich || (value != null && !value.isEmpty()), value, actions, persistent);
    }

    /// Returns a copy attaching interactive actions to a rich tooltip.
    public Tooltip actions(List<TooltipAction> values) {
        var copy = List.copyOf(Objects.requireNonNull(values, "values"));
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, closeDelayMillis,
                rich || !copy.isEmpty(), subhead, copy, persistent);
    }

    /// Returns a copy keeping a rich tooltip open until explicit dismissal.
    public Tooltip persistent(boolean value) {
        return new Tooltip(modifiers, target, text, textSignal, showAccelerator, placement,
                shortcut, openDelayMillis, closeDelayMillis, rich, subhead, actions, value);
    }

    @Override
    protected Widget createWidget() {
        var tooltip = textSignal != null
                ? TooltipWidget.of(target.materialize(), textSignal::get)
                : TooltipWidget.of(target.materialize(), text);
        if (rich) tooltip.rich(true);
        if (subhead != null) tooltip.subhead(subhead);
        if (!actions.isEmpty()) tooltip.actions(actions);
        if (persistent) tooltip.persistent(true);
        if (showAccelerator != null) tooltip.showAccelerator(showAccelerator);
        if (placement != null) tooltip.placement(placement);
        if (shortcut != null) tooltip.shortcut(shortcut);
        if (openDelayMillis != null) tooltip.openDelayMillis(openDelayMillis);
        if (closeDelayMillis != null) tooltip.closeDelayMillis(closeDelayMillis);
        return tooltip;
    }
}
