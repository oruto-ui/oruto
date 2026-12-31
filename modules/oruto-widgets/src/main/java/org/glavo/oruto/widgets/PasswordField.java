package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link PasswordFieldWidget}.
@NotNullByDefault
public final class PasswordField extends AbstractWidgetSpec<PasswordField> {
    /// Initial value when uncontrolled.
    private final String initialText;
    /// Optional authoritative text signal when controlled.
    private final @Nullable ReadableSignal<String> source;
    /// Optional change callback.
    private final @Nullable Consumer<String> onChange;
    /// Optional submit callback.
    private final @Nullable Runnable onSubmit;
    /// Optional placeholder text.
    private final @Nullable String placeholder;
    /// Optional size density.
    private final @Nullable ControlSize size;
    /// Optional read-only flag.
    private final @Nullable Boolean readOnly;
    /// Optional reactive invalid flag.
    private final @Nullable ReadableBooleanSignal invalid;

    /// Full immutable constructor.
    private PasswordField(
            WidgetModifiers modifiers,
            String initialText,
            @Nullable ReadableSignal<String> source,
            @Nullable Consumer<String> onChange,
            @Nullable Runnable onSubmit,
            @Nullable String placeholder,
            @Nullable ControlSize size,
            @Nullable Boolean readOnly,
            @Nullable ReadableBooleanSignal invalid
    ) {
        super(modifiers);
        this.initialText = Objects.requireNonNull(initialText, "initialText");
        this.source = source;
        this.onChange = onChange;
        this.onSubmit = onSubmit;
        this.placeholder = placeholder;
        this.size = size;
        this.readOnly = readOnly;
        this.invalid = invalid;
    }

    /// Creates an empty uncontrolled password field.
    public static PasswordField create() {
        return of("");
    }

    /// Creates an uncontrolled password field seeded with {@code initial}.
    public static PasswordField of(String initial) {
        return new PasswordField(WidgetModifiers.EMPTY, initial, null, null, null, null, null, null, null);
    }

    /// Creates a password field bound to {@code controller}.
    public static PasswordField of(TextInputController controller) {
        Objects.requireNonNull(controller, "controller");
        return controlled(controller.textSignal(), controller::setText);
    }

    /// Creates a controlled password field synchronized with {@code source}.
    public static PasswordField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new PasswordField(WidgetModifiers.EMPTY, "",
                Objects.requireNonNull(source, "source"),
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null);
    }

    @Override
    protected PasswordField withModifiers(WidgetModifiers next) {
        return new PasswordField(next, initialText, source, onChange, onSubmit, placeholder, size, readOnly, invalid);
    }

    /// Returns a copy setting placeholder text.
    public PasswordField placeholder(@Nullable String placeholder) {
        return new PasswordField(modifiers, initialText, source, onChange, onSubmit, placeholder, size, readOnly, invalid);
    }

    /// Returns a copy setting control density size.
    public PasswordField size(ControlSize size) {
        return new PasswordField(modifiers, initialText, source, onChange, onSubmit, placeholder,
                Objects.requireNonNull(size, "size"), readOnly, invalid);
    }

    /// Returns a copy toggling read-only editing.
    public PasswordField readOnly(boolean enabled) {
        return new PasswordField(modifiers, initialText, source, onChange, onSubmit, placeholder, size, enabled, invalid);
    }

    /// Returns a copy setting static invalid state.
    public PasswordField invalid(boolean value) {
        return invalid(org.glavo.oruto.base.reactive.Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public PasswordField invalid(ReadableBooleanSignal signal) {
        return new PasswordField(modifiers, initialText, source, onChange, onSubmit, placeholder, size, readOnly,
                Objects.requireNonNull(signal, "signal"));
    }

    /// Returns a copy registering a text change callback.
    public PasswordField onChange(Consumer<String> listener) {
        return new PasswordField(modifiers, initialText, source, Objects.requireNonNull(listener, "listener"),
                onSubmit, placeholder, size, readOnly, invalid);
    }

    /// Returns a copy registering a submit callback.
    public PasswordField onSubmit(Runnable action) {
        return new PasswordField(modifiers, initialText, source, onChange, Objects.requireNonNull(action, "action"),
                placeholder, size, readOnly, invalid);
    }

    @Override
    protected Widget createWidget() {
        var field = source != null
                ? PasswordFieldWidget.controlled(source, Objects.requireNonNull(onChange))
                : PasswordFieldWidget.of(initialText);
        if (source == null && onChange != null) field.onChange(onChange);
        if (onSubmit != null) field.onSubmit(onSubmit);
        if (placeholder != null) field.placeholder(placeholder);
        if (size != null) field.size(size);
        if (readOnly != null) field.readOnly(readOnly);
        if (invalid != null) {
            var inv = invalid;
            field.invalid(new ReadableSignal<>() {
                @Override public Boolean get() { return inv.get(); }
                @Override public Boolean peek() { return inv.peek(); }
            });
        }
        return field;
    }
}
