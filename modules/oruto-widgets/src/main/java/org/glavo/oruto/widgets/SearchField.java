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

/// Immutable declarative description for {@link SearchFieldWidget}.
@NotNullByDefault
public final class SearchField extends AbstractWidgetSpec<SearchField> {
    /// Text source, callbacks and presentation.
    private final FieldOptions options;

    /// Captures the configuration for one immutable specification.
    private SearchField(WidgetModifiers modifiers, FieldOptions options) {
        super(modifiers);
        this.options = options;
    }

    /// Creates an empty uncontrolled search field.
    public static SearchField create() {
        return of("");
    }

    /// Creates an uncontrolled search field seeded with {@code initial}.
    public static SearchField of(String initial) {
        return new SearchField(WidgetModifiers.EMPTY, FieldOptions.of(initial));
    }

    /// Creates a search field bound to {@code controller}.
    public static SearchField of(TextInputController controller) {
        return new SearchField(WidgetModifiers.EMPTY, FieldOptions.of(controller));
    }

    /// Creates a controlled search field synchronized with {@code source}.
    public static SearchField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new SearchField(WidgetModifiers.EMPTY, FieldOptions.controlled(source, onChange));
    }

    @Override
    protected SearchField withModifiers(WidgetModifiers next) {
        return new SearchField(next, options);
    }

    /// Returns a copy setting placeholder text.
    public SearchField placeholder(@Nullable String placeholder) {
        return new SearchField(modifiers, options.placeholder(placeholder));
    }

    /// Returns a copy setting control density size.
    public SearchField size(ControlSize size) {
        return new SearchField(modifiers, options.size(size));
    }

    /// Returns a copy toggling read-only editing.
    public SearchField readOnly(boolean enabled) {
        return new SearchField(modifiers, options.readOnly(enabled));
    }

    /// Returns a copy setting static invalid state.
    public SearchField invalid(boolean value) {
        return invalid(org.glavo.oruto.base.reactive.Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public SearchField invalid(ReadableBooleanSignal signal) {
        return new SearchField(modifiers, options.invalid(signal));
    }

    /// Returns a copy registering a text change callback.
    public SearchField onChange(Consumer<String> listener) {
        return new SearchField(modifiers, options.onChange(listener));
    }

    /// Returns a copy registering a submit callback.
    public SearchField onSubmit(Runnable action) {
        return new SearchField(modifiers, options.onSubmit(action));
    }

    @Override
    protected Widget createWidget() {
        return options.create(SearchFieldWidget::of, SearchFieldWidget::controlled);
    }
}
