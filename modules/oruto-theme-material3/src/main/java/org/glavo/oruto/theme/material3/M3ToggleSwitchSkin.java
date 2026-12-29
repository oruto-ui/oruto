package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.IndependentCompositionSkin;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.ToggleSwitch.*;

/// Material Design 3 `52x32dp` switch with compositor-offloaded thumb slide and checked vector icon.
@NotNullByDefault
final class M3ToggleSwitchSkin extends M3InteractiveSkin<ToggleSwitch> implements IndependentCompositionSkin {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    /// Reserves the `52x32dp` track, touch halo padding, and optional label.
    @Override
    public LayoutMetrics measure(ToggleSwitch c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), ControlSize.M, 400);
        float inline = c.label().isEmpty() ? 60f : 68f + advance(c, caption, c.label());
        return measureBox(c, limits, inline, Math.max(40f, height(c.theme(), ControlSize.M)));
    }

    /// Paints the MD3 pill track, optional fallback thumb, caption, and focus ring.
    @Override
    public void paint(ToggleSwitch c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean checked = c.checked();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);

        var track = slot(c, box, 4f, 52f, 32f);
        var shape = c.partShape(TRACK, rounded(track, 16f));
        var trackDefault = checked
                ? (disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.primary())
                : (disabled ? withAlpha(colors.surfaceContainerHighest(), 0.12f) : colors.surfaceContainerHighest());
        canvas.fillRoundedRect(shape, c.partBrush(TRACK, trackDefault));
        var edgeDefault = disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.outline();
        c.paintPartBorder(TRACK, canvas, shape, checked ? 0f : 2f, edgeDefault);

        if (!disabled) feedback.paint(c, canvas, box, shape, checked ? colors.onPrimary() : colors.onSurface(),
                c.hasPseudoState(PseudoState.HOVERED), c.hasPseudoState(PseudoState.FOCUSED), pressed, null);
        if (!c.usesIndependentComposition()) {
            float pos = c.thumbPosition();
            float diameter = pressed ? 28f : (16f + 8f * pos);
            float centerStart = 16f + 20f * pos;
            var thumb = slot(c, track, centerStart - diameter / 2f, diameter, diameter);
            var thumbFill = checked
                    ? (disabled ? colors.surface() : colors.onPrimary())
                    : (disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.outline());
            c.paintPartCircle(THUMB, canvas, thumb, thumbFill, 0f, colors.outline(), null);
            if (checked) {
                var iconInk = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.onPrimaryContainer();
                drawCheckmark(canvas, thumb.inset(diameter * 0.22f, diameter * 0.22f), iconInk, 1.8f);
            }
        }

        var labelInk = c.partInk(LABEL, disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.onSurface());
        canvas.withClip(box, clip -> text(c, clip, box, 68f, caption, labelInk));
        focusRing(c, canvas, box, track, 16f, null, tokens);
    }

    /// Lifts the sliding, growing MD3 thumb onto an independent compositor transform layer.
    @Override
    public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
            ToggleSwitch c, Rect bounds, float scale, long nowNanos) {
        if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean checked = c.checked();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);

        var local = new Rect(0f, 0f, bounds.width(), bounds.height());
        var track = slot(c, local, 4f, 52f, 32f);
        float maxDiameter = pressed ? 28f : 24f;
        var startThumb = slot(c, track, 16f - maxDiameter / 2f, maxDiameter, maxDiameter);
        var endThumb = slot(c, track, 36f - maxDiameter / 2f, maxDiameter, maxDiameter);
        float pivotX = bounds.x() + startThumb.centerX();
        float pivotY = bounds.y() + startThumb.centerY();

        var thumbFill = checked
                ? (disabled ? colors.surface() : colors.onPrimary())
                : (disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.outline());
        var borderColor = colors.outline();
        var iconInk = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.onPrimaryContainer();
        float fromScale = pressed ? 1f : (16f / 24f);
        return List.of(new CompositionSubLayer(1, canvas -> {
            c.paintPartCircle(THUMB, canvas, startThumb, thumbFill, 0f, borderColor, null);
            if (checked) {
                drawCheckmark(canvas, startThumb.inset(maxDiameter * 0.22f, maxDiameter * 0.22f), iconInk, 1.8f);
            }
        }, c.thumbCompositionBinding(endThumb.x() - startThumb.x(), endThumb.y() - startThumb.y(),
                fromScale, 1f, pivotX, pivotY, nowNanos)));
    }
}
