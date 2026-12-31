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
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3ColorScheme;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 Floating Action Button (`SMALL` 40dp, `REGULAR` 56dp, `MEDIUM` 80dp, `LARGE` 96dp).
@NotNullByDefault
public final class M3FabWidget extends Component implements OverlayPainter, UnderlayPainter, HoverBoundary {
    /// Fractional hover elevation in logical dp.
    private final SpringDriver lift = Material3MotionScheme.springDriver();
    /// Canonical MD3 FAB dimension tiers.
    @NotNullByDefault
    public enum FabSize {
        /// Small `40x40dp` FAB (`12dp` corner radius, `24dp` icon).
        SMALL(40f, 24f),
        /// Standard `56x56dp` FAB (`16dp` corner radius, `24dp` icon).
        REGULAR(56f, 24f),
        /// Expressive medium `80x80dp` FAB (`20dp` corner radius, `28dp` icon).
        MEDIUM(80f, 28f),
        /// Large `96x96dp` FAB (`28dp` corner radius, `36dp` icon).
        LARGE(96f, 36f);

        /// Square edge dimension in logical units.
        final float edge;
        /// Maximum icon edge dimension in logical units.
        final float iconEdge;

        /// Stores the container and icon dimensions for this tier.
        FabSize(float edge, float iconEdge) {
            this.edge = edge;
            this.iconEdge = iconEdge;
        }
    }

    /// Canonical MD3 FAB color tone roles.
    @NotNullByDefault
    public enum ColorTone {
        /// Default `primaryContainer` / `onPrimaryContainer`.
        PRIMARY_CONTAINER,
        /// Prominent `primary` / `onPrimary`.
        PRIMARY,
        /// Secondary container `secondaryContainer` / `onSecondaryContainer`.
        SECONDARY_CONTAINER,
        /// Vibrant secondary `secondary` / `onSecondary`.
        SECONDARY,
        /// Tertiary container `tertiaryContainer` / `onTertiaryContainer`.
        TERTIARY_CONTAINER,
        /// Vibrant tertiary `tertiary` / `onTertiary`.
        TERTIARY,
        /// Tonal `surfaceContainerHigh` / `primary`.
        SURFACE
    }

    /// Elevation modes supported by MD3 floating action buttons.
    @NotNullByDefault
    public enum ElevationMode {
        /// Standard resting Level 3 (`6dp`) raising to Level 4 (`8dp`) on hover.
        STANDARD,
        /// Lowered resting Level 1 (`1dp`) raising to Level 2 (`3dp`) on hover.
        LOWERED,
        /// Flat (`0dp`) elevation used inside navigation rails and headers.
        FLAT
    }

    /// Centered icon widget.
    private final Widget icon;
    /// Size tier.
    private FabSize fabSize = FabSize.REGULAR;
    /// Color tone role.
    private ColorTone tone = ColorTone.PRIMARY_CONTAINER;
    /// Shadow elevation behavior.
    private ElevationMode elevationMode = ElevationMode.STANDARD;
    /// Activation listener.
    private final Runnable onClick;
    /// Bounded ripple state.
    private final M3Ripple ripple = new M3Ripple();
    /// Fade of the hover and focus state layer.
    private final SpringDriver stateAlpha = Material3MotionScheme.springDriver();
    /// Whether hovered.
    private final BooleanSignal hovered = Signal.ofBoolean(false);
    /// Whether pressed.
    private final BooleanSignal pressed = Signal.ofBoolean(false);

    /// Constructs a FAB displaying [icon] with an accessible [name] and [onClick] handler.
    public M3FabWidget(Widget icon, String name, Runnable onClick) {
        this.icon = Objects.requireNonNull(icon);
        this.onClick = Objects.requireNonNull(onClick);
        semanticName(Objects.requireNonNull(name));
        focusable(true);
        this.icon.style(s -> s.bind(StyleKey.FOREGROUND, this::contentColor));
        style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(resolveRadius()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(containerColor())));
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

    /// Creates a regular FAB.
    public static M3FabWidget of(Widget icon, String name, Runnable onClick) {
        return new M3FabWidget(icon, name, onClick);
    }

    /// Selects the FAB size tier.
    public M3FabWidget size(FabSize size) {
        fabSize = Objects.requireNonNull(size);
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Selects the FAB color tone role.
    public M3FabWidget tone(ColorTone value) {
        tone = Objects.requireNonNull(value);
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Selects the FAB elevation behavior.
    public M3FabWidget elevationMode(ElevationMode mode) {
        elevationMode = Objects.requireNonNull(mode);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Active elevation mode.
    public ElevationMode elevationMode() { return elevationMode; }

    /// Resolves the corner radius token for the active size tier.
    private float resolveRadius() {
        var shapes = Material3Tokens.from(environment()).shapes();
        return switch (fabSize) {
            case SMALL -> shapes.medium();
            case REGULAR -> shapes.large();
            case MEDIUM -> shapes.largeIncreased();
            case LARGE -> shapes.extraLarge();
        };
    }

    /// Resolves the tonal container fill matching the active tone role.
    private Color containerColor() {
        return containerColor(tone, Material3Tokens.from(environment()).colors());
    }

    /// Resolves the foreground ink matching the active tone role.
    private Color contentColor() {
        return contentColor(tone, Material3Tokens.from(environment()).colors());
    }

    /// Resolves the MD3 container fill color for [tone].
    static Color containerColor(ColorTone tone, Material3ColorScheme colors) {
        return switch (tone) {
            case PRIMARY -> colors.primary();
            case SECONDARY_CONTAINER -> colors.secondaryContainer();
            case SECONDARY -> colors.secondary();
            case TERTIARY_CONTAINER -> colors.tertiaryContainer();
            case TERTIARY -> colors.tertiary();
            case SURFACE -> colors.surfaceContainerHigh();
            case PRIMARY_CONTAINER -> colors.primaryContainer();
        };
    }

    /// Resolves the MD3 content ink color for [tone].
    static Color contentColor(ColorTone tone, Material3ColorScheme colors) {
        return switch (tone) {
            case PRIMARY -> colors.onPrimary();
            case SECONDARY_CONTAINER -> colors.onSecondaryContainer();
            case SECONDARY -> colors.onSecondary();
            case TERTIARY_CONTAINER -> colors.onTertiaryContainer();
            case TERTIARY -> colors.onTertiary();
            case SURFACE -> colors.primary();
            case PRIMARY_CONTAINER -> colors.onPrimaryContainer();
        };
    }

    /// Clamps each corner radius to half the shorter dimension of [bounds].
    static CornerRadii clampRadii(Rect bounds, CornerRadii raw) {
        float maxR = Math.min(bounds.width(), bounds.height()) / 2f;
        return new CornerRadii(
                Math.min(maxR, Math.max(0f, raw.topLeft())),
                Math.min(maxR, Math.max(0f, raw.topRight())),
                Math.min(maxR, Math.max(0f, raw.bottomRight())),
                Math.min(maxR, Math.max(0f, raw.bottomLeft())));
    }

    /// Paints MD3 two-layer elevation shadows matching [mode], dropping back to rest level while pressed.
    static void paintElevation(Widget owner, SpringDriver lift, ElevationMode mode,
                               boolean hovered, boolean pressed, Canvas canvas,
                               RoundedRect shape, Material3Tokens tokens) {
        if (mode == ElevationMode.FLAT) return;
        int restLevel = mode == ElevationMode.LOWERED ? Material3Elevation.LEVEL_1 : Material3Elevation.LEVEL_3;
        int hoverLevel = mode == ElevationMode.LOWERED ? Material3Elevation.LEVEL_2 : Material3Elevation.LEVEL_4;
        float maxDp = Material3Elevation.dp(hoverLevel);
        float targetDp = hovered && !pressed ? maxDp : Material3Elevation.dp(restLevel);
        float depth = lift.animateTo(owner, targetDp, tokens.motion().fastEffects());
        Material3Elevation.drawElevation(canvas, shape, tokens.colors(), hoverLevel, depth / maxDp);
    }

    /// Paints a single-layer MD3 state overlay cross-faded with any active ripple splash.
    static void paintStateAndRipple(Widget owner, Canvas canvas, Rect bounds, RoundedRect shape,
                                    Color ink, boolean hovered, boolean focused, boolean pressed,
                                    SpringDriver stateAlpha, M3Ripple ripple, Material3Tokens tokens) {
        boolean splashVisible = ripple.isVisible();
        boolean splashActive = splashVisible && ripple.isPressed();
        float target = splashActive ? 0f : M3StateLayer.alpha(hovered, focused, pressed && !splashVisible, false);
        float alpha = stateAlpha.animateTo(owner, target, tokens.motion().fastEffects());
        if (splashVisible) {
            alpha *= 1f - ripple.fadeAlpha();
        }
        if (alpha > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
        }
        if (splashVisible) {
            ripple.paint(canvas, bounds, shape, ink);
        }
    }

    /// Tracks pointer hover across the FAB and its icon for MD3 elevation and state layers.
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

    /// Draws shadow, container fill, state layer, and ripple behind the icon.
    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        boolean disabled = M3Typography.isEffectivelyDisabled(this);
        var radii = clampRadii(bounds, presented(StyleKey.CORNER_RADII));
        var shape = RoundedRect.of(bounds, radii);
        paintElevation(this, lift, elevationMode, hovered.peek() && !disabled, pressed.peek(), canvas, shape, tokens);
        canvas.fillRoundedRect(shape, presented(StyleKey.BACKGROUND));
        if (!disabled) {
            boolean focused = (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            paintStateAndRipple(this, canvas, bounds, shape, contentColor(),
                    hovered.peek(), focused, pressed.peek(), stateAlpha, ripple, tokens);
        }
    }

    /// Builds the square target container centering [icon].
    @Override
    protected Widget build(BuildContext cx) {
        var frame = new SquareFrame();
        frame.children(icon);
        return frame;
    }

    /// Paints the MD3 outer keyboard focus ring above the icon.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty() || M3Typography.isEffectivelyDisabled(this)) return;
        var radii = clampRadii(bounds, presented(StyleKey.CORNER_RADII));
        M3Typography.outerFocusRing(this, canvas, bounds.outset(5f, 5f), bounds, radii);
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
                float maxIcon = Math.min(fabSize.iconEdge, Math.min(size.width(), size.height()));
                var m = cx.layout(child, new BoxConstraints(0f, maxIcon, 0f, maxIcon), false);
                cx.place(child, (size.width() - m.width()) / 2f, (size.height() - m.height()) / 2f);
            }
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
