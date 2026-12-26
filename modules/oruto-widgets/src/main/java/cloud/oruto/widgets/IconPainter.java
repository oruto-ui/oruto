package cloud.oruto.widgets;

import org.jetbrains.annotations.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.scene.Canvas;

/// Paints a custom icon within the supplied logical bounds.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface IconPainter {
    /// Draws with the button's current foreground and stroke.
    void paint(Canvas canvas, Rect bounds, Color tint, float strokeWidth);
}
