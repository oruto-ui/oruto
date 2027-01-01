package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.PortalScopeWidget;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.AdaptiveContext;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.PortalKey;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.SafeAreaWidget;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.AdaptiveNavigationMode;
import org.glavo.oruto.theme.AdaptivePolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adaptive Material Design 3 navigation scaffold driven by {@link AdaptivePolicy#MATERIAL_3}
/// (preserving landscape-phone rail mode) with gamepad `PAGE_PREV` / `PAGE_NEXT` / `MENU` navigation.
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
    /// Latest resolved destination list for gamepad paging.
    private List<M3NavigationItem> activeItems = List.of();
    /// Latest window size class observed during adaptive classification.
    private WindowSizeClass lastSizeClass = WindowSizeClass.COMPACT;
    /// Internal switching container keyed by {@link AdaptiveNavigationMode}.
    private final BreakpointSwitchWidget<AdaptiveNavigationMode> host;
    /// Scoped portal slot key projecting the persistent body subtree across breakpoint switches.
    private final PortalKey bodyKey = PortalKey.of("M3AdaptiveNavigationScaffold.body");
    /// Logical owner keeping the body subtree alive via {@code MovableContent} while clearing consumed safe insets.
    private final ContainerWidget bodyPortalHost = new ContainerWidget() {
        @Override public Environment childEnvironment() {
            return super.childEnvironment().with(Environment.SAFE_INSETS, org.glavo.oruto.base.geometry.Rect.EMPTY);
        }
    };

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
        this.host = BreakpointSwitchWidget.ofContext(AdaptiveNavigationMode.BOTTOM_BAR, this::resolveMode, this::buildForMode);
        children(new PortalScopeWidget(new ContainerWidget().children(host, bodyPortalHost)));
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(UINavigationAction.PAGE_PREV, "Prev Section"),
                GamepadHint.of(UINavigationAction.PAGE_NEXT, "Next Section")));
        onNavigation(cx -> {
            if (cx.isDefaultPrevented() || !cx.event().isPressedOrRepeat()) return;
            switch (cx.event().action()) {
                case PAGE_PREV -> {
                    if (stepDestination(-1)) { cx.preventDefault(); cx.stopPropagation(); }
                }
                case PAGE_NEXT -> {
                    if (stepDestination(1)) { cx.preventDefault(); cx.stopPropagation(); }
                }
                default -> {}
            }
        });
    }

    private AdaptiveNavigationMode resolveMode(AdaptiveContext ctx) {
        lastSizeClass = ctx.widthSizeClass();
        var policy = AdaptivePolicy.from(ctx.environment());
        return policy.navigationModeResolver().apply(ctx);
    }

    private boolean stepDestination(int delta) {
        var items = activeItems.isEmpty() ? itemsFactory.get() : activeItems;
        if (items.isEmpty()) return false;
        String current = selectedId.peek();
        int idx = 0;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equals(current)) { idx = i; break; }
        }
        int next = Math.clamp(idx + delta, 0, items.size() - 1);
        if (next == idx) return false;
        onSelect.accept(items.get(next).id());
        return true;
    }

    /// Configures an optional factory creating the top app bar for each mode.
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

    /// Current resolved adaptive navigation mode.
    public AdaptiveNavigationMode activeMode() { return host.activeKey().peek(); }

    /// Current resolved window size class.
    public WindowSizeClass activeSizeClass() { return lastSizeClass; }

    /// Reactive signal reporting adaptive navigation mode transitions.
    public ReadableSignal<AdaptiveNavigationMode> modeSignal() { return host.activeKey(); }

    /// Materializes the persistent body portal once upon mount.
    @Override
    protected void onMount() {
        super.onMount();
        if (bodyPortalHost.children().isEmpty()) {
            bodyPortalHost.children(PortalWidget.to(bodyKey, bodyFactory.get()));
        }
    }

    /// Constructs the fresh navigation chrome appropriate for {@code mode}, projecting the live body via {@link PortalWidget}.
    private Widget buildForMode(AdaptiveNavigationMode mode) {
        var items = itemsFactory.get();
        activeItems = items;
        var bodyTarget = PortalTargetWidget.stack(bodyKey).fill(true);
        FlexLayoutData.grow(1f).applyTo(bodyTarget);

        @Nullable Widget topBar = topBarFactory != null ? topBarFactory.get() : null;
        var mainArea = topBar != null
                ? ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(topBar, bodyTarget)
                : bodyTarget;
        FlexLayoutData.grow(1f).applyTo(mainArea);

        return switch (mode) {
            case BOTTOM_BAR, DRAWER -> {
                var navBar = M3NavigationBarWidget.controlled(items, selectedId, onSelect);
                var stacked = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(mainArea, navBar);
                if (fabFactory == null) {
                    yield SafeAreaWidget.of(stacked).bottom(false);
                }
                yield SafeAreaWidget.of(new FloatingFabLayer(stacked, navBar, fabFactory.get())).bottom(false);
            }
            case RAIL -> {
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
            case SIDEBAR, TOP_BAR -> {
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
            var elevatedFab = new ContainerWidget() {
                { children(fab); }
                @Override public boolean isOverlay() { return true; }
                @Override public int overlayPriority() { return 1; }
            };
            this.fab = elevatedFab;
            this.navBar = navBar;
            children(content, elevatedFab);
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
