package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionOpacityTrack;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.widgets.IndependentCompositionSkin;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;
import static org.glavo.oruto.widgets.ToggleSwitchWidget.*;

/// Material Design 3 `52x32dp` switch with compositor-offloaded track, thumb color/scale, and checkmark morph.
@NotNullByDefault
final class M3ToggleSwitchSkin extends M3InteractiveSkin<ToggleSwitchWidget> implements IndependentCompositionSkin, ToggleSwitchWidget.TrackGeometry {
    /// Overlay slot crossfading the checked track fill and hiding the unchecked border.
    private final CompositionSlot trackCheckedSlot = CompositionSlot.allocate();
    /// The halo follows thumb translation without inheriting its scale.
    private final CompositionSlot haloSlot = CompositionSlot.allocate();
    /// Solid unchecked thumb base preventing background bleed during crossfade.
    private final CompositionSlot thumbBaseSlot = CompositionSlot.allocate();
    /// Solid checked thumb transform slot fading smoothly over the unchecked base.
    private final CompositionSlot thumbCheckedTransformSlot = CompositionSlot.allocate();
    /// Solid checked thumb opacity slot (distinct from transform slot per `CompositionTrackTable` uniqueness).
    private final CompositionSlot thumbCheckedOpacitySlot = CompositionSlot.allocate();
    /// Checkmark icon transform slot scaling and sliding in lockstep with the thumb.
    private final CompositionSlot checkIconTransformSlot = CompositionSlot.allocate();
    /// Checkmark icon opacity slot (distinct from transform slot per `CompositionTrackTable` uniqueness).
    private final CompositionSlot checkIconOpacitySlot = CompositionSlot.allocate();

    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    /// Exact thumb travel between unchecked and checked positions.
    @Override
    public float thumbTravel(ToggleSwitchWidget control) { return 20f; }

    /// Reserves the `52x32dp` track, touch halo padding, and optional `bodyLarge` label.
    @Override
    public LayoutMetrics measure(ToggleSwitchWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), tokens(c).typography().bodyLarge());
        float inline = c.label().isEmpty() ? 60f : 68f + advance(c, caption, c.label());
        float block = c.theme().density() == Density.COMPACT ? 40f : 48f;
        return measureBox(c, limits, inline, block);
    }

    /// Resolves the unchecked track fill color.
    private static Color uncheckedTrackFill(ToggleSwitchWidget c) {
        var colors = tokens(c).colors();
        return c.isEffectivelyDisabled()
                ? withAlpha(colors.surfaceContainerHighest(), 0.12f)
                : colors.surfaceContainerHighest();
    }

    /// Resolves the checked track fill color.
    private static Color checkedTrackFill(ToggleSwitchWidget c) {
        var colors = tokens(c).colors();
        return c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), 0.12f)
                : colors.primary();
    }

    /// Resolves the unchecked thumb fill color.
    private static Color uncheckedThumbFill(ToggleSwitchWidget c, boolean engaged) {
        var colors = tokens(c).colors();
        return c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), 0.38f)
                : engaged ? colors.onSurfaceVariant() : colors.outline();
    }

    /// Resolves the checked thumb fill color.
    private static Color checkedThumbFill(ToggleSwitchWidget c, boolean engaged) {
        var colors = tokens(c).colors();
        return c.isEffectivelyDisabled()
                ? colors.surface()
                : engaged ? colors.primaryContainer() : colors.onPrimary();
    }

    /// Resolves the checkmark ink color.
    private static Color checkInk(ToggleSwitchWidget c) {
        var colors = tokens(c).colors();
        return c.isEffectivelyDisabled()
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.primary();
    }

    /// Reports whether the thumb is hovered, focused, or pressed.
    private static boolean isEngaged(ToggleSwitchWidget c) {
        return c.hasPseudoState(PseudoState.HOVERED)
                || c.hasPseudoState(PseudoState.FOCUS_VISIBLE)
                || c.hasPseudoState(PseudoState.PRESSED);
    }

    /// Paints the MD3 pill track, live drag/fallback interpolated thumb, caption, and focus ring.
    @Override
    public void paint(ToggleSwitchWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean offloaded = c.usesIndependentComposition();

        var track = slot(c, box, 4f, 52f, 32f);
        var shape = c.partShape(TRACK, rounded(track, 16f));
        Color uncheckedTrack = uncheckedTrackFill(c);
        Color checkedTrack = checkedTrackFill(c);
        var edgeDefault = disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.outline();

        if (offloaded) {
            // Paint static unchecked base so Layer 0 crossfades the checked track smoothly over it.
            canvas.fillRoundedRect(shape, c.partBrush(TRACK, uncheckedTrack));
            c.paintPartBorder(TRACK, canvas, shape, 2f, edgeDefault);
        } else {
            float t = Math.clamp(c.thumbPosition(), 0f, 1f);
            Color blendedTrack = uncheckedTrack.lerpOklab(checkedTrack, t);
            canvas.fillRoundedRect(shape, c.partBrush(TRACK, blendedTrack));
            if (t < 0.999f) {
                c.paintPartBorder(TRACK, canvas, shape, 2f * (1f - t), withAlpha(edgeDefault, 1f - t));
            }
            float diameter;
            if (c.isDragging()) {
                diameter = pressed ? 28f : (16f + 8f * t);
            } else {
                float targetDiameter = pressed ? 28f : (16f + 8f * t);
                diameter = feedback.spring("diameter").animateTo(c, targetDiameter, tokens.motion().fastSpatial());
            }
            var thumb = slot(c, track, 16f + 20f * t - diameter / 2f, diameter, diameter);
            paintHalo(c, canvas, thumb, t);
            boolean engaged = isEngaged(c);
            Color blendedThumb = uncheckedThumbFill(c, engaged).lerpOklab(checkedThumbFill(c, engaged), t);
            c.paintPartCircle(THUMB, canvas, thumb, blendedThumb, 0f, colors.outline(), null);
            if (t > 0.01f) {
                float iconEdge = 16f * (0.5f + 0.5f * t);
                var iconBox = new Rect(thumb.centerX() - iconEdge / 2f, thumb.centerY() - iconEdge / 2f,
                        iconEdge, iconEdge);
                drawCheckmark(canvas, iconBox, withAlpha(checkInk(c), t), 1.8f);
            }
        }

        var labelInk = c.partInk(LABEL, disabled
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.onSurface());
        canvas.withClip(box, clip -> text(c, clip, box, 68f, caption, labelInk));
        outerFocusRing(c, canvas, box, track, 16f, null, tokens);
    }

    /// Centers the circular state layer on the handle, extending beyond the track.
    private void paintHalo(ToggleSwitchWidget c, Canvas canvas, Rect thumb, float checkedMix) {
        if (c.isEffectivelyDisabled()) return;
        var colors = tokens(c).colors();
        var halo = new Rect(thumb.centerX() - 20f, thumb.centerY() - 20f, 40f, 40f);
        var color = colors.onSurface().lerpOklab(colors.primary(), Math.clamp(checkedMix, 0f, 1f));
        feedback.halo(c, canvas, halo, color,
                c.hasPseudoState(PseudoState.HOVERED), c.hasPseudoState(PseudoState.FOCUS_VISIBLE),
                c.hasPseudoState(PseudoState.PRESSED), null);
    }

    /// Builds a transform track reusing {@code base}'s slide/scale/pivot channels under a unique slot ID.
    private static MotionTransformTrack rebindSlot(long slotId, MotionTransformTrack base) {
        return new MotionTransformTrack(slotId, base.translateX(), base.translateY(),
                base.scaleX(), base.scaleY(), base.rotationRadians(), base.pivotX(), base.pivotY());
    }

    /// Lifts track overlay, halo, dual-layer thumb crossfade, and checkmark onto compositor tracks.
    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ToggleSwitchWidget c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
        boolean disabled = c.isEffectivelyDisabled();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean engaged = isEngaged(c);
        var colors = tokens(c).colors();
        var local = new Rect(0f, 0f, bounds.width(), bounds.height());
        var track = slot(c, local, 4f, 52f, 32f);
        var trackShape = c.partShape(TRACK, rounded(track, 16f));
        float maxDiameter = pressed ? 28f : 24f;
        var startThumb = slot(c, track, 16f - maxDiameter / 2f, maxDiameter, maxDiameter);
        var endThumb = slot(c, track, 36f - maxDiameter / 2f, maxDiameter, maxDiameter);
        float pivotX = bounds.x() + startThumb.centerX();
        float pivotY = bounds.y() + startThumb.centerY();

        ScalarMotion progress = c.thumbMotion(nowNanos);
        boolean alwaysOff = progress instanceof ScalarMotion.Constant(float v) && v <= 0f;
        boolean alwaysOn = progress instanceof ScalarMotion.Constant(float v) && v >= 1f;
        var binding = c.thumbCompositionBinding(endThumb.x() - startThumb.x(), endThumb.y() - startThumb.y(),
                pressed ? 1f : 16f / 24f, 1f, pivotX, pivotY, nowNanos);
        if (!(binding.transformTrack() instanceof MotionTransformTrack thumbMotion)) {
            return List.of();
        }

        var layers = new ArrayList<CompositionSubLayer>(5);
        // Layer 0: Checked track fill smoothly crossfading over the static unchecked base + border.
        if (!alwaysOff) {
            Color checkedTrack = checkedTrackFill(c);
            layers.add(new CompositionSubLayer(1,
                    canvas -> canvas.fillRoundedRect(trackShape, c.partBrush(TRACK, checkedTrack)),
                    new CompositionBinding(null, new MotionOpacityTrack(trackCheckedSlot.id(), progress))));
        }
        // Layer 1: Touch halo translating with the thumb without inheriting thumb scale.
        if (!disabled) {
            var haloTranslation = MotionTransformTrack.translation(
                    haloSlot.id(), thumbMotion.translateX(), thumbMotion.translateY());
            float haloMix = alwaysOn ? 1f : alwaysOff ? 0f : progress.sample(nowNanos);
            layers.add(new CompositionSubLayer(2,
                    canvas -> paintHalo(c, canvas, startThumb, haloMix),
                    new CompositionBinding(haloTranslation, null)));
        }
        // Layer 2: Solid unchecked thumb base avoiding background bleed during color crossfade.
        if (!alwaysOn) {
            Color baseFill = uncheckedThumbFill(c, engaged);
            layers.add(new CompositionSubLayer(3,
                    canvas -> c.paintPartCircle(THUMB, canvas, startThumb, baseFill, 0f, colors.outline(), null),
                    new CompositionBinding(rebindSlot(thumbBaseSlot.id(), thumbMotion), null)));
        }
        // Layer 3: Solid checked thumb crossfading smoothly over Layer 2.
        if (!alwaysOff) {
            Color activeFill = checkedThumbFill(c, engaged);
            layers.add(new CompositionSubLayer(4,
                    canvas -> c.paintPartCircle(THUMB, canvas, startThumb, activeFill, 0f, colors.outline(), null),
                    new CompositionBinding(rebindSlot(thumbCheckedTransformSlot.id(), thumbMotion),
                            new MotionOpacityTrack(thumbCheckedOpacitySlot.id(), progress))));
        }
        // Layer 4: Checkmark fading and scaling smoothly in lockstep with the thumb.
        if (!alwaysOff) {
            Color iconInk = checkInk(c);
            var iconBox = new Rect(startThumb.centerX() - 8f, startThumb.centerY() - 8f, 16f, 16f);
            layers.add(new CompositionSubLayer(5,
                    canvas -> drawCheckmark(canvas, iconBox, iconInk, 1.8f),
                    new CompositionBinding(rebindSlot(checkIconTransformSlot.id(), thumbMotion),
                            new MotionOpacityTrack(checkIconOpacitySlot.id(), progress))));
        }
        return List.copyOf(layers);
    }
}
