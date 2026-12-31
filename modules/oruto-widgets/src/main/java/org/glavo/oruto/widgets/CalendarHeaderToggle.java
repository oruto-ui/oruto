package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Clickable month/year header toggling the 12-month quick picker inside {@link CalendarWidget}.
@NotNullByDefault
final class CalendarHeaderToggle extends FormControl<CalendarHeaderToggle> {
    /// Owning calendar.
    private final CalendarWidget owner;

    /// Creates the header button.
    CalendarHeaderToggle(CalendarWidget owner) {
        super(new Skin());
        this.owner = owner;
        semanticName("Select month");
        style(s -> s.cursor(CursorShape.POINTER));
    }

    /// Watches displayed month and picker toggle state.
    @Override protected void onMount() {
        super.onMount();
        watchLayout(() -> {
            owner.displayedMonth.get();
            owner.monthPickerOpen.get();
        });
    }

    /// Exposes button role.
    @Override public SemanticRole semanticRole() { return SemanticRole.BUTTON; }

    /// Reports current month/year caption.
    @Override public String semanticName() { return owner.headerLabel(); }

    /// Toggles between day grid and 12-month quick picker.
    @Override void activate(@Nullable PartId part) {
        if (owner.isEffectivelyDisabled()) return;
        owner.monthPickerOpen.set(!owner.monthPickerOpen.peek());
    }

    /// Shapes header text using the inherited font chain.
    @Nullable TextLayoutResult shapeText(String text, float fontSize, float weight) {
        return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, weight);
    }

    /// Renders the centered month/year toggle caption.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<CalendarHeaderToggle> {
        /// Reserves a full control-height header label.
        @Override public LayoutMetrics measure(CalendarHeaderToggle c, LayoutContext cx, BoxConstraints limits) {
            var label = c.shapeText(c.owner.headerLabel(), c.theme().fontSize(ControlSize.M), 600f);
            float w = label == null ? 96f : label.extent().width() + 20f;
            var size = limits.constrain(new Size(w, c.theme().height(ControlSize.S)));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws hover surface and centered text.
        @Override public void paint(CalendarHeaderToggle c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            boolean hover = !c.owner.isEffectivelyDisabled() && c.state(PseudoState.HOVERED);
            if (hover) {
                canvas.fillRoundedRect(RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6f),
                        Brush.solid(p.surfaceHover()));
            }
            var label = c.shapeText(c.owner.headerLabel(), c.theme().fontSize(ControlSize.M), 600f);
            if (label != null) {
                canvas.drawGlyphRuns(label.glyphRuns(),
                        box.centerX() - label.extent().width() * 0.5f,
                        box.centerY() - label.extent().height() * 0.5f,
                        Brush.solid(c.owner.isEffectivelyDisabled() ? p.textDisabled() : p.textPrimary()));
            }
            c.ring(canvas, box, 6f, null);
        }
    }
}
