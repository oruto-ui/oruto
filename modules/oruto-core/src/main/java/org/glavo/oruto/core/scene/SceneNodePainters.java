package org.glavo.oruto.core.scene;

import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.internal.PrimaryPainters;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.text.TextLayoutResult;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless dispatch from {@link Widget#recordPrimaryPaint(Rect, float, boolean)} and {@link PrimaryPainter}.
@NotNullByDefault
final class SceneNodePainters {
    /// Transparent zero-radius shadow substituted on e-paper displays.
    static final Shadow NO_SHADOW = PrimaryPainters.NO_SHADOW;

    /// Utility holder only.
    private SceneNodePainters() {}

    /// Resolves the widget's primary painter in local coordinates without hardcoded type switching.
    static @Nullable Consumer<Canvas> drawing(Widget widget, Rect bounds, float scale, boolean ePaper) {
        var area = new Rect(0, 0, bounds.width(), bounds.height());
        @Nullable var primary = widget.recordPrimaryPaint(area, scale, ePaper);
        if (primary != null) return primary;
        if (widget instanceof PrimaryPainter painter) {
            return PrimaryPainters.primary(painter, area);
        }
        return null;
    }

    /// Creates a foreground inset-shadow and border painter rendered above clipped children.
    static Consumer<Canvas> foregroundDecoration(RoundedRect shape, Shadow shadow, float width, Color border) {
        return PrimaryPainters.foregroundDecoration(shape, shadow, width, border);
    }

    /// Creates a painter drawing one or two spaced copies of a single-line marquee layout.
    static Consumer<Canvas> marqueeText(TextLayoutResult layout, Color foreground,
                                        float baseX, float secondOffsetX, float secondOffsetY) {
        return PrimaryPainters.marqueeText(layout, foreground, baseX, secondOffsetX, secondOffsetY);
    }
}
