package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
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
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.M3Indication;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared keyboard and pointer destination for Material navigation bars and rails.
@NotNullByDefault
final class M3Destination extends Component implements HoverBoundary {
    /// Rail destinations use a narrower pill and vertical traversal.
    private final boolean rail;
    /// Label policy.
    private final M3NavigationLabelBehavior behavior;
    /// Fixed, independently centered icon and badge stack.
    private final PillHost pill = new PillHost();
    /// Destination metadata.
    private final M3NavigationItem item;
    /// Reactive selection flag.
    private final org.glavo.oruto.base.reactive.ReadableBooleanSignal selected;
    /// Selection handler.
    private final Runnable activate;
    /// Arrow-key focus shift handler.
    private final Consumer<Integer> moveFocus;
    /// Interaction source driving the pill's {@link M3Indication} state layer and ripple.
    private final MutableInteractionSource interactionSource = MutableInteractionSource.create();
    /// Latest active press interaction paired with release/cancel.
    private @Nullable PressInteraction.Press activePress;
    /// Reactive hover flag updated via [HoverBoundary].
    private final BooleanSignal hovered = Signal.ofBoolean(false);
    /// Reactive press flag driving icon/label tints and pill state layer.
    private final BooleanSignal pressed = Signal.ofBoolean(false);

    /// Constructs one bottom navigation tab.
    M3Destination(M3NavigationItem item, boolean rail, M3NavigationLabelBehavior behavior,
                  org.glavo.oruto.base.reactive.ReadableBooleanSignal selected,
           Runnable activate, Consumer<Integer> moveFocus) {
        this.item = item;
        this.rail = rail;
        this.behavior = behavior;
        this.selected = selected;
        this.activate = activate;
        this.moveFocus = moveFocus;
        semanticName(item.label());
        focusable(true);
        onSemanticAction(org.glavo.oruto.core.semantics.SemanticAction.CLICK, (part, arg) -> {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return false;
            activate.run();
            return true;
        });
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return;
            var e = cx.event();
            switch (e.action()) {
                case ENTER -> { hovered.set(true); pill.markDirty(DirtyDomain.PAINT); }
                case LEAVE -> {
                    hovered.set(false);
                    pressed.set(false);
                    cancelPress();
                    pill.markDirty(DirtyDomain.PAINT);
                }
                case DOWN -> {
                    if (e.button() <= 1) {
                        pressed.set(true);
                        var tab = Objects.requireNonNull(layoutGeometry()).snappedLogicalBounds();
                        var slot = Objects.requireNonNull(pill.layoutGeometry()).snappedLogicalBounds();
                        activePress = new PressInteraction.Press(
                                cx.localX() + tab.x() - slot.x(), cx.localY() + tab.y() - slot.y());
                        interactionSource.emit(activePress);
                        pill.markDirty(DirtyDomain.PAINT);
                        cx.stopPropagation();
                    }
                }
                case UP -> {
                    if (pressed.peek() && e.button() <= 1) {
                        pressed.set(false);
                        releasePress();
                        pill.markDirty(DirtyDomain.PAINT);
                        activate.run();
                        cx.stopPropagation();
                    }
                }
                case CANCEL -> {
                    pressed.set(false);
                    cancelPress();
                    pill.markDirty(DirtyDomain.PAINT);
                }
                default -> {}
            }
        });
        onKey(EventPhase.AT_TARGET, cx -> {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return;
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

    /// Tracks pointer hover across the destination and its icon/label children.
    @Override
    public void onHoverWithin(boolean inside) {
        if (hovered.peek() != inside) {
            hovered.set(inside);
            pill.markDirty(DirtyDomain.PAINT);
        }
    }

    private void releasePress() {
        var press = activePress;
        activePress = null;
        if (press != null) interactionSource.emit(new PressInteraction.Release(press));
    }

    private void cancelPress() {
        var press = activePress;
        activePress = null;
        if (press != null) interactionSource.emit(new PressInteraction.Cancel(press));
    }

    /// Exposes `TAB` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TAB; }

    /// Reports `SELECTED` flag when active.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        return selected.peek() ? SemanticFlag.SELECTED.mask() : 0;
    }

    /// Applies the selected or hovered/focused/pressed tint directly to the icon.
    private void tint(Widget icon) {
        icon.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
            var colors = Material3Tokens.from(environment()).colors();
            if (selected.get()) return colors.onSecondaryContainer();
            boolean engaged = hovered.get() || pressed.get()
                    || (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            return engaged ? colors.onSurface() : colors.onSurfaceVariant();
        }));
    }

    /// Builds icon slot and label caption.
    @Override
    protected Widget build(BuildContext cx) {
        var pillChildren = new java.util.ArrayList<Widget>();
        @Nullable Widget baseIcon = item.icon() == null ? null : item.icon().materialize();
        @Nullable Widget selIcon = item.selectedIcon() == null ? null
                : item.selectedIcon() == item.icon() ? baseIcon : item.selectedIcon().materialize();
        if (baseIcon != null) {
            Widget icon = selIcon == null || selIcon == baseIcon ? baseIcon
                    : SwitchWidget.of(Signal.computed(selected::get), active -> active ? Objects.requireNonNull(selIcon) : baseIcon);
            tint(baseIcon);
            if (selIcon != null && selIcon != baseIcon) tint(selIcon);
            pillChildren.add(icon);
        } else {
            pillChildren.add(BoxWidget.create().size(24f, 24f));
        }
        if (item.badge() != null) {
            var badge = BoxWidget.create();
            if (item.badge().isEmpty()) {
                badge.size(6f, 6f);
            } else {
                var text = TextWidget.of(item.badge()).maxLines(1);
                M3Typography.apply(text, Material3TypeScale::labelSmall);
                text.style(s -> s.bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(environment()).colors().onError()));
                badge.height(16f).child(text).style(s -> s.paddingInline(4f));
            }
            badge.style(s -> s.rounded(999f).bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(Material3Tokens.from(environment()).colors().error())));
            pillChildren.add(badge);
        }
        pill.children(pillChildren.toArray(Widget[]::new));

        var col = ColumnWidget.create().gap(4f).mainAxisAlignment(MainAxisAlignment.CENTER)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        if (behavior != M3NavigationLabelBehavior.NONE) {
            var label = TextWidget.of(item.label()).maxLines(1);
            var weight = Material3MotionScheme.springDriver();
            M3Typography.apply(label, Material3TypeScale::labelMedium);
            label.style(s -> s
                    .bind(StyleKey.FONT_WEIGHT, () -> 500f + 200f * weight.bind(this, selected.get() ? 1f : 0f,
                            Material3Tokens.from(environment()).motion().fastEffects()))
                    .bind(StyleKey.OPACITY, () -> behavior == M3NavigationLabelBehavior.ALL || selected.get() ? 1f : 0f)
                    .bind(StyleKey.FOREGROUND, () -> {
                        var tokens = Material3Tokens.from(environment());
                        var colors = tokens.colors();
                        if (selected.get()) {
                            return !rail && tokens.motion().expressive() ? colors.secondary() : colors.onSurface();
                        }
                        boolean engaged = hovered.get() || pressed.get()
                                || (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
                        return engaged ? colors.onSurface() : colors.onSurfaceVariant();
                    }));
            col.children(pill, label);
        } else {
            col.children(pill);
        }
        return new DestinationFrame(col);
    }

    /// Enforces `56dp` minimum height on rail destinations and MD3 top/bottom padding on bottom bar items.
    @NotNullByDefault
    private final class DestinationFrame extends ContainerWidget {
        /// Wrapped pill+label column.
        private final Widget content;

        /// Stores destination column content.
        DestinationFrame(Widget content) {
            this.content = content;
            children(content);
        }

        /// Applies standard (`12/16`) vs expressive (`6/6`) bottom bar padding and `56dp` rail floor.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float top = 0f;
            float bottom = 0f;
            float minH = rail ? 56f : 0f;
            if (!rail) {
                boolean expressive = Material3Tokens.from(environment()).motion().expressive();
                top = expressive ? 6f : 12f;
                bottom = expressive ? 6f : 16f;
            }
            var m = cx.layout(content, limits.deflate(0f, top + bottom), false);
            float w = Math.clamp(m.width(), limits.minWidth(), limits.maxWidth());
            float h = Math.clamp(Math.max(minH, m.height() + top + bottom), limits.minHeight(), limits.maxHeight());
            float y = rail ? (h - m.height()) / 2f : top + Math.max(0f, (h - top - bottom - m.height()) / 2f);
            cx.place(content, (w - m.width()) / 2f, y);
            return LayoutMetrics.of(w, h);
        }
    }

    /// The badge never contributes to the icon slot's preferred width.
    @NotNullByDefault
    private final class PillHost extends ContainerWidget implements UnderlayPainter {
        /// Center-out selection transition.
        private final SpringDriver indicator = Material3MotionScheme.springDriver();
        /// Attached Material 3 indication instance driving state layer and ripple.
        private @Nullable M3Indication.Instance indication;

        /// Observes selection and attaches {@link M3Indication} to the pill host.
        @Override protected void onMount() {
            super.onMount();
            indication = M3Indication.INSTANCE.attach(this, interactionSource);
            watchPaint(selected::get);
            M3Destination.this.watchSemantics(mountScope(), selected::get);
        }

        @Override protected void onUnmount() {
            if (indication != null) {
                indication.detach();
                indication = null;
            }
            super.onUnmount();
        }

        /// Centers the icon first, then offsets the badge from the same center (RTL mirrored).
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean expressive = Material3Tokens.from(environment()).motion().expressive();
            boolean circularRail = rail && behavior == M3NavigationLabelBehavior.NONE;
            float pillW = circularRail ? 56f : rail ? 56f : (expressive ? 56f : 64f);
            float pillH = circularRail ? 56f : 32f;
            var size = limits.constrain(new Size(pillW, pillH));
            var icon = children().getFirst();
            var m = cx.layout(icon, new BoxConstraints(0, 24, 0, 24), false);
            cx.place(icon, (size.width() - m.width()) / 2f, (size.height() - m.height()) / 2f);
            if (children().size() > 1) {
                var badge = children().getLast();
                boolean isDot = item.badge() != null && item.badge().isEmpty();
                var bm = cx.layout(badge, new BoxConstraints(isDot ? 6f : 16f, isDot ? 6f : 34f,
                        isDot ? 6f : 16f, isDot ? 6f : 16f), false);
                boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                float bx = rtl ? size.width() / 2f - 6f - bm.width() : size.width() / 2f + 6f;
                float by = circularRail ? size.height() / 2f - 14f : 2f;
                cx.place(badge, Math.clamp(bx, 0f, Math.max(0f, size.width() - bm.width())), by);
            }
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Keeps all ink inside the same local capsule.
        @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            boolean active = selected.peek();
            float r = bounds.height() / 2f;
            float factor = indicator.animateTo(this, active ? 1f : 0f, tokens.motion().fastSpatial());
            var shape = RoundedRect.of(bounds, CornerRadii.all(r));
            if (factor > 0f) {
                var fill = bounds.inset(bounds.width() * (1f - Math.min(1f, factor)) / 2f, 0f);
                canvas.fillRoundedRect(RoundedRect.of(fill, CornerRadii.all(r)), Brush.solid(colors.secondaryContainer()));
            }
            int mask = M3Destination.this.pseudoStateMask();
            boolean focused = (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            var ink = tokens.motion().expressive() ? colors.onSecondaryContainer() : colors.onSurface();
            if (indication != null) {
                indication.paintLayer(canvas, bounds, shape, ink, ink,
                        hovered.peek(), focused, pressed.peek(), false, null, tokens);
            }
            M3Typography.innerFocusRing(M3Destination.this, canvas, bounds, CornerRadii.all(r));
        }
    }
}
