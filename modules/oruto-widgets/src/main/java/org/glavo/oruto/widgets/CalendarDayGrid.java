package org.glavo.oruto.widgets;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartDisplayListCache;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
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

/// Fixed 6x7 day matrix with roving focus and full WAI-ARIA keyboard navigation for {@link CalendarWidget}.
@NotNullByDefault
final class CalendarDayGrid extends ThemedControl<CalendarDayGrid> {
    /// Owning calendar.
    private final CalendarWidget owner;

    /// Creates the fixed 42-cell grid.
    CalendarDayGrid(CalendarWidget owner) {
        super(new Behavior(), new Skin());
        this.owner = owner;
        semanticName("Calendar");
        touchSlopEnabled(false);
        style(s -> s.cursor(CursorShape.POINTER));
        onNavigation(org.glavo.oruto.core.input.EventPhase.AT_TARGET, cx -> {
            if (owner.isEffectivelyDisabled() || !cx.event().isPressedOrRepeat()) return;
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            LocalDate current = owner.focusedDate();
            @Nullable LocalDate next = switch (cx.event().action()) {
                case LEFT -> current.plusDays(rtl ? 1 : -1);
                case RIGHT -> current.plusDays(rtl ? -1 : 1);
                case UP -> current.minusDays(7);
                case DOWN -> current.plusDays(7);
                case PAGE_PREV -> current.minusMonths(1);
                case PAGE_NEXT -> current.plusMonths(1);
                case CONFIRM -> {
                    owner.selectDate(current);
                    cx.preventDefault();
                    cx.stopPropagation();
                    yield null;
                }
                default -> null;
            };
            if (next != null) {
                owner.focusDate(next);
                if (owner.rangeAnchor != null) owner.hoverDate = next;
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
    }

    /// Subscribes repaint and semantic refresh to calendar signals.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            owner.displayedMonth.get();
            owner.dateSource.get();
            owner.rangeSource.get();
        });
    }

    /// Exposes grid role.
    @Override public SemanticRole semanticRole() { return SemanticRole.GRID; }

    /// Single tab stop on the grid root; arrows rove across dates.
    @Override public boolean isTabStop(@Nullable PartId part) { return part == null; }

    /// Reports disabled date cells to hit testing and assistive technologies.
    @Override public boolean isPartDisabled(PartId part) {
        int index = CalendarWidget.CELL_PARTS.indexOf(part);
        return index >= 0 && owner.isDateDisabled(owner.dateAt(index));
    }

    /// Exposes selected state on individual day cells.
    @Override public int semanticFlags(@Nullable PartId part) {
        if (part == null) return 0;
        int index = CalendarWidget.CELL_PARTS.indexOf(part);
        if (index < 0) return 0;
        LocalDate date = owner.dateAt(index);
        boolean selected = owner.rangeMode
                ? owner.rangeSource.peek() != null
                        && (date.equals(owner.rangeSource.peek().start()) || date.equals(owner.rangeSource.peek().end()))
                : date.equals(owner.dateSource.peek());
        return selected ? SemanticFlag.SELECTED.mask() : 0;
    }

    /// Returns cumulative cell recordings performed by the active skin cache.
    int recordCount() {
        return skin() instanceof Skin s ? s.partCache.recordCount() : 0;
    }

    /// Resets the diagnostic cell recording counter on the active skin cache.
    void resetRecordCount() {
        if (skin() instanceof Skin s) s.partCache.resetRecordCount();
    }

    /// Computes local cell rectangle respecting horizontal RTL mirroring.
    Rect cellRect(Rect box, int index) {
        int row = index / CalendarWidget.COLS;
        int col = index % CalendarWidget.COLS;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        int visualCol = rtl ? CalendarWidget.COLS - 1 - col : col;
        float cw = Math.max(0f, box.width() / CalendarWidget.COLS);
        float ch = Math.max(0f, (box.height() - CalendarWidget.HEADER_H) / CalendarWidget.ROWS);
        return new Rect(box.x() + visualCol * cw, box.y() + CalendarWidget.HEADER_H + row * ch, cw, ch);
    }

    /// Reports whether the cell at `index` belongs to the displayed month.
    boolean inDisplayedMonth(int index) {
        return YearMonth.from(owner.dateAt(index)).equals(owner.displayedMonth.peek());
    }

    /// Requests focus on the day grid.
    void focusSelf() {
        runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
    }

    /// Shapes day or weekday text using the inherited font chain.
    @Nullable TextLayoutResult shapeText(String text, float fontSize, float weight) {
        return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, weight);
    }

    /// Pointer hover/click and WAI-ARIA keyboard navigation for the 6x7 day grid.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<CalendarDayGrid> {
        /// Handles hover range preview and cell selection.
        @Override public void pointer(CalendarDayGrid c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            @Nullable var part = cx.targetPartId();
            int index = part == null ? -1 : CalendarWidget.CELL_PARTS.indexOf(part);
            if (e.action() == PointerAction.MOVE) {
                if (c.owner.rangeAnchor != null) {
                    @Nullable LocalDate nextHover = index >= 0 ? c.owner.dateAt(index) : null;
                    if (!Objects.equals(nextHover, c.owner.hoverDate)) {
                        c.owner.hoverDate = nextHover;
                        c.markDirty(DirtyDomain.PAINT);
                    }
                }
                return;
            }
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && index >= 0 && !c.owner.isEffectivelyDisabled()) {
                c.focusSelf();
                LocalDate date = c.owner.dateAt(index);
                if (!c.owner.isDateDisabled(date)) {
                    c.owner.selectDate(date);
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Implements roving grid arrow, Home/End, PageUp/PageDown, and Enter/Space navigation.
        @Override public void key(CalendarDayGrid c, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (e.action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            boolean shift = (e.modifiersMask() & KeyEvent.SHIFT) != 0;
            LocalDate current = c.owner.focusedDate();
            LocalDate next = switch (e.physicalKey()) {
                case LEFT -> current.plusDays(rtl ? 1 : -1);
                case RIGHT -> current.plusDays(rtl ? -1 : 1);
                case UP -> current.minusDays(7);
                case DOWN -> current.plusDays(7);
                case HOME -> {
                    DayOfWeek first = c.owner.firstDayOfWeek();
                    yield current.minusDays(Math.floorMod(current.getDayOfWeek().getValue() - first.getValue(), 7));
                }
                case END -> {
                    DayOfWeek first = c.owner.firstDayOfWeek();
                    int offset = Math.floorMod(current.getDayOfWeek().getValue() - first.getValue(), 7);
                    yield current.plusDays(6 - offset);
                }
                case PAGE_UP -> shift ? current.minusYears(1) : current.minusMonths(1);
                case PAGE_DOWN -> shift ? current.plusYears(1) : current.plusMonths(1);
                case ENTER, SPACE -> {
                    c.owner.selectDate(current);
                    cx.preventDefault();
                    yield null;
                }
                default -> null;
            };
            if (next != null) {
                c.owner.focusDate(next);
                if (c.owner.rangeAnchor != null) c.owner.hoverDate = next;
                cx.preventDefault();
            }
        }

        /// Activates a day cell via assistive technology click.
        @Override public boolean perform(CalendarDayGrid c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || part == null || c.owner.isEffectivelyDisabled()) return false;
            int index = CalendarWidget.CELL_PARTS.indexOf(part);
            if (index < 0) return false;
            LocalDate date = c.owner.dateAt(index);
            if (c.owner.isDateDisabled(date)) return false;
            c.owner.selectDate(date);
            return true;
        }
    }

    /// Draws weekday column labels, range highlight strips, endpoint pills, today ring, and roving focus ring.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<CalendarDayGrid> {
        /// Cached shaped labels keyed by text, font size, weight, and locale.
        private final HashMap<String, TextLayoutResult> labelCache = new HashMap<>();
        /// Per-cell immutable DisplayList cache enabling O(1) reuse across unchanged day cells.
        final PartDisplayListCache partCache = new PartDisplayListCache();
        /// Locale and font metrics key backing {@link #labelCache}.
        private @Nullable String cacheKey;

        @Override public void uninstall(CalendarDayGrid c) {
            partCache.clear();
        }

        /// Returns a cached shaped label for the active locale and font scale.
        private @Nullable TextLayoutResult cachedLabel(CalendarDayGrid c, String text, float fontSize,
                                                       float weight, Locale locale) {
            String key = locale.toLanguageTag() + '|' + c.environment().get(Environment.WRITING_MODE);
            if (!key.equals(cacheKey)) {
                labelCache.clear();
                cacheKey = key;
            }
            String entryKey = text + '|' + Float.floatToRawIntBits(fontSize) + '|' + Float.floatToRawIntBits(weight);
            var existing = labelCache.get(entryKey);
            if (existing != null) return existing;
            var shaped = c.shapeText(text, fontSize, weight);
            if (shaped != null) {
                if (labelCache.size() > 160) labelCache.clear();
                labelCache.put(entryKey, shaped);
            }
            return shaped;
        }

        /// Reserves the fixed 6x7 day matrix bounds.
        @Override public LayoutMetrics measure(CalendarDayGrid c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(CalendarWidget.GRID_W, CalendarWidget.GRID_H));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Exposes all 42 day cells as individually hit-testable subparts.
        @Override public @Unmodifiable List<SubPart> subParts(CalendarDayGrid c, Rect bounds) {
            var parts = new ArrayList<SubPart>(CalendarWidget.CELL_COUNT);
            for (int i = 0; i < CalendarWidget.CELL_COUNT; i++) {
                LocalDate date = c.owner.dateAt(i);
                parts.add(new SubPart(CalendarWidget.CELL_PARTS.get(i), c.cellRect(bounds, i),
                        false, false,
                        SemanticRole.GRID_CELL, date.toString(), null, null, null));
            }
            return List.copyOf(parts);
        }

        /// Paints weekday headers, range preview strip, selected day/endpoints, today indicator, and focus ring.
        @Override public void paint(CalendarDayGrid c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            Locale locale = c.owner.activeLocale();
            DayOfWeek first = c.owner.firstDayOfWeek();
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float cw = box.width() / CalendarWidget.COLS;

            partCache.prepare(c, box, scale);
            float headerFont = Math.max(10f, c.theme().fontSize(ControlSize.S) - 0.5f);
            for (int col = 0; col < CalendarWidget.COLS; col++) {
                DayOfWeek dow = first.plus(col);
                String name = dow.getDisplayName(TextStyle.NARROW_STANDALONE, locale);
                if (name.isBlank()) name = dow.getDisplayName(TextStyle.SHORT_STANDALONE, locale);
                var label = cachedLabel(c, name, headerFont, 600f, locale);
                int visualCol = rtl ? CalendarWidget.COLS - 1 - col : col;
                float cx = box.x() + visualCol * cw + cw * 0.5f;
                float cy = box.y() + CalendarWidget.HEADER_H * 0.5f;
                if (label != null) {
                    canvas.drawGlyphRuns(label.glyphRuns(),
                            cx - label.extent().width() * 0.5f,
                            cy - label.extent().height() * 0.5f,
                            Brush.solid(p.textSecondary()));
                }
            }

            LocalDate today = LocalDate.now();
            @Nullable LocalDate singleSelected = c.owner.rangeMode ? null : c.owner.dateSource.peek();
            @Nullable DateRange activeRange = null;
            if (c.owner.rangeMode) {
                if (c.owner.rangeAnchor != null) {
                    LocalDate candidate = c.owner.hoverDate != null ? c.owner.hoverDate : c.owner.rangeAnchor;
                    activeRange = DateRange.ordered(c.owner.rangeAnchor, candidate);
                } else {
                    activeRange = c.owner.rangeSource.peek();
                }
            }
            boolean gridFocused = (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            boolean disabledAll = c.owner.isEffectivelyDisabled();
            float dayFont = c.theme().fontSize(ControlSize.S);

            for (int i = 0; i < CalendarWidget.CELL_COUNT; i++) {
                final int idx = i;
                final LocalDate date = c.owner.dateAt(idx);
                final Rect cell = c.cellRect(box, idx);
                final @Nullable LocalDate finalSingleSelected = singleSelected;
                final @Nullable DateRange finalActiveRange = activeRange;
                var cellList = partCache.getOrRecord(c, CalendarWidget.CELL_PARTS.get(idx), cell, scale, target -> {
                    boolean inMonth = c.inDisplayedMonth(idx);
                    boolean cellDisabled = disabledAll || c.owner.isDateDisabled(date);
                    boolean hovered = !cellDisabled
                            && (c.partPseudoStateMask(CalendarWidget.CELL_PARTS.get(idx)) & PseudoState.HOVERED.mask()) != 0;
                    boolean isEndpoint = finalActiveRange != null
                            && (date.equals(finalActiveRange.start()) || date.equals(finalActiveRange.end()));
                    boolean isSingle = finalSingleSelected != null && date.equals(finalSingleSelected);
                    boolean selected = isSingle || isEndpoint;
                    boolean inRange = finalActiveRange != null && finalActiveRange.contains(date);
                    boolean isToday = date.equals(today);

                    if (inRange && finalActiveRange != null && !finalActiveRange.start().equals(finalActiveRange.end())) {
                        float bandY = cell.y() + 2f;
                        float bandH = Math.max(0f, cell.height() - 4f);
                        float r = bandH * 0.5f;
                        boolean isStart = date.equals(finalActiveRange.start());
                        boolean isEnd = date.equals(finalActiveRange.end());
                        CornerRadii radii = isStart
                                ? (rtl ? new CornerRadii(0, r, r, 0) : new CornerRadii(r, 0, 0, r))
                                : isEnd
                                ? (rtl ? new CornerRadii(r, 0, 0, r) : new CornerRadii(0, r, r, 0))
                                : CornerRadii.ZERO;
                        target.fillRoundedRect(RoundedRect.of(new Rect(cell.x(), bandY, cell.width(), bandH), radii),
                                Brush.solid(p.selectionFill()));
                    }

                    Rect pill = cell.inset(2f, 2f);
                    RoundedRect pillShape = RoundedRect.of(pill.x(), pill.y(), pill.width(), pill.height(), 6f);
                    if (selected) {
                        target.fillRoundedRect(pillShape, Brush.solid(cellDisabled ? p.surfaceActive() : p.accent()));
                    } else if (hovered) {
                        target.fillRoundedRect(pillShape, Brush.solid(p.surfaceHover()));
                    }
                    if (isToday && !selected) {
                        target.strokeRoundedRect(pillShape, 1f, Brush.solid(cellDisabled ? p.borderSubtle() : p.accent()));
                    }
                    if (gridFocused && date.equals(c.owner.focusedDate())) {
                        target.strokeRoundedRect(pillShape.bounds().inset(0.5f, 0.5f).width() > 0
                                        ? RoundedRect.of(pill.x() - 1f, pill.y() - 1f, pill.width() + 2f, pill.height() + 2f, 7f)
                                        : pillShape,
                                c.theme().metrics().focusRingWidth(), Brush.solid(p.focusRing()));
                    }

                    Color ink = selected
                            ? p.onAccent()
                            : cellDisabled || !inMonth
                            ? p.textDisabled()
                            : p.textPrimary();
                    String text = Integer.toString(date.getDayOfMonth());
                    var label = cachedLabel(c, text, dayFont, selected || isToday ? 600f : 400f, locale);
                    if (label != null) {
                        target.drawGlyphRuns(label.glyphRuns(),
                                cell.centerX() - label.extent().width() * 0.5f,
                                cell.centerY() - label.extent().height() * 0.5f,
                                Brush.solid(ink));
                    }
                });
                canvas.drawDisplayList(cellList);
            }
        }
    }
}
