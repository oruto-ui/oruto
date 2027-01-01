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
    /// Controller attached for the lifetime of the mounted editor.
    private final @Nullable TextInputController controller;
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
    /// Whether to offer a password reveal toggle.
    private final boolean revealable;

    /// Full immutable constructor.
    private PasswordField(
            WidgetModifiers modifiers,
            String initialText,
            @Nullable TextInputController controller,
            @Nullable ReadableSignal<String> source,
            @Nullable Consumer<String> onChange,
            @Nullable Runnable onSubmit,
            @Nullable String placeholder,
            @Nullable ControlSize size,
            @Nullable Boolean readOnly,
            @Nullable ReadableBooleanSignal invalid,
            boolean revealable
    ) {
        super(modifiers);
        this.initialText = Objects.requireNonNull(initialText, "initialText");
        this.controller = controller;
        this.source = source;
        this.onChange = onChange;
        this.onSubmit = onSubmit;
        this.placeholder = placeholder;
        this.size = size;
        this.readOnly = readOnly;
        this.invalid = invalid;
        this.revealable = revealable;
    }

    /// Creates an empty uncontrolled password field.
    public static PasswordField create() {
        return of("");
    }

    /// Creates an uncontrolled password field seeded with {@code initial}.
    public static PasswordField of(String initial) {
        return new PasswordField(WidgetModifiers.EMPTY, initial, null, null, null, null, null, null, null, null, true);
    }

    /// Creates a password field bound to {@code controller}.
    public static PasswordField of(TextInputController controller) {
        Objects.requireNonNull(controller, "controller");
        return new PasswordField(WidgetModifiers.EMPTY, "", controller, null, null, null, null, null, null, null, true);
    }

    /// Creates a controlled password field synchronized with {@code source}.
    public static PasswordField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new PasswordField(WidgetModifiers.EMPTY, "", null,
                Objects.requireNonNull(source, "source"),
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null, true);
    }

    @Override
    protected PasswordField withModifiers(WidgetModifiers next) {
        return new PasswordField(next, initialText, controller, source, onChange, onSubmit, placeholder,
                size, readOnly, invalid, revealable);
    }

    /// Returns a copy setting placeholder text.
    public PasswordField placeholder(@Nullable String placeholder) {
        return new PasswordField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                size, readOnly, invalid, revealable);
    }

    /// Returns a copy setting control density size.
    public PasswordField size(ControlSize size) {
        return new PasswordField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                Objects.requireNonNull(size, "size"), readOnly, invalid, revealable);
    }

    /// Returns a copy toggling read-only editing.
    public PasswordField readOnly(boolean enabled) {
        return new PasswordField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                size, enabled, invalid, revealable);
    }

    /// Enables or hides the password reveal toggle.
    public PasswordField revealable(boolean enabled) {
        return new PasswordField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                size, readOnly, invalid, enabled);
    }

    /// Returns a copy setting static invalid state.
    public PasswordField invalid(boolean value) {
        return invalid(org.glavo.oruto.base.reactive.Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public PasswordField invalid(ReadableBooleanSignal signal) {
        return new PasswordField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                size, readOnly, Objects.requireNonNull(signal, "signal"), revealable);
    }

    /// Returns a copy registering a text change callback.
    public PasswordField onChange(Consumer<String> listener) {
        return new PasswordField(modifiers, initialText, controller, source, Objects.requireNonNull(listener, "listener"),
                onSubmit, placeholder, size, readOnly, invalid, revealable);
    }

    /// Returns a copy registering a submit callback.
    public PasswordField onSubmit(Runnable action) {
        return new PasswordField(modifiers, initialText, controller, source, onChange,
                Objects.requireNonNull(action, "action"), placeholder, size, readOnly, invalid, revealable);
    }

    @Override
    protected Widget createWidget() {
        PasswordFieldWidget field;
        if (controller != null) {
            field = PasswordFieldWidget.controlled(controller.textSignal(), controller::acceptEdit);
            controller.attach(field);
        } else if (source != null) {
            field = PasswordFieldWidget.controlled(source, Objects.requireNonNull(onChange));
        } else {
            field = PasswordFieldWidget.of(initialText);
        }
        if (source == null && onChange != null) field.onChange(onChange);
        if (onSubmit != null) field.onSubmit(onSubmit);
        if (placeholder != null) field.placeholder(placeholder);
        if (size != null) field.size(size);
        if (readOnly != null) field.readOnly(readOnly);
        if (!revealable) field.revealable(false);
        if (invalid != null) field.invalid(invalid);
        return field;
    }
}
