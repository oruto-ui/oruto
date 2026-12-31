package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.ScaledMetric;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A themed control whose behavior and mount survive appearance and skin changes.
@NotNullByDefault
public abstract class ThemedControl<C extends ThemedControl<C>> extends Control<C, ControlBehavior<C>> {
    /// Resolved once per binding change.
    private Theme current = Themes.light();
    /// Last theme observed by the layout-domain effect for order-independent comparison.
    private Theme layoutTheme = Themes.light();

    /// Supplies the built-in appearance used without an override.
    protected ThemedControl(ControlBehavior<C> behavior, ControlSkin<C> fallback) {
        super(behavior, fallback);
    }

    /// A signal-backed theme updates layout only when metrics or density change.
    @Override
    protected void onMount() {
        super.onMount();
        current = Theme.from(environment());
        layoutTheme = current;
        watchLayoutChange(() -> {
            var next = Theme.from(environment());
            boolean changed = next.density() != layoutTheme.density()
                    || !next.metrics().equals(layoutTheme.metrics());
            if (changed) {
                layoutTheme = next;
                current = next;
            }
            return changed;
        });
        watchPaintChange(() -> {
            var next = Theme.from(environment());
            if (next == current) return false;
            current = next;
            return true;
        });
    }

    /// Current palette and dimensions.
    public final Theme theme() { return current; }

    /// Resolves theme-owned skins matching the active {@link Theme#KEY} while honoring custom providers.
    @Override
    protected ControlSkinProvider skinProvider() {
        var provider = super.skinProvider();
        if (environment().containsLocal(Theme.KEY)) {
            Theme bound = environment().get(Theme.KEY);
            if (provider == ControlSkinProvider.EMPTY) {
                return bound.skinProvider();
            }
            @Nullable Theme owner = Theme.ownerTheme(provider);
            if (owner != null && owner != bound) {
                return bound.skinProvider();
            }
        }
        return provider;
    }

    /// Checks whether this control or any ancestor is disabled for visual and animation state.
    public final boolean isEffectivelyDisabled() {
        return disabledForParts();
    }

    /// Strokes a centered track outline, including the high-contrast default.
    final void strokePart(PartId part, Canvas canvas, RoundedRect track, boolean outlined, Color color) {
        float width = partBorderWidth(part, outlined ? 1 : 0);
        if (width > 0) canvas.strokeRoundedRect(track, width, Brush.solid(partPresented(part, StyleKey.BORDER_COLOR, color)));
    }

    /// Tests one transient state on this control.
    public final boolean hasPseudoState(PseudoState state) {
        return (pseudoStateMask() & state.mask()) != 0;
    }

    /// Tests one transient state on the specified part.
    public final boolean hasPartPseudoState(PartId part, PseudoState state) {
        return (partPseudoStateMask(part) & state.mask()) != 0;
    }

    /// Whether the inline axis runs vertically.
    public final boolean isVerticalWriting() {
        return environment().get(Environment.WRITING_MODE).isVertical();
    }

    /// Whether horizontal inline layout starts on the right.
    public final boolean isRtlHorizontal() {
        return !isVerticalWriting() && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    /// Shapes an unwrapped label using inherited writing mode and weight, or returns null without fonts.
    public final @Nullable TextLayoutResult shapeText(String text, float fontSize) {
        return shape(text, 0, environment().get(Environment.WRITING_MODE),
                ScaledMetric.scale(environment(), fontSize));
    }

    /// Shapes an unwrapped label with an explicit font weight and writing mode, or returns null without fonts.
    public final @Nullable TextLayoutResult shapeText(String text, int weight, WritingMode mode, float fontSize) {
        return shape(text, 0, mode, ScaledMetric.scale(environment(), fontSize), Float.POSITIVE_INFINITY, weight);
    }

    /// Shapes an unwrapped label with explicit weight, writing mode, line-height multiplier, and letter spacing.
    public final @Nullable TextLayoutResult shapeText(String text, int weight, WritingMode mode, float fontSize,
                                                      float lineHeightMultiplier, float letterSpacing) {
        return shape(text, 0, mode, ScaledMetric.scale(environment(), fontSize),
                Float.POSITIVE_INFINITY, weight, lineHeightMultiplier, letterSpacing);
    }

    /// Shapes a single-line label truncated with an ellipsis when exceeding {@code maxInlineExtent}.
    public final @Nullable TextLayoutResult shapeEllipsizedText(String text, int weight, WritingMode mode,
                                                                float fontSize, float maxInlineExtent) {
        return shapeSingleLine(text, 0, mode, ScaledMetric.scale(environment(), fontSize),
                maxInlineExtent, weight, 1.2f, 0f, TextOverflow.ELLIPSIS);
    }

    /// Shapes a single-line label with explicit line-height and letter-spacing, ellipsized at {@code maxInlineExtent}.
    public final @Nullable TextLayoutResult shapeEllipsizedText(String text, int weight, WritingMode mode,
                                                                float fontSize, float maxInlineExtent,
                                                                float lineHeightMultiplier, float letterSpacing) {
        return shapeSingleLine(text, 0, mode, ScaledMetric.scale(environment(), fontSize),
                maxInlineExtent, weight, lineHeightMultiplier, letterSpacing, TextOverflow.ELLIPSIS);
    }

    /// Draws the default keyboard focus indicator for a part or, with a null part, the entire control.
    public final void paintFocusRing(Canvas canvas, Rect bounds, float radius, @Nullable PartId part) {
        ring(canvas, bounds, radius, part);
    }

    /// Draws keyboard focus ring without overflowing clipped origins.
    final void ring(Canvas canvas, Rect bounds, float radius, @Nullable PartId part) {
        ring(canvas, bounds, radius, part, current.palette().focusRing());
    }

    /// Builds the default unclipped dual-ring {@link FocusVisualStyle} derived from {@code theme}.
    public static FocusVisualStyle focusVisualStyle(Theme theme) {
        var palette = theme.palette();
        var metrics = theme.metrics();
        return new FocusVisualStyle(
                palette.focusRing(),
                palette.canvas(),
                metrics.focusRingWidth(),
                1f,
                metrics.focusRingOffset(),
                CornerRadii.all(metrics.radiusMd()));
    }

    /// Draws a focus ring with a skin-specific ink override.
    final void ring(Canvas canvas, Rect bounds, float radius, @Nullable PartId part,
                    Color ink) {
        int state = part == null ? pseudoStateMask() : partPseudoStateMask(part);
        if ((state & PseudoState.EDITED.mask()) != 0 && !isEffectivelyDisabled()) {
            var outer = bounds.outset(3, 3);
            canvas.strokeRoundedRect(RoundedRect.of(outer.x(), outer.y(), outer.width(), outer.height(), radius + 3),
                    2.5f, Brush.solid(current.palette().accent()));
            canvas.strokeRoundedRect(RoundedRect.of(bounds.x(), bounds.y(), bounds.width(), bounds.height(), radius),
                    1f, Brush.solid(current.palette().surfaceElevated()));
            return;
        }
        if ((state & PseudoState.FOCUS_VISIBLE.mask()) == 0) return;
        // Skip local clipped focus rings when the top-level unclipped focus overlay handles this control.
        if (environment().get(Environment.FOCUS_VISUAL_STYLE) != null && usesOverlayFocusRing()) return;
        var m = current.metrics();
        float offset = m.focusRingOffset() + m.focusRingWidth() / 2;
        var r = bounds.outset(offset, offset);
        if (r.x() < 0 || r.y() < 0) r = bounds.inset(m.focusRingWidth() / 2, m.focusRingWidth() / 2);
        canvas.strokeRoundedRect(RoundedRect.of(r.x(), r.y(), r.width(), r.height(),
                Math.max(0, radius + (r.width() > bounds.width() ? offset : -m.focusRingWidth() / 2))),
                m.focusRingWidth(), Brush.solid(ink));
    }
}
