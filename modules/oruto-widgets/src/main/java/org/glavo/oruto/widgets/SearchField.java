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

/// Immutable declarative description for {@link SearchFieldWidget}.
@NotNullByDefault
public final class SearchField extends AbstractWidgetSpec<SearchField> {
    /// Initial text when uncontrolled.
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

    /// Full immutable constructor.
    private SearchField(
            WidgetModifiers modifiers,
            String initialText,
            @Nullable TextInputController controller,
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
        this.controller = controller;
        this.source = source;
        this.onChange = onChange;
        this.onSubmit = onSubmit;
        this.placeholder = placeholder;
        this.size = size;
        this.readOnly = readOnly;
        this.invalid = invalid;
    }

    /// Creates an empty uncontrolled search field.
    public static SearchField create() {
        return of("");
    }

    /// Creates an uncontrolled search field seeded with {@code initial}.
    public static SearchField of(String initial) {
        return new SearchField(WidgetModifiers.EMPTY, initial, null, null, null, null, null, null, null, null);
    }

    /// Creates a search field bound to {@code controller}.
    public static SearchField of(TextInputController controller) {
        Objects.requireNonNull(controller, "controller");
        return new SearchField(WidgetModifiers.EMPTY, "", controller, null, null, null, null, null, null, null);
    }

    /// Creates a controlled search field synchronized with {@code source}.
    public static SearchField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new SearchField(WidgetModifiers.EMPTY, "", null,
                Objects.requireNonNull(source, "source"),
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null);
    }

    @Override
    protected SearchField withModifiers(WidgetModifiers next) {
        return new SearchField(next, initialText, controller, source, onChange, onSubmit, placeholder,
                size, readOnly, invalid);
    }

    /// Returns a copy setting placeholder text.
    public SearchField placeholder(@Nullable String placeholder) {
        return new SearchField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                size, readOnly, invalid);
    }

    /// Returns a copy setting control density size.
    public SearchField size(ControlSize size) {
        return new SearchField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                Objects.requireNonNull(size, "size"), readOnly, invalid);
    }

    /// Returns a copy toggling read-only editing.
    public SearchField readOnly(boolean enabled) {
        return new SearchField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                size, enabled, invalid);
    }

    /// Returns a copy setting static invalid state.
    public SearchField invalid(boolean value) {
        return invalid(org.glavo.oruto.base.reactive.Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public SearchField invalid(ReadableBooleanSignal signal) {
        return new SearchField(modifiers, initialText, controller, source, onChange, onSubmit, placeholder,
                size, readOnly, Objects.requireNonNull(signal, "signal"));
    }

    /// Returns a copy registering a text change callback.
    public SearchField onChange(Consumer<String> listener) {
        return new SearchField(modifiers, initialText, controller, source, Objects.requireNonNull(listener, "listener"),
                onSubmit, placeholder, size, readOnly, invalid);
    }

    /// Returns a copy registering a submit callback.
    public SearchField onSubmit(Runnable action) {
        return new SearchField(modifiers, initialText, controller, source, onChange,
                Objects.requireNonNull(action, "action"), placeholder, size, readOnly, invalid);
    }

    @Override
    protected Widget createWidget() {
        SearchFieldWidget field;
        if (controller != null) {
            field = SearchFieldWidget.controlled(controller.textSignal(), controller::acceptEdit);
            controller.attach(field);
        } else if (source != null) {
            field = SearchFieldWidget.controlled(source, Objects.requireNonNull(onChange));
        } else {
            field = SearchFieldWidget.of(initialText);
        }
        if (source == null && onChange != null) field.onChange(onChange);
        if (onSubmit != null) field.onSubmit(onSubmit);
        if (placeholder != null) field.placeholder(placeholder);
        if (size != null) field.size(size);
        if (readOnly != null) field.readOnly(readOnly);
        if (invalid != null) field.invalid(invalid);
        return field;
    }
}
