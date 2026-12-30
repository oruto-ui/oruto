package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link PasswordFieldWidget}.
@NotNullByDefault
public final class PasswordField extends AbstractWidgetSpec<PasswordField> {
    /// Initial value when uncontrolled.
    private final String initialText;
    /// Optional authoritative text signal when controlled.
    private final @Nullable ReadableSignal<String> source;
    /// Change callback when controlled.
    private final @Nullable Consumer<String> onChange;
    /// Optional placeholder text.
    private final @Nullable String placeholder;

    /// Full immutable constructor.
    private PasswordField(
            WidgetModifiers modifiers,
            String initialText,
            @Nullable ReadableSignal<String> source,
            @Nullable Consumer<String> onChange,
            @Nullable String placeholder
    ) {
        super(modifiers);
        this.initialText = Objects.requireNonNull(initialText, "initialText");
        this.source = source;
        this.onChange = onChange;
        this.placeholder = placeholder;
    }

    /// Creates an empty uncontrolled password field.
    public static PasswordField create() {
        return of("");
    }

    /// Creates an uncontrolled password field seeded with {@code initial}.
    public static PasswordField of(String initial) {
        return new PasswordField(WidgetModifiers.EMPTY, initial, null, null, null);
    }

    /// Creates a controlled password field synchronized with {@code source}.
    public static PasswordField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new PasswordField(WidgetModifiers.EMPTY, "",
                Objects.requireNonNull(source, "source"),
                Objects.requireNonNull(onChange, "onChange"), null);
    }

    @Override
    protected PasswordField withModifiers(WidgetModifiers next) {
        return new PasswordField(next, initialText, source, onChange, placeholder);
    }

    /// Returns a copy setting placeholder text.
    public PasswordField placeholder(@Nullable String placeholder) {
        return new PasswordField(modifiers, initialText, source, onChange, placeholder);
    }

    @Override
    protected Widget createWidget() {
        var field = source != null
                ? PasswordFieldWidget.controlled(source, Objects.requireNonNull(onChange))
                : PasswordFieldWidget.of(initialText);
        if (placeholder != null) field.placeholder(placeholder);
        return field;
    }
}
