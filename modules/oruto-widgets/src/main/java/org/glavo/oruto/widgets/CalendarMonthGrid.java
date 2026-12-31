package org.glavo.oruto.widgets;

import java.time.Month;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// 3x4 quick-picker selecting any month within the currently displayed year for {@link CalendarWidget}.
@NotNullByDefault
final class CalendarMonthGrid extends ThemedControl<CalendarMonthGrid> {
    /// Owning calendar.
    private final CalendarWidget owner;

    /// Creates the 12-month quick-picker grid.
    CalendarMonthGrid(CalendarWidget owner) {
        super(new Behavior(), new Skin());
        this.owner = owner;
        semanticName("Months");
        touchSlopEnabled(false);
        style(s -> s.cursor(CursorShape.POINTER));
        onNavigation(org.glavo.oruto.core.input.EventPhase.AT_TARGET, cx -> {
            if (owner.isEffectivelyDisabled() || !cx.event().isPressedOrRepeat()) return;
            var current = owner.displayedMonth.peek();
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            switch (cx.event().action()) {
                case CANCEL -> owner.monthPickerOpen.set(false);
                case CONFIRM -> Behavior.pickMonth(this, current.getMonthValue());
                case LEFT -> owner.displayedMonth.set(current.plusMonths(rtl ? 1 : -1));
                case RIGHT -> owner.displayedMonth.set(current.plusMonths(rtl ? -1 : 1));
                case UP -> owner.displayedMonth.set(current.minusMonths(3));
                case DOWN -> owner.displayedMonth.set(current.plusMonths(3));
                case PAGE_PREV -> owner.displayedMonth.set(current.minusYears(1));
                case PAGE_NEXT -> owner.displayedMonth.set(current.plusYears(1));
                default -> { return; }
            }
            cx.preventDefault();
            cx.stopPropagation();
        });
    }

    /// Watches displayed year/month.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(owner.displayedMonth::get);
    }

    /// Exposes grid semantics.
    @Override public SemanticRole semanticRole() { return SemanticRole.GRID; }

    /// Computes one cell rect in the 3x4 matrix respecting RTL mirroring.
    Rect cellRect(Rect box, int index) {
        int row = index / 3;
        int col = index % 3;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        int visualCol = rtl ? 2 - col : col;
        float cw = box.width() / 3f;
        float ch = box.height() / 4f;
        return new Rect(box.x() + visualCol * cw, box.y() + row * ch, cw, ch);
    }

    /// Schedules focus restoration back to the day grid after month selection.
    void restoreDayGridFocus() {
        runtime().scheduleAfterCommit(owner::focusGrid);
    }

    /// Shapes month label text using the inherited font chain.
    @Nullable TextLayoutResult shapeText(String text, float fontSize, float weight) {
        return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, weight);
    }

    /// Handles pointer and keyboard selection inside the 12-month quick picker.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<CalendarMonthGrid> {
        /// Selects a month and switches back to the day grid.
        @Override public void pointer(CalendarMonthGrid c, RoutedEventContext<PointerEvent> cx) {
            if (cx.event().action() != PointerAction.DOWN || cx.event().button() > 1 || c.owner.isEffectivelyDisabled()) {
                return;
            }
            @Nullable var part = cx.targetPartId();
            int index = part == null ? -1 : CalendarWidget.MONTH_PARTS.indexOf(part);
            if (index >= 0) {
                pickMonth(c, index + 1);
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Closes the month picker on Escape or steps months with arrows.
        @Override public void key(CalendarMonthGrid c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            var current = c.owner.displayedMonth.peek();
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            switch (cx.event().physicalKey()) {
                case ESCAPE -> c.owner.monthPickerOpen.set(false);
                case ENTER, SPACE -> pickMonth(c, current.getMonthValue());
                case LEFT -> c.owner.displayedMonth.set(current.plusMonths(rtl ? 1 : -1));
                case RIGHT -> c.owner.displayedMonth.set(current.plusMonths(rtl ? -1 : 1));
                case UP -> c.owner.displayedMonth.set(current.minusMonths(3));
                case DOWN -> c.owner.displayedMonth.set(current.plusMonths(3));
                default -> { return; }
            }
            cx.preventDefault();
        }

        /// Selects a month via assistive action.
        @Override public boolean perform(CalendarMonthGrid c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || part == null || c.owner.isEffectivelyDisabled()) return false;
            int index = CalendarWidget.MONTH_PARTS.indexOf(part);
            if (index < 0) return false;
            pickMonth(c, index + 1);
            return true;
        }

        /// Commits the chosen month and returns focus to the day grid.
        private static void pickMonth(CalendarMonthGrid c, int monthValue) {
            YearMonth next = YearMonth.of(c.owner.displayedMonth.peek().getYear(), monthValue);
            c.owner.displayedMonth.set(next);
            int day = Math.min(c.owner.focusedDate.peek().getDayOfMonth(), next.lengthOfMonth());
            c.owner.focusedDate.set(next.atDay(day));
            c.owner.monthPickerOpen.set(false);
            c.restoreDayGridFocus();
        }
    }

    /// Renders the 3x4 localized month grid at the exact same height as the 6x7 day grid.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<CalendarMonthGrid> {
        /// Matches the fixed day grid dimensions so toggling never resizes the popover.
        @Override public LayoutMetrics measure(CalendarMonthGrid c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(CalendarWidget.GRID_W, CalendarWidget.GRID_H));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Exposes all 12 months as clickable subparts.
        @Override public @Unmodifiable List<SubPart> subParts(CalendarMonthGrid c, Rect bounds) {
            Locale locale = c.owner.activeLocale();
            var parts = new ArrayList<SubPart>(12);
            for (int i = 0; i < 12; i++) {
                String name = Month.of(i + 1).getDisplayName(TextStyle.FULL_STANDALONE, locale);
                parts.add(new SubPart(CalendarWidget.MONTH_PARTS.get(i), c.cellRect(bounds, i), false, false,
                        SemanticRole.GRID_CELL, name, null, null, null));
            }
            return List.copyOf(parts);
        }

        /// Draws month pills with active highlight.
        @Override public void paint(CalendarMonthGrid c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            Locale locale = c.owner.activeLocale();
            int currentMonth = c.owner.displayedMonth.peek().getMonthValue();
            for (int i = 0; i < 12; i++) {
                Rect cell = c.cellRect(box, i).inset(4f, 6f);
                boolean selected = (i + 1) == currentMonth;
                boolean hover = (c.partPseudoStateMask(CalendarWidget.MONTH_PARTS.get(i)) & PseudoState.HOVERED.mask()) != 0;
                RoundedRect pill = RoundedRect.of(cell.x(), cell.y(), cell.width(), cell.height(), 6f);
                if (selected) canvas.fillRoundedRect(pill, Brush.solid(p.accent()));
                else if (hover) canvas.fillRoundedRect(pill, Brush.solid(p.surfaceHover()));
                String name = Month.of(i + 1).getDisplayName(TextStyle.SHORT_STANDALONE, locale);
                var label = c.shapeText(name, c.theme().fontSize(ControlSize.M), selected ? 600f : 400f);
                if (label != null) {
                    canvas.drawGlyphRuns(label.glyphRuns(),
                            cell.centerX() - label.extent().width() * 0.5f,
                            cell.centerY() - label.extent().height() * 0.5f,
                            Brush.solid(selected ? p.onAccent() : p.textPrimary()));
                }
            }
        }
    }
}
