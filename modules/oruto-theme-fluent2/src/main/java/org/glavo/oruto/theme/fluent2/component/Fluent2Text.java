package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Fluent 2 text spec applying WinUI 3 typography ramp metrics and respecting {@code TEXT_SCALE}.
@NotNullByDefault
public final class Fluent2Text extends AbstractWidgetSpec<Fluent2Text> {
    /// Static text content when {@link #signal} is null.
    private final @Nullable String staticText;
    /// Reactive text content when non-null.
    private final @Nullable ReadableSignal<String> signal;
    /// Fluent 2 type scale role.
    private final Fluent2TypeScale scale;
    /// Whether to use muted secondary ink when {@link #color} is unset.
    private final boolean muted;
    /// Optional explicit color override.
    private final @Nullable Color color;
    /// Whether text wraps across lines.
    private final boolean wrap;

    private Fluent2Text(WidgetModifiers modifiers, @Nullable String staticText,
                        @Nullable ReadableSignal<String> signal, Fluent2TypeScale scale,
                        boolean muted, @Nullable Color color, boolean wrap) {
        super(modifiers);
        this.staticText = staticText;
        this.signal = signal;
        this.scale = Objects.requireNonNull(scale, "scale");
        this.muted = muted;
        this.color = color;
        this.wrap = wrap;
    }

    /// Creates a Fluent 2 text label using {@link Fluent2TypeScale#BODY}.
    public static Fluent2Text of(String text) {
        return of(text, Fluent2TypeScale.BODY);
    }

    /// Creates a Fluent 2 text label at the requested {@link Fluent2TypeScale}.
    public static Fluent2Text of(String text, Fluent2TypeScale scale) {
        return new Fluent2Text(WidgetModifiers.EMPTY, Objects.requireNonNull(text, "text"), null, scale, false, null, true);
    }

    /// Creates a reactive Fluent 2 text label bound to {@code signal}.
    public static Fluent2Text of(ReadableSignal<String> signal, Fluent2TypeScale scale) {
        return new Fluent2Text(WidgetModifiers.EMPTY, null, Objects.requireNonNull(signal, "signal"), scale, false, null, true);
    }

    /// Returns a copy styled with secondary muted foreground ink.
    public Fluent2Text muted(boolean value) {
        return new Fluent2Text(modifiers, staticText, signal, scale, value, color, wrap);
    }

    /// Returns a copy with an explicit foreground color override.
    public Fluent2Text color(Color value) {
        return new Fluent2Text(modifiers, staticText, signal, scale, muted, Objects.requireNonNull(value, "value"), wrap);
    }

    /// Returns a copy controlling line wrapping.
    public Fluent2Text wrap(boolean value) {
        return new Fluent2Text(modifiers, staticText, signal, scale, muted, color, value);
    }

    @Override
    protected Fluent2Text withModifiers(WidgetModifiers next) {
        return new Fluent2Text(next, staticText, signal, scale, muted, color, wrap);
    }

    @Override
    protected Widget createWidget() {
        var widget = signal != null ? TextWidget.bind(signal::get) : TextWidget.of(Objects.requireNonNull(staticText));
        widget.lineHeightMultiplier(scale.lineHeightRatio());
        if (!wrap) widget.maxLines(1);
        widget.style(s -> {
            s.fontSize(scale.fontSize());
            s.fontWeight(scale.fontWeight());
            if (color != null) {
                s.foreground(color);
            } else {
                s.bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(widget.environment()).palette();
                    return muted ? p.textSecondary() : p.textPrimary();
                });
            }
        });
        return widget;
    }
}
