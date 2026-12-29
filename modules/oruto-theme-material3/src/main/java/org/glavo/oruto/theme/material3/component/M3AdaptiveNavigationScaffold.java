package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.Row;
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
            if (widthDp < 600f) return COMPACT;
            if (widthDp < 840f) return MEDIUM;
            if (widthDp < 1200f) return EXPANDED;
            if (widthDp < 1600f) return LARGE;
            return EXTRA_LARGE;
        }
    }

    /// Active breakpoint signal switched cleanly after commit to prevent layout re-entrancy.
    private final Signal<WindowSizeClass> sizeClass = Signal.of(WindowSizeClass.COMPACT);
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
    private final Widget host;
    /// Whether a post-commit size-class transition is already pending.
    private boolean pendingUpdate;
    /// Target size class queued for the next post-commit switch.
    private WindowSizeClass pendingClass = WindowSizeClass.COMPACT;

    /// Constructs an adaptive scaffold backed by branch factories so breakpoint switches never collide on mount ownership.
    public M3AdaptiveNavigationScaffold(Supplier<List<M3NavigationItem>> itemsFactory,
                                        ReadableSignal<String> selectedId,
                                        Consumer<String> onSelect,
                                        Supplier<Widget> bodyFactory) {
        this.itemsFactory = Objects.requireNonNull(itemsFactory);
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        this.bodyFactory = Objects.requireNonNull(bodyFactory);
        this.host = Switch.of(sizeClass, this::buildForSizeClass);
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

    /// Measures the active branch once and schedules a post-commit breakpoint switch when physical width crosses a threshold.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (Float.isFinite(limits.maxWidth())) {
            var next = WindowSizeClass.forWidth(limits.maxWidth());
            if (next != sizeClass.peek() && (!pendingUpdate || pendingClass != next)) {
                pendingClass = next;
                pendingUpdate = true;
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    pendingUpdate = false;
                    if (guard.isAlive() && pendingClass != sizeClass.peek()) {
                        sizeClass.set(pendingClass);
                    }
                });
            }
        }
        var m = cx.layout(host, limits, false);
        cx.place(host, 0f, 0f);
        var size = limits.constrain(new Size(m.width(), m.height()));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Constructs the fresh navigation chrome appropriate for [cls], applying `Environment.SAFE_INSETS`.
    private Widget buildForSizeClass(WindowSizeClass cls) {
        var items = itemsFactory.get();
        var body = bodyFactory.get();
        FlexItem.grow(1f).applyTo(body);

        var mainArea = topBarFactory != null
                ? Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(topBarFactory.get(), body)
                : body;
        FlexItem.grow(1f).applyTo(mainArea);

        return switch (cls) {
            case COMPACT -> {
                var navBar = M3NavigationBar.controlled(items, selectedId, onSelect);
                var stacked = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(mainArea, navBar);
                if (fabFactory == null) {
                    yield new SafeInsetFrame(stacked, true, false);
                }
                yield new SafeInsetFrame(new FloatingFabLayer(stacked, navBar, fabFactory.get()), true, false);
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
                var row = Row.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(rail, mainArea);
                yield new SafeInsetFrame(row, true, true);
            }
            case EXPANDED, LARGE, EXTRA_LARGE -> {
                var drawer = M3NavigationDrawer.standard(items, selectedId, onSelect);
                if (fabFactory != null) {
                    drawer.header(Box.create().style(s -> s.paddingBlock(8f)).child(fabFactory.get()));
                }
                var row = Row.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(drawer, mainArea);
                yield new SafeInsetFrame(row, true, true);
            }
        };
    }

    /// Applies `Environment.SAFE_INSETS` padding selectively so `M3NavigationBar` can extend into bottom inset.
    @NotNullByDefault
    private static final class SafeInsetFrame extends ContainerWidget {
        /// Whether to apply top/left/right safe insets.
        private final boolean applyOuter;
        /// Whether to apply bottom safe inset (disabled when `M3NavigationBar` manages it).
        private final boolean applyBottom;

        /// Wraps [content] in safe-area padding.
        SafeInsetFrame(Widget content, boolean applyOuter, boolean applyBottom) {
            this.applyOuter = applyOuter;
            this.applyBottom = applyBottom;
            children(content);
        }

        /// Measures and places the single child inside safe-area bounds.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var insets = environment().get(Environment.SAFE_INSETS);
            float left = applyOuter ? Math.max(0f, insets.x()) : 0f;
            float top = applyOuter ? Math.max(0f, insets.y()) : 0f;
            float right = applyOuter ? Math.max(0f, insets.width()) : 0f;
            float bottom = applyBottom ? Math.max(0f, insets.height()) : 0f;
            var child = children().getFirst();
            var m = cx.layout(child, limits.deflate(left + right, top + bottom), false);
            cx.place(child, left, top);
            var size = limits.constrain(new Size(m.width() + left + right, m.height() + top + bottom));
            return LayoutMetrics.of(size.width(), size.height());
        }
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
