package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.IconButtonShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.pickOnColor;
import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.tone;

/// Square or circular icon action with a trailing notification.
@NotNullByDefault
final class S2IconButtonSkin implements ControlSkin<IconButtonWidget> {
    /// Keeps the target square at the requested density.
    @Override public LayoutMetrics measure(IconButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        float side = c.theme().height(c.size());
        return measureBox(c, limits, side, side);
    }

    /// Centers the supplied painter and caps notification counts at 99+.
    @Override public void paint(IconButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float side = Math.min(box.width(), box.height());
        var square = box.inset((box.width() - side) / 2, (box.height() - side) / 2);
        float radius = c.shape() == IconButtonShape.CIRCLE ? side / 2 : 8;
        var ink = command(c, canvas, square, radius, c.variant(), c.controlStyle(), c.isSelected());
        float inset = Math.max(0, (side - c.theme().fontSize(c.size()) - 2) / 2);
        c.painter().paint(canvas, square.inset(inset, inset), ink, 1.6f);
        focus(c, canvas, box, square, radius, null);

        int count = c.badgeCount();
        if (count <= 0 && !c.hasBadgeDot()) return;
        @Nullable var text = count > 0 ? c.shapeText(count > 99 ? "99+" : Integer.toString(count),
                600, WritingMode.HORIZONTAL_TB, 10) : null;
        float height = count > 0 ? 14 : 8;
        float width = text == null ? height : Math.max(height, text.extent().width() + 6);
        var pill = new Rect(c.isRtlHorizontal() ? square.x() : square.maxX() - width, square.y(), width, height);
        var p = c.theme().palette();
        var fill = c.isEffectivelyDisabled() ? p.textDisabled() : tone(c.badgeTone(), p);
        canvas.fillRoundedRect(rounded(pill.outset(1, 1), height / 2 + 1), Brush.solid(p.surface()));
        canvas.fillRoundedRect(rounded(pill, height / 2), Brush.solid(fill));
        centered(canvas, pill, text, pickOnColor(fill));
    }
}
