package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.*;
import org.jetbrains.annotations.*;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.widgets.theme.*;

/// A controlled application shell that adapts navigation to its available width.
@NotNullByDefault
public final class AdaptiveScaffold extends ContainerWidget {
    /// Immutable destination order.
    private final @Unmodifiable List<AdaptiveDestination> destinations;
    /// Authoritative destination ID.
    private final ReadableSignal<String> selected;
    /// Destination change request.
    private final Consumer<String> select;
    /// Creates the content for each structural branch.
    private final Supplier<Widget> body;
    /// Width-driven navigation branch.
    private final BreakpointSwitch<AdaptiveNavigationMode> modes;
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
    private float drawerWidth = 268, railWidth = 76, sidebarWidth = 248;
    /// Insets are consumed by default.
    private boolean safe = true;
    /// Drawer for the current compact branch.
    private @Nullable Drawer drawer;

    /// Defers all child construction until a branch is selected.
    private AdaptiveScaffold(List<AdaptiveDestination> destinations, ReadableSignal<String> selected,
                             Consumer<String> select, Supplier<Widget> body) {
        this.destinations = List.copyOf(destinations);
        this.selected = Objects.requireNonNull(selected);
        this.select = Objects.requireNonNull(select);
        this.body = Objects.requireNonNull(body);
        modes = BreakpointSwitch.ofWidth(this::resolve, this::build);
        children(modes);
    }

    /// Creates a shell with selection owned by the application.
    public static AdaptiveScaffold controlled(List<AdaptiveDestination> destinations, ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect, Supplier<Widget> bodyBuilder) {
        return new AdaptiveScaffold(destinations, selectedId, onSelect, bodyBuilder);
    }

    /// Sets the compact title and drawer heading.
    public AdaptiveScaffold title(String value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        title = Objects.requireNonNull(value);
        return this;
    }

    /// Supplies the compact header beside the menu command.
    public AdaptiveScaffold header(Supplier<Widget> value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        header = Objects.requireNonNull(value);
        return this;
    }

    /// Adds a pinned header to permanent navigation.
    public AdaptiveScaffold railHeader(Supplier<Widget> value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        railHeader = Objects.requireNonNull(value);
        return this;
    }

    /// Adds a pinned footer to permanent navigation.
    public AdaptiveScaffold railFooter(Supplier<Widget> value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        railFooter = Objects.requireNonNull(value);
        return this;
    }

    /// Sets the lower bound of rail mode.
    public AdaptiveScaffold compactBreakpoint(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        compact = positive(value);
        return this;
    }

    /// Sets the lower bound of sidebar mode.
    public AdaptiveScaffold expandedBreakpoint(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        expanded = positive(value);
        return this;
    }

    /// Requests a modal drawer width.
    public AdaptiveScaffold drawerWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        drawerWidth = positive(value);
        return this;
    }

    /// Sets the navigation rail width.
    public AdaptiveScaffold railWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        railWidth = positive(value);
        return this;
    }

    /// Sets the permanent sidebar width.
    public AdaptiveScaffold sidebarWidth(float value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        sidebarWidth = positive(value);
        return this;
    }

    /// Controls system inset consumption.
    public AdaptiveScaffold safeArea(boolean value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        safe = value;
        return this;
    }

    /// Overrides both width thresholds with a class-based policy.
    public AdaptiveScaffold modeResolver(Function<WindowSizeClass, AdaptiveNavigationMode> value) {
        if (isMounted()) throw new IllegalStateException("Configure before mounting");
        resolver = Objects.requireNonNull(value);
        return this;
    }

    /// Checks positive, finite layout extents.
    private static float positive(float value) {
        if (!(value > 0 && Float.isFinite(value))) throw new IllegalArgumentException("Invalid navigation extent");
        return value;
    }

    /// Evaluates the local physical width before subtracting safe insets.
    private AdaptiveNavigationMode resolve(float width) {
        if (resolver != null) return resolver.apply(WindowSizeClass.forWidth(width));
        if (width < compact) return AdaptiveNavigationMode.DRAWER;
        if (width < expanded) return AdaptiveNavigationMode.RAIL;
        return AdaptiveNavigationMode.SIDEBAR;
    }

    /// Exposes the actual branch, including a narrower local container.
    public ReadableSignal<AdaptiveNavigationMode> activeMode() { return modes.activeKey(); }

    /// Opens the modal panel in compact mode.
    public void openDrawer() {
        if (drawer != null && drawer.isMounted()) drawer.open();
    }

    /// Dismisses the active panel.
    public void closeDrawer() {
        if (drawer != null && drawer.isMounted()) drawer.close();
    }

    /// Releases references to retired modal content.
    @Override protected void onUnmount() { drawer = null; }

    /// Mounts a new branch only when the navigation presentation changes.
    private Widget build(AdaptiveNavigationMode mode) {
        drawer = null;
        var content = body.get();
        Widget shell;
        if (mode == AdaptiveNavigationMode.DRAWER) {
            var open = Signal.ofBoolean(false);
            drawer = Drawer.controlled(title, Signal.computedBoolean(() ->
                    activeMode().get() == AdaptiveNavigationMode.DRAWER && open.get()), open::set,
                    () -> items(false)).side(DrawerSide.START).extent(drawerWidth);
            var column = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(headerBar(), FlexItem.grow(1).applyTo(content));
            shell = new ContainerWidget().children(column, drawer);
        } else {
            boolean rail = mode == AdaptiveNavigationMode.RAIL;
            shell = AdaptivePair.of(0, navigation(rail), content)
                    .fixedFirstWidth(rail ? railWidth : sidebarWidth).stretchCrossAxis(true);
        }
        return safe ? SafeArea.of(shell) : shell;
    }

    /// Combines a keyboard-accessible menu command with the configured heading.
    private Widget headerBar() {
        var menu = IconButton.custom((canvas, rect, tint, stroke) -> {
            for (int i = 1; i <= 3; i++) {
                canvas.fillRect(new Rect(rect.x(), rect.y() + rect.height() * i / 4 - stroke / 2,
                        rect.width(), stroke), Brush.solid(tint));
            }
        }, "Open navigation", this::openDrawer).controlStyle(ControlStyle.QUIET);
        var heading = header == null ? FormField.caption(environment(), () -> title) : header.get();
        return Row.create().crossAxisAlignment(CrossAxisAlignment.CENTER)
                .gap(Theme.from(environment()).metrics().spacing())
                .children(menu, FlexItem.grow(1).applyTo(heading));
    }

    /// Keeps pinned slots visible while the destinations scroll.
    private Widget navigation(boolean rail) {
        var children = new java.util.ArrayList<Widget>();
        if (railHeader != null) children.add(railHeader.get());
        children.add(FlexItem.grow(1).applyTo(ScrollView.of(items(rail)).fitWidth(true)));
        if (railFooter != null) children.add(railFooter.get());
        var column = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(children.toArray(Widget[]::new));
        return Box.create().style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(environment()).palette().surfaceSubtle()))).child(column);
    }

    /// Builds destination buttons without taking ownership of selection.
    private Widget items(boolean rail) {
        var rows = new java.util.ArrayList<Widget>();
        for (var item : destinations) {
            String name = item.badgeText() == null ? item.label() : item.label() + "  " + item.badgeText();
            Runnable activate = () -> {
                if (!item.enabled()) return;
                closeDrawer();
                select.accept(item.id());
            };
            var checked = Signal.computed(() -> item.id().equals(selected.get()));
            Widget row;
            if (rail && item.icon() != null) {
                var button = IconButton.of(item.icon(), name, activate).selected(checked).controlStyle(ControlStyle.QUIET);
                button.disabled(!item.enabled());
                row = Column.create().crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(button, FormField.caption(environment(), () -> name));
            } else {
                row = ActionButton.of(name, activate).leadingIcon(item.icon()).variant(ControlVariant.SECONDARY)
                        .controlStyle(ControlStyle.QUIET).disabled(!item.enabled());
            }
            rows.add(Box.create().style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(
                    checked.get() ? Theme.from(environment()).palette().selectionFill() : Color.TRANSPARENT))).child(row));
        }
        return Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .gap(Theme.from(environment()).metrics().spacing()).children(rows.toArray(Widget[]::new));
    }
}
