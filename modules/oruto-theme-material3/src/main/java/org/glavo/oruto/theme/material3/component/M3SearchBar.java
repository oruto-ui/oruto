package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link M3SearchBarWidget}.
@NotNullByDefault
public final class M3SearchBar extends AbstractWidgetSpec<M3SearchBar> {
    /// Whether inline-editable or a trigger button opening {@link M3SearchView}.
    private final boolean editable;
    /// Placeholder text.
    private final String placeholder;
    /// Activation callback for trigger mode.
    private final @Nullable Runnable onActivate;
    /// Controlled query signal.
    private final ReadableSignal<String> query;
    /// Query change handler.
    private final Consumer<String> onQueryChange;
    /// Optional leading icon override.
    private final @Nullable WidgetSpec leadingIcon;
    /// Optional trailing adornment.
    private final @Nullable WidgetSpec trailing;
    /// Whether Level 3 elevation shadow is enabled.
    private final boolean elevated;
    /// Optional submit handler.
    private final @Nullable Runnable onSubmit;

    private M3SearchBar(WidgetModifiers modifiers, boolean editable, String placeholder,
                        @Nullable Runnable onActivate, ReadableSignal<String> query,
                        Consumer<String> onQueryChange, @Nullable WidgetSpec leadingIcon,
                        @Nullable WidgetSpec trailing, boolean elevated, @Nullable Runnable onSubmit) {
        super(modifiers);
        this.editable = editable;
        this.placeholder = Objects.requireNonNull(placeholder, "placeholder");
        this.onActivate = onActivate;
        this.query = Objects.requireNonNull(query, "query");
        this.onQueryChange = Objects.requireNonNull(onQueryChange, "onQueryChange");
        this.leadingIcon = leadingIcon;
        this.trailing = trailing;
        this.elevated = elevated;
        this.onSubmit = onSubmit;
    }

    /// Creates a non-editable trigger search bar spec opening an {@link M3SearchView}.
    public static M3SearchBar of(String placeholder, Runnable onActivate) {
        return new M3SearchBar(WidgetModifiers.EMPTY, false, placeholder,
                Objects.requireNonNull(onActivate, "onActivate"), Signal.of(""), _ -> {},
                null, null, false, null);
    }

    /// Creates an inline editable pill search bar spec.
    public static M3SearchBar controlled(ReadableSignal<String> query, Consumer<String> onQueryChange) {
        return new M3SearchBar(WidgetModifiers.EMPTY, true, "Search", null,
                query, onQueryChange, null, null, false, null);
    }

    /// Returns a copy updating the placeholder text.
    public M3SearchBar placeholder(String value) {
        return new M3SearchBar(modifiers, editable, Objects.requireNonNull(value, "value"),
                onActivate, query, onQueryChange, leadingIcon, trailing, elevated, onSubmit);
    }

    /// Returns a copy overriding the leading icon.
    public M3SearchBar leadingIcon(@Nullable WidgetSpec value) {
        return new M3SearchBar(modifiers, editable, placeholder, onActivate, query, onQueryChange,
                value, trailing, elevated, onSubmit);
    }

    /// Returns a copy setting the trailing adornment.
    public M3SearchBar trailing(@Nullable WidgetSpec value) {
        return new M3SearchBar(modifiers, editable, placeholder, onActivate, query, onQueryChange,
                leadingIcon, value, elevated, onSubmit);
    }

    /// Returns a copy enabling or disabling Level 3 elevation shadow.
    public M3SearchBar elevated(boolean value) {
        return new M3SearchBar(modifiers, editable, placeholder, onActivate, query, onQueryChange,
                leadingIcon, trailing, value, onSubmit);
    }

    /// Returns a copy attaching an Enter submit callback.
    public M3SearchBar onSubmit(@Nullable Runnable handler) {
        return new M3SearchBar(modifiers, editable, placeholder, onActivate, query, onQueryChange,
                leadingIcon, trailing, elevated, handler);
    }

    @Override
    protected M3SearchBar withModifiers(WidgetModifiers next) {
        return new M3SearchBar(next, editable, placeholder, onActivate, query, onQueryChange,
                leadingIcon, trailing, elevated, onSubmit);
    }

    @Override
    protected Widget createWidget() {
        var bar = editable
                ? M3SearchBarWidget.controlled(query, onQueryChange).placeholder(placeholder)
                : M3SearchBarWidget.trigger(placeholder, Objects.requireNonNull(onActivate));
        if (leadingIcon != null) bar.leadingIcon(leadingIcon.materialize());
        if (trailing != null) bar.trailing(trailing.materialize());
        if (elevated) bar.elevated(true);
        if (onSubmit != null) bar.onSubmit(onSubmit);
        return bar;
    }
}
