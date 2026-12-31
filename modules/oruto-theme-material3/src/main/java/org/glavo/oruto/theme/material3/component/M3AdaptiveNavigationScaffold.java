package org.glavo.oruto.theme.material3.component;

import org.glavo.oruto.core.widgets.SafeAreaWidget;
import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adaptive Material Design 3 navigation scaffold switching across all 5 MD3 window size classes
/// (`< 600dp`, `600..839dp`, `840..1199dp`, `1200..1599dp`, `>= 1600dp`) without re-attaching mounted children.
@NotNullByDefault
public final class M3AdaptiveNavigationScaffold extends ContainerWidget {
    /// Canonical Material Design 3 Window Size Class breakpoints.
    @NotNullByDefault
    public enum WindowSizeClass {
        /// Phone width (`< 600dp`): top app bar + bottom navigation bar + floating FAB.
        COMPACT,
        /// Tablet portrait / foldable (`600..839dp`): navigation rail hosting optional FAB.
        MEDIUM,
        /// Tablet landscape / small desktop (`840..1199dp`): permanent navigation drawer.
        EXPANDED,
        /// Standard desktop (`1200..1599dp`): permanent navigation drawer.
        LARGE,
        /// Wide desktop (`>= 1600dp`): permanent navigation drawer.
        EXTRA_LARGE;

        /// Resolves the window size class for the given physical logical width.
        public static WindowSizeClass forWidth(float widthDp) {
            return fromCore(org.glavo.oruto.core.environment.WindowSizeClass.forWidth(widthDp));
        }

        /// Equivalent core width class.
        public org.glavo.oruto.core.environment.WindowSizeClass toCore() {
            return org.glavo.oruto.core.environment.WindowSizeClass.valueOf(name());
        }

        /// Converts the host class without reclassifying the viewport.
        public static WindowSizeClass fromCore(org.glavo.oruto.core.environment.WindowSizeClass value) {
            return valueOf(value.name());
        }
    }

    /// Retains the public Material size-class signal while delegating mount and layout to core.
    private final ReadableSignal<WindowSizeClass> sizeClass = new ReadableSignal<>() {
        /// Observes local breakpoint changes.
        @Override public WindowSizeClass get() { return WindowSizeClass.fromCore(host.activeKey().get()); }
        /// Reads the current branch without subscribing.
        @Override public WindowSizeClass peek() { return WindowSizeClass.fromCore(host.activeKey().peek()); }
    };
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
    private final BreakpointSwitchWidget<org.glavo.oruto.core.environment.WindowSizeClass> host;

    /// Constructs an adaptive scaffold backed by branch factories so breakpoint switches never collide on mount ownership.
    public M3AdaptiveNavigationScaffold(Supplier<List<M3NavigationItem>> itemsFactory,
                                        ReadableSignal<String> selectedId,
                                        Consumer<String> onSelect,
                                        Supplier<Widget> bodyFactory) {
        this.itemsFactory = Objects.requireNonNull(itemsFactory);
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        this.bodyFactory = Objects.requireNonNull(bodyFactory);
        this.host = BreakpointSwitchWidget.ofSizeClass(value -> buildForSizeClass(WindowSizeClass.fromCore(value)));
        children(host);
    }

    /// Configures an optional factory creating the top app bar for each size class.
    public M3AdaptiveNavigationScaffold topBar(@Nullable Supplier<Widget> factory) {
        topBarFactory = factory;
        return this;
    }

    /// Configures an optional factory creating a FAB (floating on Compact, inside rail header on Medium).
    public M3AdaptiveNavigationScaffold fab(@Nullable Supplier<Widget> factory) {
        fabFactory = factory;
        return this;
    }

    /// Current resolved window size class.
    public WindowSizeClass activeSizeClass() { return sizeClass.peek(); }

    /// Reactive signal reporting window size class transitions.
    public ReadableSignal<WindowSizeClass> sizeClassSignal() { return sizeClass; }

    /// Constructs the fresh navigation chrome appropriate for [cls], applying `Environment.SAFE_INSETS`.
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
                var navBar = M3NavigationBar.controlled(items, selectedId, onSelect);
                var stacked = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(mainArea, navBar);
                if (fabFactory == null) {
                    yield SafeAreaWidget.of(stacked).bottom(false);
                }
                yield SafeAreaWidget.of(new FloatingFabLayer(stacked, navBar, fabFactory.get())).bottom(false);
            }
            case MEDIUM -> {
                var rail = M3NavigationRail.controlled(items, selectedId, onSelect);
                if (fabFactory != null) {
                    var fab = fabFactory.get();
                    if (fab instanceof M3Fab m3Fab) {
                        m3Fab.elevationMode(M3Fab.ElevationMode.FLAT);
                    } else if (fab instanceof M3ExtendedFab m3ExtFab) {
                        m3ExtFab.elevationMode(M3Fab.ElevationMode.FLAT);
                    }
                    rail.header(fab);
                }
                var row = RowWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(rail, mainArea);
                yield SafeAreaWidget.of(row);
            }
            case EXPANDED, LARGE, EXTRA_LARGE -> {
                var drawer = M3NavigationDrawer.standard(items, selectedId, onSelect);
                if (fabFactory != null) {
                    drawer.header(BoxWidget.create().style(s -> s.paddingBlock(8f)).child(fabFactory.get()));
                }
                var row = RowWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(drawer, mainArea);
                yield SafeAreaWidget.of(row);
            }
        };
    }

    /// Overlays a FAB anchored `16dp` above the bottom navigation bar in `COMPACT` mode.
    @NotNullByDefault
    private static final class FloatingFabLayer extends ContainerWidget {
        /// Main scaffold column.
        private final Widget base;
        /// Bottom navigation bar whose height determines FAB clearance.
        private final M3NavigationBar navBar;
        /// Floating action button.
        private final Widget fab;

        /// Constructs the overlay container.
        FloatingFabLayer(Widget base, M3NavigationBar navBar, Widget fab) {
            this.base = base;
            this.navBar = navBar;
            this.fab = fab;
            children(base, fab);
        }

        /// Places the base column full-bleed and floats the FAB `16dp` above the nav bar (RTL aware).
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = cx.layout(base, limits, false);
            cx.place(base, 0f, 0f);
            var fm = cx.layout(fab, new BoxConstraints(0f, size.width(), 0f, size.height()), false);
            float navHeight = navBar.totalHeight();
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float fx = rtl ? 16f : Math.max(16f, size.width() - fm.width() - 16f);
            float fy = Math.max(16f, size.height() - navHeight - fm.height() - 16f);
            cx.place(fab, fx, fy);
            return size;
        }
    }
}
