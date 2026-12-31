package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.DirectionalDragGestureRecognizer;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 navigation drawer supporting Standard (`360dp` permanent) and Modal (scrim, swipe, Escape/Back).
@NotNullByDefault
public final class M3NavigationDrawerWidget extends Component {
    /// Drawer presentation mode.
    @NotNullByDefault
    public enum Mode {
        /// Permanent in-flow side drawer.
        STANDARD,
        /// Overlay modal drawer with scrim, focus trap, swipe-to-close, and Back/Escape dismissal.
        MODAL
    }

    /// Presentation mode.
    private final Mode mode;
    /// Ordered navigation items.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID.
    private final ReadableSignal<String> selectedId;
    /// Selection handler.
    private final Consumer<String> onSelect;
    /// Modal open flag (ignored for `STANDARD` mode).
    private final ReadableBooleanSignal open;
    /// Modal close callback.
    private final Runnable onDismiss;
    /// Optional header widget (for example app brand title).
    private @Nullable Widget header;
    /// Optional section header titles keyed by destination index.
    private final Map<Integer, String> sectionHeaders = new HashMap<>();
    /// Destination indices preceded by a hairline section divider.
    private final Set<Integer> dividers = new HashSet<>();
    /// Drawer width in logical units (default `360dp` per MD3 spec).
    private float width = 360f;
    /// Retained destination rows for Up/Down arrow navigation.
    private final List<DrawerRow> rows = new ArrayList<>();

    /// Constructs a permanent standard navigation drawer.
    public M3NavigationDrawerWidget(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                              Consumer<String> onSelect) {
        this(Mode.STANDARD, items, selectedId, onSelect, Signal.ofBoolean(true), () -> {});
    }

    /// Constructs a navigation drawer with explicit mode and modal visibility controls.
    public M3NavigationDrawerWidget(Mode mode, List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                              Consumer<String> onSelect, ReadableBooleanSignal open, Runnable onDismiss) {
        this.mode = Objects.requireNonNull(mode);
        this.items = List.copyOf(Objects.requireNonNull(items));
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        this.open = Objects.requireNonNull(open);
        this.onDismiss = Objects.requireNonNull(onDismiss);
        semanticName("Navigation drawer");
    }

    /// Creates a standard permanent drawer.
    public static M3NavigationDrawerWidget standard(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect) {
        return new M3NavigationDrawerWidget(items, selectedId, onSelect);
    }

    /// Creates a modal drawer controlled by [open].
    public static M3NavigationDrawerWidget modal(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                           Consumer<String> onSelect, ReadableBooleanSignal open,
                                           Runnable onDismiss) {
        return new M3NavigationDrawerWidget(Mode.MODAL, items, selectedId, onSelect, open, onDismiss);
    }

    /// Sets an optional drawer header widget.
    public M3NavigationDrawerWidget header(@Nullable Widget widget) { checkBeforeMount(); header = widget; return this; }

    /// Overrides the drawer width (default `360dp`).
    public M3NavigationDrawerWidget width(float value) {
        checkBeforeMount();
        width = Math.max(220f, value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Inserts a `titleSmall` section header immediately before destination `beforeIndex`.
    public M3NavigationDrawerWidget sectionHeader(int beforeIndex, String title) {
        checkBeforeMount();
        sectionHeaders.put(beforeIndex, Objects.requireNonNull(title));
        return this;
    }

    /// Inserts a horizontal hairline divider immediately before destination `beforeIndex`.
    public M3NavigationDrawerWidget dividerBefore(int beforeIndex) {
        checkBeforeMount();
        dividers.add(beforeIndex);
        return this;
    }

    /// Consumes a platform Back gesture when open in `MODAL` mode.
    public boolean handleBack() {
        if (mode == Mode.MODAL && open.peek()) {
            onDismiss.run();
            return true;
        }
        return false;
    }

    /// Exposes `TAB_LIST` semantic role for standard drawers and `DIALOG` for modal drawers.
    @Override
    public SemanticRole semanticRole() {
        return mode == Mode.MODAL ? SemanticRole.DIALOG : SemanticRole.TAB_LIST;
    }

    /// Flags modal drawers when open.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        return mode == Mode.MODAL && open.peek() ? SemanticFlag.MODAL.mask() : 0;
    }

    /// Marks modal drawers as overlays while open.
    @Override
    public boolean isOverlay() { return mode == Mode.MODAL && open.peek(); }

    /// Builds either the permanent side drawer or a modal scrim-backed overlay.
    @Override
    protected Widget build(BuildContext cx) {
        if (mode == Mode.STANDARD) {
            return buildPanel(false);
        }
        watchPaint(open::get);
        return SwitchWidget.of(Signal.computed(open::get), visible -> {
            if (!visible) return BoxWidget.create();
            var panel = buildPanel(true);
            panel.focusScope(FocusScopeConfig.trap());
            panel.hitTestPolicy(HitTestPolicy.OPAQUE);
            panel.onKey(EventPhase.BUBBLING, e -> {
                if (e.event().action() == KeyAction.DOWN && e.event().physicalKey() == PhysicalKey.ESCAPE) {
                    e.preventDefault();
                    onDismiss.run();
                }
            });
            panel.addGestureRecognizer(DirectionalDragGestureRecognizer.horizontal()
                    .onEnd(end -> {
                        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                        boolean dismiss = rtl ? end.velocityX() > 250f : end.velocityX() < -250f;
                        if (!end.cancelled() && dismiss) {
                            onDismiss.run();
                        }
                    }).build());

            var scrim = BoxWidget.create();
            scrim.hitTestPolicy(HitTestPolicy.OPAQUE);
            scrim.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(
                    M3StateLayer.overlayColor(Material3Tokens.from(environment()).colors().scrim(), 0.32f))));
            scrim.onPointer(EventPhase.AT_TARGET, e -> {
                if (e.event().action() == PointerAction.DOWN) {
                    onDismiss.run();
                    e.stopPropagation();
                }
            });

            var host = new ContainerWidget() {
                @Override
                public org.glavo.oruto.core.layout.LayoutMetrics measure(
                        org.glavo.oruto.core.layout.LayoutContext lcx,
                        org.glavo.oruto.core.layout.BoxConstraints limits) {
                    float availableW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
                    float availableH = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : limits.minHeight();
                    var size = lcx.layout(scrim, new org.glavo.oruto.core.layout.BoxConstraints(
                            availableW, availableW, availableH, availableH), false);
                    lcx.place(scrim, 0f, 0f);
                    float w = Math.min(width, size.width());
                    boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                    lcx.layout(panel, new org.glavo.oruto.core.layout.BoxConstraints(w, w, size.height(), size.height()), false);
                    lcx.place(panel, rtl ? size.width() - w : 0f, 0f);
                    return size;
                }
            };
            host.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            host.children(scrim, panel);
            return host;
        });
    }

    /// Builds the drawer sheet populated with scrollable `56dp` pill destination rows.
    private DrawerPanel buildPanel(boolean modal) {
        rows.clear();
        var entries = new ArrayList<Widget>();
        var col = ColumnWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (header != null) {
            entries.add(new M3Slot(header));
        }
        for (int i = 0; i < items.size(); i++) {
            if (dividers.contains(i)) {
                var div = BoxWidget.create().height(1f).style(s -> s
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(
                                Material3Tokens.from(environment()).colors().outlineVariant())));
                entries.add(BoxWidget.create().style(s -> s.paddingInline(16f).paddingBlock(8f)).child(div));
            }
            @Nullable String secTitle = sectionHeaders.get(i);
            if (secTitle != null) {
                var heading = TextWidget.of(secTitle).maxLines(1);
                M3Typography.apply(heading, Material3TypeScale::titleSmall);
                heading.style(s -> s.bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
                entries.add(BoxWidget.create().style(s -> s.paddingInline(16f).paddingBlock(12f)).child(heading));
            }
            var item = items.get(i);
            int idx = i;
            var row = new DrawerRow(item, Signal.computed(() -> selectedId.get().equals(item.id())),
                    () -> {
                        onSelect.accept(item.id());
                        if (modal) onDismiss.run();
                    }, delta -> moveFocus(idx, delta));
            rows.add(row);
            entries.add(row);
        }
        col.children(entries.toArray(Widget[]::new));
        return new DrawerPanel(width, modal, ScrollViewWidget.of(col));
    }

    /// Moves keyboard focus cyclically along drawer rows on Up/Down arrows.
    private void moveFocus(int index, int delta) {
        if (rows.isEmpty()) return;
        int next = Math.floorMod(index + delta, rows.size());
        focusManager().requestFocus(new FocusTarget(rows.get(next), null), FocusOrigin.KEYBOARD, true);
    }

    /// Styled container surface for the drawer sheet.
    @NotNullByDefault
    private static final class DrawerPanel extends Component implements OverlayPainter, UnderlayPainter {
        /// Configured logical drawer width.
        private final float width;
        /// Whether rendered as a modal overlay (`28dp` trailing corners).
        private final boolean modal;
        /// Inner vertical stack of drawer header and rows.
        private final Widget content;

        /// Wraps drawer contents at the configured width.
        DrawerPanel(float width, boolean modal, Widget content) {
            this.width = width;
            this.modal = modal;
            this.content = content;
            style(s -> s
                    .bind(StyleKey.CORNER_RADII, () -> {
                        if (!modal) return CornerRadii.ZERO;
                        float r = Material3Tokens.from(environment()).shapes().large();
                        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                        return rtl ? new CornerRadii(r, 0f, 0f, r) : new CornerRadii(0f, r, r, 0f);
                    })
                    .bind(StyleKey.BACKGROUND, () -> {
                        var colors = Material3Tokens.from(environment()).colors();
                        return Brush.solid(modal ? colors.surfaceContainerLow() : colors.surface());
                    }));
        }

        /// Paints the shadow outside the panel, below its surface and children.
        @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (!modal) return;
            Material3Elevation.drawElevation(canvas, RoundedRect.of(bounds, presented(StyleKey.CORNER_RADII)),
                    Material3Tokens.from(environment()).colors(), Material3Elevation.LEVEL_1, 1f);
        }

        /// Opts into tonal container painting by `SceneProjector`.
        @Override
        public boolean paintsDecoration() { return true; }

        /// Builds the fixed-width padded drawer sheet.
        @Override
        protected Widget build(BuildContext cx) {
            return BoxWidget.create().width(width).style(s -> s.paddingInline(12f).paddingBlock(12f)).child(content);
        }

        /// Paints a trailing hairline border in standard permanent mode (mirrored in RTL).
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty() || modal) return;
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var colors = Material3Tokens.from(environment()).colors();
            canvas.fillRect(new Rect(rtl ? bounds.x() : bounds.maxX() - 1f, bounds.y(), 1f, bounds.height()),
                    Brush.solid(colors.outlineVariant()));
        }
    }

    /// Single `56dp`-tall full-pill drawer destination row.
    @NotNullByDefault
    private static final class DrawerRow extends Component implements OverlayPainter, UnderlayPainter, HoverBoundary {
        /// Destination descriptor.
        private final M3NavigationItem item;
        /// Selection flag.
        private final ReadableSignal<Boolean> selected;
        /// Activation handler.
        private final Runnable activate;
        /// Arrow-key traversal handler.
        private final Consumer<Integer> moveFocus;
        /// Bounded ripple state.
        private final M3Ripple ripple = new M3Ripple();
        /// Fade of the hover and focus state layer.
        private final SpringDriver stateAlpha = Material3MotionScheme.springDriver();
        /// Reactive hover flag updated via [HoverBoundary].
        private final BooleanSignal hovered = Signal.ofBoolean(false);
        /// Reactive press flag.
        private final BooleanSignal pressed = Signal.ofBoolean(false);

        /// Constructs one drawer row.
        DrawerRow(M3NavigationItem item, ReadableSignal<Boolean> selected,
                  Runnable activate, Consumer<Integer> moveFocus) {
            this.item = item;
            this.selected = selected;
            this.activate = activate;
            this.moveFocus = moveFocus;
            semanticName(item.label());
            focusable(true);
            style(s -> s
                    .set(StyleKey.CORNER_RADII, CornerRadii.all(28f))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(selected.get()
                            ? Material3Tokens.from(environment()).colors().secondaryContainer()
                            : Color.TRANSPARENT)));
            onPointer(EventPhase.AT_TARGET, cx -> {
                var e = cx.event();
                switch (e.action()) {
                    case ENTER -> { hovered.set(true); markDirty(DirtyDomain.PAINT); }
                    case LEAVE -> {
                        hovered.set(false);
                        pressed.set(false);
                        ripple.cancel();
                        markDirty(DirtyDomain.PAINT);
                    }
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
                            activate.run();
                            cx.stopPropagation();
                        }
                    }
                    case CANCEL -> {
                        pressed.set(false);
                        ripple.cancel();
                        markDirty(DirtyDomain.PAINT);
                    }
                    default -> {}
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                var e = cx.event();
                if (e.action() != KeyAction.DOWN) return;
                switch (e.physicalKey()) {
                    case ENTER, SPACE -> { cx.preventDefault(); activate.run(); }
                    case UP -> { cx.preventDefault(); moveFocus.accept(-1); }
                    case DOWN -> { cx.preventDefault(); moveFocus.accept(1); }
                    default -> {}
                }
            });
        }

        /// Tracks pointer hover across the drawer row and its icon/label children.
        @Override
        public void onHoverWithin(boolean inside) {
            if (hovered.peek() != inside) {
                hovered.set(inside);
                markDirty(DirtyDomain.PAINT);
            }
        }

        /// Exposes `TAB` role.
        @Override
        public SemanticRole semanticRole() { return SemanticRole.TAB; }

        /// Reports `SELECTED` flag when active.
        @Override
        public int semanticFlags(@Nullable PartId part) {
            return selected.peek() ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Builds leading `24x24` icon, `labelLarge` label, and optional `labelLarge` badge text.
        @Override
        protected Widget build(BuildContext cx) {
            var label = TextWidget.of(item.label()).maxLines(1);
            M3Typography.apply(label, Material3TypeScale::labelLarge);
            label.style(s -> s
                    .bind(StyleKey.FONT_WEIGHT, () -> selected.get() ? 700f : 500f)
                    .bind(StyleKey.FOREGROUND, () -> {
                        var colors = Material3Tokens.from(environment()).colors();
                        if (selected.get()) return colors.onSecondaryContainer();
                        boolean engaged = hovered.get() || pressed.get()
                                || (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
                        return engaged ? colors.onSurface() : colors.onSurfaceVariant();
                    }));
            FlexLayoutData.grow(1f).applyTo(label);
            var row = RowWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER);
            var rowSlots = new ArrayList<Widget>();
            if (item.icon() != null) {
                Widget baseIcon = item.icon().materialize();
                @Nullable Widget selIcon = item.selectedIcon() == null ? null
                        : item.selectedIcon() == item.icon() ? baseIcon : item.selectedIcon().materialize();
                baseIcon.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
                    var colors = Material3Tokens.from(environment()).colors();
                    if (selected.get()) return colors.onSecondaryContainer();
                    boolean engaged = hovered.get() || pressed.get()
                            || (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
                    return engaged ? colors.onSurface() : colors.onSurfaceVariant();
                }));
                if (selIcon != null && selIcon != baseIcon) {
                    selIcon.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
                        var colors = Material3Tokens.from(environment()).colors();
                        return selected.get() ? colors.onSecondaryContainer() : colors.onSurfaceVariant();
                    }));
                }
                Widget iconNode = selIcon == null || selIcon == baseIcon ? baseIcon
                        : SwitchWidget.of(selected, active -> active ? selIcon : baseIcon);
                rowSlots.add(BoxWidget.create().size(24f, 24f).child(iconNode));
            }
            rowSlots.add(label);
            if (item.badge() != null && !item.badge().isEmpty()) {
                var badge = TextWidget.of(item.badge()).maxLines(1);
                M3Typography.apply(badge, Material3TypeScale::labelLarge);
                badge.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
                    var colors = Material3Tokens.from(environment()).colors();
                    return selected.get() ? colors.onSecondaryContainer() : colors.onSurfaceVariant();
                }));
                rowSlots.add(badge);
            }
            row.children(rowSlots.toArray(Widget[]::new));
            return new AsymmetricRowPadding(row, 16f, 24f);
        }

        /// Paints background fill, single-layer cross-faded state overlay, and ripple behind row content.
        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            boolean active = selected.peek();
            var shape = RoundedRect.of(bounds, CornerRadii.all(bounds.height() / 2f));
            canvas.fillRoundedRect(shape, presented(StyleKey.BACKGROUND));
            boolean focused = (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            var stateTint = active ? colors.onSecondaryContainer() : colors.onSurface();
            var pressTint = colors.onSecondaryContainer();
            boolean splashVisible = ripple.isVisible();
            boolean splashActive = splashVisible && ripple.isPressed();
            float target = splashActive ? 0f
                    : M3StateLayer.alpha(hovered.peek(), focused, pressed.peek() && !splashVisible, false);
            float alpha = stateAlpha.animateTo(this, target, tokens.motion().fastEffects());
            if (splashVisible) {
                alpha *= 1f - ripple.fadeAlpha();
            }
            if (alpha > 0f) {
                canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(stateTint, alpha)));
            }
            if (splashVisible) {
                ripple.paint(canvas, bounds, shape, pressTint);
            }
        }

        /// Paints only the MD3 inner focus ring above row content.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            M3Typography.innerFocusRing(this, canvas, bounds, CornerRadii.all(bounds.height() / 2f));
        }
    }

    /// Places drawer row content at `56dp` height with `16dp` leading and `24dp` trailing padding (RTL mirrored).
    @NotNullByDefault
    private static final class AsymmetricRowPadding extends ContainerWidget {
        /// Wrapped row content.
        private final Widget child;
        /// Leading inline padding.
        private final float start;
        /// Trailing inline padding.
        private final float end;

        /// Wraps `child` with asymmetric inline padding.
        AsymmetricRowPadding(Widget child, float start, float end) {
            this.child = child;
            this.start = start;
            this.end = end;
            children(child);
        }

        /// Measures `child` centered vertically inside a `56dp` pill row.
        @Override
        public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints limits) {
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float left = rtl ? end : start;
            float right = rtl ? start : end;
            var m = cx.layout(child, limits.deflate(left + right, 0f), false);
            float w = Math.clamp(m.width() + left + right, limits.minWidth(), limits.maxWidth());
            float h = Math.clamp(56f, limits.minHeight(), limits.maxHeight());
            cx.place(child, left, (h - m.height()) / 2f);
            return org.glavo.oruto.core.layout.LayoutMetrics.of(w, h);
        }
    }
}
