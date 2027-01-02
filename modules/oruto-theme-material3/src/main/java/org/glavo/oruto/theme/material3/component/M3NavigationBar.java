package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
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
    /// Optional destination item layout policy.
    private final @Nullable M3NavigationBarItemLayout itemLayout;

    private M3NavigationBar(WidgetModifiers modifiers, List<M3NavigationItem> items,
                            ReadableSignal<String> selectedId, Consumer<String> onSelect,
                            @Nullable M3NavigationBarItemLayout itemLayout) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.itemLayout = itemLayout;
    }

    /// Creates a controlled Material 3 bottom navigation bar spec.
    public static M3NavigationBar controlled(List<M3NavigationItem> items,
                                             ReadableSignal<String> selectedId,
                                             Consumer<String> onSelect) {
        return new M3NavigationBar(WidgetModifiers.EMPTY, items, selectedId, onSelect, null);
    }

    /// Returns a copy configuring item layout mode ({@code VERTICAL}, {@code HORIZONTAL}, or {@code AUTO_RESPONSIVE}).
    public M3NavigationBar itemLayout(M3NavigationBarItemLayout layout) {
        return new M3NavigationBar(modifiers, items, selectedId, onSelect,
                Objects.requireNonNull(layout, "layout"));
    }

    @Override
    protected M3NavigationBar withModifiers(WidgetModifiers next) {
        return new M3NavigationBar(next, items, selectedId, onSelect, itemLayout);
    }

    @Override
    protected Widget createWidget() {
        var bar = M3NavigationBarWidget.controlled(items, selectedId, onSelect);
        if (itemLayout != null) bar.itemLayout(itemLayout);
        return bar;
    }
}
