package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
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
import org.glavo.oruto.widgets.PinInputWidget;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 outlined/filled rounded cell skin for {@link PinInputWidget}.
@NotNullByDefault
final class M3PinInputSkin implements ControlSkin<PinInputWidget> {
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
        var tokens = Material3Tokens.from(c.environment());
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        PinInputWidget.paintCells(c, canvas, box,
                disabled ? colors.surfaceContainerLow() : colors.surfaceContainerHighest(),
                disabled ? colors.outlineVariant() : colors.outline(),
                colors.primary(),
                colors.error(),
                disabled ? Color.of(colors.onSurface().space(), colors.onSurface().c0(),
                        colors.onSurface().c1(), colors.onSurface().c2(), 0.38f) : colors.onSurface(),
                colors.onSurfaceVariant(),
                tokens.shapes().medium(),
                false);
    }
}
