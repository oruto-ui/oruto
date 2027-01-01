package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;

/// Windows 11 pill ToggleSwitch (`40×20dp`, subtle horizontal stretch on press, full part-style parity).
@NotNullByDefault
final class Fluent2ToggleSwitchSkin implements ControlSkin<ToggleSwitchWidget> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public LayoutMetrics measure(ToggleSwitchWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), ControlSize.M, 400);
        float labelW = c.label().isEmpty() ? 0f : 8f + advance(c, caption, c.label());
        return measureBox(c, limits, 40f + labelW, Math.max(20f, c.theme().height(ControlSize.M)));
    }

    @Override
    public void paint(ToggleSwitchWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean disabled = c.isEffectivelyDisabled();
        boolean on = c.visualChecked();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);

        var trackRect = slot(c, box, 0f, 40f, 20f);
        var track = c.partShape(ToggleSwitchWidget.TRACK, RoundedRect.of(trackRect, CornerRadii.all(10f)));
        Color trackFill = disabled ? (on ? p.textDisabled() : p.surfaceSubtle())
                : on ? (pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent())
                : pressed ? p.surfaceActive() : hovered ? p.surfaceHover() : p.surface();
        canvas.fillRoundedRect(track, c.partBrush(ToggleSwitchWidget.TRACK, trackFill));
        c.paintPartBorder(ToggleSwitchWidget.TRACK, canvas, track, on ? 0f : 1f,
                disabled ? p.borderSubtle() : hovered ? p.textPrimary() : p.borderStrong());

        // Subtle Windows 11 horizontal pill stretch while pressed.
        float thumbH = pressed ? 12f : hovered ? 14f : 12f;
        float thumbW = pressed ? 16f : thumbH;
        float thumbX = on ? trackRect.maxX() - 4f - thumbW : trackRect.x() + 4f;
        var thumbRect = new Rect(thumbX, trackRect.centerY() - thumbH * 0.5f, thumbW, thumbH);
        Color thumbColor = disabled ? (on ? p.surface() : p.textDisabled())
                : on ? p.onAccent() : p.textSecondary();
        if (pressed) {
            canvas.fillRoundedRect(c.partShape(ToggleSwitchWidget.THUMB, rounded(thumbRect, thumbH * 0.5f)),
                    c.partBrush(ToggleSwitchWidget.THUMB, thumbColor));
        } else {
            c.paintPartCircle(ToggleSwitchWidget.THUMB, canvas, thumbRect, thumbColor, 0f, p.border(), null);
        }

        if (caption != null) {
            Color ink = c.partInk(ToggleSwitchWidget.LABEL, disabled ? p.textDisabled() : p.textPrimary());
            canvas.withClip(box, clip -> text(c, clip, box, 48f, caption, ink));
        }
        focus(c, canvas, trackRect, 10f, null);
    }
}
