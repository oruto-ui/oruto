package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.Edge;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ThemeContrast;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.AnchoredOverlayLayout;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 Expressive FAB Menu morphing the anchor toggle FAB into a circular close button
/// while staggering 2–6 `56dp` pill menu items open above it as a viewport-clamped overlay.
@NotNullByDefault
public final class M3FabMenuWidget extends ContainerWidget {
    /// Controlled expansion state signal.
    private final ReadableBooleanSignal expanded;
    /// Handler invoked to expand or collapse the menu.
    private final Consumer<Boolean> onExpandedChange;
    /// Primary collapsed FAB icon.
    private final Widget icon;
    /// Accessible name for the toggle FAB.
    private final String toggleName;
    /// Floating menu item descriptors.
    private final @Unmodifiable List<M3FabMenuItem> items;
    /// Collapsed FAB tone (expands to high-emphasis `PRIMARY` by default).
    private M3FabColorTone tone = M3FabColorTone.PRIMARY_CONTAINER;
    /// Anchor FAB size tier (`REGULAR` 56dp or `LARGE` 96dp).
    private M3FabSize fabSize = M3FabSize.REGULAR;
    /// Optional custom close icon shown while expanded.
    private @Nullable Widget closeIcon;
    /// Whether to display a translucent scrim behind expanded menu items.
    private boolean showScrim;
    /// Anchor toggle FAB widget.
    private final ToggleFab toggleFab;
    /// Overlay hosting the staggered floating item stack.
    private final ShowWidget menuOverlay;
    /// Whether the next menu mount should focus its first enabled button.
    private boolean focusFirstOnOpen;
    /// Active rendered item buttons for keyboard Up/Down wrapping.
    private final List<MenuItemButton> activeButtons = new ArrayList<>();

    /// Constructs a FAB Menu bound to {@code expanded}.
    public M3FabMenuWidget(ReadableBooleanSignal expanded, Consumer<Boolean> onExpandedChange,
                           Widget icon, String toggleName, List<M3FabMenuItem> items) {
        this.expanded = Objects.requireNonNull(expanded, "expanded");
        this.onExpandedChange = Objects.requireNonNull(onExpandedChange, "onExpandedChange");
        this.icon = Objects.requireNonNull(icon, "icon");
        this.toggleName = Objects.requireNonNull(toggleName, "toggleName");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.toggleFab = new ToggleFab(this);
        this.menuOverlay = ShowWidget.when(expanded, this::buildMenuStack);
        children(toggleFab, menuOverlay);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onKey(EventPhase.BUBBLING, this::handleKeys);
    }

    /// Creates an uncontrolled FAB Menu.
    public static M3FabMenuWidget of(Widget icon, String toggleName, List<M3FabMenuItem> items) {
        BooleanSignal open = Signal.ofBoolean(false);
        return new M3FabMenuWidget(open, open::set, icon, toggleName, items);
    }

    /// Sets the collapsed color tone.
    public M3FabMenuWidget tone(M3FabColorTone value) {
        checkMutation();
        tone = Objects.requireNonNull(value, "value");
        toggleFab.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the anchor FAB size tier.
    public M3FabMenuWidget size(M3FabSize value) {
        checkMutation();
        fabSize = Objects.requireNonNull(value, "value");
        toggleFab.markDirty(DirtyDomain.LAYOUT);
        toggleFab.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an optional custom close icon shown when expanded.
    public M3FabMenuWidget closeIcon(@Nullable Widget value) {
        checkMutation();
        closeIcon = value;
        toggleFab.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables a translucent backdrop scrim when expanded.
    public M3FabMenuWidget scrim(boolean value) {
        checkMutation();
        showScrim = value;
        return this;
    }

    /// Reports whether the menu is currently expanded.
    public boolean isExpanded() {
        return expanded.peek();
    }

    /// Returns the anchor toggle FAB widget.
    public Widget toggleButton() {
        return toggleFab;
    }

    /// Expands the menu and moves keyboard focus onto the first enabled item when triggered via keyboard.
    public void expand(boolean focusFirstItem) {
        if (isExpanded()) return;
        focusFirstOnOpen = focusFirstItem;
        onExpandedChange.accept(true);
        if (!isExpanded()) focusFirstOnOpen = false;
        toggleFab.markDirty(DirtyDomain.PAINT);
        toggleFab.markDirty(DirtyDomain.SEMANTICS);
    }

    /// Collapses the menu and optionally restores focus to the toggle FAB.
    public void collapse(boolean restoreFocus) {
        if (!isExpanded()) return;
        focusFirstOnOpen = false;
        onExpandedChange.accept(false);
        activeButtons.clear();
        toggleFab.markDirty(DirtyDomain.PAINT);
        toggleFab.markDirty(DirtyDomain.SEMANTICS);
        if (restoreFocus && toggleFab.isMounted()) {
            focusManager().requestFocus(new FocusTarget(toggleFab), FocusOrigin.KEYBOARD);
        }
    }

    /// Toggles expanded/collapsed state.
    public void toggle(boolean viaKeyboard) {
        if (isExpanded()) collapse(viaKeyboard);
        else expand(viaKeyboard);
    }

    @Override
    public void onOutsidePress() {
        if (isExpanded()) collapse(false);
    }

    @Override
    public boolean isOverlay() {
        return isExpanded();
    }

    @Override
    public int overlayPriority() {
        return 2;
    }

    /// Handles `Escape` dismissal and `Up`/`Down` wrapping across enabled items.
    private void handleKeys(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
        if (!isExpanded() || cx.isDefaultPrevented() || cx.event().action() != KeyAction.DOWN) return;
        var key = cx.event().physicalKey();
        if (key == PhysicalKey.ESCAPE) {
            cx.preventDefault();
            cx.stopPropagation();
            collapse(true);
            return;
        }
        int step = key == PhysicalKey.UP ? -1 : key == PhysicalKey.DOWN ? 1 : 0;
        if (step == 0 || activeButtons.isEmpty()) return;
        var enabled = activeButtons.stream().filter(b -> b.isMounted() && !b.disabled).toList();
        if (enabled.isEmpty()) return;
        @Nullable var current = focusManager().currentFocus();
        int idx = current == null ? -1 : enabled.indexOf(current.widget());
        int next = idx < 0 ? (step > 0 ? 0 : enabled.size() - 1) : Math.floorMod(idx + step, enabled.size());
        focusManager().requestFocus(new FocusTarget(enabled.get(next)), FocusOrigin.KEYBOARD);
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Builds the staggered floating pill item stack aligned inline-end above the toggle FAB.
    private Widget buildMenuStack() {
        activeButtons.clear();
        var tokens = Material3Tokens.from(environment());
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var col = ColumnWidget.create()
                .gap(4f)
                .crossAxisAlignment(rtl ? CrossAxisAlignment.START : CrossAxisAlignment.END);
        boolean focusNext = focusFirstOnOpen;
        focusFirstOnOpen = false;
        var built = new Widget[items.size()];
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var btn = new MenuItemButton(this, item);
            if (focusNext && !btn.disabled) {
                btn.use(WidgetDirectives.autoFocus(FocusOrigin.KEYBOARD, false));
                focusNext = false;
            }
            var transition = PresenceTransition.fade()
                    .combinedWith(PresenceTransition.scale(0.85f))
                    .combinedWith(PresenceTransition.slide(Edge.BOTTOM, 12f))
                    .withSpring(tokens.motion().fastSpatial());
            btn.transition(transition, transition);
            activeButtons.add(btn);
            built[i] = btn;
        }
        col.children(built);
        return new MenuContainer(col, showScrim);
    }

    /// Reports anchor FAB intrinsic extent so embedding inside a corner `Stack` never shifts siblings.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return fabSize.edge;
    }

    /// Measures only the anchor FAB as layout bounds and positions the expanded overlay above it.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var anchorMetrics = cx.layout(toggleFab, limits, false);
        cx.place(toggleFab, 0f, 0f);
        var ac = AnchoredOverlayLayout.resolveAnchorAndClip(
                this, runtime().lastHitTestSnapshot(), anchorMetrics.width(), anchorMetrics.height());
        var clip = ac.clip();
        var menuMetrics = cx.layout(menuOverlay,
                BoxConstraints.loose(new Size(Math.max(120f, clip.width()), Math.max(56f, clip.height()))), false);
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float relX = rtl ? 0f : anchorMetrics.width() - menuMetrics.width();
        float relY = -menuMetrics.height() - 8f;
        float clampedX = Math.clamp(ac.anchor().x() + relX, clip.x() + 4f,
                Math.max(clip.x() + 4f, clip.maxX() - menuMetrics.width() - 4f)) - ac.anchor().x();
        float clampedY = Math.clamp(ac.anchor().y() + relY, clip.y() + 4f,
                Math.max(clip.y() + 4f, clip.maxY() - menuMetrics.height() - 4f)) - ac.anchor().y();
        cx.place(menuOverlay, clampedX, clampedY);
        return anchorMetrics;
    }

    /// Menu container carrying `SemanticRole.MENU` and optional subtle scrim tint.
    @NotNullByDefault
    private static final class MenuContainer extends ContainerWidget implements UnderlayPainter {
        /// Whether to paint a subtle backdrop cue.
        private final boolean scrim;

        MenuContainer(Widget column, boolean scrim) {
            this.scrim = scrim;
            children(column);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.MENU;
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (scrim && !bounds.isEmpty()) {
                var c = ThemeContrast.withAlpha(Material3Tokens.from(environment()).colors().scrim(), 0.14f);
                canvas.fillRoundedRect(RoundedRect.of(bounds.outset(8f, 8f), CornerRadii.all(24f)), Brush.solid(c));
            }
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var m = cx.layout(children().getFirst(), limits, false);
            cx.place(children().getFirst(), 0f, 0f);
            return m;
        }
    }

    /// Toggle FAB smoothly morphing shape radius, fill tone, and icon rotation on expand/collapse.
    @NotNullByDefault
    private static final class ToggleFab extends ContainerWidget implements UnderlayPainter, OverlayPainter, HoverBoundary {
        /// Owning menu.
        private final M3FabMenuWidget owner;
        /// Hover/press ripple state.
        private final M3Ripple ripple = new M3Ripple();
        /// Spring morphing corner radius from FAB rounded square to full circle.
        private final SpringDriver radiusSpring = Material3MotionScheme.springDriver();
        /// Spring animating state-layer overlay opacity.
        private final SpringDriver stateAlpha = Material3MotionScheme.springDriver();
        /// Spring animating hover elevation lift.
        private final SpringDriver lift = Material3MotionScheme.springDriver();
        /// Pointer hover state.
        private final BooleanSignal hovered = Signal.ofBoolean(false);
        /// Pointer press state.
        private final BooleanSignal pressed = Signal.ofBoolean(false);

        ToggleFab(M3FabMenuWidget owner) {
            this.owner = owner;
            focusable(true);
            semanticName(owner.toggleName);
            children(owner.icon);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (M3Typography.isEffectivelyDisabled(this)) return;
                var e = cx.event();
                switch (e.action()) {
                    case ENTER -> { hovered.set(true); markDirty(DirtyDomain.PAINT); }
                    case LEAVE -> { hovered.set(false); pressed.set(false); ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                    case DOWN -> {
                        if (e.button() <= 1) {
                            pressed.set(true);
                            ripple.trigger(this, cx.localX(), cx.localY());
                            markDirty(DirtyDomain.PAINT);
                            cx.stopPropagation();
                        }
                    }
                    case UP -> {
                        if (pressed.peek() && e.button() <= 1) {
                            pressed.set(false);
                            ripple.release();
                            markDirty(DirtyDomain.PAINT);
                            owner.toggle(false);
                            cx.stopPropagation();
                        }
                    }
                    case CANCEL -> { pressed.set(false); ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                    default -> {}
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (M3Typography.isEffectivelyDisabled(this)) return;
                var e = cx.event();
                if (e.action() == KeyAction.DOWN
                        && (e.physicalKey() == PhysicalKey.ENTER || e.physicalKey() == PhysicalKey.SPACE)) {
                    cx.preventDefault();
                    owner.toggle(true);
                }
            });
        }

        @Override public SemanticRole semanticRole() { return SemanticRole.BUTTON; }
        @Override public int semanticFlags(@Nullable PartId part) {
            return owner.isExpanded() ? SemanticFlag.EXPANDED.mask() : 0;
        }
        @Override public void onHoverWithin(boolean inside) {
            hovered.set(inside && !M3Typography.isEffectivelyDisabled(this));
            markDirty(DirtyDomain.PAINT);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            boolean open = owner.isExpanded();
            float collapsedR = switch (owner.fabSize) {
                case SMALL -> tokens.shapes().medium();
                case REGULAR -> tokens.shapes().large();
                case MEDIUM -> tokens.shapes().largeIncreased();
                case LARGE -> tokens.shapes().extraLarge();
            };
            float targetR = open ? bounds.width() * 0.5f : collapsedR;
            float r = radiusSpring.animateTo(this, targetR, tokens.motion().fastSpatial());
            var shape = RoundedRect.of(bounds, CornerRadii.all(Math.min(r, bounds.width() * 0.5f)));
            M3FabColorTone activeTone = open ? M3FabColorTone.PRIMARY : owner.tone;
            Color bg = M3FabWidget.containerColor(activeTone, colors);
            Color fg = M3FabWidget.contentColor(activeTone, colors);
            M3FabWidget.paintElevation(this, lift, M3FabElevationMode.STANDARD,
                    hovered.peek(), pressed.peek(), canvas, shape, tokens);
            canvas.fillRoundedRect(shape, Brush.solid(bg));
            boolean focused = (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            M3FabWidget.paintStateAndRipple(this, canvas, bounds, shape, fg,
                    hovered.peek(), focused, pressed.peek(), stateAlpha, ripple, tokens);
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            boolean open = owner.isExpanded();
            if (open) {
                Color fg = M3FabWidget.contentColor(M3FabColorTone.PRIMARY, tokens.colors());
                float iconEdge = owner.fabSize.iconEdge;
                VectorIcons.paint(canvas, StandardIcon.CLOSE,
                        new Rect(bounds.centerX() - iconEdge * 0.5f, bounds.centerY() - iconEdge * 0.5f, iconEdge, iconEdge),
                        fg, 2.0f);
            }
            float r = open ? bounds.width() * 0.5f : tokens.shapes().large();
            M3Typography.outerFocusRing(this, canvas, bounds.outset(5f, 5f), bounds, Math.min(r, bounds.width() * 0.5f));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float edge = owner.fabSize.edge;
            var size = limits.constrain(new Size(edge, edge));
            var child = children().getFirst();
            // Hide primary icon cleanly when expanded so only the crisp close icon displays.
            float iconMax = owner.isExpanded() ? 0f : owner.fabSize.iconEdge;
            var m = cx.layout(child, BoxConstraints.loose(new Size(iconMax, iconMax)), false);
            cx.place(child, (size.width() - m.width()) * 0.5f, (size.height() - m.height()) * 0.5f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// `56dp` full-pill floating action menu item with icon, `titleMedium` label, elevation, and ripple.
    @NotNullByDefault
    private static final class MenuItemButton extends ContainerWidget implements UnderlayPainter, OverlayPainter, HoverBoundary {
        /// Owning menu.
        private final M3FabMenuWidget owner;
        /// Item descriptor.
        private final M3FabMenuItem item;
        /// Disabled flag cached for keyboard skip.
        final boolean disabled;
        /// Ripple feedback.
        private final M3Ripple ripple = new M3Ripple();
        /// State layer alpha spring.
        private final SpringDriver stateAlpha = Material3MotionScheme.springDriver();
        /// Hover flag.
        private final BooleanSignal hovered = Signal.ofBoolean(false);
        /// Press flag.
        private final BooleanSignal pressed = Signal.ofBoolean(false);

        MenuItemButton(M3FabMenuWidget owner, M3FabMenuItem item) {
            this.owner = owner;
            this.item = item;
            this.disabled = item.disabled();
            if (disabled) disabled(true);
            focusable(!disabled);
            semanticName(item.label());
            var iconNode = item.icon().materialize();
            var labelNode = TextWidget.of(item.label()).maxLines(1);
            M3Typography.apply(labelNode, t -> t.titleMedium());
            iconNode.style(s -> s.bind(StyleKey.FOREGROUND, this::contentColor));
            labelNode.style(s -> s.bind(StyleKey.FOREGROUND, this::contentColor));
            var row = FlexWidget.create(FlexDirection.INLINE)
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(iconNode, labelNode);
            children(row);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (disabled) return;
                var e = cx.event();
                switch (e.action()) {
                    case ENTER -> { hovered.set(true); markDirty(DirtyDomain.PAINT); }
                    case LEAVE -> { hovered.set(false); pressed.set(false); ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                    case DOWN -> {
                        if (e.button() <= 1) {
                            pressed.set(true);
                            ripple.trigger(this, cx.localX(), cx.localY());
                            markDirty(DirtyDomain.PAINT);
                            cx.stopPropagation();
                        }
                    }
                    case UP -> {
                        if (pressed.peek() && e.button() <= 1) {
                            pressed.set(false);
                            ripple.release();
                            markDirty(DirtyDomain.PAINT);
                            item.onClick().run();
                            owner.collapse(false);
                            cx.stopPropagation();
                        }
                    }
                    case CANCEL -> { pressed.set(false); ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                    default -> {}
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (disabled) return;
                var e = cx.event();
                if (e.action() == KeyAction.DOWN
                        && (e.physicalKey() == PhysicalKey.ENTER || e.physicalKey() == PhysicalKey.SPACE)) {
                    cx.preventDefault();
                    item.onClick().run();
                    owner.collapse(true);
                }
            });
        }

        private Color contentColor() {
            var colors = Material3Tokens.from(environment()).colors();
            return disabled
                    ? ThemeContrast.withAlpha(colors.onSurface(), 0.38f)
                    : colors.onPrimaryContainer();
        }

        @Override public SemanticRole semanticRole() { return SemanticRole.MENU_ITEM; }
        @Override public void onHoverWithin(boolean inside) {
            hovered.set(inside && !disabled);
            markDirty(DirtyDomain.PAINT);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            var shape = RoundedRect.of(bounds, CornerRadii.all(bounds.height() * 0.5f));
            Material3Elevation.drawElevation(canvas, shape, colors, Material3Elevation.LEVEL_3, 1f);
            Color bg = disabled
                    ? ThemeContrast.withAlpha(colors.onSurface(), 0.12f)
                    : colors.primaryContainer();
            canvas.fillRoundedRect(shape, Brush.solid(bg));
            if (!disabled) {
                boolean focused = (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
                M3FabWidget.paintStateAndRipple(this, canvas, bounds, shape, colors.onPrimaryContainer(),
                        hovered.peek(), focused, pressed.peek(), stateAlpha, ripple, tokens);
            }
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (!disabled && !bounds.isEmpty()) {
                M3Typography.outerFocusRing(this, canvas, bounds.outset(5f, 5f), bounds, bounds.height() * 0.5f);
            }
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float px = 16f;
            float h = 56f;
            var m = cx.layout(children().getFirst(), limits.deflate(px * 2f, 0f), false);
            var size = limits.constrain(new Size(m.width() + px * 2f, h));
            cx.place(children().getFirst(), px, (size.height() - m.height()) * 0.5f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
