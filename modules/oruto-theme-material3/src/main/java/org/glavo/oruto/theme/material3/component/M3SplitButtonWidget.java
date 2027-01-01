package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.VariationSetting;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.AnchoredOverlayLayout;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DividerWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 Expressive Split Button combining a primary action segment and a trailing
/// dropdown trigger separated by a `2dp` gap with asymmetric morphing corners and rotating chevron.
@NotNullByDefault
public final class M3SplitButtonWidget extends ContainerWidget {
    /// Independent primary action segment part identifier.
    public static final PartId PRIMARY_PART = PartId.of("primary");
    /// Independent trailing dropdown trigger part identifier.
    public static final PartId MENU_PART = PartId.of("menu");
    /// Exact inline gap between the two segments in dp.
    static final float GAP = 2f;

    /// Primary segment label.
    private final String label;
    /// Primary action callback.
    private final Runnable onPrimaryAction;
    /// Menu items displayed when using standard menu mode.
    private @Unmodifiable List<MenuItem> menuItems;
    /// Optional custom dropdown content factory.
    private @Nullable Supplier<Widget> customMenuContent;
    /// Controlled expanded state signal.
    private final ReadableBooleanSignal expanded;
    /// Callback invoked when the menu requests open/close.
    private final Consumer<Boolean> onExpandedChange;
    /// Visual emphasis variant.
    private M3SplitButtonVariant variant = M3SplitButtonVariant.FILLED;
    /// Size tier.
    private M3SplitButtonSize buttonSize = M3SplitButtonSize.MEDIUM;
    /// Optional leading icon glyph.
    private @Nullable StandardIcon leadingIcon;
    /// Accessible name for the trailing dropdown trigger segment.
    private String trailingName = "More options";
    /// Dual-segment interactive control.
    private final SegmentBar bar;
    /// Lazily mounted anchored dropdown menu overlay.
    private final ShowWidget dropdownOverlay;

    /// Constructs a split button with controlled open state.
    public M3SplitButtonWidget(String label, Runnable onPrimaryAction,
                               List<MenuItem> menuItems,
                               ReadableBooleanSignal expanded,
                               Consumer<Boolean> onExpandedChange) {
        this.label = Objects.requireNonNull(label, "label");
        this.onPrimaryAction = Objects.requireNonNull(onPrimaryAction, "onPrimaryAction");
        this.menuItems = List.copyOf(Objects.requireNonNull(menuItems, "menuItems"));
        this.expanded = Objects.requireNonNull(expanded, "expanded");
        this.onExpandedChange = Objects.requireNonNull(onExpandedChange, "onExpandedChange");
        this.bar = new SegmentBar(this);
        this.dropdownOverlay = ShowWidget.when(expanded, this::buildDropdown);
        children(bar, dropdownOverlay);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onKey(EventPhase.BUBBLING, cx -> {
            if (isMenuOpen() && !cx.isDefaultPrevented()
                    && cx.event().action() == KeyAction.DOWN
                    && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                cx.stopPropagation();
                closeMenu(true);
            }
        });
    }

    /// Creates an uncontrolled split button with menu items.
    public static M3SplitButtonWidget of(String label, Runnable onPrimaryAction, List<MenuItem> menuItems) {
        BooleanSignal open = Signal.ofBoolean(false);
        return new M3SplitButtonWidget(label, onPrimaryAction, menuItems, open, open::set);
    }

    /// Sets the visual emphasis variant.
    public M3SplitButtonWidget variant(M3SplitButtonVariant value) {
        checkMutation();
        variant = Objects.requireNonNull(value, "value");
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the M3 Expressive size tier.
    public M3SplitButtonWidget size(M3SplitButtonSize value) {
        checkMutation();
        buttonSize = Objects.requireNonNull(value, "value");
        bar.markDirty(DirtyDomain.LAYOUT);
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an optional leading icon on the primary segment.
    public M3SplitButtonWidget leadingIcon(@Nullable StandardIcon icon) {
        checkMutation();
        leadingIcon = icon;
        bar.markDirty(DirtyDomain.LAYOUT);
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Replaces the trailing dropdown content with a custom widget supplier.
    public M3SplitButtonWidget customMenuContent(@Nullable Supplier<Widget> supplier) {
        checkMutation();
        customMenuContent = supplier;
        return this;
    }

    /// Sets the accessible name exposed on {@link #MENU_PART}.
    public M3SplitButtonWidget trailingAccessibleName(String name) {
        checkMutation();
        trailingName = Objects.requireNonNull(name, "name");
        bar.markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Replaces dropdown menu items.
    public M3SplitButtonWidget menuItems(List<MenuItem> items) {
        checkMutation();
        menuItems = List.copyOf(Objects.requireNonNull(items, "items"));
        return this;
    }

    /// Returns whether the dropdown menu is currently open.
    public boolean isMenuOpen() {
        return expanded.peek();
    }

    /// Returns the dual-segment inner control.
    public Widget segmentBar() {
        return bar;
    }

    /// Opens the dropdown menu.
    public void openMenu() {
        if (!isMenuOpen() && !org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) {
            onExpandedChange.accept(true);
            bar.markDirty(DirtyDomain.PAINT);
            bar.markDirty(DirtyDomain.SEMANTICS);
        }
    }

    /// Closes the dropdown menu and optionally restores focus to {@link #MENU_PART}.
    public void closeMenu(boolean restoreFocus) {
        if (!isMenuOpen()) return;
        onExpandedChange.accept(false);
        bar.markDirty(DirtyDomain.PAINT);
        bar.markDirty(DirtyDomain.SEMANTICS);
        if (restoreFocus && bar.isMounted()) {
            focusManager().requestFocus(new FocusTarget(bar, MENU_PART), FocusOrigin.KEYBOARD);
        }
    }

    /// Dismisses the open menu on outside press.
    @Override
    public void onOutsidePress() {
        if (isMenuOpen()) closeMenu(false);
    }

    @Override
    public boolean isOverlay() {
        return isMenuOpen();
    }

    @Override
    public int overlayPriority() {
        return 2;
    }

    /// Builds the MD3 dropdown menu surface (`surfaceContainer`, Level 2, `extraSmall` corners).
    private Widget buildDropdown() {
        Widget inner;
        if (customMenuContent != null) {
            inner = customMenuContent.get();
        } else {
            var col = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH);
            var nodes = new java.util.ArrayList<Widget>(menuItems.size());
            for (var item : menuItems) {
                if (item.action() == null && item.children().isEmpty()) {
                    nodes.add(DividerWidget.horizontal());
                    continue;
                }
                @Nullable Runnable itemAction = item.action();
                var btn = ActionButtonWidget.of(item.label(), () -> {
                    if (itemAction != null) itemAction.run();
                    closeMenu(true);
                }).controlStyle(ControlStyle.QUIET).size(ControlSize.M);
                if (item.disabled()) btn.disabled(true);
                nodes.add(btn);
            }
            col.children(nodes.toArray(Widget[]::new));
            inner = col;
        }
        var surface = new MenuSurface(inner);
        var transition = PresenceTransition.fade()
                .combinedWith(PresenceTransition.scale(0.95f))
                .withTransition(new TweenTransition(150_000_000L, Material3MotionScheme.EASING_DEFAULT_EFFECTS));
        surface.transition(transition, transition);
        return surface;
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(bar);
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var barMetrics = cx.layout(bar, limits, cx.parentUsesBaseline());
        cx.place(bar, 0f, 0f);
        var ac = AnchoredOverlayLayout.resolveAnchorAndClip(
                this, runtime().lastHitTestSnapshot(), barMetrics.width(), barMetrics.height());
        var clip = ac.clip();
        var menuMetrics = cx.layout(dropdownOverlay,
                BoxConstraints.loose(new Size(Math.max(120f, clip.width()), Math.max(40f, clip.height()))), false);
        boolean rtl = !cx.writingMode().isVertical()
                && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var pos = AnchoredOverlayLayout.placeRelative(
                ac.anchor(), clip, menuMetrics.width(), menuMetrics.height(),
                PopoverPlacement.BOTTOM_END, cx.writingMode(), rtl, 4f, 4f);
        cx.place(dropdownOverlay, pos.x(), pos.y());
        return barMetrics;
    }

    /// Elevated MD3 dropdown container (`surfaceContainer`, Level 2, `4dp` corners).
    @NotNullByDefault
    private static final class MenuSurface extends ContainerWidget implements UnderlayPainter {
        MenuSurface(Widget content) {
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var shape = RoundedRect.of(bounds, CornerRadii.all(tokens.shapes().extraSmall()));
            Material3Elevation.drawElevation(canvas, shape, tokens.colors(), Material3Elevation.LEVEL_2, 1f);
            canvas.fillRoundedRect(shape, Brush.solid(tokens.colors().surfaceContainer()));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float py = 8f;
            float px = 4f;
            var m = cx.layout(children().getFirst(), limits.deflate(px * 2f, py * 2f), false);
            float w = Math.max(140f, m.width() + px * 2f);
            var size = limits.constrain(new Size(w, m.height() + py * 2f));
            cx.place(children().getFirst(), px, py);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Dual-segment interactive control exposing independent {@link #PRIMARY_PART} and {@link #MENU_PART}.
    @NotNullByDefault
    private static final class SegmentBar extends Control<SegmentBar, SegmentBehavior> {
        /// Owning split button.
        private final M3SplitButtonWidget owner;
        /// Part currently hovered by the pointer.
        private @Nullable PartId hoveredPart;
        /// Part currently pressed by the pointer.
        private @Nullable PartId pressedPart;

        SegmentBar(M3SplitButtonWidget owner) {
            super(new SegmentBehavior(), new SegmentSkin());
            this.owner = owner;
            focusable(true);
        }

        @Override
        public boolean isTabStop(@Nullable PartId part) {
            return part == PRIMARY_PART || part == MENU_PART;
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.GROUP;
        }

        @Override
        public int semanticFlags(@Nullable PartId part) {
            if (part == MENU_PART && owner.isMenuOpen()) {
                return SemanticFlag.EXPANDED.mask();
            }
            return 0;
        }

        @Override
        public @Nullable String semanticName() {
            return owner.label;
        }
    }

    /// Routes independent clicks, keyboard activations, and `Down` menu trigger per segment part.
    @NotNullByDefault
    private static final class SegmentBehavior implements ControlBehavior<SegmentBar> {
        @Override
        public void pointer(SegmentBar c, RoutedEventContext<PointerEvent> cx) {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(c)) return;
            var e = cx.event();
            @Nullable PartId part = cx.targetPartId();
            switch (e.action()) {
                case ENTER, MOVE -> {
                    c.hoveredPart = part;
                    c.markDirty(DirtyDomain.PAINT);
                }
                case LEAVE -> {
                    c.hoveredPart = null;
                    c.pressedPart = null;
                    c.markDirty(DirtyDomain.PAINT);
                }
                case DOWN -> {
                    if (e.button() <= 1 && (part == PRIMARY_PART || part == MENU_PART)) {
                        c.pressedPart = part;
                        c.runtime().focusManager().requestFocus(new FocusTarget(c, part), FocusOrigin.POINTER);
                        c.markDirty(DirtyDomain.PAINT);
                        cx.stopPropagation();
                    }
                }
                case UP -> {
                    if (e.button() <= 1 && c.pressedPart != null) {
                        PartId released = c.pressedPart;
                        c.pressedPart = null;
                        c.markDirty(DirtyDomain.PAINT);
                        if (released == part) {
                            if (released == PRIMARY_PART) c.owner.onPrimaryAction.run();
                            else if (released == MENU_PART) {
                                if (c.owner.isMenuOpen()) c.owner.closeMenu(false);
                                else c.owner.openMenu();
                            }
                        }
                        cx.stopPropagation();
                    }
                }
                case CANCEL -> {
                    c.pressedPart = null;
                    c.markDirty(DirtyDomain.PAINT);
                }
                default -> {}
            }
        }

        @Override
        public void key(SegmentBar c, RoutedEventContext<KeyEvent> cx) {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(c) || cx.event().action() != KeyAction.DOWN) return;
            @Nullable PartId part = cx.targetPartId();
            var key = cx.event().physicalKey();
            if (key == PhysicalKey.ENTER || key == PhysicalKey.SPACE) {
                if (part == PRIMARY_PART) {
                    cx.preventDefault();
                    c.owner.onPrimaryAction.run();
                } else if (part == MENU_PART) {
                    cx.preventDefault();
                    if (c.owner.isMenuOpen()) c.owner.closeMenu(true);
                    else c.owner.openMenu();
                }
            } else if (key == PhysicalKey.DOWN && part == MENU_PART && !c.owner.isMenuOpen()) {
                cx.preventDefault();
                c.owner.openMenu();
            }
        }

        @Override
        public boolean perform(SegmentBar c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (action != SemanticAction.CLICK || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(c)) return false;
            if (part == PRIMARY_PART) {
                c.owner.onPrimaryAction.run();
                return true;
            }
            if (part == MENU_PART) {
                if (c.owner.isMenuOpen()) c.owner.closeMenu(false);
                else c.owner.openMenu();
                return true;
            }
            return false;
        }
    }

    /// Renders both asymmetric segments with independent ripples, corner morphing, and 180° chevron rotation.
    @NotNullByDefault
    private static final class SegmentSkin implements ControlSkin<SegmentBar> {
        /// Primary segment ripple.
        private final M3Ripple primaryRipple = new M3Ripple();
        /// Menu trigger segment ripple.
        private final M3Ripple menuRipple = new M3Ripple();
        /// Spring morphing the primary inner corner radius on expressive press.
        private final SpringDriver primaryInner = Material3MotionScheme.springDriver();
        /// Spring morphing the menu inner corner radius toward full circle when open.
        private final SpringDriver menuInner = Material3MotionScheme.springDriver();
        /// Spring rotating the trailing chevron `0° -> 180°` while open.
        private final SpringDriver chevronAngle = Material3MotionScheme.springDriver();
        /// Spring fading hover/focus state overlay on the primary segment.
        private final SpringDriver primaryState = Material3MotionScheme.springDriver();
        /// Spring fading hover/focus state overlay on the menu segment.
        private final SpringDriver menuState = Material3MotionScheme.springDriver();
        /// Spring animating elevated variant hover lift.
        private final SpringDriver lift = Material3MotionScheme.springDriver();
        /// Reused text engine.
        private final TextLayoutEngine textEngine = new TextLayoutEngine();
        /// Cached label layout.
        private @Nullable TextLayoutResult cachedLabel;
        /// Label string matching {@link #cachedLabel}.
        private String cachedText = "";
        /// Size tier matching {@link #cachedLabel}.
        private @Nullable M3SplitButtonSize cachedSize;

        @Override
        public void onPointer(SegmentBar c, RoutedEventContext<PointerEvent> cx) {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(c)) return;
            if (cx.targetPartId() == PRIMARY_PART) primaryRipple.handlePointer(c, cx);
            else if (cx.targetPartId() == MENU_PART) menuRipple.handlePointer(c, cx);
        }

        @Override
        public void uninstall(SegmentBar c) {
            primaryRipple.detach();
            menuRipple.detach();
            primaryInner.detach();
            menuInner.detach();
            chevronAngle.detach();
            primaryState.detach();
            menuState.detach();
            lift.detach();
        }

        /// Shapes the primary label using the button's size tier.
        private @Nullable TextLayoutResult shapeLabel(SegmentBar c) {
            var owner = c.owner;
            if (owner.label.isEmpty()) return null;
            var env = c.environment();
            if (!env.containsLocal(TextWidget.FONTS)) return null;
            if (cachedLabel != null && cachedText.equals(owner.label) && cachedSize == owner.buttonSize) {
                return cachedLabel;
            }
            var fonts = env.get(TextWidget.FONTS);
            var style = TextStyle.builder(fonts, owner.buttonSize.fontSize)
                    .variations(List.of(VariationSetting.weight(500f)))
                    .build();
            var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                    env.get(Environment.TEXT_DIRECTION), TextAlign.START, 0, 1);
            cachedLabel = textEngine.layout(TextParagraph.of(owner.label, style), limits);
            cachedText = owner.label;
            cachedSize = owner.buttonSize;
            return cachedLabel;
        }

        /// Computes the natural primary segment width.
        private float primaryWidth(SegmentBar c) {
            var sz = c.owner.buttonSize;
            @Nullable var shaped = shapeLabel(c);
            float labelW = shaped == null ? c.owner.label.length() * sz.fontSize * 0.6f : shaped.extent().width();
            float iconW = c.owner.leadingIcon == null ? 0f : sz.iconSize + 8f;
            return sz.outerPadding + iconW + labelW + Math.max(12f, sz.outerPadding * 0.75f);
        }

        /// Computes the trailing dropdown segment width (square-ish circle matching button height).
        private static float menuWidth(M3SplitButtonSize sz) {
            return Math.max(sz.height, 36f);
        }

        @Override
        public float intrinsic(SegmentBar c, IntrinsicKind kind, float crossExtent) {
            boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            if (!inlineKind) return c.owner.buttonSize.height;
            return primaryWidth(c) + GAP + menuWidth(c.owner.buttonSize);
        }

        @Override
        public @Unmodifiable List<SubPart> subParts(SegmentBar c, Rect bounds) {
            float mw = Math.min(menuWidth(c.owner.buttonSize), bounds.width() * 0.45f);
            float pw = Math.max(0f, bounds.width() - GAP - mw);
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            Rect primaryRect = rtl
                    ? new Rect(bounds.x() + mw + GAP, bounds.y(), pw, bounds.height())
                    : new Rect(bounds.x(), bounds.y(), pw, bounds.height());
            Rect menuRect = rtl
                    ? new Rect(bounds.x(), bounds.y(), mw, bounds.height())
                    : new Rect(bounds.x() + pw + GAP, bounds.y(), mw, bounds.height());
            return List.of(
                    new SubPart(PRIMARY_PART, primaryRect, true, true, SemanticRole.BUTTON, c.owner.label, null, null, null),
                    new SubPart(MENU_PART, menuRect, true, true, SemanticRole.BUTTON, c.owner.trailingName, null, null, null));
        }

        @Override
        public LayoutMetrics measure(SegmentBar c, LayoutContext cx, BoxConstraints limits) {
            float w = primaryWidth(c) + GAP + menuWidth(c.owner.buttonSize);
            float h = c.owner.buttonSize.height;
            var size = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(SegmentBar c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var owner = c.owner;
            var tokens = Material3Tokens.from(c.environment());
            var colors = tokens.colors();
            boolean disabled = org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(c);
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            boolean expressive = tokens.motion().expressive();
            boolean menuOpen = owner.isMenuOpen();
            var sz = owner.buttonSize;

            var parts = subParts(c, box);
            Rect pLocal = parts.get(0).localBounds();
            Rect mLocal = parts.get(1).localBounds();
            Rect primaryRect = new Rect(pLocal.x() + box.x(), pLocal.y() + box.y(), pLocal.width(), pLocal.height());
            Rect menuRect = new Rect(mLocal.x() + box.x(), mLocal.y() + box.y(), mLocal.width(), mLocal.height());

            float pillR = box.height() * 0.5f;
            float baseInner = sz.innerRadius;
            boolean pHover = !disabled && c.hoveredPart == PRIMARY_PART;
            boolean pPress = !disabled && c.pressedPart == PRIMARY_PART;
            boolean mHover = !disabled && c.hoveredPart == MENU_PART;
            boolean mPress = !disabled && c.pressedPart == MENU_PART;
            @Nullable var focus = c.runtime().focusManager().currentFocus();
            boolean focusVisible = c.runtime().focusManager().isFocusVisible();
            boolean pFocus = !disabled && focusVisible && focus != null && focus.widget() == c && focus.partId() == PRIMARY_PART;
            boolean mFocus = !disabled && focusVisible && focus != null && focus.widget() == c && focus.partId() == MENU_PART;

            float pInnerTarget = expressive && pPress ? Math.min(pillR, tokens.shapes().medium()) : baseInner;
            float mInnerTarget = menuOpen ? pillR : (expressive && mPress ? Math.min(pillR, tokens.shapes().medium()) : baseInner);
            float pInnerR = Math.clamp(primaryInner.animateTo(c, pInnerTarget, tokens.motion().fastSpatial()), 0f, pillR);
            float mInnerR = Math.clamp(menuInner.animateTo(c, mInnerTarget, tokens.motion().fastSpatial()), 0f, pillR);
            float angleDeg = chevronAngle.animateTo(c, menuOpen ? 180f : 0f, tokens.motion().fastSpatial());

            CornerRadii pRadii = rtl
                    ? new CornerRadii(pInnerR, pillR, pillR, pInnerR)
                    : new CornerRadii(pillR, pInnerR, pInnerR, pillR);
            CornerRadii mRadii = rtl
                    ? new CornerRadii(pillR, mInnerR, mInnerR, pillR)
                    : new CornerRadii(mInnerR, pillR, pillR, mInnerR);

            Color fill;
            Color ink;
            Color borderColor = Color.TRANSPARENT;
            switch (owner.variant) {
                case FILLED -> {
                    fill = disabled ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA) : colors.primary();
                    ink = disabled ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.onPrimary();
                }
                case TONAL -> {
                    fill = disabled ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA) : colors.secondaryContainer();
                    ink = disabled ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.onSecondaryContainer();
                }
                case ELEVATED -> {
                    fill = disabled ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA) : colors.surfaceContainerLow();
                    ink = disabled ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.primary();
                }
                case OUTLINED -> {
                    fill = Color.TRANSPARENT;
                    ink = disabled ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.onSurfaceVariant();
                    borderColor = disabled ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA) : colors.outline();
                }
                default -> throw new AssertionError();
            }

            var pShape = RoundedRect.of(primaryRect, pRadii);
            var mShape = RoundedRect.of(menuRect, mRadii);
            if (owner.variant == M3SplitButtonVariant.ELEVATED && !disabled) {
                float maxDp = Material3Elevation.dp(Material3Elevation.LEVEL_2);
                float targetDp = (pHover || mHover) && !(pPress || mPress) ? maxDp : Material3Elevation.dp(Material3Elevation.LEVEL_1);
                float depth = lift.animateTo(c, targetDp, tokens.motion().fastEffects());
                Material3Elevation.drawElevation(canvas, pShape, colors, Material3Elevation.LEVEL_2, depth / maxDp);
                Material3Elevation.drawElevation(canvas, mShape, colors, Material3Elevation.LEVEL_2, depth / maxDp);
            }
            if (fill.alpha() > 0f) {
                canvas.fillRoundedRect(pShape, Brush.solid(fill));
                canvas.fillRoundedRect(mShape, Brush.solid(fill));
            }
            if (borderColor.alpha() > 0f) {
                canvas.strokeRoundedRect(RoundedRect.of(primaryRect.inset(0.5f, 0.5f), pRadii), 1f, Brush.solid(borderColor));
                canvas.strokeRoundedRect(RoundedRect.of(menuRect.inset(0.5f, 0.5f), mRadii), 1f, Brush.solid(borderColor));
            }
            if (!disabled) {
                M3FabWidget.paintStateAndRipple(c, canvas, primaryRect, pShape, ink, pHover, pFocus, pPress, primaryState, primaryRipple, tokens);
                M3FabWidget.paintStateAndRipple(c, canvas, menuRect, mShape, ink, mHover, mFocus, mPress, menuState, menuRipple, tokens);
            }

            // Primary segment content (optional leading icon + label).
            @Nullable var shaped = shapeLabel(c);
            float labelW = shaped == null ? 0f : shaped.extent().width();
            float iconGap = owner.leadingIcon == null ? 0f : sz.iconSize + 8f;
            float contentW = iconGap + labelW;
            float startX = primaryRect.centerX() - contentW * 0.5f;
            if (owner.leadingIcon != null) {
                float ix = rtl ? startX + labelW + 8f : startX;
                VectorIcons.paint(canvas, owner.leadingIcon,
                        new Rect(ix, primaryRect.centerY() - sz.iconSize * 0.5f, sz.iconSize, sz.iconSize), ink, 1.8f);
            }
            if (shaped != null) {
                float tx = rtl ? startX : startX + iconGap;
                float ty = primaryRect.centerY() - shaped.extent().height() * 0.5f;
                canvas.withClip(primaryRect, clip -> clip.drawGlyphRuns(shaped.glyphRuns(), tx, ty, Brush.solid(ink)));
            }

            // Trailing segment rotating chevron (`0° -> 180°`).
            float iconEdge = sz.iconSize;
            float cx = menuRect.centerX();
            float cy = menuRect.centerY();
            var rot = Affine.translate(cx, cy)
                    .multiply(Affine.rotate((float) Math.toRadians(angleDeg)))
                    .multiply(Affine.translate(-cx, -cy));
            canvas.withTransform(rot, tr -> VectorIcons.paint(
                    tr, StandardIcon.CHEVRON_DOWN,
                    new Rect(cx - iconEdge * 0.5f, cy - iconEdge * 0.5f, iconEdge, iconEdge), ink, 1.8f));

            // Focus indicator rings per active part.
            if (pFocus) {
                M3Typography.outerFocusRing(c, canvas, box.outset(6f, 6f), primaryRect, pRadii);
            }
            if (mFocus) {
                M3Typography.outerFocusRing(c, canvas, box.outset(6f, 6f), menuRect, mRadii);
            }
        }
    }
}
