package org.glavo.oruto.widgets;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.core.control.RangeSlider.*;

/// Shared horizontal track, thumb geometry and accessibility for range slider skins.
@NotNullByDefault
public interface RangeSliderSkinLayout extends ControlSkin<RangeSlider> {
    /// Track and thumb boxes in control-local coordinates.
    @NotNullByDefault
    record Geometry(Rect track, Rect lower, Rect upper) {}

    /// Natural size before applying parent constraints.
    default Size preferredSize() {
        return new Size(180f, 28f);
    }

    /// Constrains the theme's preferred dimensions.
    @Override
    default LayoutMetrics measure(RangeSlider c, LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(preferredSize());
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Resolves the physical extent on the requested writing axis.
    @Override
    default float intrinsic(RangeSlider c, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        var size = preferredSize();
        return inline != c.environment().get(Environment.WRITING_MODE).isVertical() ? size.width() : size.height();
    }

    /// Mirrors horizontal text only.
    static boolean isRtl(RangeSlider c) {
        return !c.environment().get(Environment.WRITING_MODE).isVertical()
                && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    /// Returns the geometry shared by painting and hit testing.
    default Geometry geometry(RangeSlider c, Rect area) {
        return geometry(c, area, 18f, 18f, 4f);
    }

    /// Positions handles with their centers on the usable track.
    static Geometry geometry(RangeSlider c, Rect area, float width, float height, float trackHeight) {
        float length = Math.max(0f, area.width() - width);
        var track = new Rect(area.x() + width * 0.5f, area.centerY() - trackHeight * 0.5f, length, trackHeight);
        double range = Math.max(1e-9, c.max() - c.min());
        boolean rtl = isRtl(c);
        double lo = (c.lower() - c.min()) / range;
        double hi = (c.upper() - c.min()) / range;
        float left = area.x() + (float) ((rtl ? 1.0 - lo : lo) * length);
        float right = area.x() + (float) ((rtl ? 1.0 - hi : hi) * length);
        float top = area.centerY() - height * 0.5f;
        return new Geometry(track, new Rect(left, top, width, height), new Rect(right, top, width, height));
    }

    /// Keeps the lower thumb reachable when both handles coincide at the maximum.
    @Override
    default @Unmodifiable List<SubPart> subParts(RangeSlider c, Rect area) {
        var g = geometry(c, area);
        var track = new SubPart(TRACK, g.track(), false, false, SemanticRole.GROUP, "Track", null, null, null);
        var low = new SubPart(LOWER_THUMB, g.lower(), true, true, SemanticRole.SLIDER,
                "Lower", c.min(), c.upper(), c.lower());
        var high = new SubPart(UPPER_THUMB, g.upper(), true, true, SemanticRole.SLIDER,
                "Upper", c.lower(), c.max(), c.upper());
        return c.lower() == c.upper() && c.upper() >= c.max()
                ? List.of(track, high, low) : List.of(track, low, high);
    }
}
