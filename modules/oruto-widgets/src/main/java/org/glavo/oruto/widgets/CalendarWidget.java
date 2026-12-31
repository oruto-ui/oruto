package org.glavo.oruto.widgets;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.widgets.icon.StandardIcon;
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
    static final float CELL_W = 34f;
    /// Height of one logical day cell.
    static final float CELL_H = 30f;
    /// Height of the weekday header strip.
    static final float HEADER_H = 24f;
    /// Total grid width.
    static final float GRID_W = COLS * CELL_W;
    /// Total grid height including weekday headers.
    static final float GRID_H = HEADER_H + ROWS * CELL_H;
    /// Stable part identities for each cell index in the 6x7 matrix.
    static final @Unmodifiable List<PartId> CELL_PARTS = createParts(CELL_COUNT, "day-");
    /// Stable part identities for each month cell in the 3x4 quick picker.
    static final @Unmodifiable List<PartId> MONTH_PARTS = createParts(12, "month-");

    /// True when operating in inclusive date-range selection mode.
    final boolean rangeMode;
    /// Single-date authoritative source (used when `!rangeMode`).
    final ReadableSignal<@Nullable LocalDate> dateSource;
    /// Single-date local signal when uncontrolled.
    private final @Nullable Signal<@Nullable LocalDate> localDate;
    /// Range authoritative source (used when `rangeMode`).
    final ReadableSignal<@Nullable DateRange> rangeSource;
    /// Range local signal when uncontrolled.
    private final @Nullable Signal<@Nullable DateRange> localRange;
    /// Single-date selection listener.
    private Consumer<@Nullable LocalDate> dateListener;
    /// Range selection listener.
    private Consumer<@Nullable DateRange> rangeListener;
    /// Optional internal hook notified when range selection starts an anchor (not yet complete).
    private @Nullable Consumer<Boolean> rangeCompletionHook;
    /// Displayed calendar month.
    final Signal<YearMonth> displayedMonth;
    /// Currently focused roving grid date.
    final Signal<LocalDate> focusedDate;
    /// Whether the 3x4 month quick-picker is currently shown instead of the day grid.
    final BooleanSignal monthPickerOpen = Signal.ofBoolean(false);
    /// Pending anchor date selected by the first click in range mode.
    @Nullable LocalDate rangeAnchor;
    /// Hovered candidate date while a range anchor is pending.
    @Nullable LocalDate hoverDate;
    /// Optional inclusive minimum selectable date.
    private @Nullable LocalDate minDate;
    /// Optional inclusive maximum selectable date.
    private @Nullable LocalDate maxDate;
    /// Optional custom disabled-date predicate.
    private @Nullable Predicate<LocalDate> disabledPredicate;
    /// Whether to display a compact Today shortcut button in the footer.
    private boolean showTodayButton;
    /// Live day grid widget reference for focus restoration.
    private @Nullable CalendarDayGrid dayGrid;
    /// Live month grid widget reference.
    private @Nullable CalendarMonthGrid monthGrid;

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
        long days = ChronoUnit.DAYS.between(dateAt(0), date);
        return (days >= 0 && days < CELL_COUNT) ? (int) days : -1;
    }

    /// Returns the cumulative number of day-cell recordings performed by the active day-grid cache.
    public int dayCellRecordCount() {
        return dayGrid == null ? 0 : dayGrid.recordCount();
    }

    /// Resets the diagnostic day-cell recording counter on the active day-grid cache.
    public void resetDayCellRecordCount() {
        if (dayGrid != null) dayGrid.resetRecordCount();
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
    String headerLabel() {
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
        var titleBtn = new CalendarHeaderToggle(this);

        var header = FlexWidget.create(FlexDirection.INLINE).gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(prevBtn, FlexLayoutData.grow(1).applyTo(titleBtn), nextBtn);

        var body = SwitchWidget.of(Signal.computed(monthPickerOpen::get), picking -> {
            if (picking) {
                var mg = new CalendarMonthGrid(this);
                monthGrid = mg;
                return mg;
            }
            var dg = new CalendarDayGrid(this);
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
}
