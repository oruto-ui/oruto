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
import org.jetbrains.annotations.Nullable;

/// Material Design 3 surface card supporting Elevated, Filled, and Outlined styles with optional interactive ripple.
@NotNullByDefault
public final class M3Card extends Component implements OverlayPainter, UnderlayPainter {
    /// Press-driven shape transition.
    private final M3SpringValue corner = new M3SpringValue();
    /// Fractional hover elevation.
    private final M3SpringValue lift = new M3SpringValue();
    /// Visual emphasis variants defined by Material Design 3.
    @NotNullByDefault
    public enum Variant {
        /// Low tonal surface with Level 1 shadow.
        ELEVATED,
        /// Highest tonal container surface without border.
        FILLED,
        /// Surface background with `1dp` `outlineVariant` border.
        OUTLINED
    }

    /// Card visual style.
    private final Variant variant;
    /// Optional content child placed inside card padding.
    private final @Nullable Widget content;
    /// Optional click handler enabling focus, keyboard activation, state layer, and ripple.
    private @Nullable Runnable onClick;
    /// Bounded ripple state used when the card is interactive.
    private final M3Ripple ripple = new M3Ripple();
    /// Fade of the hover and focus state layer.
    private final M3SpringValue stateAlpha = new M3SpringValue();
    /// Horizontal inner padding in logical units.
    private float paddingX = 16f;
    /// Vertical inner padding in logical units.
    private float paddingY = 16f;
    /// Explicit corner radius override, or negative to use `shapes.medium()`.
    private float cornerRadius = -1f;
    /// Whether the pointer is currently hovered over the card.
    private final BooleanSignal hovered = Signal.ofBoolean(false);
    /// Whether the pointer is currently pressed down.
    private final BooleanSignal pressed = Signal.ofBoolean(false);

    /// Constructs a card with the given [variant] and optional content child.
    public M3Card(Variant variant, @Nullable Widget content) {
        this.variant = Objects.requireNonNull(variant);
        this.content = content;
        style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(resolveRadius()))
                .bind(StyleKey.BACKGROUND, () -> {
                    var colors = Material3Tokens.from(environment()).colors();
                    return Brush.solid(switch (this.variant) {
                        case ELEVATED -> colors.surfaceContainerLow();
                        case FILLED -> colors.surfaceContainerHighest();
                        case OUTLINED -> colors.surface();
                    });
                })
                .bind(StyleKey.BORDER_WIDTH, () -> this.variant == Variant.OUTLINED ? 1f : 0f)
                .bind(StyleKey.BORDER_COLOR, () -> this.variant == Variant.OUTLINED
                        ? Material3Tokens.from(environment()).colors().outlineVariant()
                        : Color.TRANSPARENT));
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (onClick == null || isDisabled()) return;
            var event = cx.event();
            switch (event.action()) {
                case ENTER -> {
                    hovered.set(true);
                    markDirty(DirtyDomain.PAINT);
                }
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
                        onClick.run();
                        cx.stopPropagation();
                    }
                }
                case CANCEL -> {
                    pressed.set(false);
                    ripple.cancel();
                }
                default -> {}
            }
        });
        onKey(EventPhase.AT_TARGET, cx -> {
            if (onClick == null || isDisabled()) return;
            var event = cx.event();
            if (event.action() == KeyAction.DOWN
                    && (event.physicalKey() == PhysicalKey.ENTER || event.physicalKey() == PhysicalKey.SPACE)) {
                cx.preventDefault();
                onClick.run();
            }
        });
    }

    /// Creates an elevated MD3 card wrapping [content].
    public static M3Card elevated(Widget content) { return new M3Card(Variant.ELEVATED, content); }

    /// Creates a filled MD3 card wrapping [content].
    public static M3Card filled(Widget content) { return new M3Card(Variant.FILLED, content); }

    /// Creates an outlined MD3 card wrapping [content].
    public static M3Card outlined(Widget content) { return new M3Card(Variant.OUTLINED, content); }

    /// Sets inner padding in logical units.
    public M3Card padding(float horizontal, float vertical) {
        paddingX = Math.max(0f, horizontal);
        paddingY = Math.max(0f, vertical);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides the corner radius (`< 0` restores `shapes.medium()`).
    public M3Card cornerRadius(float radius) {
        cornerRadius = radius;
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Installs an activation callback making the card interactive and keyboard-focusable.
    public M3Card onClick(@Nullable Runnable action) {
        onClick = action;
        focusable(action != null);
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.SEMANTICS);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Active card style variant.
    public Variant variant() { return variant; }

    /// Resolves the active corner radius before clamping to half the box extent.
    private float resolveRadius() {
        var tokens = Material3Tokens.from(environment());
        float base = cornerRadius >= 0f ? cornerRadius : tokens.shapes().medium();
        return corner.bind(this, pressed.get() && tokens.motion().expressive() ? base * .8f : base,
                tokens.motion().fastSpatial());
    }

    /// Exposes `BUTTON` role only when clickable, else `GROUP`.
    @Override
    public @Nullable SemanticRole semanticRole() {
        return onClick != null ? SemanticRole.BUTTON : SemanticRole.GROUP;
    }

    /// Draws both shadow layers behind the current component silhouette.
    @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (variant != Variant.ELEVATED) return;
        var tokens = Material3Tokens.from(environment());
        float depth = lift.animateTo(this, hovered.peek() ? 2f : 1f, tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, RoundedRect.of(bounds, presented(StyleKey.CORNER_RADII)),
                tokens.colors(), 2, depth / 2f);
    }

    /// Opts into background decoration painting by `SceneProjector`.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Builds a single padded wrapper around the card content.
    @Override
    protected Widget build(BuildContext cx) {
        var padded = new PaddingBox();
        if (content != null) {
            padded.children(content);
        }
        return padded;
    }

    /// Paints interactive state layer, bounded ripple, and keyboard focus ring above children.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty() || onClick == null || isDisabled()) return;
        var colors = Material3Tokens.from(environment()).colors();
        float r = Math.min(presented(StyleKey.CORNER_RADII).topLeft(), Math.min(bounds.width(), bounds.height()) / 2f);
        var shape = RoundedRect.of(bounds, CornerRadii.all(r));
        boolean focused = (pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
        float alpha = stateAlpha.animateTo(this, M3StateLayer.alpha(hovered.peek(), focused, pressed.peek() && !ripple.isVisible(), false),
                    Material3Tokens.from(environment()).motion().fastEffects());
        if (alpha > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(colors.onSurface(), alpha)));
        }
        if (ripple.isVisible()) {
            ripple.paint(canvas, bounds, shape, colors.onSurface());
        }
        if ((pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
            var ring = bounds.inset(1.5f, 1.5f);
            canvas.strokeRoundedRect(RoundedRect.of(ring, CornerRadii.all(Math.max(0f, r - 1.5f))),
                    3f, Brush.solid(colors.secondary()));
        }
    }

    /// Applies mutable horizontal and vertical card padding around the optional content widget.
    @NotNullByDefault
    private final class PaddingBox extends ContainerWidget {
        /// Measures the optional child inside the card's current inner padding.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float px2 = paddingX * 2f;
            float py2 = paddingY * 2f;
            if (children().isEmpty()) {
                var size = limits.constrain(new Size(px2, py2));
                return LayoutMetrics.of(size.width(), size.height());
            }
            var child = children().getFirst();
            var m = cx.layout(child, limits.deflate(px2, py2), false);
            cx.place(child, paddingX, paddingY);
            var size = limits.constrain(new Size(m.width() + px2, m.height() + py2));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
