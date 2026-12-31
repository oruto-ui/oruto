package org.glavo.oruto.theme.spectrum2;

import java.util.List;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.core.control.RangeSlider.*;
import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;

/// Spectrum 2 RangeSlider with rounded track and bordered circular handles.
@NotNullByDefault
final class S2RangeSliderSkin implements ControlSkin<RangeSlider> {
    @Override
    public LayoutMetrics measure(RangeSlider c, LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(180f, 28f));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public float intrinsic(RangeSlider c, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return inline != c.environment().get(Environment.WRITING_MODE).isVertical() ? 180f : 28f;
    }

    private static boolean isRtl(RangeSlider c) {
        return !c.environment().get(Environment.WRITING_MODE).isVertical()
                && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(RangeSlider c, Rect area) {
        float half = 9f;
        float span = Math.max(0f, area.width() - half * 2f);
        double range = Math.max(1e-9, c.max() - c.min());
        boolean rtl = isRtl(c);
        double loFrac = (c.lower() - c.min()) / range;
        double hiFrac = (c.upper() - c.min()) / range;
        float loX = (float) ((rtl ? 1.0 - loFrac : loFrac) * span);
        float hiX = (float) ((rtl ? 1.0 - hiFrac : hiFrac) * span);
        float top = area.centerY() - half;
        var trackPart = new SubPart(TRACK, new Rect(half, area.centerY() - 2f, span, 4f),
                false, false, SemanticRole.GROUP, "Track", null, null, null);
        var lowPart = new SubPart(LOWER_THUMB, new Rect(loX, top, half * 2f, half * 2f),
                true, true, SemanticRole.SLIDER, "Lower", c.min(), c.upper(), c.lower());
        var highPart = new SubPart(UPPER_THUMB, new Rect(hiX, top, half * 2f, half * 2f),
                true, true, SemanticRole.SLIDER, "Upper", c.lower(), c.max(), c.upper());
        if (c.lower() == c.upper() && c.upper() >= c.max()) {
            return List.of(trackPart, highPart, lowPart);
        }
        return List.of(trackPart, lowPart, highPart);
    }

    @Override
    public void paint(RangeSlider c, Canvas canvas, Rect area, float scale) {
        if (area.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean disabled = c.isDisabled();
        var parts = subParts(c, area);
        var rail = parts.getFirst().localBounds();
        var low = parts.get(1).id() == LOWER_THUMB ? parts.get(1).localBounds() : parts.get(2).localBounds();
        var high = parts.get(1).id() == UPPER_THUMB ? parts.get(1).localBounds() : parts.get(2).localBounds();

        canvas.fillRoundedRect(RoundedRect.of(rail, CornerRadii.all(2f)), Brush.solid(p.border()));
        float activeLeft = Math.min(low.centerX(), high.centerX());
        float activeWidth = Math.abs(high.centerX() - low.centerX());
        if (activeWidth > 0f) {
            var activeRect = new Rect(activeLeft, rail.y(), activeWidth, rail.height());
            canvas.fillRoundedRect(RoundedRect.of(activeRect, CornerRadii.all(2f)),
                    Brush.solid(disabled ? p.textDisabled() : p.accent()));
        }

        paintHandle(c, canvas, LOWER_THUMB, low, p, disabled, theme.metrics().focusRingWidth());
        paintHandle(c, canvas, UPPER_THUMB, high, p, disabled, theme.metrics().focusRingWidth());
    }

    private static void paintHandle(RangeSlider c, Canvas canvas, PartId part, Rect bounds,
                                    ThemePalette p, boolean disabled, float focusWidth) {
        int mask = c.partPseudoStateMask(part);
        boolean off = disabled || c.isPartDisabled(part) || (mask & PseudoState.DISABLED.mask()) != 0;
        boolean hovered = !off && (mask & PseudoState.HOVERED.mask()) != 0;
        boolean pressed = !off && (mask & PseudoState.PRESSED.mask()) != 0;
        boolean focused = !off && (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0;

        float radius = bounds.height() * 0.5f;
        canvas.fillCircle(bounds.centerX(), bounds.centerY(), radius, Brush.solid(p.surfaceElevated()));
        float strokeWidth = pressed ? 3f : hovered ? 2.5f : 2f;
        var stroke = off ? p.textDisabled() : pressed ? p.accentActive() : hovered ? p.accentHover() : p.borderStrong();
        border(canvas, bounds, radius, strokeWidth, stroke);
        if (focused) {
            border(canvas, bounds.outset(2f, 2f), radius + 2f, focusWidth, p.focusRing());
        }
    }
}
