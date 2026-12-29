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
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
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
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 bottom navigation bar (`80dp` + bottom safe inset, `64x32dp` active pill indicator).
@NotNullByDefault
public final class M3NavigationBar extends Component {
    /// Ordered navigation destinations.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback invoked with the chosen destination ID.
    private final Consumer<String> onSelect;
    /// Destination button widgets retained for arrow-key focus traversal.
    private final List<NavTab> tabs = new ArrayList<>();

    /// Constructs a controlled bottom navigation bar.
    public M3NavigationBar(List<M3NavigationItem> items, ReadableSignal<String> selectedId, Consumer<String> onSelect) {
        this.items = List.copyOf(Objects.requireNonNull(items));
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        semanticName("Navigation");
        style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Material3Tokens.from(environment()).colors().surfaceContainer())));
    }

    /// Creates a controlled bottom navigation bar.
    public static M3NavigationBar controlled(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                             Consumer<String> onSelect) {
        return new M3NavigationBar(items, selectedId, onSelect);
    }

    /// Exposes `TAB_LIST` semantic role for the navigation destination strip.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TAB_LIST; }

    /// Opts into `surfaceContainer` bar painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Builds evenly spaced destination tabs respecting bottom safe-area insets.
    @Override
    protected Widget build(BuildContext cx) {
        tabs.clear();
        var row = Row.create().crossAxisAlignment(CrossAxisAlignment.STRETCH);
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            int idx = i;
            var tab = new NavTab(item, Signal.computed(() -> selectedId.get().equals(item.id())),
                    () -> onSelect.accept(item.id()), delta -> moveFocus(idx, delta));
            FlexItem.grow(1f).applyTo(tab);
            tabs.add(tab);
            row.children(tab);
        }
        var container = Box.create();
        container.height(80f).style(s -> s.paddingInline(8f));
        container.children(row);
        return new SafeBottomBar(container);
    }

    /// Moves keyboard focus cyclically across navigation bar items on Left/Right arrows.
    private void moveFocus(int index, int delta) {
        if (tabs.isEmpty()) return;
        int next = Math.floorMod(index + delta, tabs.size());
        focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(tabs.get(next), null),
                FocusOrigin.KEYBOARD, true);
    }

    /// Adds bottom `Environment.SAFE_INSETS` padding beneath the `80dp` bar strip.
    @NotNullByDefault
    private static final class SafeBottomBar extends ContainerWidget {
        /// Wraps the `80dp` navigation strip.
        SafeBottomBar(Widget bar) { children(bar); }

        /// Expands height by bottom safe-area inset in one layout pass.
        @Override
        public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints limits) {
            float bottomInset = Math.max(0f, environment().get(Environment.SAFE_INSETS).height());
            var child = children().getFirst();
            var m = cx.layout(child, limits.deflate(0f, bottomInset), false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new org.glavo.oruto.base.geometry.Size(m.width(), m.height() + bottomInset));
            return org.glavo.oruto.core.layout.LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Single bottom-navigation destination with `64x32dp` pill indicator and optional badge.
    @NotNullByDefault
    private static final class NavTab extends Component implements OverlayPainter {
        /// Destination metadata.
        private final M3NavigationItem item;
        /// Reactive selection flag.
        private final ReadableSignal<Boolean> selected;
        /// Selection handler.
        private final Runnable activate;
        /// Arrow-key focus shift handler.
        private final Consumer<Integer> moveFocus;
        /// Bounded ripple on the pill indicator.
        private final M3Ripple ripple = new M3Ripple();
        /// Whether hovered.
        private boolean hovered;
        /// Whether pressed.
        private boolean pressed;

        /// Constructs one bottom navigation tab.
        NavTab(M3NavigationItem item, ReadableSignal<Boolean> selected,
               Runnable activate, Consumer<Integer> moveFocus) {
            this.item = item;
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
                    case LEFT -> { cx.preventDefault(); moveFocus.accept(-1); }
                    case RIGHT -> { cx.preventDefault(); moveFocus.accept(1); }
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

        /// Builds icon slot and label caption.
        @Override
        protected Widget build(BuildContext cx) {
            var iconSlot = Box.create().size(64f, 32f);
            iconSlot.children(item.icon());
            iconSlot.style(s -> s.rounded(16f).paddingInline(20f).paddingBlock(4f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(selected.get()
                            ? Material3Tokens.from(environment()).colors().secondaryContainer()
                            : Color.TRANSPARENT)));

            var label = TextWidget.of(item.label()).maxLines(1);
            label.style(s -> s.fontSize(12f).fontWeight(500).bind(StyleKey.FOREGROUND, () -> {
                var colors = Material3Tokens.from(environment()).colors();
                return selected.get() ? colors.onSurface() : colors.onSurfaceVariant();
            }));

            var col = Column.create().gap(4f)
                    .mainAxisAlignment(MainAxisAlignment.CENTER)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(iconSlot, label);
            if (item.badge() != null && !item.badge().isEmpty()) {
                var badgeText = TextWidget.of(item.badge()).maxLines(1);
                badgeText.style(s -> s.fontSize(10f).fontWeight(600).bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(environment()).colors().onError()));
                var badge = Box.create().style(s -> s.rounded(999f).paddingInline(5f).paddingBlock(1f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Material3Tokens.from(environment()).colors().error())));
                badge.children(badgeText);
                var topRow = Row.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(iconSlot, badge);
                col = Column.create().gap(4f)
                        .mainAxisAlignment(MainAxisAlignment.CENTER)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(topRow, label);
            }
            return col;
        }

        /// Paints hover/press state layer, ripple, and focus ring over the `64x32dp` pill indicator.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var colors = Material3Tokens.from(environment()).colors();
            boolean active = selected.peek();
            var pill = new Rect(bounds.centerX() - 32f, bounds.centerY() - 24f, 64f, 32f);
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
