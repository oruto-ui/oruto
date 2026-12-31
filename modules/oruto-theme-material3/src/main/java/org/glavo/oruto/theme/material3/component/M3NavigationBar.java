package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 bottom navigation bar spec backed by {@link M3NavigationBarWidget}.
@NotNullByDefault
public final class M3NavigationBar extends AbstractWidgetSpec<M3NavigationBar> {
    /// Ordered navigation items.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;

    private M3NavigationBar(WidgetModifiers modifiers, List<M3NavigationItem> items,
                            ReadableSignal<String> selectedId, Consumer<String> onSelect) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
    }

    /// Creates a controlled Material 3 bottom navigation bar spec.
    public static M3NavigationBar controlled(List<M3NavigationItem> items,
                                             ReadableSignal<String> selectedId,
                                             Consumer<String> onSelect) {
        return new M3NavigationBar(WidgetModifiers.EMPTY, items, selectedId, onSelect);
    }

    @Override
    protected M3NavigationBar withModifiers(WidgetModifiers next) {
        return new M3NavigationBar(next, items, selectedId, onSelect);
    }

    @Override
    protected Widget createWidget() {
        return M3NavigationBarWidget.controlled(items, selectedId, onSelect);
    }
}
