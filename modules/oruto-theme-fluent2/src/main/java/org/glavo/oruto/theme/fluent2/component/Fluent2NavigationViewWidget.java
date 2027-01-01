package org.glavo.oruto.theme.fluent2.component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.PortalScopeWidget;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.PortalKey;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.AnimatedSizeWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.DividerWidget;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.DrawerWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.OverlayFocusRestorer;
import org.glavo.oruto.widgets.SearchFieldWidget;
import org.glavo.oruto.widgets.TooltipWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Authentic WinUI 3 / Fluent 2 navigation shell supporting responsive pane modes (`AUTO`, `LEFT`,
/// `LEFT_COMPACT`, `LEFT_MINIMAL`, `TOP`), hierarchical collapsible sub-navigation, Back button,
/// collapsible search box, pinned footer/Settings items, RTL mirroring, and full keyboard/A11y support.
///
/// @param <K> navigation destination key type
@NotNullByDefault
public final class Fluent2NavigationViewWidget<K> extends Component {
    /// Selected key signal (local or application-owned).
    private final ReadableSignal<K> selected;
    /// Selection callback.
    private final Consumer<K> onSelect;
    /// Primary navigation entries.
    private @Unmodifiable List<Fluent2NavigationEntry<K>> menuItems = List.of();
    /// Footer entries pinned at the bottom of the pane (or trailing end in top mode).
    private @Unmodifiable List<Fluent2NavigationEntry<K>> footerItems = List.of();
    /// Optional built-in Settings item key.
    private @Nullable K settingsKey;
    /// Display mode policy.
    private Fluent2PaneDisplayMode displayMode = Fluent2PaneDisplayMode.AUTO;
    /// Breakpoint below which `AUTO` switches to `LEFT_MINIMAL` (aligned with {@link org.glavo.oruto.theme.AdaptivePolicy#FLUENT_2}).
    private float compactThreshold = 641f;
    /// Breakpoint at or above which `AUTO` switches to `LEFT`.
    private float expandedThreshold = 1008f;
    /// Width of expanded left pane in logical dp.
    private float openPaneLength = 280f;
    /// Width of compact icon rail in logical dp.
    private float compactPaneLength = 48f;
    /// Whether the Back button is rendered.
    private boolean backButtonVisible;
    /// Reactive enabled state for the Back button.
    private ReadableBooleanSignal backEnabled = Signal.ofBoolean(false);
    /// Callback invoked when the Back button is activated.
    private Runnable onBackRequested = () -> {};
    /// Optional custom search slot widget supplier.
    private @Nullable WidgetSource searchSlot;
    /// Optional built-in search query listener.
    private @Nullable Consumer<String> onSearchQueryChanged;
    /// Optional active search widget for focus-on-expand.
    private @Nullable SearchFieldWidget activeSearchField;
    /// Optional custom page header widget.
    private @Nullable WidgetSource header;
    /// Optional pane title displayed beside the toggle button.
    private @Nullable String paneTitle;
    /// Static content source when {@link #contentBuilder} is null.
    private @Nullable WidgetSource staticContent;
    /// Keyed content factory reacting to destination selection.
    private @Nullable Function<K, WidgetSource> contentBuilder;
    /// Optional transactional imperative controller.
    private @Nullable Fluent2NavigationViewController controller;
    /// Attached controller generation token.
    private @Nullable MountId controllerMountId;
    /// Scoped portal slot key projecting the persistent content stage across breakpoint switches.
    private final PortalKey contentPortalKey = PortalKey.of("Fluent2NavigationView.content");
    /// Back-stack unsubscribe hook.
    private @Nullable Runnable backUnsubscribe;
    /// Whether the user has toggled the pane open (overlay in compact/minimal) or collapsed (`LEFT`).
    private final BooleanSignal paneOpen = Signal.ofBoolean(false);
    /// Whether the expanded `LEFT` pane is currently collapsed into the compact rail.
    private final BooleanSignal leftCollapsed = Signal.ofBoolean(false);
    /// Reactive set of expanded hierarchical group keys.
    private final Signal<Set<Object>> expandedGroups = Signal.of(Set.of());
    /// Saves/restores focus across compact overlay pane presentation.
    private final OverlayFocusRestorer overlayFocus = new OverlayFocusRestorer();
    /// Active overlay drawer when in `LEFT_MINIMAL` mode.
    private @Nullable DrawerWidget minimalDrawer;
    /// Most recently resolved concrete pane display mode.
    private Fluent2PaneDisplayMode currentResolvedMode = Fluent2PaneDisplayMode.LEFT;

    /// Constructs a navigation view controlled by {@code selected} and {@code onSelect}.
    public Fluent2NavigationViewWidget(ReadableSignal<K> selected, Consumer<K> onSelect) {
        this.selected = Objects.requireNonNull(selected, "selected");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        semanticRole(SemanticRole.REGION);
    }

    /// Creates an uncontrolled navigation view starting at {@code initialSelection}.
    public static <K> Fluent2NavigationViewWidget<K> of(K initialSelection) {
        var signal = Signal.of(Objects.requireNonNull(initialSelection, "initialSelection"));
        return new Fluent2NavigationViewWidget<>(signal, signal::set);
    }

    /// Creates a controlled navigation view bound to {@code selected}.
    public static <K> Fluent2NavigationViewWidget<K> controlled(ReadableSignal<K> selected, Consumer<K> onSelect) {
        return new Fluent2NavigationViewWidget<>(selected, onSelect);
    }

    /// Sets primary navigation entries.
    public Fluent2NavigationViewWidget<K> menuItems(List<Fluent2NavigationEntry<K>> items) {
        checkBeforeMount();
        this.menuItems = List.copyOf(Objects.requireNonNull(items, "items"));
        return this;
    }

    /// Sets footer entries pinned to the bottom of left panes or trailing edge of top mode.
    public Fluent2NavigationViewWidget<K> footerItems(List<Fluent2NavigationEntry<K>> items) {
        checkBeforeMount();
        this.footerItems = List.copyOf(Objects.requireNonNull(items, "items"));
        return this;
    }

    /// Adds or hides a built-in pinned Settings footer item.
    public Fluent2NavigationViewWidget<K> showSettingsItem(boolean show, @Nullable K key) {
        checkBeforeMount();
        this.settingsKey = show ? Objects.requireNonNull(key, "settingsKey") : null;
        return this;
    }

    /// Sets the pane display mode (`AUTO` by default).
    public Fluent2NavigationViewWidget<K> paneDisplayMode(Fluent2PaneDisplayMode mode) {
        checkBeforeMount();
        this.displayMode = Objects.requireNonNull(mode, "mode");
        return this;
    }

    /// Configures responsive breakpoints used in {@link Fluent2PaneDisplayMode#AUTO}.
    public Fluent2NavigationViewWidget<K> breakpoints(float compactThreshold, float expandedThreshold) {
        checkBeforeMount();
        if (!(compactThreshold > 0f && expandedThreshold > compactThreshold && Float.isFinite(expandedThreshold))) {
            throw new IllegalArgumentException("Invalid breakpoints: " + compactThreshold + " / " + expandedThreshold);
        }
        this.compactThreshold = compactThreshold;
        this.expandedThreshold = expandedThreshold;
        return this;
    }

    /// Sets the expanded left pane width in logical dp.
    public Fluent2NavigationViewWidget<K> openPaneLength(float dp) {
        checkBeforeMount();
        if (!(dp > 0f && Float.isFinite(dp))) throw new IllegalArgumentException("openPaneLength must be positive");
        this.openPaneLength = dp;
        return this;
    }

    /// Sets the compact icon rail width in logical dp.
    public Fluent2NavigationViewWidget<K> compactPaneLength(float dp) {
        checkBeforeMount();
        if (!(dp > 0f && Float.isFinite(dp))) throw new IllegalArgumentException("compactPaneLength must be positive");
        this.compactPaneLength = dp;
        return this;
    }

    /// Shows or hides the Back button.
    public Fluent2NavigationViewWidget<K> backButtonVisible(boolean visible) {
        checkBeforeMount();
        this.backButtonVisible = visible;
        return this;
    }

    /// Binds a reactive signal controlling whether the Back button is enabled.
    public Fluent2NavigationViewWidget<K> backEnabled(ReadableBooleanSignal enabled) {
        checkBeforeMount();
        this.backEnabled = Objects.requireNonNull(enabled, "enabled");
        return this;
    }

    /// Sets the callback invoked when the Back button is activated.
    public Fluent2NavigationViewWidget<K> onBackRequested(Runnable action) {
        checkMutation();
        this.onBackRequested = Objects.requireNonNull(action, "action");
        return this;
    }

    /// Supplies a custom search slot widget.
    public Fluent2NavigationViewWidget<K> searchBox(@Nullable WidgetSource slot) {
        checkBeforeMount();
        this.searchSlot = slot;
        return this;
    }

    /// Embeds a built-in {@link SearchFieldWidget} that collapses to a search icon in compact mode.
    public Fluent2NavigationViewWidget<K> onSearchQueryChanged(@Nullable Consumer<String> listener) {
        checkBeforeMount();
        this.onSearchQueryChanged = listener;
        return this;
    }

    /// Sets an optional custom header above the main content stage.
    public Fluent2NavigationViewWidget<K> header(@Nullable WidgetSource value) {
        checkBeforeMount();
        this.header = value;
        return this;
    }

    /// Sets an optional title displayed beside the pane toggle button.
    public Fluent2NavigationViewWidget<K> paneTitle(@Nullable String title) {
        checkBeforeMount();
        this.paneTitle = title;
        if (title != null) semanticName(title);
        return this;
    }

    /// Supplies a static content source displayed in the main content stage.
    public Fluent2NavigationViewWidget<K> content(WidgetSource source) {
        checkBeforeMount();
        this.staticContent = Objects.requireNonNull(source, "source");
        this.contentBuilder = null;
        return this;
    }

    /// Supplies a keyed content builder switching reactively with the selected destination.
    public Fluent2NavigationViewWidget<K> contentBuilder(Function<K, WidgetSource> builder) {
        checkBeforeMount();
        this.contentBuilder = Objects.requireNonNull(builder, "builder");
        this.staticContent = null;
        return this;
    }

    /// Binds an optional transactional {@link Fluent2NavigationViewController}.
    public Fluent2NavigationViewWidget<K> controller(@Nullable Fluent2NavigationViewController value) {
        checkBeforeMount();
        this.controller = value;
        return this;
    }

    /// Returns the currently resolved concrete pane display mode.
    public Fluent2PaneDisplayMode resolvedMode() {
        return currentResolvedMode;
    }

    /// Returns whether the pane is expanded (in `LEFT`) or its overlay is open (`LEFT_COMPACT` / `LEFT_MINIMAL`).
    public boolean isPaneOpen() {
        return switch (currentResolvedMode) {
            case LEFT -> !leftCollapsed.peek();
            case LEFT_COMPACT, LEFT_MINIMAL -> paneOpen.peek();
            case TOP, AUTO -> false;
        };
    }

    /// Opens the expanded pane or overlay drawer.
    public void openPane() {
        if (currentResolvedMode == Fluent2PaneDisplayMode.LEFT) {
            leftCollapsed.set(false);
        } else if (currentResolvedMode == Fluent2PaneDisplayMode.LEFT_COMPACT) {
            if (!paneOpen.peek() && isMounted()) {
                overlayFocus.capture(this);
            }
            paneOpen.set(true);
        } else if (currentResolvedMode == Fluent2PaneDisplayMode.LEFT_MINIMAL) {
            // DrawerWidget/ModalWidget manages overlay focus capture and restoration.
            paneOpen.set(true);
        }
    }

    /// Closes the overlay drawer or collapses the expanded pane.
    public void closePane() {
        if (currentResolvedMode == Fluent2PaneDisplayMode.LEFT) {
            leftCollapsed.set(true);
        } else if (currentResolvedMode == Fluent2PaneDisplayMode.LEFT_COMPACT) {
            if (paneOpen.peek()) {
                paneOpen.set(false);
                if (isMounted()) {
                    overlayFocus.restoreAfterCommit(this, () -> !paneOpen.peek());
                }
            }
        } else if (paneOpen.peek()) {
            paneOpen.set(false);
        }
    }

    /// Toggles the pane between open and collapsed/closed.
    public void togglePane() {
        if (isPaneOpen()) closePane();
        else openPane();
    }

    /// Expands a hierarchical navigation group.
    public void expandGroup(Object key) {
        var next = new LinkedHashSet<>(expandedGroups.peek());
        if (next.add(key)) expandedGroups.set(Set.copyOf(next));
    }

    /// Collapses a hierarchical navigation group.
    public void collapseGroup(Object key) {
        var next = new LinkedHashSet<>(expandedGroups.peek());
        if (next.remove(key)) expandedGroups.set(Set.copyOf(next));
    }

    /// Returns whether a hierarchical navigation group is expanded.
    public boolean isGroupExpanded(Object key) {
        return expandedGroups.peek().contains(key);
    }

    /// Toggles expansion of a hierarchical group.
    private void toggleGroup(Object key) {
        if (isGroupExpanded(key)) collapseGroup(key);
        else expandGroup(key);
    }

    /// Handles LIFO system Back by closing open overlay panes before bubbling outward.
    private boolean handleBack() {
        if ((currentResolvedMode == Fluent2PaneDisplayMode.LEFT_MINIMAL
                || currentResolvedMode == Fluent2PaneDisplayMode.LEFT_COMPACT)
                && paneOpen.peek()) {
            closePane();
            return true;
        }
        return false;
    }

    /// Classifies concrete pane mode strictly from incoming outer width to eliminate resize oscillation.
    private Fluent2PaneDisplayMode classify(float outerWidth) {
        if (displayMode != Fluent2PaneDisplayMode.AUTO) {
            return displayMode;
        }
        if (outerWidth >= expandedThreshold) return Fluent2PaneDisplayMode.LEFT;
        if (outerWidth >= compactThreshold) return Fluent2PaneDisplayMode.LEFT_COMPACT;
        return Fluent2PaneDisplayMode.LEFT_MINIMAL;
    }

    /// Registers controller and Back-stack bindings on the component mount scope and builds the responsive shell.
    @Override
    protected Widget build(BuildContext cx) {
        if (controller != null) {
            controllerMountId = controller.attach(this, new Fluent2NavigationViewController.Handle() {
                @Override public void openPane() { Fluent2NavigationViewWidget.this.openPane(); }
                @Override public void closePane() { Fluent2NavigationViewWidget.this.closePane(); }
                @Override public void togglePane() { Fluent2NavigationViewWidget.this.togglePane(); }
                @Override public boolean isPaneOpen() { return Fluent2NavigationViewWidget.this.isPaneOpen(); }
                @Override public void expandGroup(Object key) { Fluent2NavigationViewWidget.this.expandGroup(key); }
                @Override public void collapseGroup(Object key) { Fluent2NavigationViewWidget.this.collapseGroup(key); }
                @Override public boolean isGroupExpanded(Object key) {
                    return Fluent2NavigationViewWidget.this.isGroupExpanded(key);
                }
            });
        }
        @Nullable var session = cx.environment().get(WindowHostSession.CURRENT);
        if (session != null) {
            backUnsubscribe = session.pushBackHandler(this::handleBack);
        }
        cx.scope().onDispose(() -> {
            if (backUnsubscribe != null) {
                backUnsubscribe.run();
                backUnsubscribe = null;
            }
            if (controller != null && controllerMountId != null) {
                controller.detach(this, controllerMountId);
                controllerMountId = null;
            }
            overlayFocus.clear();
            minimalDrawer = null;
        });
        Fluent2PaneDisplayMode seed = displayMode == Fluent2PaneDisplayMode.AUTO
                ? Fluent2PaneDisplayMode.LEFT : displayMode;
        Widget body = contentBuilder != null
                ? SwitchWidget.of(selected, key -> contentBuilder.apply(key).materialize())
                : staticContent != null ? staticContent.materialize() : BoxWidget.create();
        Widget inner = header == null ? body
                : ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(header.materialize(), FlexLayoutData.grow(1f).applyTo(body));
        var contentPortal = PortalWidget.to(contentPortalKey,
                BoxWidget.create().child(inner).style(s -> s.paddingInline(20f).paddingBlock(16f)));
        var switcher = BreakpointSwitchWidget.of(seed, this::classify, this::buildForMode);
        return new PortalScopeWidget(new ContainerWidget().children(switcher, contentPortal));
    }

    /// Builds shell layout for one resolved concrete display mode.
    private Widget buildForMode(Fluent2PaneDisplayMode mode) {
        currentResolvedMode = mode;
        minimalDrawer = null;
        if (paneOpen.peek()) paneOpen.set(false);
        return switch (mode) {
            case LEFT -> buildLeftShell();
            case LEFT_COMPACT -> buildCompactShell();
            case LEFT_MINIMAL -> buildMinimalShell();
            case TOP -> buildTopShell();
            case AUTO -> buildLeftShell();
        };
    }

    /// Builds the `LEFT` shell with collapsible expanded rail and rounded Windows 11 content stage.
    private Widget buildLeftShell() {
        Widget stage = buildContentStage(true);
        Widget rail = SwitchWidget.of(Signal.computed(leftCollapsed::get), collapsed ->
                collapsed ? buildCompactRail(false) : buildExpandedPane(false));
        return RowWidget.create()
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rail, FlexLayoutData.grow(1f).applyTo(stage))
                .style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().canvas())));
    }

    /// Builds the `LEFT_COMPACT` icon rail with non-layout-shifting overlay expansion.
    private Widget buildCompactShell() {
        Widget rail = buildCompactRail(true);
        Widget stage = buildContentStage(true);
        var base = RowWidget.create()
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rail, FlexLayoutData.grow(1f).applyTo(stage))
                .style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().canvas())));
        var overlay = ShowWidget.when(paneOpen, () -> buildOverlayPane(true));
        var shell = new Fluent2OverlayHost(base, overlay);
        shell.onKey(EventPhase.BUBBLING, cx -> {
            if (!cx.isDefaultPrevented() && paneOpen.peek()
                    && cx.event().action() == KeyAction.DOWN
                    && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                closePane();
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
        return shell;
    }

    /// Builds the `LEFT_MINIMAL` shell with a minimal top bar and modal overlay drawer.
    private Widget buildMinimalShell() {
        var topBar = buildMinimalHeader();
        var body = ColumnWidget.create()
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(topBar, FlexLayoutData.grow(1f).applyTo(buildContentStage(false)))
                .style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().canvas())));
        minimalDrawer = DrawerWidget.controlled(paneOpen, next -> {
                    if (next) openPane();
                    else closePane();
                }, paneTitle != null ? paneTitle : "Navigation", () -> buildExpandedPane(true))
                .side(DrawerSide.START)
                .extent(openPaneLength);
        return new Fluent2OverlayHost(body, minimalDrawer);
    }

    /// Builds the `TOP` horizontal navigation shell with bottom Accent indicator pills and overflow menu.
    private Widget buildTopShell() {
        var bar = buildTopNavBar();
        var stage = buildContentStage(false);
        return ColumnWidget.create()
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(bar, FlexLayoutData.grow(1f).applyTo(stage))
                .style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().canvas())));
    }

    /// Builds the minimal-mode header bar containing Back, hamburger toggle, and title/header.
    private Widget buildMinimalHeader() {
        var items = new ArrayList<Widget>();
        if (backButtonVisible) items.add(buildBackButton());
        items.add(buildHamburgerButton(this::openPane));
        if (header != null) {
            items.add(FlexLayoutData.grow(1f).applyTo(header.materialize()));
        } else if (paneTitle != null) {
            items.add(FlexLayoutData.grow(1f).applyTo(textLabel(paneTitle, Fluent2TypeScale.SUBTITLE, false, true)));
        }
        return BoxWidget.create()
                .style(s -> s.paddingInline(8f).paddingBlock(6f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().canvas())))
                .child(RowWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(items.toArray(Widget[]::new)));
    }

    /// Builds the expanded left navigation pane (`openPaneLength`).
    private Widget buildExpandedPane(boolean overlay) {
        var headerItems = new ArrayList<Widget>();
        if (backButtonVisible) headerItems.add(buildBackButton());
        headerItems.add(buildHamburgerButton(() -> {
            if (overlay) closePane();
            else togglePane();
        }));
        if (paneTitle != null && !paneTitle.isEmpty()) {
            headerItems.add(FlexLayoutData.grow(1f).applyTo(
                    textLabel(paneTitle, Fluent2TypeScale.BODY_STRONG, false, false)));
        }

        var topSection = new ArrayList<Widget>();
        topSection.add(RowWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(headerItems.toArray(Widget[]::new)));

        @Nullable Widget searchWidget = buildSearchWidget();
        if (searchWidget != null) {
            topSection.add(BoxWidget.create()
                    .style(s -> s.paddingInline(4f).paddingBlock(4f))
                    .child(searchWidget));
        }

        var listCol = ColumnWidget.create()
                .gap(2f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(buildEntryWidgets(menuItems, 0, false).toArray(Widget[]::new));
        listCol.semanticRole(SemanticRole.LIST);
        listCol.focusScope(FocusScopeConfig.DEFAULT.withRememberLastFocus(true)
                .withTabNavigation(org.glavo.oruto.core.focus.TabNavigationMode.ONCE));
        listCol.onKey(EventPhase.BUBBLING, this::handleListArrowKeys);

        var scroll = ScrollViewWidget.of(listCol).fitWidth(true);
        var parts = new ArrayList<Widget>();
        parts.add(ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(topSection.toArray(Widget[]::new)));
        parts.add(FlexLayoutData.grow(1f).applyTo(scroll));

        var footerWidgets = buildFooterWidgets(false);
        if (!footerWidgets.isEmpty()) {
            parts.add(DividerWidget.horizontal());
            var footCol = ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(footerWidgets.toArray(Widget[]::new));
            parts.add(footCol);
        }

        var pane = BoxWidget.create()
                .style(s -> {
                    s.paddingInline(6f).paddingBlock(8f);
                    s.bind(StyleKey.BACKGROUND, () -> {
                        var p = Theme.from(environment()).palette();
                        return Brush.solid(overlay ? p.surfaceElevated() : p.canvas());
                    });
                    if (overlay) {
                        s.borderWidth(1f);
                        s.bind(StyleKey.CORNER_RADII, () -> {
                            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                            return rtl ? new CornerRadii(8f, 0f, 0f, 8f) : new CornerRadii(0f, 8f, 8f, 0f);
                        });
                        s.bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle());
                        s.bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationLg());
                    }
                })
                .child(ColumnWidget.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(parts.toArray(Widget[]::new)));
        return new ConstrainedBox(pane, openPaneLength, openPaneLength, 0f);
    }

    /// Builds the compact icon-only rail (`compactPaneLength`).
    private Widget buildCompactRail(boolean expandAsOverlay) {
        var topControls = new ArrayList<Widget>();
        if (backButtonVisible) topControls.add(buildBackButton());
        topControls.add(buildHamburgerButton(() -> {
            if (expandAsOverlay) openPane();
            else leftCollapsed.set(false);
        }));
        if (searchSlot != null || onSearchQueryChanged != null) {
            var searchBtn = IconButtonWidget.of(StandardIcon.SEARCH, "Search", () -> {
                if (expandAsOverlay) openPane();
                else leftCollapsed.set(false);
                focusSearchAfterCommit();
            }).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
            topControls.add(TooltipWidget.of(searchBtn, "Search"));
        }

        var itemWidgets = buildEntryWidgets(menuItems, 0, true);
        var listCol = ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(itemWidgets.toArray(Widget[]::new));
        listCol.semanticRole(SemanticRole.LIST);
        listCol.focusScope(FocusScopeConfig.DEFAULT.withRememberLastFocus(true)
                .withTabNavigation(org.glavo.oruto.core.focus.TabNavigationMode.ONCE));
        listCol.onKey(EventPhase.BUBBLING, this::handleListArrowKeys);

        var parts = new ArrayList<Widget>();
        parts.add(ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(topControls.toArray(Widget[]::new)));
        parts.add(FlexLayoutData.grow(1f).applyTo(ScrollViewWidget.of(listCol).fitWidth(true)));

        var footerWidgets = buildFooterWidgets(true);
        if (!footerWidgets.isEmpty()) {
            parts.add(DividerWidget.horizontal());
            parts.add(ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(footerWidgets.toArray(Widget[]::new)));
        }

        var rail = BoxWidget.create()
                .style(s -> s.paddingInline(4f).paddingBlock(8f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().canvas())))
                .child(ColumnWidget.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(parts.toArray(Widget[]::new)));
        return new ConstrainedBox(rail, compactPaneLength, compactPaneLength, 0f);
    }

    /// Builds an overlay backdrop + expanded pane for compact-mode expansion.
    private Widget buildOverlayPane(boolean dismissOnScrim) {
        var pane = buildExpandedPane(true);
        pane.hitTestPolicy(HitTestPolicy.OPAQUE);
        var scrim = new ContainerWidget() {
            {
                children(pane);
                hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
                focusScope(new FocusScopeConfig(true, 0));
                style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Color.TRANSPARENT)));
            }
            @Override
            public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : openPaneLength;
                float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 400f;
                var pm = cx.layout(pane, new BoxConstraints(0f, w, h, h), false);
                boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                cx.place(pane, rtl ? w - pm.width() : 0f, 0f);
                return LayoutMetrics.of(w, h);
            }
        };
        if (dismissOnScrim) {
            scrim.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    closePane();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
        }
        return scrim;
    }

    /// Builds the horizontal `TOP` navigation bar (`48dp` height) with overflow menu support.
    private Widget buildTopNavBar() {
        var left = new ArrayList<Widget>();
        if (backButtonVisible) left.add(buildBackButton());
        if (paneTitle != null && !paneTitle.isEmpty()) {
            left.add(textLabel(paneTitle, Fluent2TypeScale.BODY_STRONG, false, false));
        }

        var navRow = new TopNavOverflowBar<>(this, menuItems);
        navRow.focusScope(FocusScopeConfig.DEFAULT.withRememberLastFocus(true)
                .withTabNavigation(org.glavo.oruto.core.focus.TabNavigationMode.ONCE));
        navRow.onKey(EventPhase.BUBBLING, this::handleTopBarArrowKeys);

        var right = new ArrayList<Widget>();
        @Nullable Widget searchWidget = buildSearchWidget();
        if (searchWidget != null) {
            right.add(new ConstrainedBox(searchWidget, 160f, 240f, 0f));
        }
        if (settingsKey != null) {
            K targetKey = settingsKey;
            right.add(TooltipWidget.of(
                    IconButtonWidget.of(StandardIcon.SETTINGS, "Settings", () -> onSelect.accept(targetKey))
                            .controlStyle(ControlStyle.QUIET).size(ControlSize.S),
                    "Settings"));
        }

        var barChildren = new ArrayList<Widget>();
        barChildren.addAll(left);
        barChildren.add(FlexLayoutData.grow(1f).applyTo(navRow));
        barChildren.addAll(right);
        var bar = BoxWidget.create()
                .style(s -> s.paddingInline(8f).paddingBlock(6f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().canvas())))
                .child(RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(barChildren.toArray(Widget[]::new)));
        return new ConstrainedBox(bar, 0f, Float.POSITIVE_INFINITY, 48f);
    }

    /// Builds the rounded Windows 11 content stage hosting the projected {@code MovableContent} portal target.
    private Widget buildContentStage(boolean leftPane) {
        var stage = BoxWidget.create().child(PortalTargetWidget.stack(contentPortalKey).fill(true));
        stage.style(s -> {
            s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surface()));
            if (leftPane) {
                s.borderWidth(1f);
                s.bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle());
                s.bind(StyleKey.CORNER_RADII, () -> {
                    boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                    return rtl ? new CornerRadii(0f, 8f, 0f, 0f) : new CornerRadii(8f, 0f, 0f, 0f);
                });
            }
        });
        return stage;
    }

    /// Builds footer item widgets including optional built-in Settings row.
    private List<Widget> buildFooterWidgets(boolean compact) {
        var list = new ArrayList<Fluent2NavigationEntry<K>>(footerItems);
        if (settingsKey != null) {
            list.add(Fluent2NavigationEntry.item(settingsKey, "Settings", StandardIcon.SETTINGS));
        }
        return buildEntryWidgets(list, 0, compact);
    }

    /// Recursively builds widgets for navigation entries (supporting hierarchical expandable groups).
    private List<Widget> buildEntryWidgets(List<Fluent2NavigationEntry<K>> entries, int depth, boolean compact) {
        var result = new ArrayList<Widget>(entries.size());
        for (var entry : entries) {
            switch (entry) {
                case Fluent2NavigationEntry.Header<K> h -> {
                    if (!compact) {
                        result.add(BoxWidget.create()
                                .style(s -> s.paddingInline(12f + depth * 16f).paddingBlock(6f))
                                .child(textLabel(h.title(), Fluent2TypeScale.CAPTION, true, true)));
                    }
                }
                case Fluent2NavigationEntry.Separator<K> ignored -> result.add(DividerWidget.horizontal());
                case Fluent2NavigationEntry.Item<K> item -> {
                    if (compact) {
                        result.add(buildCompactItem(item));
                    } else {
                        result.add(buildExpandedItem(item, depth));
                    }
                }
            }
        }
        return result;
    }

    /// Builds a single expanded navigation item row plus optional animated nested children.
    private Widget buildExpandedItem(Fluent2NavigationEntry.Item<K> item, int depth) {
        boolean hasChildren = !item.children().isEmpty();
        var row = new NavRow<>(this, item, depth, hasChildren, false);
        if (!hasChildren) return row;

        var childrenContainer = SwitchWidget.of(
                Signal.computed(() -> expandedGroups.get().contains(item.key())),
                open -> open
                        ? ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                                .children(buildEntryWidgets(item.children(), depth + 1, false).toArray(Widget[]::new))
                        : BoxWidget.create());
        var animated = AnimatedSizeWidget.of(childrenContainer).spring(SpringSpec.SNAPPY);
        return ColumnWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(row, animated);
    }

    /// Builds a single compact rail icon button with tooltip (and submenu flyout for groups).
    private Widget buildCompactItem(Fluent2NavigationEntry.Item<K> item) {
        var row = new NavRow<>(this, item, 0, !item.children().isEmpty(), true);
        if (item.children().isEmpty()) {
            return TooltipWidget.of(row, item.label());
        }
        var subItems = flattenMenuItems(item.children());
        var menu = MenuWidget.of(item.label(), subItems);
        return TooltipWidget.of(menu, item.label());
    }

    /// Converts nested navigation entries into flat {@link MenuItem} entries for compact/overflow menus.
    private List<MenuItem> flattenMenuItems(List<Fluent2NavigationEntry<K>> entries) {
        var list = new ArrayList<MenuItem>();
        for (var entry : entries) {
            if (entry instanceof Fluent2NavigationEntry.Item<K> item) {
                if (item.children().isEmpty()) {
                    list.add(MenuItem.of(item.label(), () -> onSelect.accept(item.key())));
                } else {
                    list.add(MenuItem.submenu(item.label(), flattenMenuItems(item.children())));
                }
            } else if (entry instanceof Fluent2NavigationEntry.Separator<K>) {
                list.add(MenuItem.separator());
            }
        }
        return list;
    }

    /// Creates the optional search box widget.
    private @Nullable Widget buildSearchWidget() {
        if (searchSlot != null) return searchSlot.materialize();
        if (onSearchQueryChanged != null) {
            var field = SearchFieldWidget.of("").placeholder("Search");
            field.onChange(onSearchQueryChanged);
            activeSearchField = field;
            return field;
        }
        return null;
    }

    /// Schedules keyboard focus onto the active search input after expanding from compact mode.
    private void focusSearchAfterCommit() {
        runtime().scheduleAfterCommit(() -> {
            if (isMounted() && activeSearchField != null && activeSearchField.isMounted()) {
                focusManager().requestFocus(new FocusTarget(activeSearchField.input()), FocusOrigin.KEYBOARD);
            }
        });
    }

    /// Renders styled text when fonts are installed in the environment, keeping fontless headless tests safe.
    private Widget textLabel(String text, Fluent2TypeScale scale, boolean muted, boolean wrap) {
        if (!environment().containsLocal(TextWidget.FONTS)) {
            return BoxWidget.create();
        }
        return Fluent2Text.of(text, scale).muted(muted).wrap(wrap).materialize();
    }

    /// Creates a persistent Back button widget whose disabled state tracks {@link #backEnabled} without remounting.
    private Widget buildBackButton() {
        var btn = IconButtonWidget.of(StandardIcon.CHEVRON_LEFT, "Back", onBackRequested)
                .controlStyle(ControlStyle.QUIET)
                .size(ControlSize.S)
                .disabled(!backEnabled.peek());
        btn.whenActive(scope -> scope.effect(() -> {
            boolean enabled = backEnabled.get();
            btn.runtime().scheduleAfterCommit(() -> {
                if (btn.isMounted()) btn.disabled(!enabled);
            });
        }));
        return btn;
    }

    /// Creates the hamburger pane toggle button.
    private Widget buildHamburgerButton(Runnable action) {
        return IconButtonWidget.custom((canvas, rect, ink, stroke) -> {
            for (int i = 1; i <= 3; i++) {
                float y = rect.y() + rect.height() * i / 4f - stroke * 0.5f;
                canvas.fillRect(new Rect(rect.x(), y, rect.width(), stroke), Brush.solid(ink));
            }
        }, "Toggle navigation", action).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
    }

    /// Handles Up/Down arrow navigation inside left-pane navigation lists.
    private void handleListArrowKeys(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
        if (cx.isDefaultPrevented() || cx.event().action() != KeyAction.DOWN) return;
        PhysicalKey key = cx.event().physicalKey();
        if (key == PhysicalKey.DOWN) {
            if (focusManager().moveFocusDirection(FocusDirection.DOWN, FocusOrigin.KEYBOARD)) cx.preventDefault();
        } else if (key == PhysicalKey.UP) {
            if (focusManager().moveFocusDirection(FocusDirection.UP, FocusOrigin.KEYBOARD)) cx.preventDefault();
        }
    }

    /// Handles Left/Right arrow navigation inside the horizontal `TOP` bar.
    private void handleTopBarArrowKeys(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
        if (cx.isDefaultPrevented() || cx.event().action() != KeyAction.DOWN) return;
        PhysicalKey key = cx.event().physicalKey();
        if (key == PhysicalKey.RIGHT) {
            if (focusManager().moveFocusDirection(FocusDirection.RIGHT, FocusOrigin.KEYBOARD)) cx.preventDefault();
        } else if (key == PhysicalKey.LEFT) {
            if (focusManager().moveFocusDirection(FocusDirection.LEFT, FocusOrigin.KEYBOARD)) cx.preventDefault();
        }
    }

    /// Selects a destination key and dismisses overlay panes in minimal/compact modes.
    private void activateItem(Fluent2NavigationEntry.Item<K> item) {
        if (item.disabled()) return;
        if (!item.children().isEmpty()) {
            toggleGroup(item.key());
            return;
        }
        onSelect.accept(item.key());
        if (currentResolvedMode == Fluent2PaneDisplayMode.LEFT_MINIMAL
                || currentResolvedMode == Fluent2PaneDisplayMode.LEFT_COMPACT) {
            closePane();
        }
    }

    /// Interactive WinUI 3 navigation row supporting vertical selection pill, hierarchy chevron, and `TOP` pill.
    @NotNullByDefault
    private static final class NavRow<K> extends Control<NavRow<K>, ControlBehavior<NavRow<K>>> {
        private final Fluent2NavigationViewWidget<K> owner;
        private final Fluent2NavigationEntry.Item<K> item;
        private final int depth;
        private final boolean hasChildren;
        private final boolean compact;
        private final boolean topMode;

        NavRow(Fluent2NavigationViewWidget<K> owner, Fluent2NavigationEntry.Item<K> item,
               int depth, boolean hasChildren, boolean compact) {
            this(owner, item, depth, hasChildren, compact, false);
        }

        NavRow(Fluent2NavigationViewWidget<K> owner, Fluent2NavigationEntry.Item<K> item,
               int depth, boolean hasChildren, boolean compact, boolean topMode) {
            super(new NavRowBehavior<>(), new NavRowSkin<>());
            this.owner = owner;
            this.item = item;
            this.depth = depth;
            this.hasChildren = hasChildren;
            this.compact = compact;
            this.topMode = topMode;
            focusable(!item.disabled());
            disabled(item.disabled());
            semanticName(item.label());
            style(s -> s.cursor(item.disabled() ? CursorShape.DEFAULT : CursorShape.POINTER));
            whenActive(scope -> watchSemantics(scope, () -> {
                owner.selected.get();
                if (hasChildren) owner.expandedGroups.get();
            }));
            onSlotRecycle(() -> ((NavRowBehavior<K>) behavior()).resetPress(this));
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                owner.selected.get();
                if (hasChildren) owner.expandedGroups.get();
            });
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.LIST_ITEM;
        }

        @Override
        public int semanticFlags(@Nullable PartId part) {
            int flags = 0;
            if (Objects.equals(owner.selected.peek(), item.key())) flags |= SemanticFlag.SELECTED.mask();
            if (hasChildren && owner.isGroupExpanded(item.key())) flags |= SemanticFlag.EXPANDED.mask();
            return flags;
        }
    }

    /// Pointer, keyboard (`Enter`/`Space`/`Right`/`Left`), and semantic `CLICK` handling for {@link NavRow}.
    @NotNullByDefault
    private static final class NavRowBehavior<K> implements ControlBehavior<NavRow<K>> {
        private int activePointer = -1;
        private boolean pressedInside;

        void resetPress(NavRow<K> c) {
            activePointer = -1;
            pressedInside = false;
            c.setPseudoState(PseudoState.PRESSED, false);
        }

        @Override
        public void pointer(NavRow<K> c, org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.CANCEL || e.action() == PointerAction.LEAVE) {
                resetPress(c);
                return;
            }
            if (c.item.disabled() || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(c) || e.button() > 1) {
                if (e.action() == PointerAction.UP) resetPress(c);
                return;
            }
            if (e.action() == PointerAction.DOWN) {
                activePointer = e.pointerId();
                pressedInside = true;
                c.setPseudoState(PseudoState.PRESSED, true);
                c.focusManager().requestFocus(new FocusTarget(c), FocusOrigin.POINTER);
                cx.stopPropagation();
            } else if (e.action() == PointerAction.MOVE) {
                if (activePointer == e.pointerId() && !Fluent2RowChrome.isInside(c, cx.localX(), cx.localY())) {
                    resetPress(c);
                }
            } else if (e.action() == PointerAction.UP) {
                boolean fire = activePointer == e.pointerId()
                        && pressedInside
                        && Fluent2RowChrome.isInside(c, cx.localX(), cx.localY());
                resetPress(c);
                if (fire) {
                    c.owner.activateItem(c.item);
                    cx.preventDefault();
                }
            }
        }

        @Override
        public void key(NavRow<K> c, org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
            var e = cx.event();
            if (c.item.disabled() || e.action() != KeyAction.DOWN) return;
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            PhysicalKey key = e.physicalKey();
            if (key == PhysicalKey.ENTER || key == PhysicalKey.SPACE) {
                c.owner.activateItem(c.item);
                cx.preventDefault();
            } else if (c.hasChildren && !c.topMode) {
                if (key == (rtl ? PhysicalKey.LEFT : PhysicalKey.RIGHT) && !c.owner.isGroupExpanded(c.item.key())) {
                    c.owner.expandGroup(c.item.key());
                    cx.preventDefault();
                } else if (key == (rtl ? PhysicalKey.RIGHT : PhysicalKey.LEFT) && c.owner.isGroupExpanded(c.item.key())) {
                    c.owner.collapseGroup(c.item.key());
                    cx.preventDefault();
                }
            }
        }

        @Override
        public boolean perform(NavRow<K> c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || c.item.disabled()) return false;
            c.owner.activateItem(c.item);
            return true;
        }
    }

    /// WinUI 3 row painter supporting left expanded, compact icon rail, and horizontal `TOP` styles.
    @NotNullByDefault
    private static final class NavRowSkin<K> implements ControlSkin<NavRow<K>> {
        private final Fluent2RowChrome.CachedTextLayout measureCache = new Fluent2RowChrome.CachedTextLayout();
        private final Fluent2RowChrome.CachedTextLayout paintCache = new Fluent2RowChrome.CachedTextLayout();

        @Override
        public LayoutMetrics measure(NavRow<K> c, LayoutContext cx, BoxConstraints limits) {
            if (c.compact) {
                var size = limits.constrain(new Size(38f, 36f));
                return LayoutMetrics.of(size.width(), size.height());
            }
            var text = measureCache.getOrShape(c, c.item.label(), Fluent2TypeScale.BODY.fontSize(), 400f,
                    Fluent2TypeScale.BODY.lineHeightRatio());
            float textW = text == null ? c.item.label().length() * 7f : text.extent().width();
            float iconW = c.item.icon() == null ? 0f : 26f;
            float chevronW = c.hasChildren ? 22f : 0f;
            float indent = c.topMode ? 0f : c.depth * 16f;
            float minW = c.topMode ? 48f : 80f;
            var size = limits.constrain(new Size(Math.max(minW, indent + 24f + iconW + textW + chevronW), 36f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(NavRow<K> c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = Theme.from(c.environment());
            var p = theme.palette();
            boolean disabled = c.item.disabled() || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(c);
            boolean isSelected = Objects.equals(c.owner.selected.peek(), c.item.key());
            boolean hovered = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            boolean pressed = !disabled && (c.pseudoStateMask() & PseudoState.PRESSED.mask()) != 0;
            boolean focused = !disabled && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;

            Fluent2RowChrome.paintPillBackground(canvas, box, 2f, 1f, theme, isSelected, hovered, pressed, false);
            if (isSelected && !disabled) {
                if (c.topMode) {
                    Fluent2RowChrome.paintSelectionPillHorizontal(canvas, box, p.accent());
                } else {
                    Fluent2RowChrome.paintSelectionPillVertical(canvas, box, p.accent(), rtl, 2f);
                }
            }
            Color ink = disabled ? p.textDisabled() : p.textPrimary();
            if (c.compact) {
                StandardIcon icon = c.item.icon() != null ? c.item.icon() : StandardIcon.INFO;
                VectorIcons.paint(canvas, icon, new Rect(box.centerX() - 8f, box.centerY() - 8f, 16f, 16f), ink, 1.5f);
            } else {
                float start = 12f + (c.topMode ? 0f : c.depth * 16f);
                if (c.item.icon() != null) {
                    float ix = rtl ? box.maxX() - start - 16f : box.x() + start;
                    VectorIcons.paint(canvas, c.item.icon(), new Rect(ix, box.centerY() - 8f, 16f, 16f), ink, 1.5f);
                    start += 26f;
                }
                var text = paintCache.getOrShape(c, c.item.label(), Fluent2TypeScale.BODY.fontSize(),
                        isSelected ? 600f : 400f, Fluent2TypeScale.BODY.lineHeightRatio());
                if (text != null) {
                    float tx = rtl ? box.maxX() - start - text.extent().width() : box.x() + start;
                    canvas.drawGlyphRuns(text.glyphRuns(), tx,
                            box.centerY() - text.extent().height() * 0.5f, Brush.solid(ink));
                }
                if (c.hasChildren) {
                    boolean expanded = c.owner.isGroupExpanded(c.item.key());
                    float cx = rtl ? box.x() + 8f : box.maxX() - 22f;
                    StandardIcon chev = expanded ? StandardIcon.CHEVRON_DOWN : StandardIcon.CHEVRON_RIGHT;
                    VectorIcons.paint(canvas, chev, new Rect(cx, box.centerY() - 6f, 12f, 12f), p.textSecondary(), 1.5f);
                }
            }
            if (focused) {
                Fluent2RowChrome.paintFocusRing(canvas,
                        RoundedRect.of(box.inset(1f, 1f), CornerRadii.all(4f)), p.focusRing());
            }
        }
    }

    /// Single-child container enforcing explicit width bounds and minimum height.
    @NotNullByDefault
    private static final class ConstrainedBox extends ContainerWidget {
        private final Widget child;
        private final float minWidth;
        private final float maxWidth;
        private final float minHeight;

        ConstrainedBox(Widget child, float minWidth, float maxWidth, float minHeight) {
            this.child = child;
            this.minWidth = minWidth;
            this.maxWidth = maxWidth;
            this.minHeight = minHeight;
            children(child);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float loW = Math.min(Math.max(limits.minWidth(), minWidth), limits.maxWidth());
            float hiW = Math.max(loW, Math.min(limits.maxWidth(), maxWidth));
            float loH = Math.min(Math.max(limits.minHeight(), minHeight), limits.maxHeight());
            var m = cx.layout(child, new BoxConstraints(loW, hiW, loH, limits.maxHeight()), false);
            cx.place(child, 0f, 0f);
            return m;
        }
    }

    /// Horizontal `TOP` mode navigation strip with automatic overflow into a `...` flyout button.
    @NotNullByDefault
    private static final class TopNavOverflowBar<K> extends ContainerWidget {
        private final Fluent2NavigationViewWidget<K> owner;
        private final List<NavRow<K>> rows = new ArrayList<>();
        private final List<Fluent2NavigationEntry.Item<K>> items = new ArrayList<>();
        private final Fluent2FlyoutWidget overflow;
        private @Unmodifiable List<Widget> active = List.of();
        private int fitCount;
        private int overflowCount;

        TopNavOverflowBar(Fluent2NavigationViewWidget<K> owner, List<Fluent2NavigationEntry<K>> entries) {
            this.owner = owner;
            var all = new ArrayList<Widget>();
            for (var entry : entries) {
                if (entry instanceof Fluent2NavigationEntry.Item<K> item) {
                    items.add(item);
                    var row = new NavRow<>(owner, item, 0, !item.children().isEmpty(), false, true);
                    rows.add(row);
                    all.add(row);
                }
            }
            var trigger = org.glavo.oruto.widgets.ActionButtonWidget.of("...", this::toggleOverflow)
                    .controlStyle(ControlStyle.QUIET)
                    .size(ControlSize.S);
            trigger.semanticName("More navigation items");
            overflow = Fluent2FlyoutWidget.of(trigger, this::buildOverflowMenu).padding(4f, 4f);
            all.add(overflow);
            children(all.toArray(Widget[]::new));
            active = List.copyOf(all);
        }

        private void toggleOverflow() {
            overflow.toggle();
        }

        private WidgetSource buildOverflowMenu() {
            var menuRows = new ArrayList<Widget>();
            for (int i = fitCount; i < items.size(); i++) {
                var item = items.get(i);
                var btn = org.glavo.oruto.widgets.ActionButtonWidget.of(item.label(), () -> {
                    owner.onSelect.accept(item.key());
                    overflow.close();
                }).controlStyle(ControlStyle.QUIET).size(ControlSize.M);
                if (item.disabled()) btn.disabled(true);
                menuRows.add(btn);
            }
            return ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(menuRows.toArray(Widget[]::new));
        }

        int overflowCount() {
            return overflowCount;
        }

        @Override
        public @Unmodifiable List<Widget> activeChildren() {
            return active;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : Float.POSITIVE_INFINITY;
            float gap = 4f;
            var loose = new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, 36f);
            float overflowW = cx.intrinsic(overflow, IntrinsicKind.MAX_INLINE, 36f);
            if (!(overflowW > 0f)) overflowW = 36f;

            var widths = new float[rows.size()];
            float totalW = 0f;
            for (int i = 0; i < rows.size(); i++) {
                var m = cx.layout(rows.get(i), loose, false);
                widths[i] = m.width();
                totalW += widths[i] + (i > 0 ? gap : 0f);
            }

            int fitted = rows.size();
            if (totalW > maxW) {
                float used = overflowW;
                fitted = 0;
                for (int i = 0; i < rows.size(); i++) {
                    float needed = widths[i] + (fitted > 0 ? gap : 0f) + gap;
                    if (used + needed <= maxW) {
                        used += widths[i] + gap;
                        fitted++;
                    } else {
                        break;
                    }
                }
            }

            fitCount = fitted;
            overflowCount = rows.size() - fitted;
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var nextActive = new ArrayList<Widget>(fitted + (overflowCount > 0 ? 1 : 0));
            float cursor = 0f;
            float totalUsed = 0f;
            for (int i = 0; i < fitted; i++) totalUsed += widths[i] + (i > 0 ? gap : 0f);
            if (overflowCount > 0) totalUsed += (fitted > 0 ? gap : 0f) + overflowW;

            float width = Float.isFinite(maxW) ? Math.min(maxW, Math.max(limits.minWidth(), totalUsed))
                    : Math.max(limits.minWidth(), totalUsed);
            for (int i = 0; i < fitted; i++) {
                float x = rtl ? width - cursor - widths[i] : cursor;
                cx.place(rows.get(i), x, 0f);
                nextActive.add(rows.get(i));
                cursor += widths[i] + gap;
            }
            if (overflowCount > 0) {
                var om = cx.layout(overflow, BoxConstraints.tightFor(overflowW, 36f), false);
                float ox = rtl ? width - cursor - om.width() : cursor;
                cx.place(overflow, ox, 0f);
                nextActive.add(overflow);
            }
            active = List.copyOf(nextActive);
            return LayoutMetrics.of(width, 36f);
        }
    }
}
