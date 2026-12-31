package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 text spec backed by {@link Material3TypeScale}, symmetric with {@code Fluent2Text}.
@NotNullByDefault
public final class M3Text extends AbstractWidgetSpec<M3Text> {
    /// Static text content when {@link #signal} is null.
    private final @Nullable String staticText;
    /// Reactive text content when non-null.
    private final @Nullable ReadableSignal<String> signal;
    /// Type role selector against {@link Material3TypeScale}.
    private final Function<Material3TypeScale, Material3TypeScale.TypeRole> roleSelector;
    /// Whether to use `onSurfaceVariant` secondary ink when {@link #color} is unset.
    private final boolean muted;
    /// Optional explicit foreground color override.
    private final @Nullable Color color;
    /// Whether text wraps across lines.
    private final boolean wrap;

    private M3Text(WidgetModifiers modifiers, @Nullable String staticText,
                   @Nullable ReadableSignal<String> signal,
                   Function<Material3TypeScale, Material3TypeScale.TypeRole> roleSelector,
                   boolean muted, @Nullable Color color, boolean wrap) {
        super(modifiers);
        this.staticText = staticText;
        this.signal = signal;
        this.roleSelector = Objects.requireNonNull(roleSelector, "roleSelector");
        this.muted = muted;
        this.color = color;
        this.wrap = wrap;
    }

    /// Creates a body-medium Material 3 text spec.
    public static M3Text of(String text) {
        return of(text, Material3TypeScale::bodyMedium);
    }

    /// Creates a Material 3 text spec using the supplied {@link Material3TypeScale} role.
    public static M3Text of(String text, Function<Material3TypeScale, Material3TypeScale.TypeRole> role) {
        return new M3Text(WidgetModifiers.EMPTY, Objects.requireNonNull(text, "text"), null, role, false, null, true);
    }

    /// Creates a reactive Material 3 text spec bound to {@code signal}.
    public static M3Text of(ReadableSignal<String> signal,
                            Function<Material3TypeScale, Material3TypeScale.TypeRole> role) {
        return new M3Text(WidgetModifiers.EMPTY, null, Objects.requireNonNull(signal, "signal"), role, false, null, true);
    }

    /// Returns a copy styled with `onSurfaceVariant` secondary ink.
    public M3Text muted(boolean value) {
        return new M3Text(modifiers, staticText, signal, roleSelector, value, color, wrap);
    }

    /// Returns a copy with an explicit foreground color override.
    public M3Text color(Color value) {
        return new M3Text(modifiers, staticText, signal, roleSelector, muted,
                Objects.requireNonNull(value, "value"), wrap);
    }

    /// Returns a copy controlling line wrapping.
    public M3Text wrap(boolean value) {
        return new M3Text(modifiers, staticText, signal, roleSelector, muted, color, value);
    }

    @Override
    protected M3Text withModifiers(WidgetModifiers next) {
        return new M3Text(next, staticText, signal, roleSelector, muted, color, wrap);
    }

    @Override
    protected Widget createWidget() {
        var widget = signal != null ? TextWidget.bind(signal::get) : TextWidget.of(Objects.requireNonNull(staticText));
        if (!wrap) widget.maxLines(1);
        M3Typography.apply(widget, roleSelector);
        widget.style(s -> {
            if (color != null) {
                s.foreground(color);
            } else {
                s.bind(StyleKey.FOREGROUND, () -> {
                    var colors = Material3Tokens.from(widget.environment()).colors();
                    return muted ? colors.onSurfaceVariant() : colors.onSurface();
                });
            }
        });
        return widget;
    }
}
