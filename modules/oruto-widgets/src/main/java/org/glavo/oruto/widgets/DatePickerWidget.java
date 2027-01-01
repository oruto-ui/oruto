package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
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
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ControlSize;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Popover-backed date and date-range picker sharing chrome and validation semantics with {@link TextFieldWidget}.
@NotNullByDefault
public final class DatePickerWidget extends Component implements org.glavo.oruto.core.focus.FocusEditable {
    @Override public boolean supportsEditMode(@Nullable PartId part) {
        return !rangeMode && !isEffectivelyDisabled();
    }

    @Override public EditModeTrigger editModeTrigger(@Nullable PartId part) {
        return EditModeTrigger.ROTARY_ONLY;
    }

    @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        if (delta == 0) return true;
        @Nullable LocalDate current = value();
        LocalDate base = current != null ? current : (minDate != null ? minDate : LocalDate.now());
        LocalDate next = base.plusDays(delta);
        if (minDate != null && next.isBefore(minDate)) next = minDate;
        if (maxDate != null && next.isAfter(maxDate)) next = maxDate;
        if (localDate != null) localDate.set(next);
        dateListener.accept(next);
        return true;
    }
    /// Part identifier for the optional clear icon button inside the trigger.
    private static final PartId CLEAR_PART = PartId.of("clear");

    /// True when selecting an inclusive {@link DateRange}.
    private final boolean rangeMode;
    /// Single-date source.
    private final ReadableSignal<@Nullable LocalDate> dateSource;
    /// Uncontrolled single-date backing signal.
    private final @Nullable Signal<@Nullable LocalDate> localDate;
    /// Range source.
    private final ReadableSignal<@Nullable DateRange> rangeSource;
    /// Uncontrolled range backing signal.
    private final @Nullable Signal<@Nullable DateRange> localRange;
    /// External single-date listener.
    private Consumer<@Nullable LocalDate> dateListener;
    /// External range listener.
    private Consumer<@Nullable DateRange> rangeListener;
    /// Popover open state.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Formatted date placeholder when empty.
    private String placeholder = "YYYY-MM-DD";
    /// Date formatter applied to trigger display text.
    private DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE;
    /// Optional minimum selectable date.
    private @Nullable LocalDate minDate;
    /// Optional maximum selectable date.
    private @Nullable LocalDate maxDate;
    /// Optional disabled-date predicate.
    private @Nullable Predicate<LocalDate> disabledPredicate;
    /// Whether the inline clear button appears when a value is set.
    private boolean clearable;
    /// Trigger control density size.
    private ControlSize size = ControlSize.M;
    /// Validation error state signal.
    private org.glavo.oruto.base.reactive.ReadableBooleanSignal invalid = Signal.ofBoolean(false);
    /// Live trigger widget reference for focus restoration.
    private @Nullable Trigger trigger;
    /// Live popover wrapper reference.
    private @Nullable PopoverWidget popover;

    /// Initializes shared state for single-date and range pickers.
    private DatePickerWidget(boolean rangeMode,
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
    }

    /// Creates an uncontrolled single-date picker.
    public static DatePickerWidget of(@Nullable LocalDate initial) {
        return new DatePickerWidget(false, initial, null, ignored -> {}, null, null, ignored -> {});
    }

    /// Creates a controlled single-date picker.
    public static DatePickerWidget controlled(ReadableSignal<@Nullable LocalDate> value,
                                        Consumer<@Nullable LocalDate> onChange) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(onChange);
        return new DatePickerWidget(false, value.peek(), value, onChange, null, null, ignored -> {});
    }

    /// Creates an uncontrolled date-range picker.
    public static DatePickerWidget range(@Nullable DateRange initial) {
        return new DatePickerWidget(true, null, null, ignored -> {}, initial, null, ignored -> {});
    }

    /// Creates a controlled date-range picker.
    public static DatePickerWidget rangeControlled(ReadableSignal<@Nullable DateRange> value,
                                             Consumer<@Nullable DateRange> onChange) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(onChange);
        return new DatePickerWidget(true, null, null, ignored -> {}, value.peek(), value, onChange);
    }

    /// Sets the placeholder text displayed when no date is selected.
    public DatePickerWidget placeholder(String text) {
        checkMutation();
        placeholder = Objects.requireNonNull(text);
        if (trigger != null) trigger.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the date formatter for trigger text display.
    public DatePickerWidget format(DateTimeFormatter formatter) {
        checkMutation();
        this.formatter = Objects.requireNonNull(formatter);
        if (trigger != null) trigger.markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the inclusive minimum selectable date.
    public DatePickerWidget minDate(@Nullable LocalDate min) {
        checkMutation();
        minDate = min;
        return this;
    }

    /// Sets the inclusive maximum selectable date.
    public DatePickerWidget maxDate(@Nullable LocalDate max) {
        checkMutation();
        maxDate = max;
        return this;
    }

    /// Sets a custom predicate disabling matching dates.
    public DatePickerWidget disabledDates(Predicate<LocalDate> predicate) {
        checkMutation();
        disabledPredicate = Objects.requireNonNull(predicate);
        return this;
    }

    /// Enables or disables the inline clear button.
    public DatePickerWidget clearable(boolean enabled) {
        checkMutation();
        clearable = enabled;
        if (trigger != null) trigger.markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the trigger height and typography density.
    public DatePickerWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value);
        if (trigger != null) trigger.markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Applies static invalid validation chrome.
    public DatePickerWidget invalid(boolean value) {
        return invalid(Signal.ofBoolean(value));
    }

    /// Binds invalid validation chrome to a reactive signal.
    public DatePickerWidget invalid(ReadableSignal<Boolean> signal) {
        Objects.requireNonNull(signal, "signal");
        return invalid(new org.glavo.oruto.base.reactive.ReadableBooleanSignal() {
            @Override public boolean get() { return signal.get(); }
            @Override public boolean peek() { return signal.peek(); }
        });
    }

    /// Binds invalid validation chrome to an unboxed primitive boolean signal.
    public DatePickerWidget invalid(org.glavo.oruto.base.reactive.ReadableBooleanSignal signal) {
        checkMutation();
        invalid = Objects.requireNonNull(signal);
        invalidRevision.inc();
        if (trigger != null) trigger.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Invalidates trigger subscriptions when {@link #invalid} is replaced after mount.
    private final org.glavo.oruto.base.reactive.IntSignal invalidRevision = Signal.ofInt(0);

    /// Replaces the single-date change listener.
    public DatePickerWidget onChange(Consumer<@Nullable LocalDate> listener) {
        checkMutation();
        dateListener = Objects.requireNonNull(listener);
        return this;
    }

    /// Replaces the range change listener.
    public DatePickerWidget onRangeChange(Consumer<@Nullable DateRange> listener) {
        checkMutation();
        rangeListener = Objects.requireNonNull(listener);
        return this;
    }

    /// Returns the currently selected single date, or null.
    public @Nullable LocalDate value() {
        return rangeMode ? null : dateSource.peek();
    }

    /// Returns the currently selected range, or null.
    public @Nullable DateRange rangeValue() {
        return rangeMode ? rangeSource.peek() : null;
    }

    /// Whether the calendar popover is currently expanded.
    public boolean isOpen() {
        return open.peek();
    }

    /// Closes the popover programmatically.
    public void close() {
        if (popover != null && popover.isOpen()) popover.close();
        else open.set(false);
    }

    /// Whether this picker or any ancestor is disabled.
    boolean isEffectivelyDisabled() {
        return SkinDrawing.isEffectivelyDisabled(this);
    }

    /// Formats the active selection for display inside the trigger.
    private String displayText() {
        if (rangeMode) {
            @Nullable var r = rangeSource.peek();
            return r == null ? "" : formatter.format(r.start()) + " \u2013 " + formatter.format(r.end());
        }
        @Nullable var d = dateSource.peek();
        return d == null ? "" : formatter.format(d);
    }

    /// Clears the current selection.
    private void clearSelection() {
        if (isEffectivelyDisabled()) return;
        if (rangeMode) {
            if (localRange != null) localRange.set(null);
            rangeListener.accept(null);
        } else {
            if (localDate != null) localDate.set(null);
            dateListener.accept(null);
        }
    }

    /// Closes the popover, letting Popover restore focus with its original origin and ring visibility.
    private void closeAndRestoreFocus() {
        if (popover != null) popover.close();
        else open.set(false);
    }

    /// Builds the trigger wrapped in a lazily populated calendar popover.
    @Override protected Widget build(BuildContext cx) {
        var btn = new Trigger(this);
        trigger = btn;
        var pop = PopoverWidget.controlled(btn, open, next -> {
            if (next && isEffectivelyDisabled()) return;
            open.set(next);
        }, this::buildCalendar).placement(PopoverPlacement.BOTTOM_START).padding(12f, 12f);
        popover = pop;
        return pop;
    }

    /// Lazily constructs the bound {@link CalendarWidget} whenever the popover opens.
    private CalendarWidget buildCalendar() {
        CalendarWidget cal;
        if (rangeMode) {
            cal = CalendarWidget.rangeControlled(rangeSource, next -> {
                if (localRange != null) localRange.set(next);
                rangeListener.accept(next);
            });
            cal.rangeCompletionHook(completed -> {
                if (completed) closeAndRestoreFocus();
            });
        } else {
            cal = CalendarWidget.controlled(dateSource, next -> {
                if (localDate != null) localDate.set(next);
                dateListener.accept(next);
                closeAndRestoreFocus();
            });
        }
        if (minDate != null) cal.minDate(minDate);
        if (maxDate != null) cal.maxDate(maxDate);
        if (disabledPredicate != null) cal.disabledDates(disabledPredicate);
        return cal;
    }

    /// Field-styled trigger displaying the formatted date, optional clear button, and calendar icon.
    @NotNullByDefault
    private static final class Trigger extends ThemedControl<Trigger> implements org.glavo.oruto.core.focus.FocusEditable {
        @Override public boolean supportsEditMode(@Nullable PartId part) {
            return part == null && owner.supportsEditMode(null);
        }

        @Override public EditModeTrigger editModeTrigger(@Nullable PartId part) {
            return EditModeTrigger.ROTARY_ONLY;
        }

        @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
            return owner.handleEditStep(null, delta);
        }
        /// Owning date picker.
        private final DatePickerWidget owner;

        /// Creates the trigger button.
        Trigger(DatePickerWidget owner) {
            super(new TriggerBehavior(), new TriggerSkin());
            this.owner = owner;
            semanticName(owner.rangeMode ? "Date range" : "Date");
            style(s -> s.cursor(CursorShape.POINTER));
        }

        /// Watches value, open, and validation signals without forcing layout re-measurement.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                owner.invalidRevision.get();
                owner.dateSource.get();
                owner.rangeSource.get();
                owner.open.get();
                owner.invalid.get();
            });
        }

        /// Exposes button semantics.
        @Override public SemanticRole semanticRole() { return SemanticRole.BUTTON; }

        /// Reports popover expansion.
        @Override public int semanticFlags(@Nullable PartId part) {
            return part == null && owner.open.peek() ? SemanticFlag.EXPANDED.mask() : 0;
        }

        /// Reports the formatted date value inside the semantic label.
        @Override public String semanticName() {
            @Nullable String explicit = super.semanticName();
            String value = owner.displayText();
            if (value.isEmpty()) return explicit != null ? explicit : "";
            return explicit != null && !explicit.isEmpty() ? explicit + " " + value : value;
        }

        /// Returns whether the inline clear button is currently active.
        boolean showClear() {
            return owner.clearable && !owner.isEffectivelyDisabled() && !owner.displayText().isEmpty();
        }

        /// Requests pointer focus on this trigger.
        void focusSelf() {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
        }

        /// Shapes trigger text using the inherited font chain.
        @Nullable org.glavo.oruto.text.TextLayoutResult shapeReadout(String text, float fontSize) {
            return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize);
        }
    }

    /// Pointer and keyboard activation behavior for the date picker trigger.
    @NotNullByDefault
    private static final class TriggerBehavior implements ControlBehavior<Trigger> {
        /// Clears when hitting the clear button, otherwise toggles the calendar popover.
        @Override public void pointer(Trigger c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() != PointerAction.DOWN || e.button() > 1 || c.owner.isEffectivelyDisabled()) return;
            c.focusSelf();
            if (cx.targetPartId() == CLEAR_PART && c.showClear()) {
                c.owner.clearSelection();
            } else {
                c.owner.open.set(!c.owner.open.peek());
            }
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Opens or toggles the popover on Enter, Space, or Down arrow.
        @Override public void key(Trigger c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            switch (cx.event().physicalKey()) {
                case ENTER, SPACE -> c.owner.open.set(!c.owner.open.peek());
                case DOWN -> { if (!c.owner.open.peek()) c.owner.open.set(true); }
                default -> { return; }
            }
            cx.preventDefault();
        }

        /// Supports assistive click activation on trigger or clear button.
        @Override public boolean perform(Trigger c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || c.owner.isEffectivelyDisabled()) return false;
            if (part == CLEAR_PART && c.showClear()) c.owner.clearSelection();
            else c.owner.open.set(!c.owner.open.peek());
            return true;
        }
    }

    /// Renders field chrome matching `TextField` and `ComboBox`.
    @NotNullByDefault
    private static final class TriggerSkin implements ControlSkin<Trigger> {
        /// Cached trigger text avoiding per-paint shaping.
        private @Nullable String cachedText;
        /// Cached font size for {@link #cachedLayout}.
        private float cachedSize;
        /// Cached shaped label.
        private @Nullable org.glavo.oruto.text.TextLayoutResult cachedLayout;
        /// Computes the clear button slot rect when visible.
        private Rect clearRect(Trigger c, Rect box) {
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float x = rtl ? box.x() + 26f : box.maxX() - 44f;
            return new Rect(x, box.centerY() - 9f, 18f, 18f);
        }

        /// Reserves standard field width and height.
        @Override public LayoutMetrics measure(Trigger c, LayoutContext cx, BoxConstraints limits) {
            boolean vertical = cx.writingMode().isVertical();
            float defaultW = c.owner.rangeMode ? 228f : 176f;
            float h = c.theme().height(c.owner.size);
            var size = limits.constrain(vertical ? new Size(h, defaultW) : new Size(defaultW, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Exposes the optional clear icon as a clickable subpart.
        @Override public @Unmodifiable List<SubPart> subParts(Trigger c, Rect bounds) {
            if (!c.showClear()) return List.of();
            return List.of(new SubPart(CLEAR_PART, clearRect(c, bounds), false, false,
                    SemanticRole.BUTTON, "Clear", null, null, null));
        }

        /// Draws border, background, formatted date/placeholder, optional clear button, and calendar icon.
        @Override public void paint(Trigger c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            boolean disabled = c.owner.isEffectivelyDisabled();
            boolean hover = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            boolean invalid = c.owner.invalid.peek();
            boolean expanded = c.owner.open.peek();
            var outline = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6f);
            canvas.fillRoundedRect(outline, Brush.solid(disabled ? p.surfaceSubtle() : p.surface()));
            var borderColor = invalid ? p.negative()
                    : expanded ? p.accent()
                    : disabled ? p.borderSubtle()
                    : hover ? p.borderStrong() : p.border();
            canvas.strokeRoundedRect(outline, expanded || invalid ? 1.5f : 1f, Brush.solid(borderColor));

            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            Rect iconRect = new Rect(rtl ? box.x() + 8f : box.maxX() - 22f, box.centerY() - 7f, 14f, 14f);
            VectorIcons.paint(canvas, StandardIcon.CALENDAR, iconRect,
                    disabled ? p.textDisabled() : p.textSecondary(), 1.5f);

            float trailingReserve = 28f;
            if (c.showClear()) {
                Rect cr = clearRect(c, box);
                if ((c.partPseudoStateMask(CLEAR_PART) & PseudoState.HOVERED.mask()) != 0) {
                    canvas.fillRoundedRect(RoundedRect.of(cr.x(), cr.y(), cr.width(), cr.height(), 4f),
                            Brush.solid(p.surfaceHover()));
                }
                VectorIcons.paint(canvas, StandardIcon.CLOSE, cr.inset(3f, 3f), p.textSecondary(), 1.5f);
                trailingReserve = 48f;
            }

            String value = c.owner.displayText();
            boolean isPlaceholder = value.isEmpty();
            String shown = isPlaceholder ? c.owner.placeholder : value;
            float fontSize = c.theme().fontSize(c.owner.size);
            if (!shown.equals(cachedText) || fontSize != cachedSize) {
                cachedLayout = c.shapeReadout(shown, fontSize);
                cachedText = shown;
                cachedSize = fontSize;
            }
            var label = cachedLayout;
            if (label != null) {
                var textInk = disabled ? p.textDisabled() : isPlaceholder ? p.textSecondary() : p.textPrimary();
                Rect clip = new Rect(box.x() + (rtl ? trailingReserve : 10f), box.y(),
                        Math.max(0f, box.width() - trailingReserve - 10f), box.height());
                float tx = rtl ? clip.maxX() - label.extent().width() : clip.x();
                float ty = box.centerY() - label.extent().height() * 0.5f;
                canvas.withClip(clip, cl -> cl.drawGlyphRuns(label.glyphRuns(), tx, ty, Brush.solid(textInk)));
            }
            c.ring(canvas, box, 6f, null);
        }
    }
}
