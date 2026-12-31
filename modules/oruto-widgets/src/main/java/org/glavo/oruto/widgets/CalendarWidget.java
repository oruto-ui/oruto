package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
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
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ThemeAppearance;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Locale-aware calendar grid supporting single-date and date-range selection with a fixed 6x7 day matrix
/// and a toggleable 12-month quick-picker.
@NotNullByDefault
public final class CalendarWidget extends Component {
    /// Number of visible weekday columns.
    static final int COLS = 7;
    /// Fixed number of visible week rows so height never jumps between months.
    static final int ROWS = 6;
    /// Total day cells rendered in the fixed grid.
    static final int CELL_COUNT = COLS * ROWS;
    /// Width of one logical day cell.
    private static final float CELL_W = 34f;
    /// Height of one logical day cell.
    private static final float CELL_H = 30f;
    /// Height of the weekday header strip.
    private static final float HEADER_H = 24f;
    /// Total grid width.
    private static final float GRID_W = COLS * CELL_W;
    /// Total grid height including weekday headers.
    private static final float GRID_H = HEADER_H + ROWS * CELL_H;
    /// Stable part identities for each cell index in the 6x7 matrix.
    private static final @Unmodifiable List<PartId> CELL_PARTS = createParts(CELL_COUNT, "day-");
    /// Stable part identities for each month cell in the 3x4 quick picker.
    private static final @Unmodifiable List<PartId> MONTH_PARTS = createParts(12, "month-");

    /// True when operating in inclusive date-range selection mode.
    private final boolean rangeMode;
    /// Single-date authoritative source (used when `!rangeMode`).
    private final ReadableSignal<@Nullable LocalDate> dateSource;
    /// Single-date local signal when uncontrolled.
    private final @Nullable Signal<@Nullable LocalDate> localDate;
    /// Range authoritative source (used when `rangeMode`).
    private final ReadableSignal<@Nullable DateRange> rangeSource;
    /// Range local signal when uncontrolled.
    private final @Nullable Signal<@Nullable DateRange> localRange;
    /// Single-date selection listener.
    private Consumer<@Nullable LocalDate> dateListener;
    /// Range selection listener.
    private Consumer<@Nullable DateRange> rangeListener;
    /// Optional internal hook notified when range selection starts an anchor (not yet complete).
    private @Nullable Consumer<Boolean> rangeCompletionHook;
    /// Displayed calendar month.
    private final Signal<YearMonth> displayedMonth;
    /// Currently focused roving grid date.
    private final Signal<LocalDate> focusedDate;
    /// Whether the 3x4 month quick-picker is currently shown instead of the day grid.
    private final BooleanSignal monthPickerOpen = Signal.ofBoolean(false);
    /// Pending anchor date selected by the first click in range mode.
    private @Nullable LocalDate rangeAnchor;
    /// Hovered candidate date while a range anchor is pending.
    private @Nullable LocalDate hoverDate;
    /// Optional inclusive minimum selectable date.
    private @Nullable LocalDate minDate;
    /// Optional inclusive maximum selectable date.
    private @Nullable LocalDate maxDate;
    /// Optional custom disabled-date predicate.
    private @Nullable Predicate<LocalDate> disabledPredicate;
    /// Whether to display a compact Today shortcut button in the footer.
    private boolean showTodayButton;
    /// Live day grid widget reference for focus restoration.
    private @Nullable DayGrid dayGrid;
    /// Live month grid widget reference.
    private @Nullable MonthGrid monthGrid;

    /// Builds a single-date or range calendar.
    private CalendarWidget(boolean rangeMode,
                     @Nullable LocalDate initialDate, @Nullable ReadableSignal<@Nullable LocalDate> externalDate,
                     Consumer<@Nullable LocalDate> dateListener,
                     @Nullable DateRange initialRange, @Nullable ReadableSignal<@Nullable DateRange> externalRange,
                     Consumer<@Nullable DateRange> rangeListener) {
        this.rangeMode = rangeMode;
        if (rangeMode) {
            localDate = null;
            dateSource = Signal.of(null);
            localRange = externalRange == null ? Signal.of(initialRange) : null;
            rangeSource = externalRange == null ? Objects.requireNonNull(localRange) : externalRange;
        } else {
            localDate = externalDate == null ? Signal.of(initialDate) : null;
            dateSource = externalDate == null ? Objects.requireNonNull(localDate) : externalDate;
            localRange = null;
            rangeSource = Signal.of(null);
        }
        this.dateListener = Objects.requireNonNull(dateListener);
        this.rangeListener = Objects.requireNonNull(rangeListener);
        LocalDate initialFocus = rangeMode
                ? (rangeSource.peek() != null ? rangeSource.peek().start() : LocalDate.now())
                : (dateSource.peek() != null ? dateSource.peek() : LocalDate.now());
        displayedMonth = Signal.of(YearMonth.from(initialFocus));
        focusedDate = Signal.of(initialFocus);
    }

    /// Creates an uncontrolled single-date calendar.
    public static CalendarWidget of(@Nullable LocalDate initial) {
        return new CalendarWidget(false, initial, null, ignored -> {}, null, null, ignored -> {});
    }

    /// Creates a controlled single-date calendar.
    public static CalendarWidget controlled(ReadableSignal<@Nullable LocalDate> value,
                                      Consumer<@Nullable LocalDate> onChange) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(onChange);
        return new CalendarWidget(false, value.peek(), value, onChange, null, null, ignored -> {});
    }

    /// Creates an uncontrolled date-range calendar.
    public static CalendarWidget range(@Nullable DateRange initial) {
        return new CalendarWidget(true, null, null, ignored -> {}, initial, null, ignored -> {});
    }

    /// Creates a controlled date-range calendar.
    public static CalendarWidget rangeControlled(ReadableSignal<@Nullable DateRange> value,
                                           Consumer<@Nullable DateRange> onChange) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(onChange);
        return new CalendarWidget(true, null, null, ignored -> {}, value.peek(), value, onChange);
    }

    /// Replaces the single-date selection listener.
    public CalendarWidget onChange(Consumer<@Nullable LocalDate> listener) {
        checkMutation();
        dateListener = Objects.requireNonNull(listener);
        return this;
    }

    /// Replaces the date-range selection listener.
    public CalendarWidget onRangeChange(Consumer<@Nullable DateRange> listener) {
        checkMutation();
        rangeListener = Objects.requireNonNull(listener);
        return this;
    }

    /// Sets the inclusive minimum selectable date.
    public CalendarWidget minDate(@Nullable LocalDate min) {
        checkMutation();
        minDate = min;
        invalidateGrid();
        return this;
    }

    /// Sets the inclusive maximum selectable date.
    public CalendarWidget maxDate(@Nullable LocalDate max) {
        checkMutation();
        maxDate = max;
        invalidateGrid();
        return this;
    }

    /// Adds a predicate blocking selection of matching dates.
    public CalendarWidget disabledDates(Predicate<LocalDate> predicate) {
        checkMutation();
        disabledPredicate = Objects.requireNonNull(predicate);
        invalidateGrid();
        return this;
    }

    /// Sets the visible month directly and keeps the roving date inside it.
    public CalendarWidget visibleMonth(YearMonth month) {
        checkMutation();
        Objects.requireNonNull(month);
        displayedMonth.set(month);
        if (!YearMonth.from(focusedDate.peek()).equals(month)) {
            int day = Math.min(focusedDate.peek().getDayOfMonth(), month.lengthOfMonth());
            focusedDate.set(month.atDay(day));
        }
        return this;
    }

    /// Shows or hides the compact Today shortcut button.
    public CalendarWidget showTodayButton(boolean enabled) {
        checkMutation();
        showTodayButton = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the currently selected single date, or null.
    public @Nullable LocalDate selectedDate() {
        return rangeMode ? null : dateSource.peek();
    }

    /// Returns the currently selected date range, or null.
    public @Nullable DateRange selectedRange() {
        return rangeMode ? rangeSource.peek() : null;
    }

    /// Returns the currently displayed year and month.
    public YearMonth displayedMonth() {
        return displayedMonth.peek();
    }

    /// Returns the roving focused date inside the day grid.
    LocalDate focusedDate() {
        return focusedDate.peek();
    }

    /// Returns whether the 12-month quick picker is currently active.
    boolean isMonthPickerOpen() {
        return monthPickerOpen.peek();
    }

    /// Installs an internal callback invoked with true on anchor selection and false on completed range commit.
    void rangeCompletionHook(@Nullable Consumer<Boolean> hook) {
        rangeCompletionHook = hook;
    }

    /// Returns the pending anchor date in range mode, if any.
    @Nullable LocalDate rangeAnchor() {
        return rangeAnchor;
    }

    /// Clears pending anchor/hover preview state.
    void clearPendingRange() {
        rangeAnchor = null;
        hoverDate = null;
        invalidateGrid();
    }

    /// Returns whether this calendar or an ancestor is disabled.
    boolean isEffectivelyDisabled() {
        for (@Nullable Widget w = this; w != null; w = w.parent()) {
            if (w.isDisabled()) return true;
        }
        return false;
    }

    /// Resolves the active locale from the widget environment with JVM fallback.
    Locale activeLocale() {
        return environment().get(Environment.LOCALE);
    }

    /// Resolves the locale-specific first day of the week.
    DayOfWeek firstDayOfWeek() {
        return WeekFields.of(activeLocale()).getFirstDayOfWeek();
    }

    /// Computes the date shown in cell 0 of the fixed 6x7 grid for `month`.
    static LocalDate gridStart(YearMonth month, DayOfWeek firstDay) {
        LocalDate first = month.atDay(1);
        int offset = Math.floorMod(first.getDayOfWeek().getValue() - firstDay.getValue(), 7);
        return first.minusDays(offset);
    }

    /// Whether `date` is blocked by `minDate`, `maxDate`, or `disabledPredicate`.
    boolean isDateDisabled(LocalDate date) {
        if (minDate != null && date.isBefore(minDate)) return true;
        if (maxDate != null && date.isAfter(maxDate)) return true;
        return disabledPredicate != null && disabledPredicate.test(date);
    }

    /// Returns the date displayed at `cellIndex` in the active month's 6x7 grid.
    LocalDate dateAt(int cellIndex) {
        return gridStart(displayedMonth.peek(), firstDayOfWeek()).plusDays(cellIndex);
    }

    /// Moves the roving focus date and scrolls the displayed month when crossing month boundaries.
    void focusDate(LocalDate next) {
        LocalDate prev = focusedDate.peek();
        focusedDate.set(next);
        var ym = YearMonth.from(next);
        if (!ym.equals(displayedMonth.peek())) {
            displayedMonth.set(ym);
            invalidateGrid();
            return;
        }
        int prevIdx = indexOfDate(prev);
        int nextIdx = indexOfDate(next);
        if (prevIdx >= 0 && nextIdx >= 0 && rangeAnchor == null && dayGrid != null) {
            dayGrid.invalidatePaint(CELL_PARTS.get(prevIdx));
            dayGrid.invalidatePaint(CELL_PARTS.get(nextIdx));
        } else {
            invalidateGrid();
        }
    }

    /// Returns the grid cell index `[0, 42)` for {@code date}, or `-1` if outside the displayed grid.
    private int indexOfDate(LocalDate date) {
        LocalDate start = dateAt(0);
        long days = java.time.temporal.ChronoUnit.DAYS.between(start, date);
        return (days >= 0 && days < CELL_COUNT) ? (int) days : -1;
    }

    /// Returns the cumulative number of day-cell recordings performed by the active {@link DayGridSkin} cache.
    public int dayCellRecordCount() {
        return dayGrid.skin() instanceof DayGridSkin s ? s.partCache.recordCount() : 0;
    }

    /// Resets the diagnostic day-cell recording counter on the active {@link DayGridSkin} cache.
    public void resetDayCellRecordCount() {
        if (dayGrid.skin() instanceof DayGridSkin s) s.partCache.resetRecordCount();
    }

    /// Selects a date according to single-date or two-step range rules.
    void selectDate(LocalDate date) {
        if (isEffectivelyDisabled() || isDateDisabled(date)) return;
        focusDate(date);
        if (!rangeMode) {
            if (localDate != null) localDate.set(date);
            dateListener.accept(date);
            invalidateGrid();
            return;
        }
        if (rangeAnchor == null) {
            rangeAnchor = date;
            hoverDate = date;
            invalidateGrid();
            if (rangeCompletionHook != null) rangeCompletionHook.accept(false);
        } else {
            DateRange committed = DateRange.ordered(rangeAnchor, date);
            rangeAnchor = null;
            hoverDate = null;
            if (localRange != null) localRange.set(committed);
            rangeListener.accept(committed);
            invalidateGrid();
            if (rangeCompletionHook != null) rangeCompletionHook.accept(true);
        }
    }

    /// Moves displayed month backward or forward by `delta` months (or years when in month-picker mode).
    private void stepHeader(int delta) {
        if (isEffectivelyDisabled()) return;
        YearMonth current = displayedMonth.peek();
        YearMonth next = monthPickerOpen.peek() ? current.plusYears(delta) : current.plusMonths(delta);
        displayedMonth.set(next);
        int day = Math.min(focusedDate.peek().getDayOfMonth(), next.lengthOfMonth());
        focusedDate.set(next.atDay(day));
        invalidateGrid();
    }

    /// Marks the active grid dirty when available.
    private void invalidateGrid() {
        if (dayGrid != null) {
            dayGrid.markDirty(DirtyDomain.PAINT);
            dayGrid.markDirty(DirtyDomain.SEMANTICS);
        }
        if (monthGrid != null) {
            monthGrid.markDirty(DirtyDomain.PAINT);
            monthGrid.markDirty(DirtyDomain.SEMANTICS);
        }
    }

    /// Focuses the interactive day grid after popover open or month selection.
    void focusGrid() {
        if (dayGrid != null && dayGrid.isMounted()) {
            runtime().focusManager().requestFocus(new FocusTarget(dayGrid), FocusOrigin.PROGRAMMATIC);
        }
    }

    /// Creates stable part tokens with a prefix.
    private static @Unmodifiable List<PartId> createParts(int count, String prefix) {
        var list = new ArrayList<PartId>(count);
        for (int i = 0; i < count; i++) list.add(PartId.of(prefix + i));
        return List.copyOf(list);
    }

    /// Formats the month/year header label using the active locale.
    private String headerLabel() {
        var ym = displayedMonth.peek();
        if (monthPickerOpen.peek()) return Integer.toString(ym.getYear());
        String monthName = ym.getMonth().getDisplayName(TextStyle.FULL_STANDALONE, activeLocale());
        return monthName + " " + ym.getYear();
    }

    /// Formats the localized "Today" button label without requiring external resource bundles.
    private String todayLabel() {
        return switch (activeLocale().getLanguage()) {
            case "zh" -> "\u4eca\u5929";
            case "ja" -> "\u4eca\u65e5";
            case "ar" -> "\u0627\u0644\u064a\u0648\u0645";
            default -> "Today";
        };
    }

    /// Builds the calendar header, switchable day/month grid, and optional Today shortcut.
    @Override protected Widget build(BuildContext cx) {
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var prevBtn = IconButtonWidget.of(rtl ? StandardIcon.CHEVRON_RIGHT : StandardIcon.CHEVRON_LEFT,
                "Previous", () -> stepHeader(-1))
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        var nextBtn = IconButtonWidget.of(rtl ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT,
                "Next", () -> stepHeader(1))
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        var titleBtn = new HeaderToggleButton(this);

        var header = FlexWidget.create(FlexDirection.INLINE).gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(prevBtn, FlexLayoutData.grow(1).applyTo(titleBtn), nextBtn);

        var body = SwitchWidget.of(Signal.computed(monthPickerOpen::get), picking -> {
            if (picking) {
                var mg = new MonthGrid(this);
                monthGrid = mg;
                return mg;
            }
            var dg = new DayGrid(this);
            dayGrid = dg;
            return dg;
        });

        var children = new ArrayList<Widget>(3);
        children.add(header);
        children.add(body);
        if (showTodayButton) {
            var todayBtn = ActionButtonWidget.of(todayLabel(), () -> {
                LocalDate today = LocalDate.now();
                displayedMonth.set(YearMonth.from(today));
                monthPickerOpen.set(false);
                if (!isDateDisabled(today)) selectDate(today);
            }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
            children.add(FlexWidget.create(FlexDirection.INLINE)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexLayoutData.grow(1).applyTo(BoxWidget.create()), todayBtn, FlexLayoutData.grow(1).applyTo(BoxWidget.create())));
        }

        return BoxWidget.create().width(GRID_W).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(children.toArray(Widget[]::new)));
    }

    /// Clickable month/year header toggling the 12-month quick picker.
    @NotNullByDefault
    private static final class HeaderToggleButton extends FormControl<HeaderToggleButton> {
        /// Owning calendar.
        private final CalendarWidget owner;

        /// Creates the header button.
        HeaderToggleButton(CalendarWidget owner) {
            super(new HeaderToggleSkin());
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
        @Nullable org.glavo.oruto.text.TextLayoutResult shapeText(String text, float fontSize, float weight) {
            return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, weight);
        }
    }

    /// Renders the centered month/year toggle caption.
    @NotNullByDefault
    private static final class HeaderToggleSkin implements ControlSkin<HeaderToggleButton> {
        /// Reserves a full control-height header label.
        @Override public LayoutMetrics measure(HeaderToggleButton c, LayoutContext cx, BoxConstraints limits) {
            var label = c.shapeText(c.owner.headerLabel(), c.theme().fontSize(ControlSize.M), 600f);
            float w = label == null ? 96f : label.extent().width() + 20f;
            var size = limits.constrain(new Size(w, c.theme().height(ControlSize.S)));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws hover surface and centered text.
        @Override public void paint(HeaderToggleButton c, Canvas canvas, Rect box, float scale) {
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

    /// Fixed 6x7 day matrix with roving focus and full WAI-ARIA keyboard navigation.
    @NotNullByDefault
    private static final class DayGrid extends ThemedControl<DayGrid> {
        /// Owning calendar.
        private final CalendarWidget owner;

        /// Creates the fixed 42-cell grid.
        DayGrid(CalendarWidget owner) {
            super(new DayGridBehavior(), new DayGridSkin());
            this.owner = owner;
            semanticName("Calendar");
            touchSlopEnabled(false);
            style(s -> s.cursor(CursorShape.POINTER));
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
            int index = CELL_PARTS.indexOf(part);
            return index >= 0 && owner.isDateDisabled(owner.dateAt(index));
        }

        /// Exposes selected state on individual day cells.
        @Override public int semanticFlags(@Nullable PartId part) {
            if (part == null) return 0;
            int index = CELL_PARTS.indexOf(part);
            if (index < 0) return 0;
            LocalDate date = owner.dateAt(index);
            boolean selected = owner.rangeMode
                    ? owner.rangeSource.peek() != null
                            && (date.equals(owner.rangeSource.peek().start()) || date.equals(owner.rangeSource.peek().end()))
                    : date.equals(owner.dateSource.peek());
            return selected ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Computes local cell rectangle respecting horizontal RTL mirroring.
        Rect cellRect(Rect box, int index) {
            int row = index / COLS;
            int col = index % COLS;
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            int visualCol = rtl ? COLS - 1 - col : col;
            float cw = Math.max(0f, box.width() / COLS);
            float ch = Math.max(0f, (box.height() - HEADER_H) / ROWS);
            return new Rect(box.x() + visualCol * cw, box.y() + HEADER_H + row * ch, cw, ch);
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
        @Nullable org.glavo.oruto.text.TextLayoutResult shapeText(String text, float fontSize, float weight) {
            return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, weight);
        }
    }

    /// Pointer hover/click and WAI-ARIA keyboard navigation for the 6x7 day grid.
    @NotNullByDefault
    private static final class DayGridBehavior implements ControlBehavior<DayGrid> {
        /// Handles hover range preview and cell selection.
        @Override public void pointer(DayGrid c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            @Nullable var part = cx.targetPartId();
            int index = part == null ? -1 : CELL_PARTS.indexOf(part);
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
        @Override public void key(DayGrid c, RoutedEventContext<KeyEvent> cx) {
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
                default -> {
                    yield null;
                }
            };
            if (next != null) {
                c.owner.focusDate(next);
                if (c.owner.rangeAnchor != null) c.owner.hoverDate = next;
                cx.preventDefault();
            }
        }

        /// Activates a day cell via assistive technology click.
        @Override public boolean perform(DayGrid c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || part == null || c.owner.isEffectivelyDisabled()) return false;
            int index = CELL_PARTS.indexOf(part);
            if (index < 0) return false;
            LocalDate date = c.owner.dateAt(index);
            if (c.owner.isDateDisabled(date)) return false;
            c.owner.selectDate(date);
            return true;
        }
    }

    /// Draws weekday column labels, range highlight strips, endpoint pills, today ring, and roving focus ring.
    @NotNullByDefault
    private static final class DayGridSkin implements ControlSkin<DayGrid> {
        /// Cached shaped labels keyed by text, font size, weight, and locale.
        private final java.util.HashMap<String, org.glavo.oruto.text.TextLayoutResult> labelCache = new java.util.HashMap<>();
        /// Per-cell immutable DisplayList cache enabling O(1) reuse across unchanged day cells.
        private final PartDisplayListCache partCache = new PartDisplayListCache();
        /// Locale and font metrics key backing {@link #labelCache}.
        private @Nullable String cacheKey;

        @Override public void uninstall(DayGrid c) {
            partCache.clear();
        }

        /// Returns a cached shaped label for the active locale and font scale.
        private @Nullable org.glavo.oruto.text.TextLayoutResult cachedLabel(DayGrid c, String text, float fontSize,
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
        @Override public LayoutMetrics measure(DayGrid c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(GRID_W, GRID_H));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Exposes all 42 day cells as individually hit-testable subparts.
        @Override public @Unmodifiable List<SubPart> subParts(DayGrid c, Rect bounds) {
            var parts = new ArrayList<SubPart>(CELL_COUNT);
            for (int i = 0; i < CELL_COUNT; i++) {
                LocalDate date = c.owner.dateAt(i);
                parts.add(new SubPart(CELL_PARTS.get(i), c.cellRect(bounds, i),
                        false, false,
                        SemanticRole.GRID_CELL, date.toString(), null, null, null));
            }
            return List.copyOf(parts);
        }

        /// Paints weekday headers, range preview strip, selected day/endpoints, today indicator, and focus ring.
        @Override public void paint(DayGrid c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            Locale locale = c.owner.activeLocale();
            DayOfWeek first = c.owner.firstDayOfWeek();
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float cw = box.width() / COLS;

            partCache.prepare(c, box, scale);
            // Weekday header row.
            float headerFont = Math.max(10f, c.theme().fontSize(ControlSize.S) - 0.5f);
            for (int col = 0; col < COLS; col++) {
                DayOfWeek dow = first.plus(col);
                String name = dow.getDisplayName(TextStyle.NARROW_STANDALONE, locale);
                if (name.isBlank()) name = dow.getDisplayName(TextStyle.SHORT_STANDALONE, locale);
                var label = cachedLabel(c, name, headerFont, 600f, locale);
                int visualCol = rtl ? COLS - 1 - col : col;
                float cx = box.x() + visualCol * cw + cw * 0.5f;
                float cy = box.y() + HEADER_H * 0.5f;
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

            for (int i = 0; i < CELL_COUNT; i++) {
                final int idx = i;
                final LocalDate date = c.owner.dateAt(idx);
                final Rect cell = c.cellRect(box, idx);
                final @Nullable LocalDate finalSingleSelected = singleSelected;
                final @Nullable DateRange finalActiveRange = activeRange;
                final boolean finalGridFocused = gridFocused;
                final boolean finalDisabledAll = disabledAll;
                final boolean finalRtl = rtl;
                final float finalDayFont = dayFont;
                final Locale finalLocale = locale;
                final LocalDate finalToday = today;
                var cellList = partCache.getOrRecord(c, CELL_PARTS.get(idx), cell, scale, target -> {
                    boolean inMonth = c.inDisplayedMonth(idx);
                    boolean cellDisabled = finalDisabledAll || c.owner.isDateDisabled(date);
                    boolean hovered = !cellDisabled && (c.partPseudoStateMask(CELL_PARTS.get(idx)) & PseudoState.HOVERED.mask()) != 0;
                    boolean isEndpoint = finalActiveRange != null
                            && (date.equals(finalActiveRange.start()) || date.equals(finalActiveRange.end()));
                    boolean isSingle = finalSingleSelected != null && date.equals(finalSingleSelected);
                    boolean selected = isSingle || isEndpoint;
                    boolean inRange = finalActiveRange != null && finalActiveRange.contains(date);
                    boolean isToday = date.equals(finalToday);

                    if (inRange && finalActiveRange != null && !finalActiveRange.start().equals(finalActiveRange.end())) {
                        float bandY = cell.y() + 2f;
                        float bandH = Math.max(0f, cell.height() - 4f);
                        float r = bandH * 0.5f;
                        boolean isStart = date.equals(finalActiveRange.start());
                        boolean isEnd = date.equals(finalActiveRange.end());
                        CornerRadii radii = isStart
                                ? (finalRtl ? new CornerRadii(0, r, r, 0) : new CornerRadii(r, 0, 0, r))
                                : isEnd
                                ? (finalRtl ? new CornerRadii(r, 0, 0, r) : new CornerRadii(0, r, r, 0))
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
                    if (finalGridFocused && date.equals(c.owner.focusedDate())) {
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
                    var label = cachedLabel(c, text, finalDayFont, selected || isToday ? 600f : 400f, finalLocale);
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

    /// 3x4 quick-picker selecting any month within the currently displayed year.
    @NotNullByDefault
    private static final class MonthGrid extends ThemedControl<MonthGrid> {
        /// Owning calendar.
        private final CalendarWidget owner;

        /// Creates the 12-month quick-picker grid.
        MonthGrid(CalendarWidget owner) {
            super(new MonthGridBehavior(), new MonthGridSkin());
            this.owner = owner;
            semanticName("Months");
            touchSlopEnabled(false);
            style(s -> s.cursor(CursorShape.POINTER));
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
        @Nullable org.glavo.oruto.text.TextLayoutResult shapeText(String text, float fontSize, float weight) {
            return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, weight);
        }
    }

    /// Handles pointer and keyboard selection inside the 12-month quick picker.
    @NotNullByDefault
    private static final class MonthGridBehavior implements ControlBehavior<MonthGrid> {
        /// Selects a month and switches back to the day grid.
        @Override public void pointer(MonthGrid c, RoutedEventContext<PointerEvent> cx) {
            if (cx.event().action() != PointerAction.DOWN || cx.event().button() > 1 || c.owner.isEffectivelyDisabled()) {
                return;
            }
            @Nullable var part = cx.targetPartId();
            int index = part == null ? -1 : MONTH_PARTS.indexOf(part);
            if (index >= 0) {
                pickMonth(c, index + 1);
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Closes the month picker on Escape or steps months with arrows.
        @Override public void key(MonthGrid c, RoutedEventContext<KeyEvent> cx) {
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
        @Override public boolean perform(MonthGrid c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || part == null || c.owner.isEffectivelyDisabled()) return false;
            int index = MONTH_PARTS.indexOf(part);
            if (index < 0) return false;
            pickMonth(c, index + 1);
            return true;
        }

        /// Commits the chosen month and returns focus to the day grid.
        private static void pickMonth(MonthGrid c, int monthValue) {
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
    private static final class MonthGridSkin implements ControlSkin<MonthGrid> {
        /// Matches the fixed day grid dimensions so toggling never resizes the popover.
        @Override public LayoutMetrics measure(MonthGrid c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(GRID_W, GRID_H));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Exposes all 12 months as clickable subparts.
        @Override public @Unmodifiable List<SubPart> subParts(MonthGrid c, Rect bounds) {
            Locale locale = c.owner.activeLocale();
            var parts = new ArrayList<SubPart>(12);
            for (int i = 0; i < 12; i++) {
                String name = Month.of(i + 1).getDisplayName(TextStyle.FULL_STANDALONE, locale);
                parts.add(new SubPart(MONTH_PARTS.get(i), c.cellRect(bounds, i), false, false,
                        SemanticRole.GRID_CELL, name, null, null, null));
            }
            return List.copyOf(parts);
        }

        /// Draws month pills with active highlight.
        @Override public void paint(MonthGrid c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            Locale locale = c.owner.activeLocale();
            int currentMonth = c.owner.displayedMonth.peek().getMonthValue();
            for (int i = 0; i < 12; i++) {
                Rect cell = c.cellRect(box, i).inset(4f, 6f);
                boolean selected = (i + 1) == currentMonth;
                boolean hover = (c.partPseudoStateMask(MONTH_PARTS.get(i)) & PseudoState.HOVERED.mask()) != 0;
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
