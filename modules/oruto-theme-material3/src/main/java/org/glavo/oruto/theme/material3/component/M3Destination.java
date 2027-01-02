package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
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
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.M3Indication;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.widgets.SkinDrawing;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared keyboard, pointer, and accessibility destination for Material 3 navigation bars and rails.
///
/// Supports four layout modes ({@link Mode#BAR_VERTICAL}, {@link Mode#BAR_HORIZONTAL},
/// {@link Mode#RAIL_VERTICAL}, and {@link Mode#RAIL_EXPANDED}) over one {@link M3Indication}
/// state-layer/ripple instance so resizing or expanding preserves focus without remounting.
@NotNullByDefault
final class M3Destination extends Component implements HoverBoundary {
    /// Unified visual and keyboard orientation mode for a navigation destination.
    @NotNullByDefault
    enum Mode {
        /// Stacked bottom navigation bar item (`64x32dp` classic / `56x32dp` expressive pill).
        BAR_VERTICAL,
        /// Expressive horizontal bottom navigation bar item (`40dp` pill, `16dp` padding, `8dp` gap).
        BAR_HORIZONTAL,
        /// Collapsed vertical navigation rail item (`56x32dp` pill, `56dp` row floor).
        RAIL_VERTICAL,
        /// Expanded horizontal navigation rail row (`56dp` height, `16dp` outer inset, `12dp` gap).
        RAIL_EXPANDED;

        /// Returns whether this mode uses vertical rail keyboard traversal.
        boolean isRail() {
            return this == RAIL_VERTICAL || this == RAIL_EXPANDED;
        }

        /// Returns whether icon and label sit side by side inside one pill.
        boolean isHorizontal() {
            return this == BAR_HORIZONTAL || this == RAIL_EXPANDED;
        }
    }

    /// Dynamic layout mode resolver allowing live transitions without losing focus.
    private final Supplier<Mode> modeSupplier;
    /// Optional reactive signal whose updates re-layout this destination when mode changes.
    private final @Nullable ReadableBooleanSignal modeTrigger;
    /// Label policy.
    private final M3NavigationLabelBehavior behavior;
    /// Unified capsule host for icon, optional label, and optional badge.
    private final PillHost pill = new PillHost();
    /// Destination metadata.
    private final M3NavigationItem item;
    /// Reactive selection flag.
    private final ReadableBooleanSignal selected;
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
    /// Last measured active pill capsule bounds in {@link PillHost} local coordinates.
    private Rect capsuleRect = Rect.EMPTY;
    /// Icon widget reference retained for layout placement across modes.
    private @Nullable Widget iconWidget;
    /// Label widget reference retained for layout placement across modes.
    private @Nullable TextWidget labelWidget;
    /// Badge widget reference retained for layout placement across modes.
    private @Nullable Widget badgeWidget;

    /// Constructs a navigation destination with fixed rail or bar vertical mode.
    M3Destination(M3NavigationItem item, boolean rail, M3NavigationLabelBehavior behavior,
                  ReadableBooleanSignal selected, Runnable activate, Consumer<Integer> moveFocus) {
        this(item, () -> rail ? Mode.RAIL_VERTICAL : Mode.BAR_VERTICAL, null, behavior, selected, activate, moveFocus);
    }

    /// Constructs a navigation destination resolving its {@link Mode} dynamically.
    M3Destination(M3NavigationItem item, Supplier<Mode> modeSupplier, M3NavigationLabelBehavior behavior,
                  ReadableBooleanSignal selected, Runnable activate, Consumer<Integer> moveFocus) {
        this(item, modeSupplier, null, behavior, selected, activate, moveFocus);
    }

    /// Constructs a navigation destination resolving its {@link Mode} dynamically with reactive layout observation.
    M3Destination(M3NavigationItem item, Supplier<Mode> modeSupplier,
                  @Nullable ReadableBooleanSignal modeTrigger, M3NavigationLabelBehavior behavior,
                  ReadableBooleanSignal selected, Runnable activate, Consumer<Integer> moveFocus) {
        this.item = item;
        this.modeSupplier = Objects.requireNonNull(modeSupplier, "modeSupplier");
        this.modeTrigger = modeTrigger;
        this.behavior = behavior;
        this.selected = selected;
        this.activate = activate;
        this.moveFocus = moveFocus;
        semanticName(item.label());
        focusable(true);
        onSemanticAction(SemanticAction.CLICK, (part, arg) -> {
            if (SkinDrawing.isEffectivelyDisabled(this)) return false;
            activate.run();
            return true;
        });
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (SkinDrawing.isEffectivelyDisabled(this)) return;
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
            if (SkinDrawing.isEffectivelyDisabled(this)) return;
            var e = cx.event();
            if (e.action() != KeyAction.DOWN) return;
            boolean rail = modeSupplier.get().isRail();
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

    /// Returns the currently resolved {@link Mode}.
    Mode currentMode() {
        return modeSupplier.get();
    }

    /// Returns the last measured capsule bounds in local pill coordinates.
    Rect capsuleBounds() {
        return capsuleRect;
    }

    /// Tracks pointer hover across the destination and its icon/label children.
    @Override
    public void onHoverWithin(boolean inside) {
        if (hovered.peek() != inside) {
            hovered.set(inside);
            pill.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Emits a paired release interaction when an active press completes.
    private void releasePress() {
        var press = activePress;
        activePress = null;
        if (press != null) interactionSource.emit(new PressInteraction.Release(press));
    }

    /// Emits a paired cancel interaction when a press is aborted.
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

    /// Builds {@link PillHost} (strictly sized to the active capsule) plus an optional label sibling.
    @Override
    protected Widget build(BuildContext cx) {
        var pillChildren = new java.util.ArrayList<Widget>(2);
        @Nullable Widget baseIcon = item.icon() == null ? null : item.icon().materialize();
        @Nullable Widget selIcon = item.selectedIcon() == null ? null
                : item.selectedIcon() == item.icon() ? baseIcon : item.selectedIcon().materialize();
        if (baseIcon != null) {
            Widget icon = selIcon == null || selIcon == baseIcon ? baseIcon
                    : SwitchWidget.of(Signal.computed(selected::get),
                            active -> active ? Objects.requireNonNull(selIcon) : baseIcon);
            tint(baseIcon);
            if (selIcon != null && selIcon != baseIcon) tint(selIcon);
            iconWidget = icon;
        } else {
            iconWidget = BoxWidget.create().size(24f, 24f);
        }
        pillChildren.add(iconWidget);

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
            badgeWidget = badge;
            pillChildren.add(badge);
        } else {
            badgeWidget = null;
        }
        pill.children(pillChildren.toArray(Widget[]::new));

        if (behavior != M3NavigationLabelBehavior.NONE) {
            var label = TextWidget.of(item.label()).maxLines(1);
            var weight = Material3MotionScheme.springDriver();
            label.style(s -> s
                    .bind(StyleKey.FONT_SIZE, () -> {
                        var scale = Material3Tokens.from(environment()).typography();
                        var role = modeSupplier.get() == Mode.RAIL_EXPANDED
                                ? scale.labelLarge() : scale.labelMedium();
                        return role.fontSize();
                    })
                    .bind(StyleKey.FONT_WEIGHT, () -> 500f + 200f * weight.bind(this, selected.get() ? 1f : 0f,
                            Material3Tokens.from(environment()).motion().fastEffects()))
                    .bind(StyleKey.OPACITY, () -> {
                        if (modeSupplier.get() == Mode.RAIL_EXPANDED) return 1f;
                        return behavior == M3NavigationLabelBehavior.ALL || selected.get() ? 1f : 0f;
                    })
                    .bind(StyleKey.FOREGROUND, () -> {
                        var tokens = Material3Tokens.from(environment());
                        var colors = tokens.colors();
                        Mode m = modeSupplier.get();
                        if (selected.get()) {
                            if (m == Mode.RAIL_EXPANDED) return colors.onSecondaryContainer();
                            return !m.isRail() && tokens.motion().expressive() ? colors.secondary() : colors.onSurface();
                        }
                        boolean engaged = hovered.get() || pressed.get()
                                || (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
                        return engaged ? colors.onSurface() : colors.onSurfaceVariant();
                    }));
            labelWidget = label;
        } else {
            labelWidget = null;
        }
        return new DestinationFrame(pill, labelWidget);
    }

    /// Last measured horizontal label width passed to {@link PillHost} in horizontal modes.
    private float horizontalLabelWidth;
    /// Last measured horizontal pill width passed between {@link DestinationFrame} and {@link PillHost}.
    private float horizontalPillWidth;

    /// Positions the strictly-sized capsule {@link PillHost} and optional label sibling across all 4 modes.
    @NotNullByDefault
    private final class DestinationFrame extends ContainerWidget {
        /// Strictly capsule-sized pill host.
        private final PillHost capsule;
        /// Optional label text sibling (below pill in vertical modes, beside icon in horizontal modes).
        private final @Nullable TextWidget label;

        /// Stores destination capsule and optional label sibling.
        DestinationFrame(PillHost capsule, @Nullable TextWidget label) {
            this.capsule = capsule;
            this.label = label;
            if (label != null) {
                children(capsule, label);
            } else {
                children(capsule);
            }
        }

        @Override
        protected void onMount() {
            super.onMount();
            if (modeTrigger != null) {
                watchLayout(modeTrigger::get);
                watchPaint(modeTrigger::get);
            }
        }

        /// Applies mode-specific padding, rail height floors, and places capsule + label in one pass.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            Mode mode = modeSupplier.get();
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            if (mode == Mode.BAR_VERTICAL || mode == Mode.RAIL_VERTICAL) {
                boolean rail = mode == Mode.RAIL_VERTICAL;
                boolean expressive = Material3Tokens.from(environment()).motion().expressive();
                float top = rail ? 0f : (expressive ? 6f : 12f);
                float bottom = rail ? 0f : (expressive ? 6f : 16f);
                float minH = rail ? 56f : 0f;
                var pm = cx.layout(capsule,
                        new BoxConstraints(0f, limits.maxWidth(), 0f, Math.max(0f, limits.maxHeight() - top - bottom)),
                        false);
                @Nullable LayoutMetrics lm = label == null ? null
                        : cx.layout(label, new BoxConstraints(0f, limits.maxWidth(), 0f, Float.POSITIVE_INFINITY), false);
                float gap = lm == null ? 0f : 4f;
                float contentH = pm.height() + gap + (lm == null ? 0f : lm.height());
                float contentW = Math.max(pm.width(), lm == null ? 0f : lm.width());
                float w = Math.clamp(contentW, limits.minWidth(), limits.maxWidth());
                float h = Math.clamp(Math.max(minH, contentH + top + bottom), limits.minHeight(), limits.maxHeight());
                float y = rail ? (h - contentH) / 2f : top + Math.max(0f, (h - top - bottom - contentH) / 2f);
                cx.place(capsule, (w - pm.width()) / 2f, y);
                if (label != null && lm != null) {
                    cx.place(label, (w - lm.width()) / 2f, y + pm.height() + gap);
                }
                return LayoutMetrics.of(w, h);
            }

            if (mode == Mode.BAR_HORIZONTAL) {
                boolean expressive = Material3Tokens.from(environment()).motion().expressive();
                float top = expressive ? 6f : 12f;
                float bottom = expressive ? 6f : 12f;
                float pillH = 40f;
                float padX = 16f;
                float gap = 8f;
                float badgeExtra = badgeWidget == null ? 0f
                        : (item.badge() != null && item.badge().isEmpty() ? 12f : 24f);
                @Nullable LayoutMetrics lm = null;
                if (label != null) {
                    float maxLW = Float.isFinite(limits.maxWidth())
                            ? Math.max(0f, limits.maxWidth() - padX * 2f - 24f - gap - badgeExtra)
                            : Float.POSITIVE_INFINITY;
                    lm = cx.layout(label, new BoxConstraints(0f, maxLW, 0f, pillH), false);
                    horizontalLabelWidth = lm.width();
                } else {
                    horizontalLabelWidth = 0f;
                }
                float contentW = 24f + (lm == null ? 0f : gap + lm.width()) + badgeExtra;
                float pillW = Math.min(limits.maxWidth(), Math.max(56f, padX * 2f + contentW));
                horizontalPillWidth = pillW;
                var pm = cx.layout(capsule, BoxConstraints.tightFor(pillW, pillH), false);
                float w = Math.clamp(pm.width(), limits.minWidth(), limits.maxWidth());
                float h = Math.clamp(pillH + top + bottom, limits.minHeight(), limits.maxHeight());
                float px = (w - pm.width()) / 2f;
                float py = top + Math.max(0f, (h - top - bottom - pm.height()) / 2f);
                cx.place(capsule, px, py);
                if (label != null && lm != null) {
                    float start = Math.max(padX, (pm.width() - contentW) / 2f);
                    float lx = rtl
                            ? px + pm.width() - start - 24f - gap - lm.width()
                            : px + start + 24f + gap;
                    cx.place(label, lx, py + (pm.height() - lm.height()) / 2f);
                }
                return LayoutMetrics.of(w, h);
            }

            // RAIL_EXPANDED: 56dp row height, 16dp outer inset, full-width pill capsule.
            float insetX = 16f;
            float rowH = 56f;
            float padX = 16f;
            float gap = 12f;
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : Math.max(limits.minWidth(), 240f);
            float pillW = Math.max(56f, maxW - insetX * 2f);
            horizontalPillWidth = pillW;
            float badgeReserve = badgeWidget == null ? 0f
                    : (item.badge() != null && item.badge().isEmpty() ? 14f : 36f);
            @Nullable LayoutMetrics lm = null;
            if (label != null) {
                float availLabel = Math.max(0f, pillW - padX * 2f - 24f - gap - badgeReserve);
                lm = cx.layout(label, new BoxConstraints(0f, availLabel, 0f, rowH), false);
                horizontalLabelWidth = lm.width();
            } else {
                horizontalLabelWidth = 0f;
            }
            var pm = cx.layout(capsule, BoxConstraints.tightFor(pillW, rowH), false);
            float w = Math.clamp(maxW, limits.minWidth(), limits.maxWidth());
            float h = Math.clamp(rowH, limits.minHeight(), limits.maxHeight());
            float py = (h - pm.height()) / 2f;
            cx.place(capsule, insetX, py);
            if (label != null && lm != null) {
                float lx = rtl
                        ? insetX + pm.width() - padX - 24f - gap - lm.width()
                        : insetX + padX + 24f + gap;
                cx.place(label, lx, py + (pm.height() - lm.height()) / 2f);
            }
            return LayoutMetrics.of(w, h);
        }
    }

    /// Strictly capsule-sized container hosting icon and optional badge across all 4 modes.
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

        /// Measures strictly to the active capsule size so `icon.parent()` matches the exact pill bounds.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            Mode mode = modeSupplier.get();
            return switch (mode) {
                case BAR_VERTICAL, RAIL_VERTICAL -> measureVertical(cx, limits, mode == Mode.RAIL_VERTICAL);
                case BAR_HORIZONTAL -> measureBarHorizontal(cx, limits);
                case RAIL_EXPANDED -> measureRailExpanded(cx, limits);
            };
        }

        /// Measures classic `64x32dp` (`56x32dp` expressive/rail, `56x56dp` circular rail) capsule strictly.
        private LayoutMetrics measureVertical(LayoutContext cx, BoxConstraints limits, boolean rail) {
            boolean expressive = Material3Tokens.from(environment()).motion().expressive();
            boolean circularRail = rail && behavior == M3NavigationLabelBehavior.NONE;
            float pillW = circularRail ? 56f : rail ? 56f : (expressive ? 56f : 64f);
            float pillH = circularRail ? 56f : 32f;
            var size = limits.constrain(new Size(pillW, pillH));
            capsuleRect = new Rect(0f, 0f, size.width(), size.height());
            var icon = Objects.requireNonNull(iconWidget);
            var im = cx.layout(icon, new BoxConstraints(0f, 24f, 0f, 24f), false);
            cx.place(icon, (size.width() - im.width()) / 2f, (size.height() - im.height()) / 2f);
            if (badgeWidget != null) {
                boolean isDot = item.badge() != null && item.badge().isEmpty();
                var bm = cx.layout(badgeWidget, new BoxConstraints(isDot ? 6f : 16f, isDot ? 6f : 34f,
                        isDot ? 6f : 16f, isDot ? 6f : 16f), false);
                boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                float bx = rtl ? size.width() / 2f - 6f - bm.width() : size.width() / 2f + 6f;
                float by = circularRail ? size.height() / 2f - 14f : 2f;
                cx.place(badgeWidget, Math.clamp(bx, 0f, Math.max(0f, size.width() - bm.width())), by);
            }
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Positions icon and optional badge inside the `40dp` horizontal pill capsule.
        private LayoutMetrics measureBarHorizontal(LayoutContext cx, BoxConstraints limits) {
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float pillH = 40f;
            float padX = 16f;
            float gap = 8f;
            float pillW = horizontalPillWidth > 0f ? horizontalPillWidth : limits.maxWidth();
            var size = limits.constrain(new Size(pillW, pillH));
            capsuleRect = new Rect(0f, 0f, size.width(), size.height());
            var icon = Objects.requireNonNull(iconWidget);
            var im = cx.layout(icon, new BoxConstraints(0f, 24f, 0f, 24f), false);
            @Nullable LayoutMetrics bm = null;
            float badgeExtra = 0f;
            if (badgeWidget != null) {
                boolean isDot = item.badge() != null && item.badge().isEmpty();
                bm = cx.layout(badgeWidget, new BoxConstraints(isDot ? 6f : 16f, isDot ? 6f : 34f,
                        isDot ? 6f : 16f, isDot ? 6f : 16f), false);
                badgeExtra = isDot ? 12f : 24f;
            }
            float contentW = 24f + (labelWidget != null ? gap + horizontalLabelWidth : 0f) + badgeExtra;
            float start = Math.max(padX, (size.width() - contentW) / 2f);
            if (rtl) {
                float iconX = size.width() - start - im.width();
                cx.place(icon, iconX, (size.height() - im.height()) / 2f);
                if (badgeWidget != null && bm != null) {
                    cx.place(badgeWidget, start, (size.height() - bm.height()) / 2f);
                }
            } else {
                cx.place(icon, start, (size.height() - im.height()) / 2f);
                if (badgeWidget != null && bm != null) {
                    cx.place(badgeWidget, Math.max(0f, size.width() - start - bm.width()),
                            (size.height() - bm.height()) / 2f);
                }
            }
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Positions leading `24dp` icon and optional trailing badge inside the `56dp` expanded rail pill.
        private LayoutMetrics measureRailExpanded(LayoutContext cx, BoxConstraints limits) {
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float rowH = 56f;
            float padX = 16f;
            float pillW = horizontalPillWidth > 0f ? horizontalPillWidth : limits.maxWidth();
            var size = limits.constrain(new Size(pillW, rowH));
            capsuleRect = new Rect(0f, 0f, size.width(), size.height());
            var icon = Objects.requireNonNull(iconWidget);
            var im = cx.layout(icon, new BoxConstraints(0f, 24f, 0f, 24f), false);
            if (rtl) {
                cx.place(icon, size.width() - padX - im.width(), (size.height() - im.height()) / 2f);
            } else {
                cx.place(icon, padX, (size.height() - im.height()) / 2f);
            }
            if (badgeWidget != null) {
                boolean isDot = item.badge() != null && item.badge().isEmpty();
                var bm = cx.layout(badgeWidget, new BoxConstraints(isDot ? 6f : 16f, isDot ? 6f : 40f,
                        isDot ? 6f : 16f, isDot ? 6f : 16f), false);
                float bx = rtl ? padX : Math.max(0f, size.width() - padX - bm.width());
                cx.place(badgeWidget, bx, (size.height() - bm.height()) / 2f);
            }
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Keeps all active-pill fill, state layer, ripple, and focus ink inside the computed capsule.
        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            Rect pillRect = capsuleRect.isEmpty() ? bounds : capsuleRect;
            if (pillRect.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            boolean active = selected.peek();
            float r = pillRect.height() / 2f;
            float factor = indicator.animateTo(this, active ? 1f : 0f, tokens.motion().fastSpatial());
            var shape = RoundedRect.of(pillRect, CornerRadii.all(r));
            if (factor > 0f) {
                var fill = modeSupplier.get() == Mode.RAIL_EXPANDED
                        ? pillRect
                        : pillRect.inset(pillRect.width() * (1f - Math.min(1f, factor)) / 2f, 0f);
                float alpha = modeSupplier.get() == Mode.RAIL_EXPANDED ? Math.min(1f, factor) : 1f;
                var bg = colors.secondaryContainer();
                if (alpha < 1f) {
                    bg = org.glavo.oruto.theme.ThemeContrast.withAlpha(bg, bg.alpha() * alpha);
                }
                canvas.fillRoundedRect(RoundedRect.of(fill, CornerRadii.all(r)), Brush.solid(bg));
            }
            int mask = M3Destination.this.pseudoStateMask();
            boolean focused = (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            var ink = tokens.motion().expressive() ? colors.onSecondaryContainer() : colors.onSurface();
            if (indication != null) {
                indication.paintLayer(canvas, pillRect, shape, ink, ink,
                        hovered.peek(), focused, pressed.peek(), false, null, tokens);
            }
            M3Typography.innerFocusRing(M3Destination.this, canvas, pillRect, CornerRadii.all(r));
        }
    }
}
