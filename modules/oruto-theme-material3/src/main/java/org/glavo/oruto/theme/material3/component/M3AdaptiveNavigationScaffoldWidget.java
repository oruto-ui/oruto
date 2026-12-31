package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.SafeAreaWidget;
import org.glavo.oruto.theme.material3.component.M3FabElevationMode;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adaptive Material Design 3 navigation scaffold using core {@link WindowSizeClass} breakpoints directly.
@NotNullByDefault
public final class M3AdaptiveNavigationScaffoldWidget extends ContainerWidget {
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;
    /// Factory supplying fresh navigation items per layout branch.
    private final Supplier<List<M3NavigationItem>> itemsFactory;
    /// Factory supplying the body content per layout branch.
    private final Supplier<Widget> bodyFactory;
    /// Optional factory supplying a top app bar.
    private @Nullable Supplier<Widget> topBarFactory;
    /// Optional factory supplying a floating action button.
    private @Nullable Supplier<Widget> fabFactory;
    /// Internal switching container.
    private final BreakpointSwitchWidget<WindowSizeClass> host;

    /// Constructs an adaptive scaffold over a reusable destination list (recommended when icons are {@code WidgetSpec}s).
    public M3AdaptiveNavigationScaffoldWidget(List<M3NavigationItem> items,
                                              ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect,
                                              Supplier<Widget> bodyFactory) {
        this(() -> List.copyOf(Objects.requireNonNull(items, "items")), selectedId, onSelect, bodyFactory);
    }

    /// Constructs an adaptive scaffold backed by branch factories so breakpoint switches never collide on mount ownership.
    public M3AdaptiveNavigationScaffoldWidget(Supplier<List<M3NavigationItem>> itemsFactory,
                                              ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect,
                                              Supplier<Widget> bodyFactory) {
        this.itemsFactory = Objects.requireNonNull(itemsFactory);
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        this.bodyFactory = Objects.requireNonNull(bodyFactory);
        this.host = BreakpointSwitchWidget.ofSizeClass(this::buildForSizeClass);
        children(host);
    }

    /// Configures an optional factory creating the top app bar for each size class.
    public M3AdaptiveNavigationScaffoldWidget topBar(@Nullable Supplier<Widget> factory) {
        checkBeforeMount();
        topBarFactory = factory;
        return this;
    }

    /// Configures an optional factory creating a FAB (floating on Compact, inside rail header on Medium).
    public M3AdaptiveNavigationScaffoldWidget fab(@Nullable Supplier<Widget> factory) {
        checkBeforeMount();
        fabFactory = factory;
        return this;
    }

    /// Current resolved window size class.
    public WindowSizeClass activeSizeClass() { return host.activeKey().peek(); }

    /// Reactive signal reporting window size class transitions.
    public ReadableSignal<WindowSizeClass> sizeClassSignal() { return host.activeKey(); }

    /// Constructs the fresh navigation chrome appropriate for {@code cls}, applying {@link Environment#SAFE_INSETS}.
    private Widget buildForSizeClass(WindowSizeClass cls) {
        var items = itemsFactory.get();
        var body = bodyFactory.get();
        FlexLayoutData.grow(1f).applyTo(body);

        var mainArea = topBarFactory != null
                ? ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(topBarFactory.get(), body)
                : body;
        FlexLayoutData.grow(1f).applyTo(mainArea);

        return switch (cls) {
            case COMPACT -> {
                var navBar = M3NavigationBarWidget.controlled(items, selectedId, onSelect);
                var stacked = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(mainArea, navBar);
                if (fabFactory == null) {
                    yield SafeAreaWidget.of(stacked).bottom(false);
                }
                yield SafeAreaWidget.of(new FloatingFabLayer(stacked, navBar, fabFactory.get())).bottom(false);
            }
            case MEDIUM -> {
                var rail = M3NavigationRailWidget.controlled(items, selectedId, onSelect);
                if (fabFactory != null) {
                    var fab = fabFactory.get();
                    if (fab instanceof M3FabWidget m3Fab) {
                        m3Fab.elevationMode(M3FabElevationMode.FLAT);
                    } else if (fab instanceof M3ExtendedFabWidget m3ExtFab) {
                        m3ExtFab.elevationMode(M3FabElevationMode.FLAT);
                    }
                    rail.header(fab);
                }
                var row = RowWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(rail, mainArea);
                yield SafeAreaWidget.of(row);
            }
            case EXPANDED, LARGE, EXTRA_LARGE -> {
                var drawer = M3NavigationDrawerWidget.standard(items, selectedId, onSelect);
                if (fabFactory != null) {
                    drawer.header(BoxWidget.create().style(s -> s.paddingBlock(8f)).child(fabFactory.get()));
                }
                var row = RowWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(drawer, mainArea);
                yield SafeAreaWidget.of(row);
            }
        };
    }

    /// Overlays a floating action button 16dp above the bottom bar respecting RTL horizontal mirroring.
    @NotNullByDefault
    private static final class FloatingFabLayer extends ContainerWidget {
        /// Main stacked layout.
        private final Widget content;
        /// Bottom navigation bar whose height positions the FAB.
        private final M3NavigationBarWidget navBar;
        /// Floating action button overlay.
        private final Widget fab;

        FloatingFabLayer(Widget content, M3NavigationBarWidget navBar, Widget fab) {
            this.content = content;
            this.navBar = navBar;
            this.fab = fab;
            children(content, fab);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var main = cx.layout(content, limits, false);
            cx.place(content, 0f, 0f);
            var fm = cx.layout(fab, BoxConstraints.loose(new org.glavo.oruto.base.geometry.Size(main.width(), main.height())), false);
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float x = rtl ? 16f : Math.max(0f, main.width() - fm.width() - 16f);
            float y = Math.max(0f, main.height() - navBar.totalHeight() - fm.height() - 16f);
            cx.place(fab, x, y);
            return main;
        }
    }
}
