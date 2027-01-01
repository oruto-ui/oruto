package org.glavo.oruto.widgets;

import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Read-only choices with type-ahead and a non-modal inline popup.
@NotNullByDefault
public final class ComboBoxWidget<T> extends PopupChoice<ComboBoxWidget<T>>
        implements org.glavo.oruto.core.focus.FocusEditable {
    @Override public boolean supportsEditMode(@Nullable org.glavo.oruto.core.control.PartId part) {
        return part == null && !SkinDrawing.isEffectivelyDisabled(this) && !options.isEmpty();
    }

    @Override public EditModeTrigger editModeTrigger(@Nullable org.glavo.oruto.core.control.PartId part) {
        return EditModeTrigger.ROTARY_ONLY;
    }

    @Override public boolean handleEditStep(@Nullable org.glavo.oruto.core.control.PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        if (delta == 0) return true;
        int current = Math.max(0, selectedIndex());
        int next = Math.clamp(current + delta, 0, options.size() - 1);
        choose(next);
        return true;
    }
    /// Immutable logical values.
    private final @Unmodifiable List<T> options;
    /// Internal selection for uncontrolled hosts.
    private final Signal<T> local;
    /// Authoritative selection.
    private final ReadableSignal<T> selected;
    /// Selection request sink.
    private Consumer<T> listener;

    /// Captures a copy of the options.
    private ComboBoxWidget(List<T> items, Function<T, String> label, T initial, @Nullable ReadableSignal<T> source,
                     Consumer<T> listener) {
        super(items.stream().map(label).toList(), true);
        options = List.copyOf(items);
        if (!options.contains(initial) || new HashSet<>(options).size() != items.size())
            throw new IllegalArgumentException("Invalid selection or duplicate option");
        local = Signal.of(initial);
        selected = source == null ? local : source;
        this.listener = listener;
        semanticName("Choices");
    }

    /// Uses each value's string representation.
    public static <T> ComboBoxWidget<T> of(List<T> items, T initial) {
        return of(items, Object::toString, initial);
    }

    /// Creates locally managed choices with custom labels.
    public static <T> ComboBoxWidget<T> of(List<T> items, Function<T, String> label, T initial) {
        return new ComboBoxWidget<>(items, label, initial, null, value -> {});
    }

    /// Proposes changes to the owner without writing back to the source.
    public static <T> ComboBoxWidget<T> controlled(List<T> items, Function<T, String> label, ReadableSignal<T> source,
                                              Consumer<T> listener) {
        return new ComboBoxWidget<>(items, label, source.peek(), source, listener);
    }

    /// Replaces the current selection listener.
    public ComboBoxWidget<T> onChange(Consumer<T> listener) {
        checkMutation();
        this.listener = Objects.requireNonNull(listener);
        return this;
    }

    /// Reads the committed choice.
    public T value() { return selected.peek(); }

    /// Refreshes the trigger when an owner accepts a selection without relayout.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(selected::get);
    }

    /// Index of the accepted option.
    @Override int selectedIndex() { return options.indexOf(value()); }

    /// Label for the trigger.
    @Override String caption() { return selectedIndex() < 0 ? "" : labels.get(selectedIndex()); }

    /// Commits only changed values.
    @Override void choose(int i) {
        T next = options.get(i);
        if (next.equals(value())) return;
        if (selected == local) local.set(next);
        listener.accept(next);
    }
}
