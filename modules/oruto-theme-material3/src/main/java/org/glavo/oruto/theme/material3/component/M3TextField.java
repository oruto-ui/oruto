package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 single-line and multiline text field spec backed by {@link M3TextFieldWidget}.
@NotNullByDefault
public final class M3TextField extends AbstractWidgetSpec<M3TextField> {
    /// Visual variant (`OUTLINED` or `FILLED`).
    private final M3TextFieldVariant variant;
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
    /// Optional inline prefix text shown when the floating label is elevated.
    private final @Nullable String prefixText;
    /// Optional inline suffix text shown when the floating label is elevated.
    private final @Nullable String suffixText;
    /// Optional minimum visible lines enabling multiline mode when positive.
    private final @Nullable Integer minLines;
    /// Optional maximum visible lines (`0` for unbounded growth).
    private final @Nullable Integer maxLines;
    /// Optional read-only flag.
    private final @Nullable Boolean readOnly;

    private M3TextField(WidgetModifiers modifiers, M3TextFieldVariant variant, String label,
                        @Nullable String support, @Nullable ReadableSignal<@Nullable String> error,
                        @Nullable StandardIcon leading, @Nullable StandardIcon trailing,
                        @Nullable Boolean clearable, @Nullable Integer maxLength,
                        @Nullable String prefixText, @Nullable String suffixText,
                        @Nullable Integer minLines, @Nullable Integer maxLines, @Nullable Boolean readOnly) {
        super(modifiers);
        this.variant = Objects.requireNonNull(variant, "variant");
        this.label = Objects.requireNonNull(label, "label");
        this.support = support;
        this.error = error;
        this.leading = leading;
        this.trailing = trailing;
        this.clearable = clearable;
        this.maxLength = maxLength;
        this.prefixText = prefixText;
        this.suffixText = suffixText;
        this.minLines = minLines;
        this.maxLines = maxLines;
        this.readOnly = readOnly;
    }

    /// Creates a Material 3 single-line text field spec.
    public static M3TextField of(M3TextFieldVariant variant, String label) {
        return new M3TextField(WidgetModifiers.EMPTY, variant, label, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    /// Creates a Material 3 multiline text field spec defaulting to `minLines = 3`, `maxLines = 6`.
    public static M3TextField multiline(M3TextFieldVariant variant, String label) {
        return multiline(variant, label, 3, 6);
    }

    /// Creates a Material 3 multiline text field spec with explicit line bounds (`maxLines == 0` for unbounded).
    public static M3TextField multiline(M3TextFieldVariant variant, String label, int minLines, int maxLines) {
        if (minLines < 1) throw new IllegalArgumentException("minLines must be >= 1: " + minLines);
        if (maxLines != 0 && maxLines < minLines) {
            throw new IllegalArgumentException("maxLines must be 0 (unbounded) or >= minLines: " + maxLines);
        }
        return new M3TextField(WidgetModifiers.EMPTY, variant, label, null, null, null, null, null, null,
                null, null, minLines, maxLines, null);
    }

    /// Returns a copy enabling multiline editing across `minLines..maxLines` (`maxLines == 0` for unbounded).
    public M3TextField multiline(int minLines, int maxLines) {
        if (minLines < 1) throw new IllegalArgumentException("minLines must be >= 1: " + minLines);
        if (maxLines != 0 && maxLines < minLines) {
            throw new IllegalArgumentException("maxLines must be 0 (unbounded) or >= minLines: " + maxLines);
        }
        return new M3TextField(modifiers, variant, label, support, error, leading, trailing, clearable, maxLength,
                prefixText, suffixText, minLines, maxLines, readOnly);
    }

    /// Returns a copy setting inline prefix text displayed when the floating label is elevated.
    public M3TextField prefixText(@Nullable String text) {
        return new M3TextField(modifiers, variant, label, support, error, leading, trailing, clearable, maxLength,
                text, suffixText, minLines, maxLines, readOnly);
    }

    /// Returns a copy setting inline suffix text displayed when the floating label is elevated.
    public M3TextField suffixText(@Nullable String text) {
        return new M3TextField(modifiers, variant, label, support, error, leading, trailing, clearable, maxLength,
                prefixText, text, minLines, maxLines, readOnly);
    }

    /// Returns a copy setting read-only editing state.
    public M3TextField readOnly(boolean enabled) {
        return new M3TextField(modifiers, variant, label, support, error, leading, trailing, clearable, maxLength,
                prefixText, suffixText, minLines, maxLines, enabled);
    }

    /// Returns a copy setting helper supporting text.
    public M3TextField supportingText(String text) {
        return new M3TextField(modifiers, variant, label, Objects.requireNonNull(text, "text"),
                error, leading, trailing, clearable, maxLength, prefixText, suffixText, minLines, maxLines, readOnly);
    }

    /// Returns a copy binding a reactive validation error message.
    public M3TextField errorText(ReadableSignal<@Nullable String> signal) {
        return new M3TextField(modifiers, variant, label, support, Objects.requireNonNull(signal, "signal"),
                leading, trailing, clearable, maxLength, prefixText, suffixText, minLines, maxLines, readOnly);
    }

    /// Returns a copy setting a leading icon.
    public M3TextField leadingIcon(@Nullable StandardIcon icon) {
        return new M3TextField(modifiers, variant, label, support, error, icon, trailing, clearable, maxLength,
                prefixText, suffixText, minLines, maxLines, readOnly);
    }

    /// Returns a copy setting a trailing icon.
    public M3TextField trailingIcon(@Nullable StandardIcon icon) {
        return new M3TextField(modifiers, variant, label, support, error, leading, icon, clearable, maxLength,
                prefixText, suffixText, minLines, maxLines, readOnly);
    }

    /// Returns a copy toggling a trailing clear action.
    public M3TextField clearable(boolean enabled) {
        return new M3TextField(modifiers, variant, label, support, error, leading, trailing, enabled, maxLength,
                prefixText, suffixText, minLines, maxLines, readOnly);
    }

    /// Returns a copy setting an advisory character limit counter.
    public M3TextField maxLength(int value) {
        return new M3TextField(modifiers, variant, label, support, error, leading, trailing, clearable, value,
                prefixText, suffixText, minLines, maxLines, readOnly);
    }

    @Override
    protected M3TextField withModifiers(WidgetModifiers next) {
        return new M3TextField(next, variant, label, support, error, leading, trailing, clearable, maxLength,
                prefixText, suffixText, minLines, maxLines, readOnly);
    }

    @Override
    protected Widget createWidget() {
        var field = minLines != null
                ? M3TextFieldWidget.multiline(variant, label, minLines, maxLines != null ? maxLines : 6)
                : M3TextFieldWidget.of(variant, label);
        if (support != null) field.supportingText(support);
        if (error != null) field.errorText(error);
        if (leading != null) field.leadingIcon(leading);
        if (trailing != null) field.trailingIcon(trailing);
        if (prefixText != null) field.prefixText(prefixText);
        if (suffixText != null) field.suffixText(suffixText);
        if (Boolean.TRUE.equals(clearable)) field.clearable();
        if (maxLength != null) field.maxLength(maxLength);
        if (Boolean.TRUE.equals(readOnly)) field.readOnly(true);
        return field;
    }
}
