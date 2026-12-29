package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 vertical navigation rail (`80dp` wide, optional header/FAB, `56x32dp` active pill).
@NotNullByDefault
public final class M3NavigationRail extends Component implements OverlayPainter {
    /// Label visibility policies for rail destinations.
    @NotNullByDefault
    public enum LabelBehavior {
        /// Always show labels beneath icons.
        ALL,
        /// Show labels only for the active destination.
        SELECTED,
        /// Hide all rail labels.
        NONE
    }

    /// Ordered destinations.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;
    /// Optional header widget (for example menu icon button and/or `M3Fab`).
    private @Nullable Widget header;
    /// Label visibility policy.
    private LabelBehavior labelBehavior = LabelBehavior.ALL;
    /// Destination tab references for Up/Down arrow navigation.
    private final List<RailTab> tabs = new ArrayList<>();

    /// Constructs a controlled vertical navigation rail.
    public M3NavigationRail(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                            Consumer<String> onSelect) {
        this.items = List.copyOf(Objects.requireNonNull(items));
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        semanticName("Navigation rail");
        style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Material3Tokens.from(environment()).colors().surface())));
    }

    /// Creates a controlled navigation rail.
    public static M3NavigationRail controlled(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                              Consumer<String> onSelect) {
        return new M3NavigationRail(items, selectedId, onSelect);
    }

    /// Sets an optional header widget (such as a menu button or `M3Fab`).
    public M3NavigationRail header(@Nullable Widget widget) { header = widget; return this; }

    /// Sets the label visibility behavior.
    public M3NavigationRail labelBehavior(LabelBehavior value) {
        labelBehavior = Objects.requireNonNull(value);
        return this;
    }

    /// Exposes `TAB_LIST` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TAB_LIST; }

    /// Opts into `surface` rail background painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Builds the `80dp` vertical column of rail header and destinations.
    @Override
    protected Widget build(BuildContext cx) {
        tabs.clear();
        var col = Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        if (header != null) {
            col.children(header);
        }
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            int idx = i;
            var tab = new RailTab(item, labelBehavior,
                    Signal.computed(() -> selectedId.get().equals(item.id())),
                    () -> onSelect.accept(item.id()), delta -> moveFocus(idx, delta));
            tabs.add(tab);
            col.children(tab);
        }
        var box = Box.create().width(80f).style(s -> s.paddingBlock(12f));
        box.children(col);
        return box;
    }

    /// Moves keyboard focus cyclically on Up/Down arrow keys.
    private void moveFocus(int index, int delta) {
        if (tabs.isEmpty()) return;
        int next = Math.floorMod(index + delta, tabs.size());
        focusManager().requestFocus(new FocusTarget(tabs.get(next), null), FocusOrigin.KEYBOARD, true);
    }

    /// Paints the trailing hairline divider above children.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var colors = Material3Tokens.from(environment()).colors();
        canvas.fillRect(new Rect(bounds.maxX() - 1f, bounds.y(), 1f, bounds.height()),
                Brush.solid(colors.outlineVariant()));
    }

    /// Single rail destination with `56x32dp` pill active indicator.
    @NotNullByDefault
    private static final class RailTab extends Component implements OverlayPainter {
        /// Destination data.
        private final M3NavigationItem item;
        /// Label display policy.
        private final LabelBehavior behavior;
        /// Selection signal.
        private final ReadableSignal<Boolean> selected;
        /// Activation handler.
        private final Runnable activate;
        /// Arrow-key focus traversal handler.
        private final Consumer<Integer> moveFocus;
        /// Bounded ripple state.
        private final M3Ripple ripple = new M3Ripple();
        /// Hover flag.
        private boolean hovered;
        /// Press flag.
        private boolean pressed;

        /// Constructs one rail tab.
        RailTab(M3NavigationItem item, LabelBehavior behavior, ReadableSignal<Boolean> selected,
                Runnable activate, Consumer<Integer> moveFocus) {
            this.item = item;
            this.behavior = behavior;
            this.selected = selected;
            this.activate = activate;
            this.moveFocus = moveFocus;
            semanticName(item.label());
            focusable(true);
            onPointer(EventPhase.AT_TARGET, cx -> {
                var e = cx.event();
                switch (e.action()) {
                    case ENTER -> { hovered = true; markDirty(DirtyDomain.PAINT); }
                    case LEAVE -> { hovered = false; pressed = false; ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                    case DOWN -> {
                        if (e.button() <= 1) {
                            pressed = true;
                            ripple.trigger(this, cx.logicalX(), cx.logicalY());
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

        /// Exposes `TAB` semantic role.
        @Override
        public SemanticRole semanticRole() { return SemanticRole.TAB; }

        /// Reports `SELECTED` flag when active.
        @Override
        public int semanticFlags(@Nullable PartId part) {
            return selected.peek() ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Builds icon slot and optional label.
        @Override
        protected Widget build(BuildContext cx) {
            var iconSlot = Box.create().size(56f, 32f).style(s -> s.rounded(16f).paddingInline(16f).paddingBlock(4f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(selected.get()
                            ? Material3Tokens.from(environment()).colors().secondaryContainer()
                            : Color.TRANSPARENT)));
            iconSlot.children(item.icon());
            var col = Column.create().gap(4f)
                    .mainAxisAlignment(MainAxisAlignment.CENTER)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(iconSlot);
            if (behavior != LabelBehavior.NONE) {
                var label = TextWidget.of(item.label()).maxLines(1);
                label.style(s -> s.fontSize(12f).fontWeight(500)
                        .bind(StyleKey.OPACITY, () -> behavior == LabelBehavior.ALL || selected.get() ? 1f : 0f)
                        .bind(StyleKey.FOREGROUND, () -> {
                            var colors = Material3Tokens.from(environment()).colors();
                            return selected.get() ? colors.onSurface() : colors.onSurfaceVariant();
                        }));
                col.children(label);
            }
            var wrap = Box.create().size(72f, 56f);
            wrap.children(col);
            return wrap;
        }

        /// Paints state layer, ripple, and focus ring over the `56x32dp` active pill indicator.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var colors = Material3Tokens.from(environment()).colors();
            boolean active = selected.peek();
            var pill = new Rect(bounds.centerX() - 28f, bounds.y(), 56f, 32f);
            var shape = RoundedRect.of(pill, CornerRadii.all(16f));
            boolean focused = (pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
            float alpha = M3StateLayer.alpha(hovered, focused, pressed && !ripple.isVisible(), false);
            var tint = active ? colors.onSecondaryContainer() : colors.onSurface();
            if (alpha > 0f) {
                canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(tint, alpha)));
            }
            if (ripple.isVisible()) {
                ripple.paint(canvas, bounds, shape, tint);
            }
            if ((pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                canvas.strokeRoundedRect(RoundedRect.of(pill.outset(2f, 2f), CornerRadii.all(18f)),
                        3f, Brush.solid(colors.secondary()));
            }
        }
    }
}
