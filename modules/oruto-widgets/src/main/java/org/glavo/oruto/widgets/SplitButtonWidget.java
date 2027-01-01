package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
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
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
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
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeContrast;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Lookless dual-segment split button combining a primary action (or optional toggle) segment
/// with an independent trailing dropdown trigger hosting either a {@link MenuItem} list or custom flyout.
@NotNullByDefault
public final class SplitButtonWidget extends ContainerWidget {
    /// Independent primary action segment identifier.
    public static final PartId PRIMARY_PART = PartId.of("primary");
    /// Independent trailing dropdown trigger segment identifier.
    public static final PartId MENU_PART = PartId.of("menu");

    /// Primary segment label (or accessible fallback when using custom content).
    private final String label;
    /// Primary segment click callback.
    private final Runnable onPrimaryAction;
    /// Standard dropdown menu items when no custom flyout supplier is active.
    private @Unmodifiable List<MenuItem> menuItems;
    /// Optional custom dropdown flyout supplier.
    private @Nullable Supplier<WidgetSource> customMenuContent;
    /// Controlled expanded state signal.
    private final ReadableBooleanSignal expanded;
    /// Callback requesting expanded state transitions.
    private final Consumer<Boolean> onExpandedChange;
    /// Optional toggleable primary state signal (enabling WinUI-style `ToggleSplitButton`).
    private @Nullable ReadableBooleanSignal checkedSignal;
    /// Optional toggleable primary state change callback.
    private @Nullable Consumer<Boolean> onCheckedChange;
    /// Lookless optional Expressive segment geometry overriding skin defaults when set.
    @NotNullByDefault
    public record SegmentMetrics(float height, float outerPadding, float innerRadius, float iconSize, float fontSize) {
        /// Rejects non-finite or non-positive geometry.
        public SegmentMetrics {
            if (!(height > 0f && Float.isFinite(height))) throw new IllegalArgumentException("Invalid height");
            if (!(outerPadding >= 0f && Float.isFinite(outerPadding))) throw new IllegalArgumentException("Invalid outerPadding");
            if (!(innerRadius >= 0f && Float.isFinite(innerRadius))) throw new IllegalArgumentException("Invalid innerRadius");
            if (!(iconSize > 0f && Float.isFinite(iconSize))) throw new IllegalArgumentException("Invalid iconSize");
            if (!(fontSize > 0f && Float.isFinite(fontSize))) throw new IllegalArgumentException("Invalid fontSize");
        }
    }

    /// Color intent.
    private ControlVariant variant = ControlVariant.SECONDARY;
    /// Surface treatment.
    private ControlStyle treatment = ControlStyle.FILL;
    /// Whether the segments render with elevated container styling and drop shadow.
    private boolean elevated;
    /// Optional explicit segment metrics overriding the theme's {@link ControlSize} defaults.
    private @Nullable SegmentMetrics segmentMetrics;
    /// Density-relative size tier.
    private ControlSize size = ControlSize.M;
    /// Optional leading icon on the primary segment.
    private @Nullable StandardIcon leadingIcon;
    /// Optional custom non-interactive content widget inside the primary segment.
    private @Nullable Widget customContent;
    /// Accessible label for {@link #MENU_PART}.
    private String trailingName = "More options";
    /// Saves and restores focus across menu open/close.
    private final OverlayFocusRestorer focusRestorer = new OverlayFocusRestorer();
    /// Dual-part themed control skinned by each design system.
    private final Bar bar;
    /// Anchored dropdown overlay.
    private final ShowWidget dropdownOverlay;

    /// Constructs a split button with controlled dropdown expanded state.
    public SplitButtonWidget(
            String label,
            Runnable onPrimaryAction,
            List<MenuItem> menuItems,
            ReadableBooleanSignal expanded,
            Consumer<Boolean> onExpandedChange
    ) {
        this.label = Objects.requireNonNull(label, "label");
        this.onPrimaryAction = Objects.requireNonNull(onPrimaryAction, "onPrimaryAction");
        this.menuItems = List.copyOf(Objects.requireNonNull(menuItems, "menuItems"));
        this.expanded = Objects.requireNonNull(expanded, "expanded");
        this.onExpandedChange = Objects.requireNonNull(onExpandedChange, "onExpandedChange");
        this.bar = new Bar(this);
        this.dropdownOverlay = ShowWidget.when(expanded, this::buildDropdown);
        children(bar, dropdownOverlay);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        use(WidgetDirectives.clickOutside(expanded, () -> closeMenu(false)));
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
    public static SplitButtonWidget of(String label, Runnable onPrimaryAction, List<MenuItem> menuItems) {
        BooleanSignal open = Signal.ofBoolean(false);
        return new SplitButtonWidget(label, onPrimaryAction, menuItems, open, open::set);
    }

    /// Creates an uncontrolled split button with a custom anchored flyout supplier.
    public static SplitButtonWidget of(String label, Runnable onPrimaryAction, Supplier<WidgetSource> flyout) {
        BooleanSignal open = Signal.ofBoolean(false);
        return new SplitButtonWidget(label, onPrimaryAction, List.of(), open, open::set)
                .customMenuContent(Objects.requireNonNull(flyout, "flyout"));
    }

    /// Creates a split button with controlled dropdown expanded state.
    public static SplitButtonWidget controlled(
            ReadableBooleanSignal expanded,
            Consumer<Boolean> onExpandedChange,
            String label,
            Runnable onPrimaryAction,
            List<MenuItem> menuItems
    ) {
        return new SplitButtonWidget(label, onPrimaryAction, menuItems, expanded, onExpandedChange);
    }

    /// Returns the primary segment label.
    public String label() {
        return label;
    }

    /// Returns the current dropdown menu items.
    public @Unmodifiable List<MenuItem> menuItems() {
        return menuItems;
    }

    /// Replaces dropdown menu items.
    public SplitButtonWidget menuItems(List<MenuItem> items) {
        checkMutation();
        menuItems = List.copyOf(Objects.requireNonNull(items, "items"));
        return this;
    }

    /// Sets or clears a custom anchored flyout supplier.
    public SplitButtonWidget customMenuContent(@Nullable Supplier<WidgetSource> supplier) {
        checkMutation();
        customMenuContent = supplier;
        return this;
    }

    /// Returns the accessible name of the trailing dropdown trigger segment.
    public String trailingAccessibleName() {
        return trailingName;
    }

    /// Sets the accessible name of the trailing dropdown trigger segment.
    public SplitButtonWidget trailingAccessibleName(String name) {
        checkMutation();
        trailingName = Objects.requireNonNull(name, "name");
        bar.markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Enables toggleable primary-button behavior (`ToggleSplitButton`) bound to {@code checked}.
    public SplitButtonWidget checked(ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        checkMutation();
        checkedSignal = Objects.requireNonNull(checked, "checked");
        onCheckedChange = Objects.requireNonNull(onChange, "onChange");
        bar.syncContentInk();
        bar.markDirty(DirtyDomain.PAINT);
        bar.markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Returns whether toggle-split mode is enabled.
    public boolean isToggleMode() {
        return checkedSignal != null;
    }

    /// Returns whether the primary segment is currently toggled on.
    public boolean isChecked() {
        return checkedSignal != null && checkedSignal.peek();
    }

    /// Returns the color intent.
    public ControlVariant variant() {
        return variant;
    }

    /// Sets the color intent.
    public SplitButtonWidget variant(ControlVariant value) {
        checkMutation();
        variant = Objects.requireNonNull(value, "value");
        bar.syncContentInk();
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the surface treatment.
    public ControlStyle controlStyle() {
        return treatment;
    }

    /// Sets the surface treatment.
    public SplitButtonWidget controlStyle(ControlStyle value) {
        checkMutation();
        treatment = Objects.requireNonNull(value, "value");
        bar.syncContentInk();
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns whether elevated container styling is requested.
    public boolean isElevated() {
        return elevated;
    }

    /// Enables or disables elevated container styling and drop shadow.
    public SplitButtonWidget elevated(boolean value) {
        checkMutation();
        elevated = value;
        bar.syncContentInk();
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns optional explicit segment metrics overriding {@link ControlSize} defaults.
    public @Nullable SegmentMetrics segmentMetrics() {
        return segmentMetrics;
    }

    /// Overrides explicit segment height, outer padding, inner radius, icon size, and font size.
    public SplitButtonWidget segmentMetrics(@Nullable SegmentMetrics value) {
        checkMutation();
        segmentMetrics = value;
        bar.markDirty(DirtyDomain.LAYOUT);
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the density-relative size tier.
    public ControlSize size() {
        return size;
    }

    /// Sets the density-relative size tier.
    public SplitButtonWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        bar.markDirty(DirtyDomain.LAYOUT);
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the optional leading icon on the primary segment.
    public @Nullable StandardIcon leadingIcon() {
        return leadingIcon;
    }

    /// Sets or clears the leading icon on the primary segment.
    public SplitButtonWidget leadingIcon(@Nullable StandardIcon icon) {
        checkMutation();
        leadingIcon = icon;
        bar.markDirty(DirtyDomain.LAYOUT);
        bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the optional custom content widget inside the primary segment.
    public @Nullable Widget content() {
        return customContent;
    }

    /// Attaches, replaces, or clears custom non-interactive visual content inside the primary segment.
    public SplitButtonWidget content(@Nullable Widget widget) {
        checkMutation();
        customContent = widget;
        bar.setContent(widget);
        return this;
    }

    /// Returns the inner dual-segment {@link Bar} control for focus/testing/skin inspection.
    public Bar bar() {
        return bar;
    }

    /// Returns whether the dropdown overlay is currently open.
    public boolean isMenuOpen() {
        return expanded.peek();
    }

    /// Opens the dropdown menu if currently closed and enabled.
    public void openMenu() {
        if (isMenuOpen() || SkinDrawing.isEffectivelyDisabled(this)) return;
        if (isMounted()) {
            focusRestorer.capture(this);
        }
        onExpandedChange.accept(true);
        bar.markDirty(DirtyDomain.PAINT);
        bar.markDirty(DirtyDomain.SEMANTICS);
    }

    /// Closes the dropdown menu and optionally restores prior focus (falling back to {@link #MENU_PART}).
    public void closeMenu(boolean restoreFocus) {
        if (!isMenuOpen()) return;
        onExpandedChange.accept(false);
        bar.markDirty(DirtyDomain.PAINT);
        bar.markDirty(DirtyDomain.SEMANTICS);
        if (restoreFocus && bar.isMounted()) {
            boolean restored = focusRestorer.restore(this, false);
            if (!restored) {
                focusManager().requestFocus(new FocusTarget(bar, MENU_PART), FocusOrigin.KEYBOARD);
            }
        } else {
            focusRestorer.clear();
        }
    }

    /// Toggles the dropdown overlay open or closed.
    public void toggleMenu() {
        if (isMenuOpen()) closeMenu(true);
        else openMenu();
    }

    /// Executes primary click and optional toggle state update.
    void triggerPrimary() {
        if (SkinDrawing.isEffectivelyDisabled(this)) return;
        if (checkedSignal != null && onCheckedChange != null) {
            onCheckedChange.accept(!checkedSignal.peek());
            bar.syncContentInk();
            bar.markDirty(DirtyDomain.PAINT);
            bar.markDirty(DirtyDomain.SEMANTICS);
        }
        onPrimaryAction.run();
    }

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

    /// Builds the theme-aware dropdown surface for either {@link #customMenuContent} or {@link #menuItems}.
    private Widget buildDropdown() {
        Widget inner;
        if (customMenuContent != null) {
            inner = customMenuContent.get().materialize();
        } else {
            var col = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH);
            var nodes = new ArrayList<Widget>(menuItems.size());
            for (var item : menuItems) {
                if (item.action() == null && item.children().isEmpty()) {
                    nodes.add(DividerWidget.horizontal());
                    continue;
                }
                @Nullable Runnable itemAction = item.action();
                var btn = ActionButtonWidget.of(item.label(), () -> {
                    if (itemAction != null) itemAction.run();
                    closeMenu(true);
                }).controlStyle(ControlStyle.QUIET).size(size);
                if (item.disabled()) btn.disabled(true);
                nodes.add(btn);
            }
            col.children(nodes.toArray(Widget[]::new));
            inner = col;
        }
        return new MenuSurface(inner);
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

    /// Theme-aware floating dropdown surface hosting menu actions or custom flyout content.
    @NotNullByDefault
    private static final class MenuSurface extends ContainerWidget implements UnderlayPainter {
        MenuSurface(Widget content) {
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var theme = Theme.from(environment());
            var p = theme.palette();
            var m = theme.metrics();
            var shape = SkinDrawing.rounded(bounds, m.radiusMd());
            canvas.fillRoundedRect(shape, Brush.solid(p.surface()));
            SkinDrawing.border(canvas, bounds, m.radiusMd(), 1f, p.borderSubtle());
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float px = 4f;
            float py = 4f;
            var m = cx.layout(children().getFirst(), limits.deflate(px * 2f, py * 2f), false);
            float w = Math.max(140f, m.width() + px * 2f);
            var size = limits.constrain(new Size(w, m.height() + py * 2f));
            cx.place(children().getFirst(), px, py);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Optional skin contract exposing segment geometry and primary content ink for {@link Bar}.
    @NotNullByDefault
    public interface BarSkin extends ControlSkin<Bar> {
        /// Computes the logical bounds of {@link #PRIMARY_PART} and {@link #MENU_PART} within {@code box}.
        default void updateParts(Bar bar, Rect box) {
            computeDefaultSplit(bar, box);
        }

        /// Publishes both independent interactive segments so hit testing, focus, and semantics stay aligned.
        @Override
        default @Unmodifiable List<SubPart> subParts(Bar bar, Rect box) {
            if (box.isEmpty()) return List.of();
            updateParts(bar, box);
            boolean enabled = !bar.isEffectivelyDisabled();
            return List.of(
                    new SubPart(PRIMARY_PART, bar.primaryBounds(), enabled, enabled,
                            SemanticRole.BUTTON, bar.owner.label, null, null, null),
                    new SubPart(MENU_PART, bar.menuBounds(), enabled, enabled,
                            SemanticRole.BUTTON, bar.owner.trailingName, null, null, null)
            );
        }

        /// Returns contrasting foreground ink for hybrid content inside {@link #PRIMARY_PART}.
        Color primaryInk(Bar bar);

        /// Returns the corner radius clipping hybrid content inside {@link #PRIMARY_PART}.
        default float primaryCornerRadius(Bar bar, Rect box) {
            return Math.min(box.width(), box.height()) * 0.5f;
        }
    }

    /// Dual-segment interactive {@link ThemedControl} skinned per design system.
    @NotNullByDefault
    public static final class Bar extends ThemedControl<Bar> {
        /// Owning split button container.
        private final SplitButtonWidget owner;
        /// Non-interactive wrapper forwarding active ink to custom primary content.
        private @Nullable BoxWidget contentWrapper;
        /// Cached ink bound on {@link #contentWrapper}.
        private @Nullable Color contentInk;
        /// Whether automatic semantic merge policy was applied for custom primary content.
        private boolean autoContentSemantics;
        /// Last laid-out local bounds of {@link #PRIMARY_PART}.
        private Rect primaryBounds = Rect.EMPTY;
        /// Last laid-out local bounds of {@link #MENU_PART}.
        private Rect menuBounds = Rect.EMPTY;

        /// Creates the dual-segment bar owned by {@code owner}.
        Bar(SplitButtonWidget owner) {
            super(new BarBehavior(), new DefaultBarSkin());
            this.owner = owner;
            focusable(true);
            semanticName(owner.label);
        }

        /// Returns the owning {@link SplitButtonWidget}.
        public SplitButtonWidget owner() {
            return owner;
        }

        /// Updates local part bounds computed by the active skin.
        public void setPartBounds(Rect primary, Rect menu) {
            this.primaryBounds = primary;
            this.menuBounds = menu;
        }

        /// Returns the latest local bounds of {@link #PRIMARY_PART}.
        public Rect primaryBounds() {
            return primaryBounds;
        }

        /// Returns the latest local bounds of {@link #MENU_PART}.
        public Rect menuBounds() {
            return menuBounds;
        }

        /// Updates the custom primary segment content slot.
        void setContent(@Nullable Widget widget) {
            if (widget == null) {
                contentWrapper = null;
                contentInk = null;
                setControlChildren();
                if (autoContentSemantics) {
                    semanticMergePolicy(SemanticMergePolicy.NONE);
                    autoContentSemantics = false;
                }
            } else {
                contentInk = resolvePrimaryInk();
                var wrapper = BoxWidget.create().child(widget);
                wrapper.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
                wrapper.style(s -> s.bind(StyleKey.FOREGROUND, this::effectivePrimaryInk));
                contentWrapper = wrapper;
                setControlChildren(wrapper);
                semanticMergePolicy(owner.label.isEmpty()
                        ? SemanticMergePolicy.MERGE_DESCENDANTS : SemanticMergePolicy.CLEAR_AND_SET);
                autoContentSemantics = true;
            }
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
        }

        /// Resolves foreground ink for {@link #PRIMARY_PART}.
        Color resolvePrimaryInk() {
            if (skin() instanceof BarSkin bs) {
                return bs.primaryInk(this);
            }
            return defaultPrimaryInk(this);
        }

        /// Computes Spectrum 2 default foreground ink for {@link #PRIMARY_PART}.
        static Color defaultPrimaryInk(Bar bar) {
            var p = bar.theme().palette();
            var o = bar.owner;
            if (bar.isEffectivelyDisabled()) return p.textDisabled();
            boolean engaged = o.isChecked() || o.variant == ControlVariant.ACCENT || o.variant == ControlVariant.NEGATIVE;
            if (o.treatment != ControlStyle.FILL && !o.isChecked()) {
                return switch (o.variant) {
                    case ACCENT -> p.accent();
                    case NEGATIVE -> p.negative();
                    case PRIMARY -> p.textPrimary();
                    case SECONDARY -> p.textSecondary();
                };
            }
            if (engaged) {
                return o.variant == ControlVariant.NEGATIVE && !o.isChecked() ? p.onNegative() : p.onAccent();
            }
            return p.surface();
        }

        private Color effectivePrimaryInk() {
            if (isMounted()) {
                Theme.from(environment());
                contentInk = resolvePrimaryInk();
                return contentInk;
            }
            return contentInk != null ? contentInk : resolvePrimaryInk();
        }

        void syncContentInk() {
            if (contentWrapper == null) return;
            Color next = resolvePrimaryInk();
            if (!next.equals(contentInk)) {
                contentInk = next;
                if (isMounted()) {
                    var phase = runtime().currentPhase();
                    if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                            || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                        contentWrapper.markDirty(DirtyDomain.STYLE);
                    }
                }
            }
        }

        @Override
        public boolean clipsContentChildren() {
            return owner.customContent != null;
        }

        @Override
        public @Nullable ClipShape contentClipShape(Rect bounds, float scale) {
            if (owner.customContent == null) return null;
            Rect target = primaryBounds.isEmpty() ? bounds : primaryBounds;
            float r = skin() instanceof BarSkin bs
                    ? bs.primaryCornerRadius(this, target)
                    : Math.min(target.width(), target.height()) * 0.5f;
            float capped = Math.max(0f, Math.min(r, Math.min(target.width(), target.height()) * 0.5f));
            return new RoundedRectClip(RoundedRect.of(target, CornerRadii.all(capped)));
        }

        @Override
        protected void onMount() {
            super.onMount();
            if (contentWrapper != null) {
                contentInk = resolvePrimaryInk();
            }
            watchPaint(() -> {
                owner.expanded.get();
                if (owner.checkedSignal != null) {
                    owner.checkedSignal.get();
                }
                syncContentInk();
            });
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
            if (part == PRIMARY_PART && owner.isToggleMode() && owner.isChecked()) {
                return SemanticFlag.CHECKED.mask();
            }
            if (part == MENU_PART && owner.isMenuOpen()) {
                return SemanticFlag.EXPANDED.mask();
            }
            return 0;
        }

        @Override
        public @Nullable String semanticName() {
            return owner.label;
        }

        @Override
        public boolean hasDynamicHitGeometry() {
            return false;
        }
    }

    /// Computes horizontal (RTL-aware) or vertical segment split bounds for {@code bar}.
    static void computeDefaultSplit(Bar bar, Rect box) {
        if (box.isEmpty()) {
            bar.setPartBounds(Rect.EMPTY, Rect.EMPTY);
            return;
        }
        float h = SkinDrawing.thickness(bar, box);
        float len = SkinDrawing.length(bar, box);
        float menuExtent = Math.min(len * 0.5f, Math.max(24f, Math.round(h * 0.85f)));
        float primaryExtent = Math.max(0f, len - menuExtent);
        Rect primary = SkinDrawing.slot(bar, box, 0f, primaryExtent, h);
        Rect menu = SkinDrawing.slot(bar, box, primaryExtent, menuExtent, h);
        bar.setPartBounds(primary, menu);
    }

    /// Pointer, keyboard, and semantic action handling across {@link #PRIMARY_PART} and {@link #MENU_PART}.
    @NotNullByDefault
    private static final class BarBehavior implements ControlBehavior<Bar> {
        /// Whether a pointer press is active on {@link #armedPart}.
        private @Nullable PartId armedPart;
        /// Active pointer identifier during capture.
        private int pointerId;

        @Override
        public void pointer(Bar bar, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) {
                return;
            }
            @Nullable PartId part = cx.targetPartId();
            if (e.action() == PointerAction.DOWN && armedPart == null && (part == PRIMARY_PART || part == MENU_PART)) {
                bar.focusManager().requestFocus(new FocusTarget(bar, part), FocusOrigin.POINTER);
                pointerId = e.pointerId();
                armedPart = part;
                bar.runtime().inputDispatcher().setPointerCapture(pointerId, bar, part, PointerCaptureMode.INTERRUPTIBLE);
                bar.setPartPseudoState(part, PseudoState.PRESSED, true);
                if (part == PRIMARY_PART) bar.syncContentInk();
            } else if (armedPart != null && pointerId == e.pointerId() && e.action() == PointerAction.MOVE) {
                var hits = bar.runtime().lastHitTestSnapshot();
                boolean inside = hits != null && FormControl.isOverTarget(hits, e, bar, armedPart);
                bar.setPartPseudoState(armedPart, PseudoState.PRESSED, inside);
                if (armedPart == PRIMARY_PART) bar.syncContentInk();
            } else if (armedPart != null && pointerId == e.pointerId()
                    && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                PartId released = armedPart;
                armedPart = null;
                bar.runtime().inputDispatcher().releasePointerCapture(pointerId);
                bar.setPartPseudoState(released, PseudoState.PRESSED, false);
                if (released == PRIMARY_PART) bar.syncContentInk();
                if (e.action() == PointerAction.UP) {
                    var hits = bar.runtime().lastHitTestSnapshot();
                    if (hits != null && FormControl.isOverTarget(hits, e, bar, released)) {
                        activatePart(bar, released);
                    }
                }
            }
        }

        @Override
        public void key(Bar bar, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (e.action() != KeyAction.DOWN) return;
            @Nullable PartId part = cx.targetPartId();
            if (part != PRIMARY_PART && part != MENU_PART) return;
            boolean alt = (e.modifiersMask() & KeyEvent.ALT) != 0;
            boolean rtl = !bar.isVerticalWriting()
                    && bar.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            PhysicalKey key = e.physicalKey();
            if ((key == PhysicalKey.ENTER || key == PhysicalKey.SPACE)
                    && (e.modifiersMask() & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META | KeyEvent.SHIFT)) == 0) {
                activatePart(bar, part);
                cx.preventDefault();
            } else if (alt && key == PhysicalKey.DOWN) {
                bar.owner.openMenu();
                cx.preventDefault();
            } else if (part == MENU_PART && key == PhysicalKey.DOWN && !alt) {
                bar.owner.openMenu();
                cx.preventDefault();
            } else if (key == (rtl ? PhysicalKey.LEFT : PhysicalKey.RIGHT) && part == PRIMARY_PART) {
                bar.focusManager().requestFocus(new FocusTarget(bar, MENU_PART), FocusOrigin.KEYBOARD);
                cx.preventDefault();
            } else if (key == (rtl ? PhysicalKey.RIGHT : PhysicalKey.LEFT) && part == MENU_PART) {
                bar.focusManager().requestFocus(new FocusTarget(bar, PRIMARY_PART), FocusOrigin.KEYBOARD);
                cx.preventDefault();
            }
        }

        @Override
        public boolean perform(Bar bar, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || bar.isEffectivelyDisabled()) return false;
            if (part == PRIMARY_PART) {
                bar.owner.triggerPrimary();
                return true;
            }
            if (part == MENU_PART) {
                bar.owner.toggleMenu();
                return true;
            }
            return false;
        }

        private static void activatePart(Bar bar, PartId part) {
            if (part == PRIMARY_PART) bar.owner.triggerPrimary();
            else if (part == MENU_PART) bar.owner.toggleMenu();
        }
    }

    /// Default Spectrum 2 split-button skin with pill silhouette, internal hairline divider, and per-part states.
    @NotNullByDefault
    private static final class DefaultBarSkin implements BarSkin {
        /// Cached shaped label from latest measure pass.
        private @Nullable TextLayoutResult caption;

        @Override
        public Color primaryInk(Bar bar) {
            return Bar.defaultPrimaryInk(bar);
        }

        @Override
        public LayoutMetrics measure(Bar bar, LayoutContext cx, BoxConstraints limits) {
            var o = bar.owner;
            float h = bar.theme().height(o.size);
            float pad = bar.theme().padding(o.size);
            float menuW = Math.max(24f, Math.round(h * 0.85f));
            @Nullable Widget slot = bar.contentSlot();
            float primaryW;
            if (slot != null) {
                caption = null;
                boolean vertical = bar.isVerticalWriting();
                var inner = limits.deflate(vertical ? 4f : pad * 2f + menuW, vertical ? pad * 2f + menuW : 4f);
                var cm = cx.layout(slot, inner);
                primaryW = Math.max(h, (vertical ? cm.height() : cm.width()) + pad * 2f);
                var size = limits.constrain(vertical ? new Size(h, primaryW + menuW) : new Size(primaryW + menuW, h));
                computeDefaultSplit(bar, new Rect(0f, 0f, size.width(), size.height()));
                var pb = bar.primaryBounds();
                cx.place(slot, pb.centerX() - cm.width() * 0.5f, pb.centerY() - cm.height() * 0.5f);
                return LayoutMetrics.of(size.width(), size.height());
            }
            caption = SkinDrawing.label(bar, o.label, o.size, 600);
            float edge = bar.theme().fontSize(o.size) + 2f;
            float contentW = SkinDrawing.span(SkinDrawing.advance(bar, caption, o.label),
                    o.leadingIcon, null, edge, DefaultSkinDrawing.ICON_GAP);
            primaryW = Math.max(h, contentW + pad * 2f);
            var metrics = SkinDrawing.measureBox(bar, limits, primaryW + menuW, h);
            computeDefaultSplit(bar, new Rect(0f, 0f, metrics.width(), metrics.height()));
            return metrics;
        }

        @Override
        public void paint(Bar bar, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            computeDefaultSplit(bar, box);
            var theme = bar.theme();
            var p = theme.palette();
            var o = bar.owner;
            boolean disabled = bar.isEffectivelyDisabled();
            boolean filled = o.treatment == ControlStyle.FILL || o.isChecked();
            boolean accent = o.isChecked() || o.variant == ControlVariant.ACCENT;
            boolean negative = o.variant == ControlVariant.NEGATIVE && !o.isChecked();
            float radius = SkinDrawing.thickness(bar, box) * 0.5f;
            var outer = SkinDrawing.rounded(box, radius);
            var pb = bar.primaryBounds();
            var mb = bar.menuBounds();

            Color baseBg = disabled ? p.surfaceSubtle()
                    : !filled ? Color.TRANSPARENT
                    : accent ? p.accent()
                    : negative ? p.negative()
                    : p.textPrimary();
            if (baseBg.alpha() > 0f) {
                canvas.fillRoundedRect(outer, Brush.solid(baseBg));
            }
            // Per-part hover/press tint clipped cleanly to the pill outer contour.
            canvas.withClip(outer, clip -> {
                paintPartOverlay(bar, clip, pb, PRIMARY_PART, filled, accent, negative);
                paintPartOverlay(bar, clip, mb, MENU_PART, filled, accent, negative);
            });
            if (o.treatment == ControlStyle.OUTLINE
                    || theme.appearance() == ThemeAppearance.HIGH_CONTRAST) {
                SkinDrawing.border(canvas, box, radius, 1.5f,
                        disabled ? p.textDisabled() : accent ? p.accent() : negative ? p.negative() : p.borderStrong());
            }

            Color ink = Bar.defaultPrimaryInk(bar);
            Color divider = disabled ? p.borderSubtle()
                    : filled ? ThemeContrast.withAlpha(ink, 0.28f)
                    : p.borderStrong();
            if (bar.isVerticalWriting()) {
                canvas.fillRect(new Rect(box.x() + 4f, pb.maxY() - 0.5f, box.width() - 8f, 1f), Brush.solid(divider));
            } else {
                float divX = bar.isRtlHorizontal() ? pb.x() - 0.5f : pb.maxX() - 0.5f;
                canvas.fillRect(new Rect(divX, box.y() + 4f, 1f, box.height() - 8f), Brush.solid(divider));
            }

            if (bar.contentSlot() == null) {
                float edge = theme.fontSize(o.size) + 2f;
                SkinDrawing.content(bar, canvas, pb, caption, o.leadingIcon, null,
                        edge, DefaultSkinDrawing.ICON_GAP, DefaultSkinDrawing.ICON_STROKE, ink);
            }
            float chevronEdge = Math.max(12f, theme.fontSize(o.size));
            var chevronRect = new Rect(mb.centerX() - chevronEdge * 0.5f, mb.centerY() - chevronEdge * 0.5f,
                    chevronEdge, chevronEdge);
            VectorIcons.paint(canvas, o.isMenuOpen() ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                    chevronRect, ink, DefaultSkinDrawing.ICON_STROKE);
            DefaultSkinDrawing.focus(bar, canvas, box, pb, radius, PRIMARY_PART);
            DefaultSkinDrawing.focus(bar, canvas, box, mb, radius, MENU_PART);
        }

        private static void paintPartOverlay(Bar bar, Canvas canvas, Rect rect, PartId part,
                                             boolean filled, boolean accent, boolean negative) {
            if (bar.isEffectivelyDisabled() || rect.isEmpty()) return;
            boolean pressed = bar.hasPartPseudoState(part, PseudoState.PRESSED)
                    || (part == MENU_PART && bar.owner.isMenuOpen());
            boolean hovered = bar.hasPartPseudoState(part, PseudoState.HOVERED);
            if (!pressed && !hovered) return;
            var p = bar.theme().palette();
            Color overlay;
            if (!filled) {
                overlay = pressed ? p.surfaceActive() : p.surfaceHover();
            } else if (accent) {
                overlay = pressed ? p.accentActive() : p.accentHover();
            } else if (negative) {
                overlay = p.negativeHover();
            } else {
                overlay = p.textPrimary().lerpOklab(p.surface(), pressed ? 0.22f : 0.12f);
            }
            canvas.fillRect(rect, Brush.solid(overlay));
        }
    }
}
