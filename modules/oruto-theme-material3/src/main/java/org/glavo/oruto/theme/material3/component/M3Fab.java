package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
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
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 Floating Action Button (`SMALL` 40dp, `REGULAR` 56dp, `LARGE` 96dp) with ripple and Expressive morph.
@NotNullByDefault
public final class M3Fab extends Component implements OverlayPainter, UnderlayPainter {
    /// Press-driven shape transition.
    private final M3SpringValue corner = new M3SpringValue();
    /// Fractional hover elevation.
    private final M3SpringValue lift = new M3SpringValue();
    /// Canonical MD3 FAB dimension tiers.
    @NotNullByDefault
    public enum FabSize {
        /// Small `40x40dp` FAB (`12dp` corner radius).
        SMALL(40f),
        /// Standard `56x56dp` FAB (`16dp` corner radius).
        REGULAR(56f),
        /// Large `96x96dp` FAB (`28dp` corner radius).
        LARGE(96f);

        /// Square edge dimension in logical units.
        final float edge;

        /// Stores the edge size for this tier.
        FabSize(float edge) { this.edge = edge; }
    }

    /// Canonical MD3 FAB color tone roles.
    @NotNullByDefault
    public enum ColorTone {
        /// Default `primaryContainer` / `onPrimaryContainer`.
        PRIMARY_CONTAINER,
        /// Prominent `primary` / `onPrimary`.
        PRIMARY,
        /// Secondary `secondaryContainer` / `onSecondaryContainer`.
        SECONDARY_CONTAINER,
        /// Tertiary `tertiaryContainer` / `onTertiaryContainer`.
        TERTIARY_CONTAINER,
        /// Tonal `surfaceContainerHigh` / `primary`.
        SURFACE
    }

    /// Centered icon widget.
    private final Widget icon;
    /// Size tier.
    private FabSize fabSize = FabSize.REGULAR;
    /// Color tone role.
    private ColorTone tone = ColorTone.PRIMARY_CONTAINER;
    /// Activation listener.
    private final Runnable onClick;
    /// Bounded ripple state.
    private final M3Ripple ripple = new M3Ripple();
    /// Fade of the hover and focus state layer.
    private final M3SpringValue stateAlpha = new M3SpringValue();
    /// Whether hovered.
    private final BooleanSignal hovered = Signal.ofBoolean(false);
    /// Whether pressed.
    private final BooleanSignal pressed = Signal.ofBoolean(false);

    /// Constructs a FAB displaying [icon] with an accessible [name] and [onClick] handler.
    public M3Fab(Widget icon, String name, Runnable onClick) {
        this.icon = Objects.requireNonNull(icon);
        this.onClick = Objects.requireNonNull(onClick);
        semanticName(Objects.requireNonNull(name));
        focusable(true);
        style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(resolveRadius()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(containerColor())));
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

    /// Creates a regular FAB.
    public static M3Fab of(Widget icon, String name, Runnable onClick) {
        return new M3Fab(icon, name, onClick);
    }

    /// Selects the FAB size tier.
    public M3Fab size(FabSize size) {
        fabSize = Objects.requireNonNull(size);
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Selects the FAB color tone role.
    public M3Fab tone(ColorTone value) {
        tone = Objects.requireNonNull(value);
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Resolves the corner radius including Expressive press morphing.
    private float resolveRadius() {
        var tokens = Material3Tokens.from(environment());
        var shapes = tokens.shapes();
        float baseR = switch (fabSize) {
            case SMALL -> shapes.medium();
            case REGULAR -> shapes.large();
            case LARGE -> shapes.extraLarge();
        };
        return corner.bind(this, tokens.motion().expressive() && pressed.get() ? Math.max(8f, baseR * 0.65f) : baseR,
                tokens.motion().fastSpatial());
    }

    /// Resolves the tonal container fill matching the active tone role.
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

    /// Resolves the foreground ink matching the active tone role.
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

    /// Builds the square target container centering [icon].
    @Override
    protected Widget build(BuildContext cx) {
        var frame = new SquareFrame();
        frame.children(icon);
        return frame;
    }

    /// Paints interactive state layer, ripple, and keyboard focus ring above the icon.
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

    /// Square container centering the FAB icon at the active [FabSize].
    @NotNullByDefault
    private final class SquareFrame extends ContainerWidget {
        /// Measures and centers the icon inside the square FAB target.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float edge = fabSize.edge;
            var size = limits.constrain(new Size(edge, edge));
            if (!children().isEmpty()) {
                var child = children().getFirst();
                var m = cx.layout(child, new BoxConstraints(0f, size.width(), 0f, size.height()), false);
                cx.place(child, (size.width() - m.width()) / 2f, (size.height() - m.height()) / 2f);
            }
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
