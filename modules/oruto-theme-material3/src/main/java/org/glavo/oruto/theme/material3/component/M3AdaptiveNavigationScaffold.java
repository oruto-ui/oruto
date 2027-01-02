package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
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
    /// Optional external signal controlling rail expansion.
    private final @Nullable ReadableBooleanSignal railExpanded;
    /// Whether Expanded (`>= 840dp`) windows render an expanded navigation rail instead of a permanent drawer.
    private final boolean useExpandedRailOnExpandedWidth;
    /// Optional snackbar queue controller hosted automatically with bottom-bar/FAB clearance.
    private final @Nullable M3SnackbarController snackbarController;

    private M3AdaptiveNavigationScaffold(WidgetModifiers modifiers,
                                         Supplier<List<M3NavigationItem>> itemsFactory,
                                         ReadableSignal<String> selectedId,
                                         Consumer<String> onSelect,
                                         Supplier<WidgetSpec> bodyFactory,
                                         @Nullable Supplier<WidgetSpec> topBarFactory,
                                         @Nullable Supplier<WidgetSpec> fabFactory,
                                         @Nullable ReadableBooleanSignal railExpanded,
                                         boolean useExpandedRailOnExpandedWidth,
                                         @Nullable M3SnackbarController snackbarController) {
        super(modifiers);
        this.itemsFactory = Objects.requireNonNull(itemsFactory, "itemsFactory");
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.bodyFactory = Objects.requireNonNull(bodyFactory, "bodyFactory");
        this.topBarFactory = topBarFactory;
        this.fabFactory = fabFactory;
        this.railExpanded = railExpanded;
        this.useExpandedRailOnExpandedWidth = useExpandedRailOnExpandedWidth;
        this.snackbarController = snackbarController;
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
                itemsFactory, selectedId, onSelect, bodyFactory, null, null, null, false, null);
    }

    /// Returns a copy configuring a top app bar factory.
    public M3AdaptiveNavigationScaffold topBar(@Nullable Supplier<WidgetSpec> factory) {
        return new M3AdaptiveNavigationScaffold(modifiers, itemsFactory, selectedId, onSelect,
                bodyFactory, factory, fabFactory, railExpanded, useExpandedRailOnExpandedWidth, snackbarController);
    }

    /// Returns a copy configuring a floating action button factory.
    public M3AdaptiveNavigationScaffold fab(@Nullable Supplier<WidgetSpec> factory) {
        return new M3AdaptiveNavigationScaffold(modifiers, itemsFactory, selectedId, onSelect,
                bodyFactory, topBarFactory, factory, railExpanded, useExpandedRailOnExpandedWidth, snackbarController);
    }

    /// Returns a copy binding an optional reactive signal controlling navigation rail expansion.
    public M3AdaptiveNavigationScaffold railExpanded(@Nullable ReadableBooleanSignal signal) {
        return new M3AdaptiveNavigationScaffold(modifiers, itemsFactory, selectedId, onSelect,
                bodyFactory, topBarFactory, fabFactory, signal, useExpandedRailOnExpandedWidth, snackbarController);
    }

    /// Returns a copy opting Expanded (`>= 840dp`) windows into the Expressive expanded navigation rail.
    public M3AdaptiveNavigationScaffold useExpandedRailOnExpandedWidth(boolean enabled) {
        return new M3AdaptiveNavigationScaffold(modifiers, itemsFactory, selectedId, onSelect,
                bodyFactory, topBarFactory, fabFactory, railExpanded, enabled, snackbarController);
    }

    /// Returns a copy attaching an {@link M3SnackbarController} hosted automatically with bottom inset avoidance.
    public M3AdaptiveNavigationScaffold snackbarController(@Nullable M3SnackbarController controller) {
        return new M3AdaptiveNavigationScaffold(modifiers, itemsFactory, selectedId, onSelect,
                bodyFactory, topBarFactory, fabFactory, railExpanded, useExpandedRailOnExpandedWidth, controller);
    }

    @Override
    protected M3AdaptiveNavigationScaffold withModifiers(WidgetModifiers next) {
        return new M3AdaptiveNavigationScaffold(next, itemsFactory, selectedId, onSelect,
                bodyFactory, topBarFactory, fabFactory, railExpanded, useExpandedRailOnExpandedWidth, snackbarController);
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
        if (railExpanded != null) scaffold.railExpanded(railExpanded);
        if (useExpandedRailOnExpandedWidth) scaffold.useExpandedRailOnExpandedWidth(true);
        if (snackbarController != null) scaffold.snackbarController(snackbarController);
        return scaffold;
    }
}
