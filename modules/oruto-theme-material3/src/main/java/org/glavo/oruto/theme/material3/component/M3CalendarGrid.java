package org.glavo.oruto.theme.material3.component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.VariationSetting;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.material3.M3Indication;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Package-private MD3 calendar matrix with month/year controls, 3-column year picker,
/// locale-aware 6x7 day cells, circular `40dp` selection/today rings, continuous range bands,
/// ripple feedback, and full roving keyboard navigation.
@NotNullByDefault
final class M3CalendarGrid extends Widget implements OverlayPainter {
    /// Logical width of the grid canvas (`336dp` inside `12dp` horizontal padding = `360dp`).
    static final float WIDTH = 336f;
    /// Top row height for month/year toggle and prev/next buttons.
    private static final float NAV_ROW_H = 48f;
    /// Weekday header row height.
    private static final float WEEKDAY_ROW_H = 36f;
    /// Pitch of each calendar row (`44dp` compact).
    private static final float DAY_ROW_H = 44f;
    /// Circular indicator diameter inside each day cell.
    private static final float CIRCLE_D = 40f;
    /// Width of one column in the 7-column day grid.
    private static final float COL_W = WIDTH / 7f;
    /// Number of year rows visible in the 3-column year picker page.
    private static final int YEAR_ROWS = 6;
    /// Number of year columns in the year picker.
    private static final int YEAR_COLS = 3;
    /// Total height of the calendar matrix area.
    static final float HEIGHT = NAV_ROW_H + WEEKDAY_ROW_H + DAY_ROW_H * 6f;

    /// Whether range selection mode is active.
    private final boolean rangeMode;
    /// Single-date selection callback.
    private final Consumer<LocalDate> onPickSingle;
    /// Range selection callback.
    private final Consumer<DateRange> onPickRange;
    /// Currently selected single date (`null` when empty or in range mode).
    private @Nullable LocalDate selectedDate;
    /// Currently selected date range (`null` when empty or in single mode).
    private @Nullable DateRange selectedRange;
    /// Pending first anchor click while selecting a date range.
    private @Nullable LocalDate pendingRangeStart;
    /// Optional inclusive minimum selectable date.
    private @Nullable LocalDate minDate;
    /// Optional inclusive maximum selectable date.
    private @Nullable LocalDate maxDate;
    /// Optional custom disabled-date predicate.
    private @Nullable Predicate<LocalDate> disabledDates;
    /// Visible month.
    private YearMonth visibleMonth;
    /// Currently focused/roving date inside the 6x7 matrix.
    private LocalDate focusedDate;
    /// Whether the 3-column year picker overlay replaces the day grid.
    private boolean yearPickerOpen;
    /// Top-left year displayed in the current year-picker window.
    private int yearWindowStart;
    /// Hovered cell index (`0..41` for days, `0..17` for years, `-1` = none).
    private int hoveredCell = -1;
    /// Hovered nav button (`0` = month/year toggle, `1` = prev, `2` = next, `-1` = none).
    private int hoveredNav = -1;
    /// Interaction source driving the pressed day cell's {@link M3Indication} ripple.
    private final MutableInteractionSource interactionSource = MutableInteractionSource.create();
    /// Active {@link M3Indication} instance attached while mounted.
    private @Nullable M3Indication.Instance indication;
    /// Active press interaction paired with release/cancel.
    private @Nullable PressInteraction.Press activePress;
    /// Ripple bounds for the pressed cell.
    private Rect rippleBounds = Rect.EMPTY;
    /// Hover fade spring for cells.
    private final SpringDriver hoverAlpha = Material3MotionScheme.springDriver();
    /// Reference "today" date (overridable for tests if needed).
    private LocalDate today = LocalDate.now();

    /// Constructs the calendar grid for either single or range selection.
    M3CalendarGrid(boolean rangeMode, @Nullable LocalDate initialSingle, @Nullable DateRange initialRange,
                   Consumer<LocalDate> onPickSingle, Consumer<DateRange> onPickRange) {
        this.rangeMode = rangeMode;
        this.selectedDate = initialSingle;
        this.selectedRange = initialRange;
        this.onPickSingle = Objects.requireNonNull(onPickSingle, "onPickSingle");
        this.onPickRange = Objects.requireNonNull(onPickRange, "onPickRange");
        LocalDate seed = initialSingle != null ? initialSingle
                : initialRange != null ? initialRange.start() : today;
        this.visibleMonth = YearMonth.from(seed);
        this.focusedDate = seed;
        this.yearWindowStart = seed.getYear() - 7;
        focusable(true);
        semanticName("Calendar");
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return;
            var e = cx.event();
            switch (e.action()) {
                case MOVE, ENTER -> updateHover(cx.localX(), cx.localY());
                case LEAVE -> {
                    hoveredCell = -1;
                    hoveredNav = -1;
                    cancelPress();
                    markDirty(DirtyDomain.PAINT);
                }
                case DOWN -> {
                    if (e.button() <= 1) {
                        handlePointerDown(cx.localX(), cx.localY());
                        cx.stopPropagation();
                    }
                }
                case UP -> {
                    releasePress();
                    markDirty(DirtyDomain.PAINT);
                }
                case CANCEL -> {
                    cancelPress();
                    markDirty(DirtyDomain.PAINT);
                }
                default -> {}
            }
        });
        onKey(EventPhase.AT_TARGET, cx -> {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return;
            var e = cx.event();
            if (e.action() != KeyAction.DOWN) return;
            if (handleKey(e.physicalKey())) {
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
    }

    /// Updates single selection state and focuses its month.
    void setSelection(@Nullable LocalDate date) {
        selectedDate = date;
        if (date != null) {
            focusedDate = date;
            visibleMonth = YearMonth.from(date);
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Updates range selection state and focuses its start month.
    void setRangeSelection(@Nullable DateRange range) {
        selectedRange = range;
        pendingRangeStart = null;
        if (range != null) {
            focusedDate = range.start();
            visibleMonth = YearMonth.from(range.start());
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Updates date availability constraints.
    void setConstraints(@Nullable LocalDate min, @Nullable LocalDate max, @Nullable Predicate<LocalDate> disabled) {
        minDate = min;
        maxDate = max;
        disabledDates = disabled;
        markDirty(DirtyDomain.PAINT);
    }

    /// Overrides the reference date highlighted as today (primarily for deterministic tests).
    void setToday(LocalDate date) {
        today = Objects.requireNonNull(date, "date");
        markDirty(DirtyDomain.PAINT);
    }

    /// Returns whether {@code date} is selectable under min/max/disabled constraints.
    boolean isDateEnabled(LocalDate date) {
        return org.glavo.oruto.widgets.CalendarModel.isDateEnabled(date, minDate, maxDate, disabledDates);
    }

    /// Returns the active focused roving date.
    LocalDate focusedDate() {
        return focusedDate;
    }

    /// Returns whether the 3-column year picker is currently open.
    boolean isYearPickerOpen() {
        return yearPickerOpen;
    }

    /// Computes the first displayed date in the 6x7 matrix for {@link #visibleMonth}.
    private LocalDate firstCellDate(Locale locale) {
        return org.glavo.oruto.widgets.CalendarModel.gridStart(visibleMonth, locale);
    }

    /// Checks whether RTL column mirroring applies.
    private boolean isRtl() {
        return environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    /// Returns the active locale.
    private Locale locale() {
        return environment().get(Environment.LOCALE);
    }

    /// Resolves hover feedback for nav controls, day cells, or year cells.
    private void updateHover(float x, float y) {
        int nextNav = hitNav(x, y);
        int nextCell = nextNav >= 0 ? -1 : yearPickerOpen ? hitYearCell(x, y) : hitDayCell(x, y);
        if (nextNav != hoveredNav || nextCell != hoveredCell) {
            hoveredNav = nextNav;
            hoveredCell = nextCell;
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Hit tests the top navigation row (`0` = month/year toggle, `1` = prev, `2` = next).
    private int hitNav(float x, float y) {
        if (y < 0f || y >= NAV_ROW_H || x < 0f || x >= WIDTH) return -1;
        boolean rtl = isRtl();
        float toggleStart = rtl ? WIDTH - 196f : 0f;
        if (x >= toggleStart && x <= toggleStart + 196f) return 0;
        if (rtl) {
            if (x >= 0f && x < 48f) return 2;
            if (x >= 48f && x < 96f) return 1;
        } else {
            if (x >= WIDTH - 96f && x < WIDTH - 48f) return 1;
            if (x >= WIDTH - 48f && x <= WIDTH) return 2;
        }
        return -1;
    }

    /// Hit tests a cell inside the 6x7 day matrix, returning `0..41` or `-1`.
    private int hitDayCell(float x, float y) {
        float top = NAV_ROW_H + WEEKDAY_ROW_H;
        if (y < top || y >= HEIGHT || x < 0f || x >= WIDTH) return -1;
        int row = (int) ((y - top) / DAY_ROW_H);
        int visualCol = Math.clamp((int) (x / COL_W), 0, 6);
        int col = isRtl() ? 6 - visualCol : visualCol;
        if (row < 0 || row >= 6) return -1;
        return row * 7 + col;
    }

    /// Hit tests a cell inside the 3x6 year picker grid, returning `0..17` or `-1`.
    private int hitYearCell(float x, float y) {
        float top = NAV_ROW_H + 8f;
        float h = HEIGHT - top;
        if (y < top || y >= HEIGHT || x < 0f || x >= WIDTH) return -1;
        float cellW = WIDTH / YEAR_COLS;
        float cellH = h / YEAR_ROWS;
        int row = Math.clamp((int) ((y - top) / cellH), 0, YEAR_ROWS - 1);
        int col = Math.clamp((int) (x / cellW), 0, YEAR_COLS - 1);
        return row * YEAR_COLS + col;
    }

    /// Handles pointer press on navigation controls, year tiles, or day cells.
    private void handlePointerDown(float x, float y) {
        int nav = hitNav(x, y);
        if (nav == 0) {
            yearPickerOpen = !yearPickerOpen;
            if (yearPickerOpen) yearWindowStart = visibleMonth.getYear() - 7;
            markDirty(DirtyDomain.PAINT);
            return;
        }
        if (nav == 1) {
            if (yearPickerOpen) yearWindowStart -= YEAR_ROWS * YEAR_COLS;
            else visibleMonth = visibleMonth.minusMonths(1);
            markDirty(DirtyDomain.PAINT);
            return;
        }
        if (nav == 2) {
            if (yearPickerOpen) yearWindowStart += YEAR_ROWS * YEAR_COLS;
            else visibleMonth = visibleMonth.plusMonths(1);
            markDirty(DirtyDomain.PAINT);
            return;
        }
        if (yearPickerOpen) {
            int cell = hitYearCell(x, y);
            if (cell >= 0) {
                int year = yearWindowStart + cell;
                visibleMonth = YearMonth.of(year, visibleMonth.getMonth());
                focusedDate = visibleMonth.atDay(Math.min(focusedDate.getDayOfMonth(), visibleMonth.lengthOfMonth()));
                yearPickerOpen = false;
                markDirty(DirtyDomain.PAINT);
            }
            return;
        }
        int cell = hitDayCell(x, y);
        if (cell >= 0) {
            var picked = firstCellDate(locale()).plusDays(cell);
            if (!isDateEnabled(picked)) return;
            var rect = cellCircleRect(cell);
            rippleBounds = rect;
            activePress = new PressInteraction.Press(x - rect.x(), y - rect.y());
            interactionSource.emit(activePress);
            focusedDate = picked;
            visibleMonth = YearMonth.from(picked);
            commitPick(picked);
        }
    }

    @Override
    protected void onMount() {
        super.onMount();
        indication = M3Indication.INSTANCE.attach(this, interactionSource);
    }

    @Override
    protected void onUnmount() {
        if (indication != null) {
            indication.detach();
            indication = null;
        }
        activePress = null;
        super.onUnmount();
    }

    private void releasePress() {
        var press = activePress;
        activePress = null;
        if (press != null) interactionSource.emit(new PressInteraction.Release(press));
    }

    private void cancelPress() {
        var press = activePress;
        activePress = null;
        if (press != null) interactionSource.emit(new PressInteraction.Cancel(press));
    }

    /// Commits a single date or advances range start/end selection.
    private void commitPick(LocalDate date) {
        if (!rangeMode) {
            selectedDate = date;
            onPickSingle.accept(date);
        } else {
            if (pendingRangeStart == null) {
                pendingRangeStart = date;
                selectedRange = new DateRange(date, date);
                onPickRange.accept(selectedRange);
            } else {
                selectedRange = DateRange.ordered(pendingRangeStart, date);
                pendingRangeStart = null;
                onPickRange.accept(selectedRange);
            }
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Computes circle bounds for cell index `0..41`.
    private Rect cellCircleRect(int index) {
        int row = index / 7;
        int col = index % 7;
        int visualCol = isRtl() ? 6 - col : col;
        float cx = visualCol * COL_W + COL_W * 0.5f;
        float cy = NAV_ROW_H + WEEKDAY_ROW_H + row * DAY_ROW_H + DAY_ROW_H * 0.5f;
        return new Rect(cx - CIRCLE_D * 0.5f, cy - CIRCLE_D * 0.5f, CIRCLE_D, CIRCLE_D);
    }

    /// Handles roving keyboard navigation inside the day grid.
    private boolean handleKey(PhysicalKey key) {
        boolean rtl = isRtl();
        if (yearPickerOpen) {
            if (key == PhysicalKey.ESCAPE) {
                yearPickerOpen = false;
                markDirty(DirtyDomain.PAINT);
                return true;
            }
            if (key == PhysicalKey.ENTER || key == PhysicalKey.SPACE) {
                yearPickerOpen = false;
                markDirty(DirtyDomain.PAINT);
                return true;
            }
            int deltaYear = switch (key) {
                case LEFT -> rtl ? 1 : -1;
                case RIGHT -> rtl ? -1 : 1;
                case UP -> -YEAR_COLS;
                case DOWN -> YEAR_COLS;
                case PAGE_UP -> -YEAR_ROWS * YEAR_COLS;
                case PAGE_DOWN -> YEAR_ROWS * YEAR_COLS;
                default -> 0;
            };
            if (deltaYear != 0) {
                int targetYear = Math.clamp(visibleMonth.getYear() + deltaYear, 1, 9999);
                visibleMonth = YearMonth.of(targetYear, visibleMonth.getMonth());
                focusedDate = visibleMonth.atDay(Math.min(focusedDate.getDayOfMonth(), visibleMonth.lengthOfMonth()));
                if (targetYear < yearWindowStart || targetYear >= yearWindowStart + YEAR_ROWS * YEAR_COLS) {
                    yearWindowStart = targetYear - 7;
                }
                markDirty(DirtyDomain.PAINT);
                return true;
            }
            return false;
        }
        LocalDate next = switch (key) {
            case LEFT -> focusedDate.plusDays(rtl ? 1 : -1);
            case RIGHT -> focusedDate.plusDays(rtl ? -1 : 1);
            case UP -> focusedDate.minusDays(7);
            case DOWN -> focusedDate.plusDays(7);
            case PAGE_UP -> focusedDate.minusMonths(1);
            case PAGE_DOWN -> focusedDate.plusMonths(1);
            case HOME -> org.glavo.oruto.widgets.CalendarModel.weekStart(focusedDate, locale());
            case END -> org.glavo.oruto.widgets.CalendarModel.weekEnd(focusedDate, locale());
            case ENTER, SPACE -> {
                if (isDateEnabled(focusedDate)) commitPick(focusedDate);
                yield null;
            }
            default -> null;
        };
        if (key == PhysicalKey.ENTER || key == PhysicalKey.SPACE) return true;
        if (next == null) return false;
        focusedDate = next;
        visibleMonth = YearMonth.from(next);
        markDirty(DirtyDomain.PAINT);
        return true;
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.GRID;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(WIDTH, HEIGHT));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Cache key for short single-line calendar labels.
    private record ShapeKey(String text, float size, int weight) {}
    /// Cached shaped layouts keyed on text, size, and weight for the current font chain and locale.
    private final Map<ShapeKey, TextLayoutResult> shapeCache = new HashMap<>();
    /// Font chain backing {@link #shapeCache}.
    private @Nullable org.glavo.oruto.text.FontFallbackChain cachedFonts;
    /// Font manager revision backing {@link #shapeCache}.
    private long cachedFontRevision = -1L;
    /// Locale backing {@link #shapeCache}.
    private @Nullable Locale cachedLocale;
    /// Visible month backing {@link #shapeCache} (bounds cache growth across browsing).
    private @Nullable YearMonth cachedMonth;
    /// Year-picker window start backing {@link #shapeCache}.
    private int cachedYearWindow = Integer.MIN_VALUE;
    /// Total layout engine invocations performed (exposed for regression tests).
    private int shapeMissCount;

    /// Returns the number of cache misses sent to the text layout engine.
    int shapeMissCount() {
        return shapeMissCount;
    }

    /// Shapes a short single-line label using the active font chain with per-month caching.
    private @Nullable TextLayoutResult shape(String text, float size, int weight) {
        if (text.isEmpty() || !environment().containsLocal(TextWidget.FONTS)) return null;
        var env = environment();
        var fonts = env.get(TextWidget.FONTS);
        long rev = env.containsLocal(Environment.FONT_MANAGER) ? env.get(Environment.FONT_MANAGER).revision() : 0L;
        var loc = locale();
        if (fonts != cachedFonts || rev != cachedFontRevision || !Objects.equals(loc, cachedLocale)
                || !visibleMonth.equals(cachedMonth) || yearWindowStart != cachedYearWindow) {
            shapeCache.clear();
            cachedFonts = fonts;
            cachedFontRevision = rev;
            cachedLocale = loc;
            cachedMonth = visibleMonth;
            cachedYearWindow = yearWindowStart;
        }
        var key = new ShapeKey(text, size, weight);
        @Nullable var cached = shapeCache.get(key);
        if (cached != null) return cached;
        var style = org.glavo.oruto.text.TextStyle.builder(fonts, size)
                .variations(List.of(VariationSetting.weight(weight)))
                .build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.LTR, TextAlign.START, rev, 1);
        var result = runtime().textLayoutEngine().layout(TextParagraph.of(text, style), limits);
        shapeCache.put(key, result);
        shapeMissCount++;
        org.glavo.oruto.theme.material3.internal.PickerShapeCacheStats.recordCalendarGridMiss();
        return result;
    }

    /// Draws centered text inside {@code rect}.
    private void drawCentered(Canvas canvas, String text, Rect rect, float fontSize, int weight, Color ink) {
        var shaped = shape(text, fontSize, weight);
        if (shaped == null) return;
        float x = rect.centerX() - shaped.extent().width() * 0.5f;
        float y = rect.centerY() - shaped.extent().height() * 0.5f;
        canvas.drawGlyphRuns(shaped.glyphRuns(), x, y, Brush.solid(ink));
    }

    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        var typo = tokens.typography();
        var loc = locale();
        boolean rtl = isRtl();
        boolean hasFocusRing = (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;

        // Top nav row: month+year toggle and prev/next buttons.
        String monthTitle = visibleMonth.getMonth().getDisplayName(TextStyle.FULL, loc) + " " + visibleMonth.getYear();
        float toggleX = rtl ? WIDTH - 196f : 0f;
        var toggleRect = new Rect(toggleX, 4f, 196f, 40f);
        if (hoveredNav == 0) {
            canvas.fillRoundedRect(RoundedRect.of(toggleRect, CornerRadii.all(20f)),
                    Brush.solid(M3StateLayer.overlayColor(colors.onSurfaceVariant(), M3StateLayer.HOVER_ALPHA)));
        }
        var labelRole = typo.labelLarge();
        var titleShaped = shape(monthTitle, labelRole.fontSize(), labelRole.fontWeight());
        if (titleShaped != null) {
            float tx = rtl ? toggleRect.maxX() - 12f - titleShaped.extent().width() : toggleRect.x() + 12f;
            float ty = toggleRect.centerY() - titleShaped.extent().height() * 0.5f;
            canvas.drawGlyphRuns(titleShaped.glyphRuns(), tx, ty, Brush.solid(colors.onSurfaceVariant()));
            float chevX = rtl ? tx - 22f : tx + titleShaped.extent().width() + 4f;
            VectorIcons.paint(canvas, yearPickerOpen ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                    new Rect(chevX, toggleRect.centerY() - 9f, 18f, 18f), colors.onSurfaceVariant(), 1.8f);
        }

        Rect prevRect = rtl ? new Rect(48f, 4f, 40f, 40f) : new Rect(WIDTH - 88f, 4f, 40f, 40f);
        Rect nextRect = rtl ? new Rect(4f, 4f, 40f, 40f) : new Rect(WIDTH - 44f, 4f, 40f, 40f);
        if (hoveredNav == 1) {
            canvas.fillRoundedRect(RoundedRect.of(prevRect, CornerRadii.all(20f)),
                    Brush.solid(M3StateLayer.overlayColor(colors.onSurfaceVariant(), M3StateLayer.HOVER_ALPHA)));
        }
        if (hoveredNav == 2) {
            canvas.fillRoundedRect(RoundedRect.of(nextRect, CornerRadii.all(20f)),
                    Brush.solid(M3StateLayer.overlayColor(colors.onSurfaceVariant(), M3StateLayer.HOVER_ALPHA)));
        }
        VectorIcons.paint(canvas, rtl ? StandardIcon.CHEVRON_RIGHT : StandardIcon.CHEVRON_LEFT,
                prevRect.inset(10f, 10f), colors.onSurfaceVariant(), 1.8f);
        VectorIcons.paint(canvas, rtl ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT,
                nextRect.inset(10f, 10f), colors.onSurfaceVariant(), 1.8f);

        if (yearPickerOpen) {
            paintYearGrid(canvas, colors, typo);
            return;
        }

        // Weekday captions.
        DayOfWeek firstDow = WeekFields.of(loc).getFirstDayOfWeek();
        var bodyRole = typo.bodyMedium();
        for (int c = 0; c < 7; c++) {
            DayOfWeek dow = firstDow.plus(c);
            String caption = dow.getDisplayName(TextStyle.NARROW_STANDALONE, loc);
            int visualCol = rtl ? 6 - c : c;
            var r = new Rect(visualCol * COL_W, NAV_ROW_H, COL_W, WEEKDAY_ROW_H);
            drawCentered(canvas, caption, r, bodyRole.fontSize(), bodyRole.fontWeight(), colors.onSurface());
        }

        // 6x7 day matrix with continuous range bands and circular indicators.
        LocalDate startCell = firstCellDate(loc);
        float hoverA = hoverAlpha.animateTo(this, hoveredCell >= 0 ? M3StateLayer.HOVER_ALPHA : 0f,
                tokens.motion().fastEffects());
        var dayRole = typo.bodyLarge();
        for (int i = 0; i < 42; i++) {
            LocalDate date = startCell.plusDays(i);
            boolean inMonth = date.getMonth() == visibleMonth.getMonth() && date.getYear() == visibleMonth.getYear();
            if (!inMonth && !rangeMode) continue;
            boolean enabled = isDateEnabled(date);
            int row = i / 7;
            int col = i % 7;
            int visualCol = rtl ? 6 - col : col;
            Rect cellBox = new Rect(visualCol * COL_W, NAV_ROW_H + WEEKDAY_ROW_H + row * DAY_ROW_H, COL_W, DAY_ROW_H);
            Rect circle = cellCircleRect(i);
            var circleShape = RoundedRect.of(circle, CornerRadii.all(CIRCLE_D * 0.5f));

            boolean isStart = rangeMode && selectedRange != null && date.equals(selectedRange.start());
            boolean isEnd = rangeMode && selectedRange != null && date.equals(selectedRange.end());
            boolean inRange = rangeMode && selectedRange != null && selectedRange.contains(date);
            boolean isSingleSelected = !rangeMode && date.equals(selectedDate);
            boolean isSelected = isSingleSelected || isStart || isEnd;
            boolean isToday = date.equals(today);

            // Range band behind circles (clipped half-width behind endpoints).
            if (inRange && selectedRange != null && !selectedRange.start().equals(selectedRange.end())) {
                float bandY = circle.y();
                float bandH = circle.height();
                if (isStart) {
                    float bx = rtl ? cellBox.x() : circle.centerX();
                    canvas.fillRect(new Rect(bx, bandY, cellBox.width() * 0.5f, bandH),
                            Brush.solid(colors.primaryContainer()));
                } else if (isEnd) {
                    float bx = rtl ? circle.centerX() : cellBox.x();
                    canvas.fillRect(new Rect(bx, bandY, cellBox.width() * 0.5f, bandH),
                            Brush.solid(colors.primaryContainer()));
                } else {
                    canvas.fillRect(new Rect(cellBox.x(), bandY, cellBox.width(), bandH),
                            Brush.solid(colors.primaryContainer()));
                }
            }

            if (isSelected) {
                canvas.fillRoundedRect(circleShape, Brush.solid(colors.primary()));
            } else if (isToday) {
                canvas.strokeRoundedRect(RoundedRect.of(circle.inset(0.5f, 0.5f), CornerRadii.all((CIRCLE_D - 1f) * 0.5f)),
                        1f, Brush.solid(colors.primary()));
            }

            if (enabled && i == hoveredCell && hoverA > 0f) {
                Color ink = isSelected ? colors.onPrimary() : colors.onSurface();
                canvas.fillRoundedRect(circleShape, Brush.solid(M3StateLayer.overlayColor(ink, hoverA)));
            }
            if (indication != null && circle.equals(rippleBounds)) {
                Color ink = isSelected ? colors.onPrimary() : colors.primary();
                indication.paintLayer(canvas, circle, circleShape, ink, ink,
                        false, false, false, false, null, tokens);
            }
            if (hasFocusRing && date.equals(focusedDate)) {
                canvas.strokeRoundedRect(
                        RoundedRect.of(circle.outset(1.5f, 1.5f), CornerRadii.all(CIRCLE_D * 0.5f + 1.5f)),
                        2f, Brush.solid(colors.secondary()));
            }

            Color textColor;
            if (isSelected) {
                textColor = colors.onPrimary();
            } else if (inRange && !isStart && !isEnd) {
                textColor = colors.onPrimaryContainer();
            } else if (!enabled || !inMonth) {
                textColor = M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
            } else if (isToday) {
                textColor = colors.primary();
            } else {
                textColor = colors.onSurface();
            }
            drawCentered(canvas, Integer.toString(date.getDayOfMonth()), circle,
                    dayRole.fontSize(), dayRole.fontWeight(), textColor);
        }
    }

    /// Paints the 3x6 year selection matrix.
    private void paintYearGrid(Canvas canvas, org.glavo.oruto.theme.material3.Material3ColorScheme colors,
                               org.glavo.oruto.theme.material3.Material3TypeScale typo) {
        float top = NAV_ROW_H + 8f;
        float cellW = WIDTH / YEAR_COLS;
        float cellH = (HEIGHT - top) / YEAR_ROWS;
        var role = typo.bodyLarge();
        for (int i = 0; i < YEAR_ROWS * YEAR_COLS; i++) {
            int year = yearWindowStart + i;
            int r = i / YEAR_COLS;
            int c = i % YEAR_COLS;
            Rect box = new Rect(c * cellW + 10f, top + r * cellH + 4f, cellW - 20f, Math.min(36f, cellH - 8f));
            var shape = RoundedRect.of(box, CornerRadii.all(box.height() * 0.5f));
            boolean selected = year == visibleMonth.getYear();
            boolean isCurrent = year == today.getYear();
            if (selected) {
                canvas.fillRoundedRect(shape, Brush.solid(colors.primary()));
            } else if (isCurrent) {
                canvas.strokeRoundedRect(shape, 1f, Brush.solid(colors.primary()));
            }
            if (i == hoveredCell) {
                Color ink = selected ? colors.onPrimary() : colors.onSurface();
                canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(ink, M3StateLayer.HOVER_ALPHA)));
            }
            Color ink = selected ? colors.onPrimary() : isCurrent ? colors.primary() : colors.onSurface();
            drawCentered(canvas, Integer.toString(year), box, role.fontSize(), role.fontWeight(), ink);
        }
    }
}
