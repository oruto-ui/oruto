package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 single-line text field spec backed by {@link M3TextFieldWidget}.
@NotNullByDefault
public final class M3TextField extends AbstractWidgetSpec<M3TextField> {
    /// Visual variant (`OUTLINED` or `FILLED`).
    private final M3TextFieldWidget.Variant variant;
    /// Floating label text.
    private final String label;
    /// Optional supporting helper text.
    private final @Nullable String support;
    /// Optional reactive validation error message.
    private final @Nullable ReadableSignal<@Nullable String> error;
    /// Optional leading icon.
    private final @Nullable StandardIcon leading;
    /// Optional trailing icon.
    private final @Nullable StandardIcon trailing;
    /// Optional clear button flag.
    private final @Nullable Boolean clearable;
    /// Optional advisory max length.
    private final @Nullable Integer maxLength;

    private M3TextField(WidgetModifiers modifiers, M3TextFieldWidget.Variant variant, String label,
                        @Nullable String support, @Nullable ReadableSignal<@Nullable String> error,
                        @Nullable StandardIcon leading, @Nullable StandardIcon trailing,
                        @Nullable Boolean clearable, @Nullable Integer maxLength) {
        super(modifiers);
        this.variant = Objects.requireNonNull(variant, "variant");
        this.label = Objects.requireNonNull(label, "label");
        this.support = support;
        this.error = error;
        this.leading = leading;
        this.trailing = trailing;
        this.clearable = clearable;
        this.maxLength = maxLength;
    }

    /// Creates a Material 3 text field spec.
    public static M3TextField of(M3TextFieldWidget.Variant variant, String label) {
        return new M3TextField(WidgetModifiers.EMPTY, variant, label, null, null, null, null, null, null);
    }

    /// Returns a copy setting helper supporting text.
    public M3TextField supportingText(String text) {
        return new M3TextField(modifiers, variant, label, Objects.requireNonNull(text, "text"),
                error, leading, trailing, clearable, maxLength);
    }

    /// Returns a copy binding a reactive validation error message.
    public M3TextField errorText(ReadableSignal<@Nullable String> signal) {
        return new M3TextField(modifiers, variant, label, support, Objects.requireNonNull(signal, "signal"),
                leading, trailing, clearable, maxLength);
    }

    /// Returns a copy setting a leading icon.
    public M3TextField leadingIcon(@Nullable StandardIcon icon) {
        return new M3TextField(modifiers, variant, label, support, error, icon, trailing, clearable, maxLength);
    }

    /// Returns a copy setting a trailing icon.
    public M3TextField trailingIcon(@Nullable StandardIcon icon) {
        return new M3TextField(modifiers, variant, label, support, error, leading, icon, clearable, maxLength);
    }

    /// Returns a copy toggling a trailing clear action.
    public M3TextField clearable(boolean enabled) {
        return new M3TextField(modifiers, variant, label, support, error, leading, trailing, enabled, maxLength);
    }

    /// Returns a copy setting an advisory character limit counter.
    public M3TextField maxLength(int value) {
        return new M3TextField(modifiers, variant, label, support, error, leading, trailing, clearable, value);
    }

    @Override
    protected M3TextField withModifiers(WidgetModifiers next) {
        return new M3TextField(next, variant, label, support, error, leading, trailing, clearable, maxLength);
    }

    @Override
    protected Widget createWidget() {
        var field = M3TextFieldWidget.of(variant, label);
        if (support != null) field.supportingText(support);
        if (error != null) field.errorText(error);
        if (leading != null) field.leadingIcon(leading);
        if (trailing != null) field.trailingIcon(trailing);
        if (Boolean.TRUE.equals(clearable)) field.clearable();
        if (maxLength != null) field.maxLength(maxLength);
        return field;
    }
}
