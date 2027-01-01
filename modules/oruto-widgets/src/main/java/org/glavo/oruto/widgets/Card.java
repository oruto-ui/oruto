package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link CardWidget}.
@NotNullByDefault
public final class Card extends AbstractWidgetSpec<Card> {
    /// Card body specification.
    private final WidgetSpec content;
    /// Visual surface treatment variant.
    private final CardVariant variant;
    /// Optional explicit inner padding override.
    private final @Nullable Insets padding;
    /// Optional explicit corner radius override.
    private final float cornerRadius;
    /// Optional click handler enabling interactive card behavior.
    private final @Nullable Runnable onClick;
    /// Optional static selection flag.
    private final @Nullable Boolean selectedStatic;
    /// Optional reactive selection signal.
    private final @Nullable ReadableBooleanSignal selectedSignal;
    /// Optional static enablement flag.
    private final @Nullable Boolean enabledStatic;
    /// Optional reactive enablement signal.
    private final @Nullable ReadableBooleanSignal enabledSignal;

    /// Full immutable constructor.
    private Card(
            WidgetModifiers modifiers,
            WidgetSpec content,
            CardVariant variant,
            @Nullable Insets padding,
            float cornerRadius,
            @Nullable Runnable onClick,
            @Nullable Boolean selectedStatic,
            @Nullable ReadableBooleanSignal selectedSignal,
            @Nullable Boolean enabledStatic,
            @Nullable ReadableBooleanSignal enabledSignal
    ) {
        super(modifiers);
        this.content = Objects.requireNonNull(content, "content");
        this.variant = Objects.requireNonNull(variant, "variant");
        this.padding = padding;
        this.cornerRadius = cornerRadius;
        this.onClick = onClick;
        this.selectedStatic = selectedStatic;
        this.selectedSignal = selectedSignal;
        this.enabledStatic = enabledStatic;
        this.enabledSignal = enabledSignal;
    }

    /// Creates an outlined neutral card wrapping {@code content}.
    public static Card of(WidgetSpec content) {
        return new Card(WidgetModifiers.EMPTY, content, CardVariant.OUTLINED, null, Float.NaN,
                null, null, null, null, null);
    }

    /// Creates an elevated card wrapping {@code content}.
    public static Card elevated(WidgetSpec content) {
        return of(content).variant(CardVariant.ELEVATED);
    }

    /// Creates a tonal filled card wrapping {@code content}.
    public static Card filled(WidgetSpec content) {
        return of(content).variant(CardVariant.FILLED);
    }

    /// Creates an outlined card wrapping {@code content}.
    public static Card outlined(WidgetSpec content) {
        return of(content).variant(CardVariant.OUTLINED);
    }

    @Override
    protected Card withModifiers(WidgetModifiers next) {
        return new Card(next, content, variant, padding, cornerRadius, onClick,
                selectedStatic, selectedSignal, enabledStatic, enabledSignal);
    }

    /// Returns a copy with the specified surface variant.
    public Card variant(CardVariant value) {
        return new Card(modifiers, content, Objects.requireNonNull(value, "value"), padding, cornerRadius, onClick,
                selectedStatic, selectedSignal, enabledStatic, enabledSignal);
    }

    /// Returns a copy setting inner content padding.
    public Card padding(Insets value) {
        return new Card(modifiers, content, variant, Objects.requireNonNull(value, "value"), cornerRadius, onClick,
                selectedStatic, selectedSignal, enabledStatic, enabledSignal);
    }

    /// Returns a copy setting symmetric inline and block inner padding.
    public Card padding(float inline, float block) {
        return padding(Insets.symmetric(inline, block));
    }

    /// Returns a copy overriding the corner radius in logical dp.
    public Card cornerRadius(float value) {
        return new Card(modifiers, content, variant, padding, value, onClick,
                selectedStatic, selectedSignal, enabledStatic, enabledSignal);
    }

    /// Returns a copy attaching a click callback.
    public Card onClick(@Nullable Runnable action) {
        return new Card(modifiers, content, variant, padding, cornerRadius, action,
                selectedStatic, selectedSignal, enabledStatic, enabledSignal);
    }

    /// Returns a copy setting static selection state.
    public Card selected(boolean value) {
        return new Card(modifiers, content, variant, padding, cornerRadius, onClick,
                value, null, enabledStatic, enabledSignal);
    }

    /// Returns a copy binding selection state to a reactive signal.
    public Card selected(ReadableBooleanSignal signal) {
        return new Card(modifiers, content, variant, padding, cornerRadius, onClick,
                null, Objects.requireNonNull(signal, "signal"), enabledStatic, enabledSignal);
    }

    /// Returns a copy setting static enabled state.
    public Card enabled(boolean value) {
        return new Card(modifiers, content, variant, padding, cornerRadius, onClick,
                selectedStatic, selectedSignal, value, null);
    }

    /// Returns a copy binding enabled state to a reactive signal.
    public Card enabled(ReadableBooleanSignal signal) {
        return new Card(modifiers, content, variant, padding, cornerRadius, onClick,
                selectedStatic, selectedSignal, null, Objects.requireNonNull(signal, "signal"));
    }

    @Override
    protected Widget createWidget() {
        var card = CardWidget.of(content, variant, onClick);
        if (padding != null) card.padding(padding);
        if (!Float.isNaN(cornerRadius)) card.cornerRadius(cornerRadius);
        if (selectedSignal != null) card.selected(selectedSignal);
        else if (selectedStatic != null) card.selected(selectedStatic);
        if (enabledSignal != null) card.enabled(enabledSignal);
        else if (enabledStatic != null) card.enabled(enabledStatic);
        return card;
    }
}
