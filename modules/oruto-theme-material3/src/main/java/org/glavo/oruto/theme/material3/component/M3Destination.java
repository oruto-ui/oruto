package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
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
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared keyboard and pointer destination for Material navigation bars and rails.
@NotNullByDefault
final class M3Destination extends Component {
    /// Rail destinations use a narrower pill and vertical traversal.
    private final boolean rail;
    /// Label policy.
    private final M3NavigationRail.LabelBehavior behavior;
    /// Fixed, independently centered icon and badge stack.
    private final PillHost pill = new PillHost();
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
    M3Destination(M3NavigationItem item, boolean rail, M3NavigationRail.LabelBehavior behavior, ReadableSignal<Boolean> selected,
           Runnable activate, Consumer<Integer> moveFocus) {
        this.item = item;
        this.rail = rail;
        this.behavior = behavior;
        this.selected = selected;
        this.activate = activate;
        this.moveFocus = moveFocus;
        semanticName(item.label());
        focusable(true);
        onPointer(EventPhase.AT_TARGET, cx -> {
            var e = cx.event();
            switch (e.action()) {
                case ENTER -> { hovered = true; pill.markDirty(DirtyDomain.PAINT); }
                case LEAVE -> { hovered = false; pressed = false; ripple.cancel(); pill.markDirty(DirtyDomain.PAINT); }
                case DOWN -> {
                    if (e.button() <= 1) {
                        pressed = true;
                        var tab = Objects.requireNonNull(layoutGeometry()).snappedLogicalBounds();
                        var slot = Objects.requireNonNull(pill.layoutGeometry()).snappedLogicalBounds();
                        ripple.trigger(pill, cx.localX() + tab.x() - slot.x(), cx.localY() + tab.y() - slot.y());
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
                case LEFT, UP -> {
                    if (rail == (e.physicalKey() == PhysicalKey.UP)) { cx.preventDefault(); moveFocus.accept(-1); }
                }
                case RIGHT, DOWN -> {
                    if (rail == (e.physicalKey() == PhysicalKey.DOWN)) { cx.preventDefault(); moveFocus.accept(1); }
                }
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

    /// Applies the selected tint directly to the icon, including alternate glyphs.
    private void tint(Widget icon) {
        icon.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
            var colors = Material3Tokens.from(environment()).colors();
            return selected.get() ? colors.onSecondaryContainer() : colors.onSurfaceVariant();
        }));
    }

    /// Builds icon slot and label caption.
    @Override
    protected Widget build(BuildContext cx) {
        var icon = item.selectedIcon() == null || item.selectedIcon() == item.icon() ? item.icon()
                : Switch.of(selected, active -> active ? Objects.requireNonNull(item.selectedIcon()) : item.icon());
        tint(item.icon());
        if (item.selectedIcon() != null && item.selectedIcon() != item.icon()) tint(item.selectedIcon());
        if (item.badge() == null) {
            pill.children(icon);
        } else {
            var badge = Box.create();
            if (item.badge().isEmpty()) {
                badge.size(6f, 6f);
            } else {
                var text = TextWidget.of(item.badge()).maxLines(1);
                text.style(s -> s.fontSize(10f).fontWeight(600).bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(environment()).colors().onError()));
                badge.height(16f).child(text).style(s -> s.paddingInline(4f).paddingBlock(1f));
            }
            badge.style(s -> s.rounded(999f).bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(Material3Tokens.from(environment()).colors().error())));
            pill.children(icon, badge);
        }
        var col = Column.create().gap(4f).mainAxisAlignment(MainAxisAlignment.CENTER)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        if (behavior != M3NavigationRail.LabelBehavior.NONE) {
            var label = TextWidget.of(item.label()).maxLines(1);
            var weight = new M3SpringValue();
            label.style(s -> s.fontSize(Material3Tokens.from(environment()).typography().labelMedium().fontSize())
                    .bind(StyleKey.FONT_WEIGHT, () -> weight.bind(this, selected.get() ? 600f : 500f,
                            Material3Tokens.from(environment()).motion().fastEffects()))
                    .bind(StyleKey.OPACITY, () -> behavior == M3NavigationRail.LabelBehavior.ALL || selected.get() ? 1f : 0f)
                    .bind(StyleKey.FOREGROUND, () -> {
                        var colors = Material3Tokens.from(environment()).colors();
                        return selected.get() ? colors.onSurface() : colors.onSurfaceVariant();
                    }));
            col.children(pill, label);
        } else {
            col.children(pill);
        }
        return col;
    }

    /// The badge never contributes to the icon slot's preferred width.
    @NotNullByDefault
    private final class PillHost extends ContainerWidget implements UnderlayPainter {
        /// Center-out selection transition.
        private final M3SpringValue indicator = new M3SpringValue();
        /// Hover and keyboard state opacity.
        private final M3SpringValue layer = new M3SpringValue();

        /// Observes selection even when no icon or text changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(selected::get);
        }

        /// Centers the icon first, then offsets the badge from the same center.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(rail ? 56f : 64f, 32f));
            var icon = children().getFirst();
            var m = cx.layout(icon, new BoxConstraints(0, 24, 0, 24), false);
            cx.place(icon, (size.width() - m.width()) / 2f, (size.height() - m.height()) / 2f);
            if (children().size() > 1) {
                var badge = children().getLast();
                cx.layout(badge, new BoxConstraints(0, 48, 0, 16), false);
                cx.place(badge, size.width() / 2f + 6f, 2f);
            }
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Keeps all ink inside the same local capsule.
        @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            boolean active = selected.peek();
            float factor = indicator.animateTo(this, active ? 1f : 0f, tokens.motion().fastSpatial());
            var shape = RoundedRect.of(bounds, CornerRadii.all(16f));
            if (factor > 0f) {
                var fill = bounds.inset(bounds.width() * (1f - Math.min(1f, factor)) / 2f, 0f);
                canvas.fillRoundedRect(RoundedRect.of(fill, CornerRadii.all(16f)), Brush.solid(colors.secondaryContainer()));
            }
            int mask = M3Destination.this.pseudoStateMask();
            boolean focused = (mask & PseudoState.FOCUSED.mask()) != 0;
            float alpha = layer.animateTo(this, M3StateLayer.alpha(hovered, focused, pressed && !ripple.isVisible(), false),
                    tokens.motion().fastEffects());
            var ink = active ? colors.onSecondaryContainer() : colors.onSurfaceVariant();
            if (alpha > 0f) canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
            ripple.paint(canvas, bounds, shape, ink);
            if ((mask & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                canvas.strokeRoundedRect(RoundedRect.of(bounds.inset(1.5f, 1.5f), CornerRadii.all(15f)),
                        3f, Brush.solid(colors.secondary()));
            }
        }
    }
}
