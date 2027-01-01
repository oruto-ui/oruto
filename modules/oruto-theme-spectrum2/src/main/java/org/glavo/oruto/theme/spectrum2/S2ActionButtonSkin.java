package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.span;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Pill command with compact rounded corners for quiet actions.
@NotNullByDefault
final class S2ActionButtonSkin implements ControlSkin<ActionButtonWidget> {
    /// Retained text for the current label and density.
    private @Nullable TextLayoutResult caption;

    /// Reserves equal end padding including space for both icons.
    @Override public LayoutMetrics measure(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), c.size(), 600);
        float height = c.theme().height(c.size());
        float width = span(advance(c, caption, c.label()), c.leadingIcon(), c.trailingIcon(), c.theme().fontSize(c.size()) + 2, ICON_GAP);
        return measureBox(c, limits, Math.max(height, width + 2 * c.theme().padding(c.size())), height);
    }

    /// Keeps a disclosure arrow synchronized with the expanded state.
    @Override public void paint(ActionButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        float radius = c.controlStyle() == ControlStyle.QUIET ? 8 : thickness(c, box) / 2;
        var ink = command(c, canvas, box, radius, c.variant(), c.controlStyle(), false);
        @Nullable var leading = (c.semanticFlags(null) & SemanticFlag.EXPANDED.mask()) != 0
                ? StandardIcon.CHEVRON_DOWN : c.leadingIcon();
        content(c, canvas, box, caption, leading, c.trailingIcon(), c.theme().fontSize(c.size()) + 2, ICON_GAP, ICON_STROKE, ink);
        focus(c, canvas, box, box, radius, null);
    }
}
