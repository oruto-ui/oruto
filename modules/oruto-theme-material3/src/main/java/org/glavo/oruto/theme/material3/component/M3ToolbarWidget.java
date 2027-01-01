package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.Edge;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.CommandBarLabelPosition;
import org.glavo.oruto.widgets.CommandBarWidget;
import org.glavo.oruto.widgets.DividerWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.TooltipWidget;
import org.glavo.oruto.widgets.UIAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 toolbar supporting Docked, Floating Horizontal, and Floating Vertical modes
/// in Standard and Vibrant M3 Expressive palettes with priority overflow and optional paired FAB.
@NotNullByDefault
public final class M3ToolbarWidget extends ContainerWidget {
    /// Layout mode.
    private M3ToolbarStyle toolbarStyle;
    /// Color palette (`STANDARD` vs `VIBRANT`).
    private M3ToolbarColor colorStyle = M3ToolbarColor.STANDARD;
    /// Primary commands rendered on the toolbar.
    private @Unmodifiable List<CommandBarItem> primaryItems = List.of();
    /// Optional live observable primary actions (`null` denotes a separator).
    private @Nullable @Unmodifiable List<@Nullable UIAction> primaryActions;
    /// Secondary overflow commands.
    private @Unmodifiable List<CommandBarItem> secondaryItems = List.of();
    /// Optional custom widget slots replacing `CommandBarWidget` content when non-empty.
    private @Unmodifiable List<Widget> customSlots = List.of();
    /// Optional paired FAB widget.
    private @Nullable Widget fab;
    /// Optional reactive visibility toggle for scroll-driven collapsing.
    private @Nullable ReadableBooleanSignal expanded;
    /// Underlying command bar used for adaptive overflow in horizontal modes.
    private @Nullable CommandBarWidget commandBar;
    /// Last mounted bar surface node.
    private @Nullable Widget contentRoot;

    /// Constructs a toolbar with the specified layout mode.
    public M3ToolbarWidget(M3ToolbarStyle toolbarStyle) {
        this.toolbarStyle = Objects.requireNonNull(toolbarStyle, "toolbarStyle");
        focusScope(FocusScopeConfig.toolbar());
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onKey(EventPhase.BUBBLING, this::handleArrowNavigation);
        rebuild();
    }

    /// Creates a docked `64dp` full-width toolbar from command descriptors.
    public static M3ToolbarWidget docked(List<CommandBarItem> items) {
        return new M3ToolbarWidget(M3ToolbarStyle.DOCKED).primaryCommands(items);
    }

    /// Creates a horizontal floating pill toolbar from command descriptors.
    public static M3ToolbarWidget floating(List<CommandBarItem> items) {
        return new M3ToolbarWidget(M3ToolbarStyle.FLOATING_HORIZONTAL).primaryCommands(items);
    }

    /// Creates a vertical floating pill toolbar from command descriptors.
    public static M3ToolbarWidget floatingVertical(List<CommandBarItem> items) {
        return new M3ToolbarWidget(M3ToolbarStyle.FLOATING_VERTICAL).primaryCommands(items);
    }

    /// Sets the toolbar layout style.
    public M3ToolbarWidget toolbarStyle(M3ToolbarStyle value) {
        checkMutation();
        if (toolbarStyle != Objects.requireNonNull(value, "value")) {
            toolbarStyle = value;
            rebuild();
        }
        return this;
    }

    /// Sets the color scheme (`STANDARD` or `VIBRANT`).
    public M3ToolbarWidget colorStyle(M3ToolbarColor value) {
        checkMutation();
        if (colorStyle != Objects.requireNonNull(value, "value")) {
            colorStyle = value;
            rebuild();
        }
        return this;
    }

    /// Replaces primary command descriptors.
    public M3ToolbarWidget primaryCommands(List<CommandBarItem> items) {
        checkMutation();
        primaryActions = null;
        customSlots = List.of();
        primaryItems = List.copyOf(Objects.requireNonNull(items, "items"));
        rebuild();
        return this;
    }

    /// Replaces primary commands with live observable {@link UIAction}s (`null` denotes a separator).
    public M3ToolbarWidget primaryActions(List<@Nullable UIAction> actions) {
        checkMutation();
        Objects.requireNonNull(actions, "actions");
        primaryActions = Collections.unmodifiableList(new ArrayList<>(actions));
        customSlots = List.of();
        var items = new ArrayList<CommandBarItem>(actions.size());
        for (var action : actions) {
            items.add(action == null ? CommandBarItem.separator() : action.toCommandBarItem());
        }
        primaryItems = List.copyOf(items);
        rebuild();
        return this;
    }

    /// Replaces toolbar items with custom widget slots.
    public M3ToolbarWidget customSlots(List<Widget> slots) {
        checkMutation();
        primaryActions = null;
        primaryItems = List.of();
        customSlots = List.copyOf(Objects.requireNonNull(slots, "slots"));
        rebuild();
        return this;
    }

    /// Sets secondary commands placed inside the overflow `...` menu.
    public M3ToolbarWidget secondaryCommands(List<CommandBarItem> items) {
        checkMutation();
        secondaryItems = List.copyOf(Objects.requireNonNull(items, "items"));
        if (commandBar != null) commandBar.secondaryCommands(secondaryItems);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Attaches an optional paired FAB (`12dp` gap outside floating toolbar, or trailing inside docked bar).
    public M3ToolbarWidget fab(@Nullable Widget widget) {
        checkMutation();
        if (fab != widget) {
            fab = widget;
            rebuild();
        }
        return this;
    }

    /// Binds an optional reactive expansion signal that hides/reveals the toolbar smoothly.
    public M3ToolbarWidget expanded(@Nullable ReadableBooleanSignal signal) {
        checkMutation();
        if (expanded != signal) {
            expanded = signal;
            rebuild();
        }
        return this;
    }

    /// Returns the active layout style.
    public M3ToolbarStyle toolbarStyle() { return toolbarStyle; }

    /// Returns the active color palette.
    public M3ToolbarColor colorStyle() { return colorStyle; }

    /// Returns how many primary commands overflowed in the latest horizontal layout pass.
    public int overflowedPrimaryCount() {
        return commandBar == null ? 0 : commandBar.overflowedPrimaryCount();
    }

    /// Returns the underlying {@link CommandBarWidget} when using adaptive horizontal overflow.
    public @Nullable CommandBarWidget commandBar() { return commandBar; }

    /// Exposes toolbar semantics.
    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.TOOLBAR;
    }

    /// Builds the toolbar surface and optional paired FAB.
    private void rebuild() {
        commandBar = null;
        boolean vertical = toolbarStyle == M3ToolbarStyle.FLOATING_VERTICAL;
        boolean docked = toolbarStyle == M3ToolbarStyle.DOCKED;
        Widget inner = vertical ? buildVerticalContent() : buildHorizontalContent();
        applyPaletteTint(inner);
        var surface = new ToolbarSurface(this, inner, docked, vertical);
        Widget composed;
        if (fab == null) {
            composed = surface;
        } else if (docked) {
            var row = FlexWidget.create(FlexDirection.INLINE)
                    .gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexLayoutData.grow(1f).applyTo(inner), fab);
            composed = new ToolbarSurface(this, row, true, false);
        } else if (vertical) {
            composed = ColumnWidget.create()
                    .gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(surface, fab);
        } else {
            composed = FlexWidget.create(FlexDirection.INLINE)
                    .gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(surface, fab);
        }
        if (expanded != null) {
            Edge edge = vertical ? Edge.RIGHT : Edge.BOTTOM;
            var transition = PresenceTransition.fade()
                    .combinedWith(PresenceTransition.slide(edge, 16f));
            var wrapped = BoxWidget.create().child(composed);
            wrapped.transition(transition, transition);
            contentRoot = ShowWidget.when(expanded, () -> wrapped);
        } else {
            contentRoot = composed;
        }
        children(contentRoot);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Builds the horizontal adaptive {@link CommandBarWidget} or custom slot row.
    private Widget buildHorizontalContent() {
        if (!customSlots.isEmpty()) {
            return FlexWidget.create(FlexDirection.INLINE)
                    .gap(4f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(customSlots.toArray(Widget[]::new));
        }
        var bar = new CommandBarWidget();
        bar.labelPosition(shouldCollapseLabels() ? CommandBarLabelPosition.COLLAPSED : CommandBarLabelPosition.BESIDE);
        if (primaryActions != null) {
            bar.primaryActions(primaryActions);
        } else {
            bar.primaryCommands(primaryItems);
        }
        if (!secondaryItems.isEmpty()) bar.secondaryCommands(secondaryItems);
        commandBar = bar;
        return bar;
    }

    /// Builds vertical item buttons or custom slots for {@link M3ToolbarStyle#FLOATING_VERTICAL}.
    private Widget buildVerticalContent() {
        var col = ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        if (!customSlots.isEmpty()) {
            col.children(customSlots.toArray(Widget[]::new));
            return col;
        }
        var nodes = new ArrayList<Widget>(primaryItems.size());
        if (primaryActions != null) {
            for (var action : primaryActions) {
                if (action == null) {
                    nodes.add(DividerWidget.horizontal());
                } else {
                    var btn = ActionButtonWidget.of(action).controlStyle(ControlStyle.QUIET).size(ControlSize.M);
                    nodes.add(TooltipWidget.of(btn, action.label().peek()));
                }
            }
        } else {
            for (var item : primaryItems) {
                if (item.isSeparator()) {
                    nodes.add(DividerWidget.horizontal());
                } else if (item.icon() != null) {
                    var btn = IconButtonWidget.of(item.icon(), item.label(),
                                    Objects.requireNonNullElse(item.action(), () -> {}))
                            .controlStyle(ControlStyle.QUIET)
                            .size(ControlSize.M)
                            .selected(item.checked());
                    if (item.disabled()) btn.disabled(true);
                    if (item.accelerator() != null) {
                        btn.accelerator(item.accelerator(), Objects.requireNonNullElse(item.action(), () -> {}));
                    }
                    nodes.add(M3Tooltip.plainWidget(btn, item.label()));
                } else {
                    var btn = ActionButtonWidget.of(item.label(),
                                    Objects.requireNonNullElse(item.action(), () -> {}))
                            .controlStyle(ControlStyle.QUIET)
                            .size(ControlSize.S)
                            .role(item.role());
                    if (item.disabled()) btn.disabled(true);
                    nodes.add(btn);
                }
            }
        }
        col.children(nodes.toArray(Widget[]::new));
        return col;
    }

    /// Collapses button labels to icon-only mode when every non-separator command carries an icon.
    private boolean shouldCollapseLabels() {
        boolean hasCommand = false;
        for (var item : primaryItems) {
            if (item.isSeparator()) continue;
            hasCommand = true;
            if (item.icon() == null) return false;
        }
        return hasCommand;
    }

    /// Applies the Standard or Vibrant foreground tint across toolbar children dynamically.
    private void applyPaletteTint(Widget root) {
        root.style(s -> s.bind(StyleKey.FOREGROUND, () -> contentColor()));
        for (var child : root.children()) {
            child.style(s -> s.bind(StyleKey.FOREGROUND, () -> contentColor()));
        }
    }

    /// Resolves container fill for the active color style.
    private Color containerColor() {
        var colors = Material3Tokens.from(environment()).colors();
        return colorStyle == M3ToolbarColor.VIBRANT ? colors.primaryContainer() : colors.surfaceContainer();
    }

    /// Resolves icon/text ink for the active color style.
    private Color contentColor() {
        var colors = Material3Tokens.from(environment()).colors();
        return colorStyle == M3ToolbarColor.VIBRANT ? colors.onPrimaryContainer() : colors.onSurfaceVariant();
    }

    /// Handles Left/Right (horizontal) or Up/Down (vertical) roving navigation and Escape restoration.
    private void handleArrowNavigation(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
        if (cx.isDefaultPrevented() || cx.event().action() != KeyAction.DOWN) return;
        if (cx.event().physicalKey() == org.glavo.oruto.core.input.PhysicalKey.ESCAPE) {
            if (focusManager().isAncestorOrSelfFocused(this)
                    && focusManager().restorePrimaryFocus(FocusOrigin.KEYBOARD)) {
                cx.preventDefault();
                cx.stopPropagation();
            }
            return;
        }
        boolean vertical = toolbarStyle == M3ToolbarStyle.FLOATING_VERTICAL;
        boolean rtl = !vertical && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        int step = switch (cx.event().physicalKey()) {
            case LEFT -> vertical ? 0 : (rtl ? 1 : -1);
            case RIGHT -> vertical ? 0 : (rtl ? -1 : 1);
            case UP -> vertical ? -1 : 0;
            case DOWN -> vertical ? 1 : 0;
            default -> 0;
        };
        if (step == 0) return;
        var stops = new ArrayList<Widget>();
        collectFocusable(this, stops);
        if (stops.size() <= 1) return;
        @Nullable var current = focusManager().currentFocus();
        int idx = current == null ? -1 : stops.indexOf(current.widget());
        if (idx < 0) return;
        int next = Math.floorMod(idx + step, stops.size());
        focusManager().requestFocus(new FocusTarget(stops.get(next)), FocusOrigin.KEYBOARD);
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Collects mounted, enabled, focusable descendants in active visual order.
    private static void collectFocusable(Widget node, List<Widget> out) {
        for (var child : node.activeChildren()) {
            if (!child.isMounted() || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(child)) continue;
            if (child.isFocusable() && child.isTabStop(null)) {
                out.add(child);
            } else {
                collectFocusable(child, out);
            }
        }
    }

    /// Measures the toolbar surface cleanly honoring dock full-width and floating pill constraints.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var child = contentRoot;
        if (child == null) return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        var childLimits = toolbarStyle == M3ToolbarStyle.DOCKED && Float.isFinite(limits.maxWidth())
                ? new BoxConstraints(limits.maxWidth(), limits.maxWidth(), 0f, limits.maxHeight())
                : new BoxConstraints(0f, limits.maxWidth(), 0f, limits.maxHeight());
        var m = cx.layout(child, childLimits, false);
        var total = limits.constrain(new Size(m.width(), m.height()));
        cx.place(child, 0f, 0f);
        return LayoutMetrics.of(total.width(), total.height());
    }

    /// Styled MD3 toolbar surface painting `surfaceContainer` / `primaryContainer`, elevation, and corners.
    @NotNullByDefault
    private static final class ToolbarSurface extends ContainerWidget implements UnderlayPainter {
        /// Owning toolbar reading dynamic color tokens.
        private final M3ToolbarWidget owner;
        /// Whether docked full-width (`0dp` radius, top hairline) or floating pill (Level 3).
        private final boolean docked;
        /// Whether oriented vertically (`64dp` wide pill).
        private final boolean vertical;

        /// Wraps the inner command bar or vertical stack.
        ToolbarSurface(M3ToolbarWidget owner, Widget content, boolean docked, boolean vertical) {
            this.owner = owner;
            this.docked = docked;
            this.vertical = vertical;
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            float radius = docked ? 0f : Math.min(bounds.width(), bounds.height()) * 0.5f;
            var shape = RoundedRect.of(bounds, CornerRadii.all(radius));
            if (!docked) {
                Material3Elevation.drawElevation(canvas, shape, colors, Material3Elevation.LEVEL_3, 1f);
            }
            canvas.fillRoundedRect(shape, Brush.solid(owner.containerColor()));
            if (docked) {
                var rule = colors.outlineVariant();
                canvas.fillRect(new Rect(bounds.x(), bounds.y(), bounds.width(), 1f), Brush.solid(rule));
            } else if (org.glavo.oruto.theme.Theme.from(environment()).appearance() == ThemeAppearance.HIGH_CONTRAST) {
                canvas.strokeRoundedRect(shape, 1f, Brush.solid(colors.outline()));
            }
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var child = children().getFirst();
            if (docked) {
                float padX = 16f;
                float barH = 64f;
                float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
                float innerMaxW = Math.max(0f, maxW - padX * 2f);
                var m = cx.layout(child, BoxConstraints.loose(new Size(innerMaxW, barH)), false);
                var total = limits.constrain(new Size(maxW, Math.max(barH, m.height())));
                cx.place(child, padX, (total.height() - m.height()) * 0.5f);
                return LayoutMetrics.of(total.width(), total.height());
            }
            if (vertical) {
                float barW = 64f;
                float padY = 8f;
                float maxH = Float.isFinite(limits.maxHeight())
                        ? Math.max(barW, limits.maxHeight() - 32f)
                        : Float.POSITIVE_INFINITY;
                var m = cx.layout(child, BoxConstraints.loose(new Size(barW - 8f, Math.max(0f, maxH - padY * 2f))), false);
                float h = Math.max(barW, m.height() + padY * 2f);
                var total = limits.constrain(new Size(barW, h));
                cx.place(child, (total.width() - m.width()) * 0.5f, padY);
                return LayoutMetrics.of(total.width(), total.height());
            }
            float barH = 64f;
            float padX = 8f;
            float maxW = Float.isFinite(limits.maxWidth())
                    ? Math.max(barH, limits.maxWidth() - 32f)
                    : Float.POSITIVE_INFINITY;
            var m = cx.layout(child, BoxConstraints.loose(new Size(Math.max(0f, maxW - padX * 2f), barH - 8f)), false);
            float w = Math.max(barH, m.width() + padX * 2f);
            var total = limits.constrain(new Size(w, barH));
            cx.place(child, padX, (total.height() - m.height()) * 0.5f);
            return LayoutMetrics.of(total.width(), total.height());
        }
    }
}
