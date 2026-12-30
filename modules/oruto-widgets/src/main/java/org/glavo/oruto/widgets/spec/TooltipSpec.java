package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.Tooltip;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Tooltip}.
@NotNullByDefault
public final class TooltipSpec extends AbstractWidgetSpec<TooltipSpec> {
    /// Target widget wrapped by the tooltip.
    private final WidgetSpec target;
    /// Static text when {@link #textSignal} is null.
    private final String text;
    /// Optional reactive text source.
    private final @Nullable ReadableSignal<String> textSignal;
    /// Optional flag to show keyboard accelerator hint.
    private final @Nullable Boolean showAccelerator;

    /// Full immutable constructor.
    private TooltipSpec(WidgetModifiers modifiers, WidgetSpec target, String text,
                        @Nullable ReadableSignal<String> textSignal, @Nullable Boolean showAccelerator) {
        super(modifiers);
        this.target = Objects.requireNonNull(target, "target");
        this.text = text;
        this.textSignal = textSignal;
        this.showAccelerator = showAccelerator;
    }

    /// Creates a tooltip spec with static text.
    public static TooltipSpec of(WidgetSpec target, String text) {
        return new TooltipSpec(WidgetModifiers.EMPTY, target, Objects.requireNonNull(text, "text"), null, null);
    }

    /// Creates a tooltip spec with reactive text.
    public static TooltipSpec of(WidgetSpec target, ReadableSignal<String> text) {
        return new TooltipSpec(WidgetModifiers.EMPTY, target, "", Objects.requireNonNull(text, "text"), null);
    }

    @Override
    protected TooltipSpec withModifiers(WidgetModifiers next) {
        return new TooltipSpec(next, target, text, textSignal, showAccelerator);
    }

    /// Returns a copy toggling accelerator hint display.
    public TooltipSpec showAccelerator(boolean enabled) {
        return new TooltipSpec(modifiers, target, text, textSignal, enabled);
    }

    @Override
    protected Widget createWidget() {
        var tooltip = textSignal != null
                ? Tooltip.of(target.materialize(), textSignal::get)
                : Tooltip.of(target.materialize(), text);
        if (showAccelerator != null) tooltip.showAccelerator(showAccelerator);
        return tooltip;
    }
}
