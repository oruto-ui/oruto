package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 Extended FAB supporting optional icon and smooth collapse to a `56dp` icon-only FAB.
@NotNullByDefault
public final class M3ExtendedFabWidget extends Component implements OverlayPainter, UnderlayPainter, HoverBoundary {
    /// Fractional hover elevation in logical dp.
    private final SpringDriver lift = Material3MotionScheme.springDriver();
    /// Shared width and opacity progress.
    private final SpringDriver extension = Material3MotionScheme.springDriver(DirtyDomain.LAYOUT);

    /// Reads a clamped sample for label opacity and layout subscription.
    private float expansion() {
        return Math.clamp(extension.bind(this, expanded.get() ? 1f : 0f,
                Material3Tokens.from(environment()).motion().defaultSpatial()), 0f, 1f);
    }

    /// Resolves label opacity (`1f` when no icon is present so the label never hides).
    private float labelOpacity() {
        return icon == null ? 1f : expansion();
    }

    /// Optional leading icon widget.
    private final @Nullable Widget icon;
    /// Pill caption label shown while expanded.
    private final TextWidget labelWidget;
    /// Controlled expansion state.
    private final ReadableBooleanSignal expanded;
    /// Color tone role.
    private M3FabColorTone tone = M3FabColorTone.PRIMARY_CONTAINER;
    /// Shadow elevation behavior.
    private M3FabElevationMode elevationMode = M3FabElevationMode.STANDARD;
    /// Activation callback.
    private final Runnable onClick;
    /// Bounded ripple state.
    private final M3Ripple ripple = new M3Ripple();
    /// Fade of the hover and focus state layer.
    private final SpringDriver stateAlpha = Material3MotionScheme.springDriver();
    /// Whether hovered.
    private final BooleanSignal hovered = Signal.ofBoolean(false);
    /// Whether pressed.
    private final BooleanSignal pressed = Signal.ofBoolean(false);

    /// Constructs an extended FAB bound to [expanded] with an optional leading [icon].
    public M3ExtendedFabWidget(@Nullable Widget icon, String label, ReadableBooleanSignal expanded, Runnable onClick) {
        this.icon = icon;
        this.expanded = Objects.requireNonNull(expanded);
        this.onClick = Objects.requireNonNull(onClick);
        if (this.icon != null) {
            this.icon.style(s -> s.bind(StyleKey.FOREGROUND, this::contentColor));
        }
        this.labelWidget = TextWidget.of(Objects.requireNonNull(label)).maxLines(1);
        M3Typography.apply(this.labelWidget, Material3TypeScale::labelLarge);
        this.labelWidget.style(s -> s
                .bind(StyleKey.FOREGROUND, this::contentColor)
                .bind(StyleKey.OPACITY, this::labelOpacity));
        style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(resolveRadius()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(containerColor())));
        semanticName(label);
        focusable(true);
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (M3Typography.isEffectivelyDisabled(this)) return;
            var event = cx.event();
            switch (event.action()) {
                case ENTER -> { hovered.set(true); markDirty(DirtyDomain.PAINT); }
                case LEAVE -> {
                    hovered.set(false);
                    pressed.set(false);
                    ripple.cancel();
                    markDirty(DirtyDomain.PAINT);
                }
                case DOWN -> {
                    if (event.button() <= 1) {
                        pressed.set(true);
                        ripple.trigger(this, cx.localX(), cx.localY());
                        markDirty(DirtyDomain.PAINT);
                        cx.stopPropagation();
                    }
                }
                case UP -> {
                    if (pressed.peek() && event.button() <= 1) {
                        pressed.set(false);
                        ripple.release();
                        markDirty(DirtyDomain.PAINT);
                        this.onClick.run();
                        cx.stopPropagation();
                    }
                }
                case CANCEL -> { pressed.set(false); ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                default -> {}
            }
        });
        onKey(EventPhase.AT_TARGET, cx -> {
            if (M3Typography.isEffectivelyDisabled(this)) return;
            var event = cx.event();
            if (event.action() == KeyAction.DOWN
                    && (event.physicalKey() == PhysicalKey.ENTER || event.physicalKey() == PhysicalKey.SPACE)) {
                cx.preventDefault();
                this.onClick.run();
            }
        });
    }

    /// Creates an always-expanded extended FAB with a leading icon.
    public static M3ExtendedFabWidget of(Widget icon, String label, Runnable onClick) {
        return new M3ExtendedFabWidget(icon, label, Signal.ofBoolean(true), onClick);
    }

    /// Creates an always-expanded text-only extended FAB.
    public static M3ExtendedFabWidget of(String label, Runnable onClick) {
        return new M3ExtendedFabWidget(null, label, Signal.ofBoolean(true), onClick);
    }

    /// Selects the color tone role.
    public M3ExtendedFabWidget tone(M3FabColorTone value) {
        checkMutation();
        tone = Objects.requireNonNull(value);
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Selects the elevation behavior.
    public M3ExtendedFabWidget elevationMode(M3FabElevationMode mode) {
        checkMutation();
        elevationMode = Objects.requireNonNull(mode);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Active elevation mode.
    public M3FabElevationMode elevationMode() { return elevationMode; }

    /// Tracks pointer hover across the extended FAB and its children for MD3 elevation and state layers.
    @Override
    public void onHoverWithin(boolean inside) {
        boolean next = inside && !M3Typography.isEffectivelyDisabled(this);
        if (hovered.peek() != next) {
            hovered.set(next);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Exposes `BUTTON` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.BUTTON; }

    /// Draws shadow, container fill, state layer, and ripple behind children.
    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        boolean disabled = M3Typography.isEffectivelyDisabled(this);
        var radii = M3FabWidget.clampRadii(bounds, presented(StyleKey.CORNER_RADII));
        var shape = RoundedRect.of(bounds, radii);
        M3FabWidget.paintElevation(this, lift, elevationMode, hovered.peek() && !disabled, pressed.peek(),
                canvas, shape, tokens);
        canvas.fillRoundedRect(shape, presented(StyleKey.BACKGROUND));
        if (!disabled) {
            boolean focused = (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            M3FabWidget.paintStateAndRipple(this, canvas, bounds, shape, contentColor(),
                    hovered.peek(), focused, pressed.peek(), stateAlpha, ripple, tokens);
        }
    }

    /// Resolves the resting MD3 large corner radius.
    private float resolveRadius() {
        return Material3Tokens.from(environment()).shapes().large();
    }

    /// Computes container fill matching the active tone role.
    private Color containerColor() {
        return M3FabWidget.containerColor(tone, Material3Tokens.from(environment()).colors());
    }

    /// Computes foreground ink matching the active tone role.
    private Color contentColor() {
        return M3FabWidget.contentColor(tone, Material3Tokens.from(environment()).colors());
    }

    /// Builds the collapsible icon-and-label layout container.
    @Override
    protected Widget build(BuildContext cx) {
        var layout = new FabLayout();
        if (icon != null) {
            layout.children(icon, labelWidget);
        } else {
            layout.children(labelWidget);
        }
        return BoxWidget.create().clipContent(true).child(layout);
    }

    /// Paints the MD3 outer keyboard focus ring above children.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty() || M3Typography.isEffectivelyDisabled(this)) return;
        var radii = M3FabWidget.clampRadii(bounds, presented(StyleKey.CORNER_RADII));
        M3Typography.outerFocusRing(this, canvas, bounds.outset(5f, 5f), bounds, radii);
    }

    /// Measures icon-only (`56x56dp`) when collapsed or pill width (`>= 80dp`) when expanded.
    @NotNullByDefault
    private final class FabLayout extends ContainerWidget {
        /// Subscribes layout invalidation to the expansion signal while mounted when an icon is present.
        @Override
        protected void onMount() {
            super.onMount();
            if (icon != null) {
                watchLayout(M3ExtendedFabWidget.this::expansion);
            }
        }

        /// Lays out optional icon and label in one RTL-aware pass using exact MD3 spacing tokens.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var labelMetrics = cx.layout(labelWidget,
                    new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, 24f), false);
            float h = 56f;
            if (icon == null) {
                float w = Math.max(80f, labelMetrics.width() + 40f);
                var size = limits.constrain(new Size(w, h));
                cx.place(labelWidget, (size.width() - labelMetrics.width()) / 2f,
                        (size.height() - labelMetrics.height()) / 2f);
                return LayoutMetrics.of(size.width(), size.height());
            }
            float progress = Math.max(0f, extension.value());
            var iconMetrics = cx.layout(icon, new BoxConstraints(0f, 24f, 0f, 24f), false);
            boolean expressive = Material3Tokens.from(environment()).motion().expressive();
            float leading = 16f;
            float gap = expressive ? 8f : 12f;
            float trailing = expressive ? 16f : 20f;
            float expandedW = Math.max(80f, leading + iconMetrics.width() + gap + labelMetrics.width() + trailing);
            float w = 56f + progress * (expandedW - 56f);
            var size = limits.constrain(new Size(w, h));
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float iconOffset = leading * progress + (1f - progress) * (56f - iconMetrics.width()) / 2f;
            float iconX = rtl ? size.width() - iconOffset - iconMetrics.width() : iconOffset;
            float labelX = rtl
                    ? iconX - gap * progress - labelMetrics.width()
                    : iconX + iconMetrics.width() + gap * progress;
            cx.place(icon, iconX, (size.height() - iconMetrics.height()) / 2f);
            cx.place(labelWidget, labelX, (size.height() - labelMetrics.height()) / 2f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
