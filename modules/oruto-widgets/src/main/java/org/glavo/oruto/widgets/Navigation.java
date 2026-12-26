package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import java.util.function.IntPredicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Bounded keyboard traversal and logical rectangle mapping.
@NotNullByDefault
final class Navigation {
    /// Static operations only.
    private Navigation() {}

    /// Returns -1 for an empty or wholly disabled collection.
    static int next(int count, int index, int delta, IntPredicate disabled) {
        for (int i = 0; i < count; i++) {
            index = Math.floorMod(index + delta, count);
            if (!disabled.test(index)) return index;
        }
        return -1;
    }

    /// Centers a shaped label in the allocated region.
    static void label(Canvas canvas, Rect area, @Nullable TextLayoutResult text, Color ink) {
        if (text == null || area.isEmpty()) return;
        canvas.withClip(area, c -> c.drawGlyphRuns(text.glyphRuns(),
                area.centerX() - text.extent().width() / 2,
                area.centerY() - text.extent().height() / 2, Brush.solid(ink)));
    }
}
