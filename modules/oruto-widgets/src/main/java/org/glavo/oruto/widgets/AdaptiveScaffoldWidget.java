package org.glavo.oruto.widgets;
import org.glavo.oruto.theme.AdaptiveNavigationMode;

import org.glavo.oruto.core.host.WindowHostSession;
import java.util.List;
import java.util.Objects;
import java.util.function.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.PortalScopeWidget;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.*;
import org.jetbrains.annotations.*;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.theme.*;

/// A controlled application shell that adapts navigation to local constraints and theme defaults.
@NotNullByDefault
public final class AdaptiveScaffoldWidget extends ContainerWidget {
    /// Immutable destination order.
    private final @Unmodifiable List<AdaptiveDestination> destinations;
    /// Authoritative destination ID.
    private final ReadableSignal<String> selected;
    /// Destination change request.
    private final Consumer<String> select;
    /// Creates the content for each structural branch.
    private final Supplier<Widget> body;
    /// Only changes to the visible navigation geometry replace the branch.
    @NotNullByDefault
    private record Layout(AdaptiveNavigationMode mode, float extent) {}

    /// Local navigation branch.
    private final BreakpointSwitchWidget<Layout> modes;
    /// Live mode without exposing the policy's dimensions.
    private final ReadableSignal<AdaptiveNavigationMode> mode = new ReadableSignal<>() {
        /// Tracks changes to the active layout.
        @Override public AdaptiveNavigationMode get() { return modes.activeKey().get().mode(); }
        /// Inspects the current mode without subscribing.
        @Override public AdaptiveNavigationMode peek() { return modes.activeKey().peek().mode(); }
    };
    /// Optional local policy and destination renderer.
    private @Nullable Function<AdaptiveContext, AdaptiveNavigationMode> contextResolver;
    /// Replaces the built-in navigation content.
    private @Nullable Function<AdaptiveNavigationSlot, Widget> navigationBuilder;
    /// Explicit thresholds take precedence over the theme.
    private boolean explicitBreakpoints;
    /// Default compact heading.
    private String title = "";
    /// Optional custom heading.
    private @Nullable Supplier<Widget> header;
    /// Optional leading and trailing navigation slots.
    private @Nullable Supplier<Widget> railHeader, railFooter;
    /// Custom discrete class policy.
    private @Nullable Function<WindowSizeClass, AdaptiveNavigationMode> resolver;
    /// Physical thresholds for rail and sidebar.
    private float compact = 600, expanded = 840;
    /// Logical navigation extents.
    private float drawerWidth, railWidth, sidebarWidth;
    /// Insets are consumed by default.
    private boolean safe = true;
    /// Drawer for the current compact branch.
    private @Nullable DrawerWidget drawer;
    /// Scoped portal slot key projecting the persistent body subtree across breakpoint switches.
    private final PortalKey bodyKey = PortalKey.of("AdaptiveScaffold.body");
    /// Logical owner keeping the body subtree alive via {@code MovableContent} while clearing consumed safe insets.
    private final ContainerWidget bodyPortalHost = new ContainerWidget() {
        @Override public Environment childEnvironment() {
            var env = super.childEnvironment();
            return safe ? env.with(Environment.SAFE_INSETS, Rect.EMPTY) : env;
        }
    };

    /// Defers all child construction until a branch is selected.
    private AdaptiveScaffoldWidget(List<AdaptiveDestination> destinations, ReadableSignal<String> selected,
                             Consumer<String> select, Supplier<Widget> body) {
        this.destinations = List.copyOf(destinations);
        this.selected = Objects.requireNonNull(selected);
        this.select = Objects.requireNonNull(select);
        this.body = Objects.requireNonNull(body);
        modes = BreakpointSwitchWidget.ofContext(new Layout(AdaptiveNavigationMode.RAIL, 76), this::resolve, this::build);
        children(new PortalScopeWidget(new ContainerWidget().children(modes, bodyPortalHost)));
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.PAGE_PREV, "Prev Section"),
                org.glavo.oruto.core.focus.GamepadHint.of(
                        org.glavo.oruto.spi.controller.UINavigationAction.PAGE_NEXT, "Next Section")));
        onNavigation(cx -> {
            if (cx.isDefaultPrevented() || !cx.event().isPressedOrRepeat()) return;
            switch (cx.event().action()) {
                case PAGE_PREV -> {
                    if (stepDestination(-1)) { cx.preventDefault(); cx.stopPropagation(); }
                }
                case PAGE_NEXT -> {
                    if (stepDestination(1)) { cx.preventDefault(); cx.stopPropagation(); }
                }
                case MENU -> {
                    if (drawer != null && drawer.isMounted()) {
                        if (drawer.isOpen()) closeDrawer(); else openDrawer();
                        cx.preventDefault();
                        cx.stopPropagation();
                    }
                }
                default -> {}
            }
        });
    }

    /// Advances selection to the previous or next enabled destination.
    private boolean stepDestination(int delta) {
        if (destinations.isEmpty()) return false;
        String current = selected.peek();
        int start = 0;
        for (int i = 0; i < destinations.size(); i++) {
            if (destinations.get(i).id().equals(current)) { start = i; break; }
        }
        for (int step = 1; step <= destinations.size(); step++) {
            var candidate = destinations.get(Math.floorMod(start + delta * step, destinations.size()));
            if (candidate.enabled() && !candidate.id().equals(current)) {
                activate(candidate.id());
                return true;
            }
        }
        return false;
    }

    /// Creates a shell with selection owned by the application.
    public static AdaptiveScaffoldWidget controlled(List<AdaptiveDestination> destinations, ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect, Supplier<Widget> bodyBuilder) {
        return new AdaptiveScaffoldWidget(destinations, selectedId, onSelect, bodyBuilder);
    }

    /// Sets the compact title and drawer heading.
    public AdaptiveScaffoldWidget title(String value) {
        checkBeforeMount();
        title = Objects.requireNonNull(value);
        return this;
    }

    /// Supplies the compact header beside the menu command.
    public AdaptiveScaffoldWidget header(Supplier<Widget> value) {
        checkBeforeMount();
        header = Objects.requireNonNull(value);
        return this;
    }

    /// Adds a pinned header to permanent navigation.
    public AdaptiveScaffoldWidget railHeader(Supplier<Widget> value) {
        checkBeforeMount();
        railHeader = Objects.requireNonNull(value);
        return this;
    }

    /// Adds a pinned footer to permanent navigation.
    public AdaptiveScaffoldWidget railFooter(Supplier<Widget> value) {
        checkBeforeMount();
        railFooter = Objects.requireNonNull(value);
        return this;
    }

    /// Sets the lower bound of rail mode.
    public AdaptiveScaffoldWidget compactBreakpoint(float value) {
        checkBeforeMount();
        compact = positive(value);
        explicitBreakpoints = true;
        return this;
    }

    /// Sets the lower bound of sidebar mode.
    public AdaptiveScaffoldWidget expandedBreakpoint(float value) {
        checkBeforeMount();
        expanded = positive(value);
        explicitBreakpoints = true;
        return this;
    }

    /// Requests a modal drawer width.
    public AdaptiveScaffoldWidget drawerWidth(float value) {
        checkBeforeMount();
        drawerWidth = positive(value);
        return this;
    }

    /// Sets the navigation rail width.
    public AdaptiveScaffoldWidget railWidth(float value) {
        checkBeforeMount();
        railWidth = positive(value);
        return this;
    }

    /// Sets the permanent sidebar width.
    public AdaptiveScaffoldWidget sidebarWidth(float value) {
        checkBeforeMount();
        sidebarWidth = positive(value);
        return this;
    }

    /// Controls system inset consumption.
    public AdaptiveScaffoldWidget safeArea(boolean value) {
        checkBeforeMount();
        safe = value;
        return this;
    }

    /// Overrides both width thresholds with a class-based policy.
    public AdaptiveScaffoldWidget modeResolver(Function<WindowSizeClass, AdaptiveNavigationMode> value) {
        checkBeforeMount();
        resolver = Objects.requireNonNull(value);
        return this;
    }

    /// Checks positive, finite layout extents.
    private static float positive(float value) {
        if (!(value > 0 && Float.isFinite(value))) throw new IllegalArgumentException("Invalid navigation extent");
        return value;
    }

    /// Overrides all other policies with a local context classifier.
    public AdaptiveScaffoldWidget contextModeResolver(Function<AdaptiveContext, AdaptiveNavigationMode> value) {
        checkBeforeMount();
        contextResolver = Objects.requireNonNull(value);
        return this;
    }

    /// Replaces destination content for every mode. Pass null to restore the built-in controls.
    public AdaptiveScaffoldWidget navigationBuilder(@Nullable Function<AdaptiveNavigationSlot, Widget> value) {
        checkBeforeMount();
        navigationBuilder = value;
        return this;
    }

    /// Resolves the local mode before subtracting safe insets.
    private AdaptiveNavigationMode resolveMode(AdaptiveContext ctx, AdaptivePolicy policy) {
        if (contextResolver != null) return contextResolver.apply(ctx);
        if (resolver != null) return resolver.apply(ctx.widthSizeClass());
        if (!explicitBreakpoints) return policy.navigationModeResolver().apply(ctx);
        if (ctx.isWidthBelow(compact)) return AdaptiveNavigationMode.DRAWER;
        return ctx.isWidthBelow(expanded) ? AdaptiveNavigationMode.RAIL : AdaptiveNavigationMode.SIDEBAR;
    }

    /// A theme change can resize a rail without changing the selected mode.
    private Layout resolve(AdaptiveContext ctx) {
        var policy = AdaptivePolicy.from(ctx.environment());
        var next = resolveMode(ctx, policy);
        float extent = switch (next) {
            case RAIL -> railWidth > 0 ? railWidth : policy.railWidth();
            case SIDEBAR -> sidebarWidth > 0 ? sidebarWidth : policy.sidebarWidth();
            case DRAWER -> drawerWidth > 0 ? drawerWidth : policy.drawerWidth();
            case BOTTOM_BAR, TOP_BAR -> 0;
        };
        var current = modes.activeKey().peek();
        return current.mode() == next && current.extent() == extent ? current : new Layout(next, extent);
    }

    /// The active navigation mode.
    public ReadableSignal<AdaptiveNavigationMode> activeMode() { return mode; }

    /// Opens the modal panel in compact mode.
    public void openDrawer() {
        if (drawer != null && drawer.isMounted()) drawer.open();
    }

    /// Dismisses the active panel.
    public void closeDrawer() {
        if (drawer != null && drawer.isMounted()) drawer.close();
    }

    /// Back registration for the outermost navigation level.
    private @Nullable Runnable unsubscribe;

    /// Nested detail and inspector handlers register after the shell.
    @Override protected void onMount() {
        super.onMount();
        if (bodyPortalHost.children().isEmpty()) {
            bodyPortalHost.children(PortalWidget.to(bodyKey, body.get()));
        }
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session != null) unsubscribe = session.pushBackHandler(() ->
                drawer != null && drawer.isMounted() && drawer.close());
    }

    /// Releases references to retired modal content and Back handlers.
    @Override protected void onUnmount() {
        if (unsubscribe != null) unsubscribe.run();
        unsubscribe = null;
        drawer = null;
    }

    /// Mounts fresh navigation chrome on layout changes while preserving the live body via {@link PortalWidget}.
    private Widget build(Layout layout) {
        var mode = layout.mode();
        drawer = null;
        var bodyTarget = PortalTargetWidget.stack(bodyKey).fill(true);
        Widget shell = switch (mode) {
            case TOP_BAR, BOTTOM_BAR -> horizontal(mode, bodyTarget);
            case RAIL, SIDEBAR -> AdaptivePairWidget.of(0, navigation(mode), bodyTarget)
                    .fixedFirstWidth(layout.extent()).stretchCrossAxis(true);
            case DRAWER -> withDrawer(layout, bodyTarget);
        };
        return safe ? SafeAreaWidget.of(shell).bottom(mode != AdaptiveNavigationMode.BOTTOM_BAR) : shell;
    }

    /// Retiring the drawer branch also dismisses its modal surface.
    private Widget withDrawer(Layout layout, Widget content) {
        var open = Signal.ofBoolean(false);
        drawer = DrawerWidget.controlled(Signal.computedBoolean(() ->
                layout.equals(modes.activeKey().get()) && open.get()), open::set, title,
                () -> navigationContent(layout.mode())).side(DrawerSide.START).extent(layout.extent()).useBackStack();
        var column = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(headerBar(), FlexLayoutData.grow(1).applyTo(content));
        return new ContainerWidget().children(column, drawer);
    }

    /// The bottom surface extends through the home indicator, while its controls remain inset.
    private Widget horizontal(AdaptiveNavigationMode mode, Widget body) {
        Widget bar = navigationContent(mode);
        var column = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH);
        var content = FlexLayoutData.grow(1).applyTo(body);
        if (mode == AdaptiveNavigationMode.TOP_BAR) {
            if (header != null) bar = RowWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(header.get(), FlexLayoutData.grow(1).applyTo(bar));
            return column.children(surface(bar), content);
        }
        var bottom = surface(safe ? SafeAreaWidget.of(bar) : bar);
        return header == null ? column.children(content, bottom) : column.children(header.get(), content, bottom);
    }

    /// Combines a keyboard-accessible menu command with the configured heading.
    private Widget headerBar() {
        var menu = IconButtonWidget.custom((canvas, rect, tint, stroke) -> {
            for (int i = 1; i <= 3; i++) {
                canvas.fillRect(new Rect(rect.x(), rect.y() + rect.height() * i / 4 - stroke / 2,
                        rect.width(), stroke), Brush.solid(tint));
            }
        }, "Open navigation", this::openDrawer).controlStyle(ControlStyle.QUIET);
        var heading = header == null ? FormFieldWidget.caption(environment(), () -> title) : header.get();
        return RowWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER)
                .gap(Theme.from(environment()).metrics().spacing())
                .children(menu, FlexLayoutData.grow(1).applyTo(heading));
    }

    /// Keeps pinned slots visible while the destinations scroll.
    private Widget navigation(AdaptiveNavigationMode mode) {
        if (navigationBuilder != null) return navigationContent(mode);
        var children = new java.util.ArrayList<Widget>();
        if (railHeader != null) children.add(railHeader.get());
        children.add(FlexLayoutData.grow(1).applyTo(ScrollViewWidget.of(navigationContent(mode)).fitWidth(true)));
        if (railFooter != null) children.add(railFooter.get());
        var column = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(children.toArray(Widget[]::new));
        return surface(column);
    }

    /// Tracks the current theme behind navigation controls and consumed insets.
    private Widget surface(Widget column) {
        return BoxWidget.create().style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(environment()).palette().surfaceSubtle()))).child(column);
    }

    /// Builds destination buttons without taking ownership of selection.
    private Widget navigationContent(AdaptiveNavigationMode mode) {
        if (navigationBuilder != null) {
            return navigationBuilder.apply(new AdaptiveNavigationSlot(mode, destinations, selected,
                    this::activate, this::openDrawer, this::closeDrawer));
        }
        boolean horizontal = mode == AdaptiveNavigationMode.BOTTOM_BAR || mode == AdaptiveNavigationMode.TOP_BAR;
        boolean rail = mode == AdaptiveNavigationMode.RAIL;
        var rows = new java.util.ArrayList<Widget>();
        for (var item : destinations) {
            String name = item.badgeText() == null ? item.label() : item.label() + "  " + item.badgeText();
            Runnable activate = () -> activate(item.id());
            var checked = Signal.computed(() -> item.id().equals(selected.get()));
            Widget row;
            if (rail && item.icon() != null) {
                var button = IconButtonWidget.of(item.icon(), name, activate).selected(checked).controlStyle(ControlStyle.QUIET);
                button.disabled(!item.enabled());
                row = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(button, FormFieldWidget.caption(environment(), () -> name));
            } else {
                row = ActionButtonWidget.of(name, activate).leadingIcon(item.icon()).variant(ControlVariant.SECONDARY)
                        .controlStyle(ControlStyle.QUIET).disabled(!item.enabled());
            }
            var cell = BoxWidget.create().style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(
                    checked.get() ? Theme.from(environment()).palette().selectionFill() : Color.TRANSPARENT))).child(row);
            rows.add(horizontal ? FlexLayoutData.grow(1).applyTo(cell) : cell);
        }
        if (horizontal) return RowWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(rows.toArray(Widget[]::new));
        return ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .gap(Theme.from(environment()).metrics().spacing()).children(rows.toArray(Widget[]::new));
    }

    /// Applies the same selection rules to built-in and custom destinations.
    private void activate(String id) {
        for (var item : destinations) {
            if (item.enabled() && item.id().equals(id)) {
                closeDrawer();
                select.accept(id);
                return;
            }
        }
    }
}
