package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 adaptive navigation scaffold spec backed by {@link M3AdaptiveNavigationScaffoldWidget}.
@NotNullByDefault
public final class M3AdaptiveNavigationScaffold extends AbstractWidgetSpec<M3AdaptiveNavigationScaffold> {
    /// Factory supplying navigation items per breakpoint branch.
    private final Supplier<List<M3NavigationItem>> itemsFactory;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;
    /// Body content factory per breakpoint branch.
    private final Supplier<WidgetSpec> bodyFactory;
    /// Optional top app bar factory.
    private final @Nullable Supplier<WidgetSpec> topBarFactory;
    /// Optional floating action button factory.
    private final @Nullable Supplier<WidgetSpec> fabFactory;

    private M3AdaptiveNavigationScaffold(WidgetModifiers modifiers,
                                         Supplier<List<M3NavigationItem>> itemsFactory,
                                         ReadableSignal<String> selectedId,
                                         Consumer<String> onSelect,
                                         Supplier<WidgetSpec> bodyFactory,
                                         @Nullable Supplier<WidgetSpec> topBarFactory,
                                         @Nullable Supplier<WidgetSpec> fabFactory) {
        super(modifiers);
        this.itemsFactory = Objects.requireNonNull(itemsFactory, "itemsFactory");
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.bodyFactory = Objects.requireNonNull(bodyFactory, "bodyFactory");
        this.topBarFactory = topBarFactory;
        this.fabFactory = fabFactory;
    }

    /// Creates an adaptive Material 3 navigation scaffold spec from a static list of destinations.
    public static M3AdaptiveNavigationScaffold of(List<M3NavigationItem> items,
                                                  ReadableSignal<String> selectedId,
                                                  Consumer<String> onSelect,
                                                  Supplier<WidgetSpec> bodyFactory) {
        var copy = List.copyOf(Objects.requireNonNull(items, "items"));
        return of(() -> copy, selectedId, onSelect, bodyFactory);
    }

    /// Creates an adaptive Material 3 navigation scaffold spec.
    public static M3AdaptiveNavigationScaffold of(Supplier<List<M3NavigationItem>> itemsFactory,
                                                  ReadableSignal<String> selectedId,
                                                  Consumer<String> onSelect,
                                                  Supplier<WidgetSpec> bodyFactory) {
        return new M3AdaptiveNavigationScaffold(WidgetModifiers.EMPTY,
                itemsFactory, selectedId, onSelect, bodyFactory, null, null);
    }

    /// Returns a copy configuring a top app bar factory.
    public M3AdaptiveNavigationScaffold topBar(@Nullable Supplier<WidgetSpec> factory) {
        return new M3AdaptiveNavigationScaffold(modifiers, itemsFactory, selectedId, onSelect,
                bodyFactory, factory, fabFactory);
    }

    /// Returns a copy configuring a floating action button factory.
    public M3AdaptiveNavigationScaffold fab(@Nullable Supplier<WidgetSpec> factory) {
        return new M3AdaptiveNavigationScaffold(modifiers, itemsFactory, selectedId, onSelect,
                bodyFactory, topBarFactory, factory);
    }

    @Override
    protected M3AdaptiveNavigationScaffold withModifiers(WidgetModifiers next) {
        return new M3AdaptiveNavigationScaffold(next, itemsFactory, selectedId, onSelect,
                bodyFactory, topBarFactory, fabFactory);
    }

    @Override
    protected Widget createWidget() {
        var scaffold = new M3AdaptiveNavigationScaffoldWidget(
                itemsFactory, selectedId, onSelect, () -> bodyFactory.get().materialize());
        if (topBarFactory != null) {
            var tf = topBarFactory;
            scaffold.topBar(() -> tf.get().materialize());
        }
        if (fabFactory != null) {
            var ff = fabFactory;
            scaffold.fab(() -> ff.get().materialize());
        }
        return scaffold;
    }
}
