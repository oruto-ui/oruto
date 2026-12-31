package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link M3SearchViewWidget}.
@NotNullByDefault
public final class M3SearchView<T> extends AbstractWidgetSpec<M3SearchView<T>> {
    /// Active/open signal.
    private final ReadableBooleanSignal active;
    /// Active change handler.
    private final Consumer<Boolean> onActiveChange;
    /// Controlled query signal.
    private final ReadableSignal<String> query;
    /// Query change handler.
    private final Consumer<String> onQueryChange;
    /// Resting anchor bar spec.
    private final WidgetSpec anchorBar;
    /// Presentation mode.
    private final M3SearchViewWidget.Mode mode;
    /// Placeholder text.
    private final String placeholder;
    /// Reactive suggestions list signal.
    private final ReadableSignal<List<M3SearchSuggestion<T>>> suggestions;
    /// Suggestion selection handler.
    private final Consumer<T> onSelect;
    /// Optional empty-state spec.
    private final @Nullable WidgetSpec emptyState;
    /// Optional trailing header adornment.
    private final @Nullable WidgetSpec trailing;
    /// Optional raw query submission callback.
    private final @Nullable Consumer<String> onSubmit;
    /// Preferred docked width in dp.
    private final float dockedWidth;
    /// Maximum docked height in dp.
    private final float dockedMaxHeight;

    private M3SearchView(WidgetModifiers modifiers, ReadableBooleanSignal active, Consumer<Boolean> onActiveChange,
                         ReadableSignal<String> query, Consumer<String> onQueryChange, WidgetSpec anchorBar,
                         M3SearchViewWidget.Mode mode, String placeholder,
                         ReadableSignal<List<M3SearchSuggestion<T>>> suggestions, Consumer<T> onSelect,
                         @Nullable WidgetSpec emptyState, @Nullable WidgetSpec trailing,
                         @Nullable Consumer<String> onSubmit, float dockedWidth, float dockedMaxHeight) {
        super(modifiers);
        this.active = Objects.requireNonNull(active, "active");
        this.onActiveChange = Objects.requireNonNull(onActiveChange, "onActiveChange");
        this.query = Objects.requireNonNull(query, "query");
        this.onQueryChange = Objects.requireNonNull(onQueryChange, "onQueryChange");
        this.anchorBar = Objects.requireNonNull(anchorBar, "anchorBar");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.placeholder = Objects.requireNonNull(placeholder, "placeholder");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.emptyState = emptyState;
        this.trailing = trailing;
        this.onSubmit = onSubmit;
        this.dockedWidth = dockedWidth;
        this.dockedMaxHeight = dockedMaxHeight;
    }

    /// Creates a search view spec anchored to {@code anchorBar}.
    public static <T> M3SearchView<T> of(ReadableBooleanSignal active, Consumer<Boolean> onActiveChange,
                                         ReadableSignal<String> query, Consumer<String> onQueryChange,
                                         WidgetSpec anchorBar) {
        return new M3SearchView<>(WidgetModifiers.EMPTY, active, onActiveChange, query, onQueryChange,
                anchorBar, M3SearchViewWidget.Mode.AUTO, "Search", Signal.of(List.of()), _ -> {},
                null, null, null, 480f, 420f);
    }

    /// Returns a copy selecting the presentation mode.
    public M3SearchView<T> mode(M3SearchViewWidget.Mode value) {
        return new M3SearchView<>(modifiers, active, onActiveChange, query, onQueryChange, anchorBar,
                Objects.requireNonNull(value, "value"), placeholder, suggestions, onSelect,
                emptyState, trailing, onSubmit, dockedWidth, dockedMaxHeight);
    }

    /// Returns a copy setting placeholder text.
    public M3SearchView<T> placeholder(String value) {
        return new M3SearchView<>(modifiers, active, onActiveChange, query, onQueryChange, anchorBar,
                mode, Objects.requireNonNull(value, "value"), suggestions, onSelect,
                emptyState, trailing, onSubmit, dockedWidth, dockedMaxHeight);
    }

    /// Returns a copy binding reactive suggestions and selection callback.
    public M3SearchView<T> suggestions(ReadableSignal<List<M3SearchSuggestion<T>>> signal, Consumer<T> onSelect) {
        return new M3SearchView<>(modifiers, active, onActiveChange, query, onQueryChange, anchorBar,
                mode, placeholder, Objects.requireNonNull(signal, "signal"),
                Objects.requireNonNull(onSelect, "onSelect"),
                emptyState, trailing, onSubmit, dockedWidth, dockedMaxHeight);
    }

    /// Returns a copy setting an optional empty-state widget.
    public M3SearchView<T> emptyState(@Nullable WidgetSpec value) {
        return new M3SearchView<>(modifiers, active, onActiveChange, query, onQueryChange, anchorBar,
                mode, placeholder, suggestions, onSelect, value, trailing, onSubmit, dockedWidth, dockedMaxHeight);
    }

    /// Returns a copy setting an optional trailing header adornment.
    public M3SearchView<T> trailing(@Nullable WidgetSpec value) {
        return new M3SearchView<>(modifiers, active, onActiveChange, query, onQueryChange, anchorBar,
                mode, placeholder, suggestions, onSelect, emptyState, value, onSubmit, dockedWidth, dockedMaxHeight);
    }

    /// Returns a copy registering an Enter submit callback.
    public M3SearchView<T> onSubmit(@Nullable Consumer<String> handler) {
        return new M3SearchView<>(modifiers, active, onActiveChange, query, onQueryChange, anchorBar,
                mode, placeholder, suggestions, onSelect, emptyState, trailing, handler, dockedWidth, dockedMaxHeight);
    }

    /// Returns a copy configuring preferred docked width in dp.
    public M3SearchView<T> dockedWidth(float dp) {
        return new M3SearchView<>(modifiers, active, onActiveChange, query, onQueryChange, anchorBar,
                mode, placeholder, suggestions, onSelect, emptyState, trailing, onSubmit, dp, dockedMaxHeight);
    }

    /// Returns a copy configuring maximum docked height in dp.
    public M3SearchView<T> dockedMaxHeight(float dp) {
        return new M3SearchView<>(modifiers, active, onActiveChange, query, onQueryChange, anchorBar,
                mode, placeholder, suggestions, onSelect, emptyState, trailing, onSubmit, dockedWidth, dp);
    }

    @Override
    protected M3SearchView<T> withModifiers(WidgetModifiers next) {
        return new M3SearchView<>(next, active, onActiveChange, query, onQueryChange, anchorBar,
                mode, placeholder, suggestions, onSelect, emptyState, trailing, onSubmit, dockedWidth, dockedMaxHeight);
    }

    @Override
    protected Widget createWidget() {
        var view = new M3SearchViewWidget<T>(active, onActiveChange, query, onQueryChange, anchorBar.materialize())
                .mode(mode)
                .placeholder(placeholder)
                .suggestions(suggestions, onSelect)
                .dockedWidth(dockedWidth)
                .dockedMaxHeight(dockedMaxHeight);
        if (emptyState != null) view.emptyState(emptyState.materialize());
        if (trailing != null) view.trailing(trailing.materialize());
        if (onSubmit != null) view.onSubmit(onSubmit);
        return view;
    }
}
