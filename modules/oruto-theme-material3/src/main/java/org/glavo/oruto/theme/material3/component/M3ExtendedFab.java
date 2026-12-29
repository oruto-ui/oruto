package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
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
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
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
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 Extended FAB collapsing smoothly between icon+label pill and `56dp` icon-only FAB.
@NotNullByDefault
public final class M3ExtendedFab extends Component implements OverlayPainter, UnderlayPainter {
    /// Press-driven shape transition.
    private final M3SpringValue corner = new M3SpringValue();
    /// Fractional hover elevation.
    private final M3SpringValue lift = new M3SpringValue();
    /// Shared width and opacity progress.
    private final M3SpringValue extension = new M3SpringValue(DirtyDomain.LAYOUT);

    /// Reads a clamped sample for label opacity and layout.
    private float expansion() {
        return Math.clamp(extension.bind(this, expanded.get() ? 1f : 0f,
                Material3Tokens.from(environment()).motion().defaultSpatial()), 0f, 1f);
    }

    /// Leading icon widget.
    private final Widget icon;
    /// Pill caption label shown while expanded.
    private final TextWidget labelWidget;
    /// Controlled expansion state.
    private final ReadableSignal<Boolean> expanded;
    /// Color tone role.
    private M3Fab.ColorTone tone = M3Fab.ColorTone.PRIMARY_CONTAINER;
    /// Activation callback.
    private final Runnable onClick;
    /// Bounded ripple state.
    private final M3Ripple ripple = new M3Ripple();
    /// Fade of the hover and focus state layer.
    private final M3SpringValue stateAlpha = new M3SpringValue();
    /// Whether hovered.
    private final BooleanSignal hovered = Signal.ofBoolean(false);
    /// Whether pressed.
    private final BooleanSignal pressed = Signal.ofBoolean(false);

    /// Constructs an extended FAB bound to [expanded].
    public M3ExtendedFab(Widget icon, String label, ReadableSignal<Boolean> expanded, Runnable onClick) {
        this.icon = Objects.requireNonNull(icon);
        this.expanded = Objects.requireNonNull(expanded);
        this.onClick = Objects.requireNonNull(onClick);
        this.labelWidget = TextWidget.of(Objects.requireNonNull(label)).maxLines(1);
        this.labelWidget.style(s -> s.fontSize(14f).fontWeight(500)
                .bind(StyleKey.FOREGROUND, this::contentColor)
                .bind(StyleKey.OPACITY, this::expansion));
        style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(resolveRadius()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(containerColor())));
        semanticName(label);
        focusable(true);
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (isDisabled()) return;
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
                        cx.stopPropagation();
                    }
                }
                case UP -> {
                    if (pressed.peek() && event.button() <= 1) {
                        pressed.set(false);
                        ripple.release();
                        this.onClick.run();
                        cx.stopPropagation();
                    }
                }
                case CANCEL -> { pressed.set(false); ripple.cancel(); }
                default -> {}
            }
        });
        onKey(EventPhase.AT_TARGET, cx -> {
            if (isDisabled()) return;
            var event = cx.event();
            if (event.action() == KeyAction.DOWN
                    && (event.physicalKey() == PhysicalKey.ENTER || event.physicalKey() == PhysicalKey.SPACE)) {
                cx.preventDefault();
                this.onClick.run();
            }
        });
    }

    /// Creates an always-expanded extended FAB.
    public static M3ExtendedFab of(Widget icon, String label, Runnable onClick) {
        return new M3ExtendedFab(icon, label, Signal.of(true), onClick);
    }

    /// Selects the color tone role.
    public M3ExtendedFab tone(M3Fab.ColorTone value) {
        tone = Objects.requireNonNull(value);
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Exposes `BUTTON` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.BUTTON; }

    /// Draws both shadow layers behind the current component silhouette.
    @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
        var tokens = Material3Tokens.from(environment());
        float depth = lift.animateTo(this, hovered.peek() ? 4f : 3f, tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, RoundedRect.of(bounds, presented(StyleKey.CORNER_RADII)),
                tokens.colors(), 4, depth / 4f);
    }

    /// Opts into elevation and container painting by `SceneProjector`.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Resolves the corner radius including Expressive press morphing.
    private float resolveRadius() {
        var tokens = Material3Tokens.from(environment());
        float baseR = tokens.shapes().large();
        return corner.bind(this, tokens.motion().expressive() && pressed.get() ? tokens.shapes().medium() : baseR,
                tokens.motion().fastSpatial());
    }

    /// Computes container fill matching the active tone role.
    private Color containerColor() {
        var colors = Material3Tokens.from(environment()).colors();
        return switch (tone) {
            case PRIMARY -> colors.primary();
            case SECONDARY_CONTAINER -> colors.secondaryContainer();
            case TERTIARY_CONTAINER -> colors.tertiaryContainer();
            case SURFACE -> colors.surfaceContainerHigh();
            default -> colors.primaryContainer();
        };
    }

    /// Computes foreground ink matching the active tone role.
    private Color contentColor() {
        var colors = Material3Tokens.from(environment()).colors();
        return switch (tone) {
            case PRIMARY -> colors.onPrimary();
            case SECONDARY_CONTAINER -> colors.onSecondaryContainer();
            case TERTIARY_CONTAINER -> colors.onTertiaryContainer();
            case SURFACE -> colors.primary();
            default -> colors.onPrimaryContainer();
        };
    }

    /// Builds the collapsible icon-and-label layout container.
    @Override
    protected Widget build(BuildContext cx) {
        var layout = new FabLayout();
        layout.children(icon, labelWidget);
        return Box.create().clipContent(true).child(layout);
    }

    /// Paints interactive state layer, ripple, and keyboard focus ring above children.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty() || isDisabled()) return;
        var colors = Material3Tokens.from(environment()).colors();
        float r = Math.min(presented(StyleKey.CORNER_RADII).topLeft(), Math.min(bounds.width(), bounds.height()) / 2f);
        var shape = RoundedRect.of(bounds, CornerRadii.all(r));
        Color ink = contentColor();
        boolean focused = (pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
        float alpha = stateAlpha.animateTo(this, M3StateLayer.alpha(hovered.peek(), focused, pressed.peek() && !ripple.isVisible(), false),
                    Material3Tokens.from(environment()).motion().fastEffects());
        if (alpha > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
        }
        if (ripple.isVisible()) {
            ripple.paint(canvas, bounds, shape, ink);
        }
        if ((pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
            var ring = bounds.inset(1.5f, 1.5f);
            canvas.strokeRoundedRect(RoundedRect.of(ring, CornerRadii.all(Math.max(0f, r - 1.5f))),
                    3f, Brush.solid(colors.secondary()));
        }
    }

    /// Measures icon-only (`56x56dp`) when collapsed or pill width when expanded.
    @NotNullByDefault
    private final class FabLayout extends ContainerWidget {
        /// Subscribes layout invalidation to the expansion signal while mounted.
        @Override
        protected void onMount() {
            super.onMount();
            watchLayout(M3ExtendedFab.this::expansion);
        }

        /// Lays out icon and optional label in one pass.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float progress = extension.value();
            var iconMetrics = cx.layout(icon, new BoxConstraints(0f, 32f, 0f, 32f), false);
            var labelMetrics = cx.layout(labelWidget,
                    new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, 24f), false);
            float h = 56f;
            float w = 56f + progress * Math.max(24f, iconMetrics.width() + labelMetrics.width() - 10f);
            var size = limits.constrain(new Size(w, h));
            float iconX = 16f * progress + (1f - progress) * (56f - iconMetrics.width()) / 2f;
            cx.place(icon, iconX, (size.height() - iconMetrics.height()) / 2f);
            cx.place(labelWidget, iconX + iconMetrics.width() + 10f * progress,
                    (size.height() - labelMetrics.height()) / 2f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
