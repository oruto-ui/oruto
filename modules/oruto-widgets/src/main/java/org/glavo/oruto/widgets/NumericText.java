package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link NumericTextWidget}.
@NotNullByDefault
public final class NumericText extends AbstractWidgetSpec<NumericText> {
    /// Static formatted text when {@link #textSignal} is null.
    private final String text;
    /// Optional reactive formatted text source.
    private final @Nullable ReadableSignal<String> textSignal;

    /// Constructs a numeric text spec.
    private NumericText(WidgetModifiers modifiers, String text, @Nullable ReadableSignal<String> textSignal) {
        super(modifiers);
        this.text = text;
        this.textSignal = textSignal;
    }

    /// Creates a static numeric text spec.
    public static NumericText of(String text) {
        return new NumericText(WidgetModifiers.EMPTY, Objects.requireNonNull(text, "text"), null);
    }

    /// Creates a reactive numeric text spec bound to {@code signal}.
    public static NumericText of(ReadableSignal<String> signal) {
        return new NumericText(WidgetModifiers.EMPTY, "", Objects.requireNonNull(signal, "signal"));
    }

    @Override
    protected NumericText withModifiers(WidgetModifiers next) {
        return new NumericText(next, text, textSignal);
    }

    @Override
    protected Widget createWidget() {
        return textSignal != null ? NumericTextWidget.bind(textSignal::get) : NumericTextWidget.of(text);
    }
}
