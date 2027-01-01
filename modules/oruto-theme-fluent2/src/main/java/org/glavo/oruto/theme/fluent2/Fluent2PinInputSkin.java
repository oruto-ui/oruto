package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.PinInputWidget;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Fluent 2 / WinUI 3 bottom-accent-underline cell skin for {@link PinInputWidget}.
@NotNullByDefault
final class Fluent2PinInputSkin implements ControlSkin<PinInputWidget> {
    @Override
    public LayoutMetrics measure(PinInputWidget c, LayoutContext cx, BoxConstraints limits) {
        int groups = c.groupSize() > 0 ? Math.max(0, (c.length() - 1) / c.groupSize()) : 0;
        float w = c.length() * c.cellWidth() + Math.max(0, c.length() - 1) * c.gap() + groups * 18f;
        var size = limits.constrain(new Size(w, c.cellHeight()));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(PinInputWidget c, Rect box) {
        var parts = new SubPart[c.length()];
        for (int i = 0; i < c.length(); i++) {
            parts[i] = new SubPart(PartId.of("cell-" + i), c.cellRect(box, i), false, false,
                    SemanticRole.TEXT_FIELD, "Digit " + (i + 1), null, null, null);
        }
        return List.of(parts);
    }

    @Override
    public void paint(PinInputWidget c, Canvas canvas, Rect box, float scale) {
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean disabled = c.isEffectivelyDisabled();
        PinInputWidget.paintCells(c, canvas, box,
                disabled ? p.surfaceSubtle() : p.surface(),
                disabled ? p.borderSubtle() : p.border(),
                p.accent(),
                p.negative(),
                disabled ? p.textDisabled() : p.textPrimary(),
                p.textDisabled(),
                theme.metrics().radiusSm(),
                true);
    }
}
