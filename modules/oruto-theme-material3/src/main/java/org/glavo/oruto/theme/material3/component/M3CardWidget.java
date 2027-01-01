package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HoverBoundary;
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
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 surface card supporting Elevated, Filled, and Outlined styles with optional interactive ripple.
@NotNullByDefault
public final class M3CardWidget extends Component implements OverlayPainter, UnderlayPainter, HoverBoundary {
    /// Fractional hover elevation in logical dp.
    private final SpringDriver lift = Material3MotionScheme.springDriver();
    /// Card visual style.
    private final M3CardVariant variant;
    /// Optional content child placed inside card padding.
    private final @Nullable Widget content;
    /// Activation, hover feedback, and bounded ripple.
    private final M3Interactions interactions = new M3Interactions();
    /// Horizontal inner padding in logical units.
    private float paddingX = 16f;
    /// Vertical inner padding in logical units.
    private float paddingY = 16f;
    /// Explicit corner radius override, or negative to use `shapes.medium()`.
    private float cornerRadius = -1f;

    /// Constructs a card with the given [variant] and optional content child.
    public M3CardWidget(M3CardVariant variant, @Nullable Widget content) {
        this.variant = Objects.requireNonNull(variant);
        this.content = content;
        style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(resolveRadius()))
                .bind(StyleKey.BACKGROUND, () -> {
                    var colors = Material3Tokens.from(environment()).colors();
                    boolean disabled = org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this);
                    return Brush.solid(switch (this.variant) {
                        case ELEVATED -> disabled
                                ? M3StateLayer.overlayColor(colors.surface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                                : colors.surfaceContainerLow();
                        case FILLED -> disabled
                                ? M3StateLayer.overlayColor(
                                        colors.surfaceContainerHighest(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                                : colors.surfaceContainerHighest();
                        case OUTLINED -> colors.surface();
                    });
                })
                .bind(StyleKey.BORDER_WIDTH, () -> this.variant == M3CardVariant.OUTLINED ? 1f : 0f)
                .bind(StyleKey.BORDER_COLOR, () -> {
                    if (this.variant != M3CardVariant.OUTLINED) return Color.TRANSPARENT;
                    var colors = Material3Tokens.from(environment()).colors();
                    if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) {
                        return M3StateLayer.overlayColor(colors.outline(), M3StateLayer.DISABLED_CONTAINER_ALPHA);
                    }
                    if (interactions.interactive() && (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                        return colors.onSurface();
                    }
                    return colors.outlineVariant();
                }));
        use(interactions);
    }

    /// Creates an elevated MD3 card wrapping [content].
    public static M3CardWidget elevated(Widget content) { return new M3CardWidget(M3CardVariant.ELEVATED, content); }

    /// Creates a filled MD3 card wrapping [content].
    public static M3CardWidget filled(Widget content) { return new M3CardWidget(M3CardVariant.FILLED, content); }

    /// Creates an outlined MD3 card wrapping [content].
    public static M3CardWidget outlined(Widget content) { return new M3CardWidget(M3CardVariant.OUTLINED, content); }

    /// Sets inner padding in logical units.
    public M3CardWidget padding(float horizontal, float vertical) {
        checkMutation();
        paddingX = Math.max(0f, horizontal);
        paddingY = Math.max(0f, vertical);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides the corner radius (`< 0` restores `shapes.medium()`).
    public M3CardWidget cornerRadius(float radius) {
        checkMutation();
        cornerRadius = radius;
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Installs an activation callback making the card interactive and keyboard-focusable.
    public M3CardWidget onClick(@Nullable Runnable action) {
        checkMutation();
        interactions.onClick(action);
        focusable(action != null);
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.SEMANTICS);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Active card style variant.
    public M3CardVariant variant() { return variant; }

    /// Resolves the active corner radius before clamping to half the box extent.
    private float resolveRadius() {
        return cornerRadius >= 0f ? cornerRadius : Material3Tokens.from(environment()).shapes().medium();
    }

    /// Tracks pointer hover across the card and its descendants for MD3 elevation and state layers.
    @Override
    public void onHoverWithin(boolean inside) {
        interactions.hover(this, inside);
    }

    /// Exposes `BUTTON` role only when clickable, else `GROUP`.
    @Override
    public @Nullable SemanticRole semanticRole() {
        return interactions.interactive() ? SemanticRole.BUTTON : SemanticRole.GROUP;
    }

    /// Draws shadow, container fill, state layer, ripple, and border behind children.
    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        boolean disabled = org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this);
        var radii = M3FabWidget.clampRadii(bounds, presented(StyleKey.CORNER_RADII));
        var shape = RoundedRect.of(bounds, radii);
        if (variant == M3CardVariant.ELEVATED) {
            if (disabled || !interactions.interactive()) {
                Material3Elevation.drawElevation(canvas, shape, colors, Material3Elevation.LEVEL_1, 1f);
            } else {
                float maxDp = Material3Elevation.dp(Material3Elevation.LEVEL_2);
                float targetDp = interactions.hovered() && !interactions.pressed()
                        ? maxDp : Material3Elevation.dp(Material3Elevation.LEVEL_1);
                float depth = lift.animateTo(this, targetDp, tokens.motion().fastEffects());
                Material3Elevation.drawElevation(canvas, shape, colors, Material3Elevation.LEVEL_2, depth / maxDp);
            }
        } else if (!disabled && interactions.interactive()) {
            float maxDp = Material3Elevation.dp(Material3Elevation.LEVEL_1);
            float targetDp = interactions.hovered() && !interactions.pressed() ? maxDp : 0f;
            float depth = lift.animateTo(this, targetDp, tokens.motion().fastEffects());
            Material3Elevation.drawElevation(canvas, shape, colors, Material3Elevation.LEVEL_1, depth / maxDp);
        }
        canvas.fillRoundedRect(shape, presented(StyleKey.BACKGROUND));
        if (interactions.interactive() && !disabled) {
            interactions.paint(this, canvas, bounds, shape, colors.onSurface(), tokens);
        }
        float borderWidth = presented(StyleKey.BORDER_WIDTH);
        Color borderColor = presented(StyleKey.BORDER_COLOR);
        if (borderWidth > 0f && borderColor.alpha() > 0f) {
            float half = borderWidth / 2f;
            var inset = bounds.inset(half, half);
            if (!inset.isEmpty()) {
                var innerRadii = new CornerRadii(
                        Math.max(0f, radii.topLeft() - half),
                        Math.max(0f, radii.topRight() - half),
                        Math.max(0f, radii.bottomRight() - half),
                        Math.max(0f, radii.bottomLeft() - half));
                canvas.strokeRoundedRect(RoundedRect.of(inset, innerRadii), borderWidth, Brush.solid(borderColor));
            }
        }
    }

    /// Builds a single padded wrapper around the card content.
    @Override
    protected Widget build(BuildContext cx) {
        var padded = new PaddingBox();
        if (content != null) {
            padded.children(content);
        }
        return padded;
    }

    /// Paints the MD3 outer keyboard focus ring above children when interactive and focus-visible.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty() || !interactions.interactive() || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return;
        var radii = M3FabWidget.clampRadii(bounds, presented(StyleKey.CORNER_RADII));
        M3Typography.outerFocusRing(this, canvas, bounds.outset(5f, 5f), bounds, radii);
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
