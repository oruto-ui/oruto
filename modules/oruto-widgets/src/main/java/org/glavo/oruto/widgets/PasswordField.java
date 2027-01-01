package org.glavo.oruto.widgets;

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
    /// Text source, callbacks and presentation.
    private final FieldOptions options;
    /// Whether to offer a password reveal toggle.
    private final boolean revealable;

    /// Captures the configuration for one immutable specification.
    private PasswordField(WidgetModifiers modifiers, FieldOptions options, boolean revealable) {
        super(modifiers);
        this.options = options;
        this.revealable = revealable;
    }

    /// Creates an empty uncontrolled password field.
    public static PasswordField create() {
        return of("");
    }

    /// Creates an uncontrolled password field seeded with {@code initial}.
    public static PasswordField of(String initial) {
        return new PasswordField(WidgetModifiers.EMPTY, FieldOptions.of(initial), true);
    }

    /// Creates a password field bound to {@code controller}.
    public static PasswordField of(TextInputController controller) {
        return new PasswordField(WidgetModifiers.EMPTY, FieldOptions.of(controller), true);
    }

    /// Creates a controlled password field synchronized with {@code source}.
    public static PasswordField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new PasswordField(WidgetModifiers.EMPTY, FieldOptions.controlled(source, onChange), true);
    }

    @Override
    protected PasswordField withModifiers(WidgetModifiers next) {
        return new PasswordField(next, options, revealable);
    }

    /// Returns a copy setting placeholder text.
    public PasswordField placeholder(@Nullable String placeholder) {
        return new PasswordField(modifiers, options.placeholder(placeholder), revealable);
    }

    /// Returns a copy setting control density size.
    public PasswordField size(ControlSize size) {
        return new PasswordField(modifiers, options.size(size), revealable);
    }

    /// Returns a copy toggling read-only editing.
    public PasswordField readOnly(boolean enabled) {
        return new PasswordField(modifiers, options.readOnly(enabled), revealable);
    }

    /// Enables or hides the password reveal toggle.
    public PasswordField revealable(boolean enabled) {
        return new PasswordField(modifiers, options, enabled);
    }

    /// Returns a copy setting static invalid state.
    public PasswordField invalid(boolean value) {
        return invalid(org.glavo.oruto.base.reactive.Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public PasswordField invalid(ReadableBooleanSignal signal) {
        return new PasswordField(modifiers, options.invalid(signal), revealable);
    }

    /// Returns a copy registering a text change callback.
    public PasswordField onChange(Consumer<String> listener) {
        return new PasswordField(modifiers, options.onChange(listener), revealable);
    }

    /// Returns a copy registering a submit callback.
    public PasswordField onSubmit(Runnable action) {
        return new PasswordField(modifiers, options.onSubmit(action), revealable);
    }

    @Override
    protected Widget createWidget() {
        return options.create(PasswordFieldWidget::of, PasswordFieldWidget::controlled).revealable(revealable);
    }
}
