package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.DirectionalDragGestureRecognizer;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 navigation drawer supporting Standard (`360dp` permanent) and Modal (scrim, swipe, Escape/Back).
@NotNullByDefault
public final class M3NavigationDrawer extends Component {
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
    /// Drawer width in logical units.
    private float width = 300f;
    /// Retained destination rows for Up/Down arrow navigation.
    private final List<DrawerRow> rows = new ArrayList<>();

    /// Constructs a permanent standard navigation drawer.
    public M3NavigationDrawer(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                              Consumer<String> onSelect) {
        this(Mode.STANDARD, items, selectedId, onSelect, Signal.ofBoolean(true), () -> {});
    }

    /// Constructs a navigation drawer with explicit mode and modal visibility controls.
    public M3NavigationDrawer(Mode mode, List<M3NavigationItem> items, ReadableSignal<String> selectedId,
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
    public static M3NavigationDrawer standard(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect) {
        return new M3NavigationDrawer(items, selectedId, onSelect);
    }

    /// Creates a modal drawer controlled by [open].
    public static M3NavigationDrawer modal(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                           Consumer<String> onSelect, ReadableBooleanSignal open,
                                           Runnable onDismiss) {
        return new M3NavigationDrawer(Mode.MODAL, items, selectedId, onSelect, open, onDismiss);
    }

    /// Sets an optional drawer header widget.
    public M3NavigationDrawer header(@Nullable Widget widget) { header = widget; return this; }

    /// Overrides the drawer width (default `300dp`; canonical max `360dp`).
    public M3NavigationDrawer width(float value) {
        width = Math.max(220f, value);
        markDirty(DirtyDomain.LAYOUT);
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
        return Switch.of(Signal.computed(open::get), visible -> {
            if (!visible) return Box.create();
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
                        if (!end.cancelled() && end.velocityX() < -250f) {
                            onDismiss.run();
                        }
                    }).build());

            var scrim = Box.create();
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
                    lcx.layout(panel, new org.glavo.oruto.core.layout.BoxConstraints(w, w, size.height(), size.height()), false);
                    lcx.place(panel, 0f, 0f);
                    return size;
                }
            };
            host.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            host.children(scrim, panel);
            return host;
        });
    }

    /// Builds the `surfaceContainerLow` drawer sheet populated with `56dp` pill destination rows.
    private DrawerPanel buildPanel(boolean modal) {
        rows.clear();
        var entries = new ArrayList<Widget>();
        var col = Column.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (header != null) {
            entries.add(new M3Slot(header));
        }
        for (int i = 0; i < items.size(); i++) {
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
        return new DrawerPanel(width, modal, col);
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
                    .bind(StyleKey.CORNER_RADII, () -> modal
                            ? new CornerRadii(0f, 28f, 28f, 0f) : CornerRadii.ZERO)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(
                            Material3Tokens.from(environment()).colors().surfaceContainerLow())));
        }

        /// Paints the shadow outside the panel, below its surface and children.
        @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (!modal) return;
            Material3Elevation.drawElevation(canvas, RoundedRect.of(bounds, presented(StyleKey.CORNER_RADII)),
                    Material3Tokens.from(environment()).colors(), 1, 1f);
        }

        /// Opts into tonal container painting by `SceneProjector`.
        @Override
        public boolean paintsDecoration() { return true; }

        /// Builds the fixed-width padded drawer sheet.
        @Override
        protected Widget build(BuildContext cx) {
            return Box.create().width(width).style(s -> s.paddingInline(12f).paddingBlock(12f)).child(content);
        }

        /// Paints a trailing hairline border in standard permanent mode.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty() || modal) return;
            var colors = Material3Tokens.from(environment()).colors();
            canvas.fillRect(new Rect(bounds.maxX() - 1f, bounds.y(), 1f, bounds.height()),
                    Brush.solid(colors.outlineVariant()));
        }
    }

    /// Single `56dp`-tall full-pill drawer destination row.
    @NotNullByDefault
    private static final class DrawerRow extends Component implements OverlayPainter {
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
        private final M3SpringValue stateAlpha = new M3SpringValue();
        /// Hover flag.
        private boolean hovered;
        /// Press flag.
        private boolean pressed;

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
                    case ENTER -> { hovered = true; markDirty(DirtyDomain.PAINT); }
                    case LEAVE -> { hovered = false; pressed = false; ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                    case DOWN -> {
                        if (e.button() <= 1) {
                            pressed = true;
                            ripple.trigger(this, cx.localX(), cx.localY());
                            cx.stopPropagation();
                        }
                    }
                    case UP -> {
                        if (pressed && e.button() <= 1) {
                            pressed = false;
                            ripple.release();
                            activate.run();
                            cx.stopPropagation();
                        }
                    }
                    case CANCEL -> { pressed = false; ripple.cancel(); }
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

        /// Exposes `TAB` role.
        @Override
        public SemanticRole semanticRole() { return SemanticRole.TAB; }

        /// Reports `SELECTED` flag when active.
        @Override
        public int semanticFlags(@Nullable PartId part) {
            return selected.peek() ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Opts into full-pill indicator painting.
        @Override
        public boolean paintsDecoration() { return true; }

        /// Builds leading icon, label, and optional badge text.
        @Override
        protected Widget build(BuildContext cx) {
            var label = TextWidget.of(item.label()).maxLines(1);
            label.style(s -> s.fontSize(14f).fontWeight(500).bind(StyleKey.FOREGROUND, () -> {
                var colors = Material3Tokens.from(environment()).colors();
                return selected.get() ? colors.onSecondaryContainer() : colors.onSurfaceVariant();
            }));
            FlexItem.grow(1f).applyTo(label);
            var icon = Switch.of(selected, active ->
                    active && item.selectedIcon() != null ? item.selectedIcon() : item.icon());
            var row = Row.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER);
            if (item.badge() != null && !item.badge().isEmpty()) {
                var badge = TextWidget.of(item.badge()).maxLines(1);
                badge.style(s -> s.fontSize(12f).fontWeight(500).bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
                row.children(icon, label, badge);
            } else {
                row.children(icon, label);
            }
            var box = Box.create().height(56f).style(s -> s.paddingInline(16f));
            box.children(row);
            return box;
        }

        /// Paints hover/press state layer, ripple, and focus ring above the full-pill row.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var colors = Material3Tokens.from(environment()).colors();
            boolean active = selected.peek();
            var shape = RoundedRect.of(bounds, CornerRadii.all(bounds.height() / 2f));
            boolean focused = (pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
            float alpha = stateAlpha.animateTo(this, M3StateLayer.alpha(hovered, focused, pressed && !ripple.isVisible(), false),
                    Material3Tokens.from(environment()).motion().fastEffects());
            var tint = active ? colors.onSecondaryContainer() : colors.onSurface();
            if (alpha > 0f) {
                canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(tint, alpha)));
            }
            if (ripple.isVisible()) {
                ripple.paint(canvas, bounds, shape, tint);
            }
            if ((pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                canvas.strokeRoundedRect(RoundedRect.of(bounds.inset(1.5f, 1.5f),
                        CornerRadii.all(Math.max(0f, bounds.height() / 2f - 1.5f))),
                        3f, Brush.solid(colors.secondary()));
            }
        }
    }
}
