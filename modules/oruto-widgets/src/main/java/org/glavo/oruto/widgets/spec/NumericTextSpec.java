package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.NumericText;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link NumericText}.
@NotNullByDefault
public final class NumericTextSpec extends AbstractWidgetSpec<NumericTextSpec> {
    /// Static formatted text when {@link #textSignal} is null.
    private final String text;
    /// Optional reactive formatted text source.
    private final @Nullable ReadableSignal<String> textSignal;

    /// Constructs a numeric text spec.
    private NumericTextSpec(WidgetModifiers modifiers, String text, @Nullable ReadableSignal<String> textSignal) {
        super(modifiers);
        this.text = text;
        this.textSignal = textSignal;
    }

    /// Creates a static numeric text spec.
    public static NumericTextSpec of(String text) {
        return new NumericTextSpec(WidgetModifiers.EMPTY, Objects.requireNonNull(text, "text"), null);
    }

    /// Creates a reactive numeric text spec bound to {@code signal}.
    public static NumericTextSpec of(ReadableSignal<String> signal) {
        return new NumericTextSpec(WidgetModifiers.EMPTY, "", Objects.requireNonNull(signal, "signal"));
    }

    @Override
    protected NumericTextSpec withModifiers(WidgetModifiers next) {
        return new NumericTextSpec(next, text, textSignal);
    }

    @Override
    protected Widget createWidget() {
        return textSignal != null ? NumericText.bind(textSignal::get) : NumericText.of(text);
    }
}
