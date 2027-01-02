package org.glavo.oruto.widgets;

import java.time.LocalTime;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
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
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Lookless desktop-style time picker with a compact trigger and looping column selector popup
/// (or inline columns) supporting mouse wheel, drag snapping, arrow keys, and numeric typing.
@NotNullByDefault
public final class TimePickerWidget extends Component implements FocusEditable {
    /// Local value backing uncontrolled pickers.
    private final @Nullable Signal<LocalTime> localValue;
    /// Authoritative value source.
    private final ReadableSignal<LocalTime> source;
    /// External listener invoked on committed changes.
    private Consumer<LocalTime> listener;
    /// Draft time edited while the popup is open (discarded on Cancel / Escape / click-outside).
    private final Signal<LocalTime> draft;
    /// Popup open state.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Display hour convention.
    private TimeFormat format = TimeFormat.LOCALE_DEFAULT;
    /// Minute increment between selectable rows (`1..30`).
    private int minuteStep = 1;
    /// Whether the seconds column is included.
    private boolean showSeconds;
    /// Optional inclusive minimum selectable time.
    private @Nullable LocalTime minTime;
    /// Optional inclusive maximum selectable time.
    private @Nullable LocalTime maxTime;
    /// Whether to display columns inline instead of inside a popup.
    private boolean inline;
    /// Trigger placeholder when desired.
    private String placeholder = "--:--";
    /// Trigger control density.
    private ControlSize size = ControlSize.M;
    /// Selector column presentation mode (`COLUMNS` or `WHEEL`).
    private TimePickerDisplayMode displayMode = TimePickerDisplayMode.COLUMNS;
    /// Optional validation error state.
    private org.glavo.oruto.base.reactive.ReadableBooleanSignal invalid = Signal.ofBoolean(false);
    /// Live trigger control when in popup mode.
    private @Nullable Trigger trigger;
    /// Live popover wrapper when in popup mode.
    private @Nullable PopoverWidget popover;

    /// Constructs a time picker backed by either local or external state.
    private TimePickerWidget(@Nullable Signal<LocalTime> localValue, ReadableSignal<LocalTime> source,
                             Consumer<LocalTime> listener) {
        this.localValue = localValue;
        this.source = source;
        this.listener = Objects.requireNonNull(listener, "listener");
        this.draft = Signal.of(source.peek());
    }

    /// Creates an uncontrolled time picker initialized to {@code initial}.
    public static TimePickerWidget of(LocalTime initial) {
        Objects.requireNonNull(initial, "initial");
        var sig = Signal.of(initial);
        return new TimePickerWidget(sig, sig, _ -> {});
    }

    /// Creates a controlled time picker bound to {@code value}.
    public static TimePickerWidget controlled(ReadableSignal<LocalTime> value, Consumer<LocalTime> onChange) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(onChange, "onChange");
        return new TimePickerWidget(null, value, onChange);
    }

    /// Sets the clock display format ({@link TimeFormat#LOCALE_DEFAULT} by default).
    public TimePickerWidget format(TimeFormat value) {
        checkBeforeMount();
        format = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Sets the minute increment (`1..30`).
    public TimePickerWidget minuteStep(int step) {
        checkBeforeMount();
        if (step < 1 || step > 30) {
            throw new IllegalArgumentException("minuteStep must be in 1..30: " + step);
        }
        minuteStep = step;
        if (localValue != null) localValue.set(normalize(localValue.peek()));
        draft.set(normalize(draft.peek()));
        return this;
    }

    /// Shows or hides the seconds column.
    public TimePickerWidget showSeconds(boolean value) {
        checkBeforeMount();
        showSeconds = value;
        if (localValue != null) localValue.set(normalize(localValue.peek()));
        draft.set(normalize(draft.peek()));
        return this;
    }

    /// Configures optional inclusive {@code minTime} and {@code maxTime} bounds.
    public TimePickerWidget range(@Nullable LocalTime min, @Nullable LocalTime max) {
        checkBeforeMount();
        if (min != null && max != null && min.isAfter(max)) {
            throw new IllegalArgumentException("minTime must not exceed maxTime");
        }
        minTime = min;
        maxTime = max;
        if (localValue != null) localValue.set(normalize(localValue.peek()));
        draft.set(normalize(draft.peek()));
        return this;
    }

    /// Displays the column picker inline when {@code true}, or inside an anchored popover when {@code false}.
    public TimePickerWidget inline(boolean value) {
        checkBeforeMount();
        inline = value;
        return this;
    }

    /// Sets the trigger placeholder text.
    public TimePickerWidget placeholder(String value) {
        checkBeforeMount();
        placeholder = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Sets the trigger control size.
    public TimePickerWidget size(ControlSize value) {
        checkBeforeMount();
        size = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Selects compact columns or inertial {@link WheelPickerWidget} drum columns.
    public TimePickerWidget displayMode(TimePickerDisplayMode mode) {
        checkBeforeMount();
        displayMode = Objects.requireNonNull(mode, "mode");
        return this;
    }

    /// Returns the configured selector display mode.
    public TimePickerDisplayMode displayMode() {
        return displayMode;
    }

    /// Binds a reactive validation error state onto the trigger.
    public TimePickerWidget invalid(ReadableSignal<Boolean> value) {
        Objects.requireNonNull(value, "value");
        return invalid(new org.glavo.oruto.base.reactive.ReadableBooleanSignal() {
            @Override public boolean get() { return value.get(); }
            @Override public boolean peek() { return value.peek(); }
        });
    }

    /// Binds invalid validation chrome to an unboxed primitive boolean signal.
    public TimePickerWidget invalid(org.glavo.oruto.base.reactive.ReadableBooleanSignal value) {
        checkBeforeMount();
        invalid = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Replaces the change listener.
    public TimePickerWidget onChange(Consumer<LocalTime> value) {
        checkMutation();
        listener = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Returns the currently committed time value.
    public LocalTime value() {
        return source.peek();
    }

    /// Returns the current draft time edited inside an open popup.
    public LocalTime draftValue() {
        return draft.peek();
    }

    /// Returns whether the popup selector is currently open.
    public boolean isOpen() {
        return !inline && open.peek();
    }

    /// Opens the selector popup and seeds the draft from the committed value.
    public void open() {
        if (inline || SkinDrawing.isEffectivelyDisabled(this) || open.peek()) return;
        draft.set(normalize(source.peek()));
        open.set(true);
    }

    /// Cancels and closes the selector popup without committing draft edits.
    public void cancel() {
        if (inline || !open.peek()) return;
        draft.set(normalize(source.peek()));
        open.set(false);
    }

    /// Commits the current draft time and closes the selector popup.
    public void confirm() {
        LocalTime next = normalize(draft.peek());
        commit(next);
        if (!inline) open.set(false);
    }

    /// Snaps minute to {@link #minuteStep}, zeroes seconds when hidden, and clamps to `[minTime, maxTime]`.
    public LocalTime normalize(LocalTime raw) {
        int sec = showSeconds ? raw.getSecond() : 0;
        int min = raw.getMinute();
        if (minuteStep > 1) {
            int rounded = Math.round((float) min / minuteStep) * minuteStep;
            min = Math.min((59 / minuteStep) * minuteStep, Math.max(0, rounded));
        }
        LocalTime result = LocalTime.of(raw.getHour(), min, sec);
        if (minTime != null && result.isBefore(minTime)) {
            result = minTime;
        }
        if (maxTime != null && result.isAfter(maxTime)) {
            result = maxTime;
        }
        return result;
    }

    /// Resolves whether 12-hour format is active for {@code locale}.
    public boolean uses12HourClock(Locale locale) {
        return switch (format) {
            case HOUR_12 -> true;
            case HOUR_24 -> false;
            case LOCALE_DEFAULT -> {
                String pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                        null, FormatStyle.SHORT, IsoChronology.INSTANCE, locale);
                yield pattern.indexOf('h') >= 0 || pattern.indexOf('K') >= 0;
            }
        };
    }

    /// Formats {@code time} using this picker's clock format and seconds setting for {@code locale}.
    public String formatTime(LocalTime time, Locale locale) {
        boolean is12h = uses12HourClock(locale);
        String pattern = is12h
                ? (showSeconds ? "hh:mm:ss a" : "hh:mm a")
                : (showSeconds ? "HH:mm:ss" : "HH:mm");
        return DateTimeFormatter.ofPattern(pattern, locale).format(time);
    }

    /// Returns the trigger widget when mounted in popup mode.
    public @Nullable Trigger trigger() {
        return trigger;
    }

    @Override
    public boolean supportsEditMode(@Nullable PartId part) {
        return !SkinDrawing.isEffectivelyDisabled(this);
    }

    @Override
    public EditModeTrigger editModeTrigger(@Nullable PartId part) {
        return EditModeTrigger.ROTARY_ONLY;
    }

    @Override
    public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        if (delta == 0) return true;
        LocalTime base = normalize(source.peek());
        LocalTime stepped = base.plusMinutes((long) delta * minuteStep);
        commit(normalize(stepped));
        return true;
    }

    /// Commits {@code value} to local state and notifies the external listener.
    private void commit(LocalTime value) {
        LocalTime clamped = normalize(value);
        if (localValue != null) localValue.set(clamped);
        draft.set(clamped);
        listener.accept(clamped);
    }

    /// Updates draft (or commits directly when inline).
    private void updateDraft(LocalTime candidate) {
        LocalTime normalized = normalize(candidate);
        draft.set(normalized);
        if (inline) commit(normalized);
    }

    @Override
    protected Widget build(BuildContext cx) {
        if (inline) {
            return buildColumnPanel(false);
        }
        var t = new Trigger(this);
        trigger = t;
        popover = PopoverWidget.controlled(t, open, next -> {
                    if (next) open();
                    else cancel();
                }, () -> buildColumnPanel(true))
                .placement(PopoverPlacement.BOTTOM_START)
                .offset(6f)
                .padding(8f, 8f);
        return popover;
    }

    /// Builds the Hour / Minute / optional Second / optional AM-PM column selector panel.
    private Widget buildColumnPanel(boolean popupActions) {
        Locale locale = environment().get(Environment.LOCALE);
        boolean is12h = uses12HourClock(locale);
        ReadableSignal<LocalTime> shown = inline ? source : draft;

        var cols = new ArrayList<Widget>(4);
        if (displayMode == TimePickerDisplayMode.WHEEL) {
            addWheelPickerColumns(cols, shown, is12h);
        } else {
            if (is12h) {
                var hourLabels = new ArrayList<String>(12);
                for (int h = 1; h <= 12; h++) hourLabels.add(String.format(Locale.ROOT, "%02d", h));
                cols.add(new TimeWheelColumn("Hour", hourLabels, true,
                        () -> {
                            int h = shown.get().getHour() % 12;
                            return h == 0 ? 11 : h - 1;
                        },
                        idx -> {
                            LocalTime cur = shown.peek();
                            boolean pm = cur.getHour() >= 12;
                            int h12 = (idx + 1) % 12;
                            updateDraft(cur.withHour(pm ? h12 + 12 : h12));
                        }));
            } else {
                var hourLabels = new ArrayList<String>(24);
                for (int h = 0; h < 24; h++) hourLabels.add(String.format(Locale.ROOT, "%02d", h));
                cols.add(new TimeWheelColumn("Hour", hourLabels, true,
                        () -> shown.get().getHour(),
                        idx -> updateDraft(shown.peek().withHour(idx))));
            }

            var minuteLabels = new ArrayList<String>();
            var minuteValues = new ArrayList<Integer>();
            for (int m = 0; m < 60; m += minuteStep) {
                minuteLabels.add(String.format(Locale.ROOT, "%02d", m));
                minuteValues.add(m);
            }
            cols.add(new TimeWheelColumn("Minute", minuteLabels, true,
                    () -> {
                        int m = shown.get().getMinute();
                        int best = 0;
                        int bestDist = Integer.MAX_VALUE;
                        for (int i = 0; i < minuteValues.size(); i++) {
                            int dist = Math.abs(minuteValues.get(i) - m);
                            if (dist < bestDist) {
                                bestDist = dist;
                                best = i;
                            }
                        }
                        return best;
                    },
                    idx -> updateDraft(shown.peek().withMinute(minuteValues.get(idx)))));

            if (showSeconds) {
                var secLabels = new ArrayList<String>(60);
                for (int s = 0; s < 60; s++) secLabels.add(String.format(Locale.ROOT, "%02d", s));
                cols.add(new TimeWheelColumn("Second", secLabels, true,
                        () -> shown.get().getSecond(),
                        idx -> updateDraft(shown.peek().withSecond(idx))));
            }

            if (is12h) {
                cols.add(new TimeWheelColumn("Period", List.of("AM", "PM"), false,
                        () -> shown.get().getHour() >= 12 ? 1 : 0,
                        idx -> {
                            LocalTime cur = shown.peek();
                            int base = cur.getHour() % 12;
                            updateDraft(cur.withHour(idx == 1 ? base + 12 : base));
                        }));
            }
        }

        var wheelRow = RowWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(cols.toArray(Widget[]::new));
        if (!popupActions) {
            return BoxWidget.create()
                    .style(s -> s.paddingInline(8f).paddingBlock(8f)
                            .borderWidth(1f)
                            .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(environment()).metrics().popoverRadius()))
                            .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                            .bind(StyleKey.BORDER_COLOR, () -> Theme.from(environment()).palette().borderSubtle()))
                    .child(wheelRow);
        }

        var confirmBtn = IconButtonWidget.of(StandardIcon.CHECK, "Confirm time", this::confirm)
                .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.S);
        var cancelBtn = IconButtonWidget.of(StandardIcon.CLOSE, "Cancel time", this::cancel)
                .controlStyle(ControlStyle.QUIET).size(ControlSize.S);
        var actions = RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(cancelBtn, confirmBtn);
        return ColumnWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(wheelRow, DividerWidget.horizontal(), actions);
    }

    /// Composes zero-allocation {@link WheelPickerWidget#range} columns for {@link TimePickerDisplayMode#WHEEL}.
    private void addWheelPickerColumns(List<Widget> cols, ReadableSignal<LocalTime> shown, boolean is12h) {
        if (is12h) {
            var hourSignal = new org.glavo.oruto.base.reactive.ReadableIntSignal() {
                @Override public int get() { int h = shown.get().getHour() % 12; return h == 0 ? 12 : h; }
                @Override public int peek() { int h = shown.peek().getHour() % 12; return h == 0 ? 12 : h; }
            };
            cols.add(WheelPickerWidget.range(1, 12, hourSignal,
                            val -> {
                                LocalTime cur = shown.peek();
                                boolean pm = cur.getHour() >= 12;
                                int h12 = val % 12;
                                updateDraft(cur.withHour(pm ? h12 + 12 : h12));
                            },
                            v -> String.format(Locale.ROOT, "%02d", v))
                    .visibleCount(3).wrapAround(true).minWidth(56f).size(size)
                    .defaultAccessibleName("Hour"));
        } else {
            var hourSignal = new org.glavo.oruto.base.reactive.ReadableIntSignal() {
                @Override public int get() { return shown.get().getHour(); }
                @Override public int peek() { return shown.peek().getHour(); }
            };
            cols.add(WheelPickerWidget.range(0, 23, hourSignal,
                            val -> updateDraft(shown.peek().withHour(val)),
                            v -> String.format(Locale.ROOT, "%02d", v))
                    .visibleCount(3).wrapAround(true).minWidth(56f).size(size)
                    .defaultAccessibleName("Hour"));
        }

        int maxMinuteStepIdx = (59 / minuteStep);
        var minSignal = new org.glavo.oruto.base.reactive.ReadableIntSignal() {
            @Override public int get() { return Math.clamp(Math.round((float) shown.get().getMinute() / minuteStep), 0, maxMinuteStepIdx); }
            @Override public int peek() { return Math.clamp(Math.round((float) shown.peek().getMinute() / minuteStep), 0, maxMinuteStepIdx); }
        };
        cols.add(WheelPickerWidget.range(0, maxMinuteStepIdx, minSignal,
                        idx -> updateDraft(shown.peek().withMinute(idx * minuteStep)),
                        idx -> String.format(Locale.ROOT, "%02d", idx * minuteStep))
                .visibleCount(3).wrapAround(true).minWidth(56f).size(size)
                .defaultAccessibleName("Minute"));

        if (showSeconds) {
            var secSignal = new org.glavo.oruto.base.reactive.ReadableIntSignal() {
                @Override public int get() { return shown.get().getSecond(); }
                @Override public int peek() { return shown.peek().getSecond(); }
            };
            cols.add(WheelPickerWidget.range(0, 59, secSignal,
                            val -> updateDraft(shown.peek().withSecond(val)),
                            v -> String.format(Locale.ROOT, "%02d", v))
                    .visibleCount(3).wrapAround(true).minWidth(56f).size(size)
                    .defaultAccessibleName("Second"));
        }

        if (is12h) {
            var periodSignal = new org.glavo.oruto.base.reactive.ReadableIntSignal() {
                @Override public int get() { return shown.get().getHour() >= 12 ? 1 : 0; }
                @Override public int peek() { return shown.peek().getHour() >= 12 ? 1 : 0; }
            };
            cols.add(WheelPickerWidget.controlled(List.of("AM", "PM"), s -> s, periodSignal,
                            idx -> {
                                LocalTime cur = shown.peek();
                                int base = cur.getHour() % 12;
                                updateDraft(cur.withHour(idx == 1 ? base + 12 : base));
                            })
                    .visibleCount(3).wrapAround(false).minWidth(56f).size(size)
                    .defaultAccessibleName("Period"));
        }
    }

    /// Skinnable compact trigger button displaying the formatted time and clock glyph.
    @NotNullByDefault
    public static final class Trigger extends ThemedControl<Trigger> {
        /// Owning time picker component.
        private final TimePickerWidget owner;

        /// Creates a trigger bound to {@code owner}.
        Trigger(TimePickerWidget owner) {
            super(new TriggerBehavior(), new DefaultTriggerSkin());
            this.owner = owner;
            focusable(true);
            style(s -> s.cursor(CursorShape.POINTER));
        }

        /// Returns the formatted time currently shown on the trigger.
        public String displayText() {
            return owner.formatTime(owner.source.peek(), environment().get(Environment.LOCALE));
        }

        /// Returns the configured placeholder text.
        public String placeholder() {
            return owner.placeholder;
        }

        /// Returns whether the popup is currently expanded.
        public boolean isOpen() {
            return owner.isOpen();
        }

        /// Returns the configured control density size.
        public ControlSize size() {
            return owner.size;
        }

        /// Returns whether validation currently marks this trigger invalid.
        public boolean isInvalid() {
            return owner.invalid.peek();
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                owner.source.get();
                owner.open.get();
                owner.invalid.get();
            });
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.COMBO_BOX;
        }

        @Override
        public @Nullable String semanticName() {
            @Nullable String explicit = super.semanticName();
            return explicit != null ? explicit : "Time picker";
        }

        @Override
        public int semanticFlags(@Nullable PartId part) {
            return owner.isOpen() ? SemanticFlag.EXPANDED.mask() : 0;
        }

        @Override
        public boolean hasDynamicHitGeometry() {
            return false;
        }
    }

    /// Opens the popup on pointer click, Enter, Space, Down, or semantic `CLICK`.
    @NotNullByDefault
    private static final class TriggerBehavior implements ControlBehavior<Trigger> {
        @Override
        public void pointer(Trigger c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (c.isEffectivelyDisabled() || e.button() > 1) return;
            if (e.action() == PointerAction.DOWN) {
                c.focusManager().requestFocus(new FocusTarget(c), FocusOrigin.POINTER);
            } else if (e.action() == PointerAction.UP) {
                if (c.owner.isOpen()) c.owner.cancel();
                else c.owner.open();
                cx.preventDefault();
            }
        }

        @Override
        public void key(Trigger c, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (c.isEffectivelyDisabled() || e.action() != KeyAction.DOWN) return;
            var key = e.physicalKey();
            if (key == PhysicalKey.ENTER || key == PhysicalKey.SPACE || key == PhysicalKey.DOWN) {
                c.owner.open();
                cx.preventDefault();
            } else if (key == PhysicalKey.ESCAPE && c.owner.isOpen()) {
                c.owner.cancel();
                cx.preventDefault();
            }
        }

        @Override
        public boolean perform(Trigger c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || c.isEffectivelyDisabled()) return false;
            if (c.owner.isOpen()) c.owner.cancel();
            else c.owner.open();
            return true;
        }
    }

    /// Default / Spectrum 2 lookless trigger skin rendering formatted text and trailing clock glyph.
    @NotNullByDefault
    private static final class DefaultTriggerSkin implements ControlSkin<Trigger> {
        @Override
        public LayoutMetrics measure(Trigger c, LayoutContext cx, BoxConstraints limits) {
            var theme = Theme.from(c.environment());
            float h = theme.height(c.size());
            String text = c.displayText();
            var shaped = c.shapeControlText(text, theme.metrics().fontMd(), 400f, 1.25f, 0f);
            float textW = shaped == null ? text.length() * 8f : shaped.extent().width();
            var size = limits.constrain(new Size(Math.max(116f, textW + 44f), h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(Trigger c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = Theme.from(c.environment());
            var p = theme.palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean hovered = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            boolean focused = !disabled && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            boolean active = !disabled && c.isOpen();
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float r = theme.metrics().fieldRadius();
            var shape = RoundedRect.of(box.inset(0.5f, 0.5f), CornerRadii.all(r));
            Color bg = disabled ? p.surfaceSubtle() : hovered ? p.surfaceHover() : p.surface();
            canvas.fillRoundedRect(shape, Brush.solid(bg));
            Color edge = c.isInvalid() ? p.negative()
                    : (active || focused) ? p.accent()
                    : p.border();
            canvas.strokeRoundedRect(shape, active ? 1.5f : 1f, Brush.solid(edge));
            Color ink = disabled ? p.textDisabled() : p.textPrimary();
            String caption = c.displayText();
            var shaped = c.shapeControlText(caption, theme.metrics().fontMd(), 400f, 1.25f, 0f);
            if (shaped != null) {
                float tx = rtl ? box.maxX() - 12f - shaped.extent().width() : box.x() + 12f;
                canvas.drawGlyphRuns(shaped.glyphRuns(), tx,
                        box.centerY() - shaped.extent().height() * 0.5f, Brush.solid(ink));
            }
            float ix = rtl ? box.x() + 10f : box.maxX() - 24f;
            VectorIcons.paint(canvas, StandardIcon.CLOCK,
                    new Rect(ix, box.centerY() - 7f, 14f, 14f),
                    disabled ? p.textDisabled() : p.textSecondary(), 1.4f);
            if (focused) {
                canvas.strokeRoundedRect(RoundedRect.of(box.inset(1f, 1f), CornerRadii.all(r)), 2f,
                        Brush.solid(p.focusRing()));
            }
        }
    }

    /// Snapped vertical selector column for Hour, Minute, Second, or AM/PM supporting wheel, drag, keys, and digits.
    @NotNullByDefault
    private static final class TimeWheelColumn extends Control<TimeWheelColumn, ControlBehavior<TimeWheelColumn>> {
        /// Row height in logical dp.
        private static final float ROW_HEIGHT = 32f;
        /// Number of visible rows (previous, selected, next).
        private static final int VISIBLE_ROWS = 3;
        /// Column accessible name.
        private final String label;
        /// Immutable row captions.
        private final @Unmodifiable List<String> entries;
        /// Whether stepping wraps modulo {@link #entries} size.
        private final boolean loop;
        /// Reactive selected index reader.
        private final java.util.function.IntSupplier selectedIndex;
        /// Callback invoked when the user chooses a new index.
        private final IntConsumer onSelect;
        /// Drag start Y coordinate, or NaN when idle.
        private float dragStartY = Float.NaN;
        /// Index captured when pointer drag began.
        private int dragStartIndex;
        /// Pending numeric typing buffer.
        private final StringBuilder typeBuffer = new StringBuilder(2);
        /// Monotonic timestamp (nanos) of the last typed digit.
        private long lastTypeNanos;

        TimeWheelColumn(String label, List<String> entries, boolean loop,
                        java.util.function.IntSupplier selectedIndex, IntConsumer onSelect) {
            super(new WheelBehavior(), new WheelSkin());
            this.label = label;
            this.entries = List.copyOf(entries);
            this.loop = loop;
            this.selectedIndex = selectedIndex;
            this.onSelect = onSelect;
            focusable(true);
            semanticName(label);
            style(s -> s.cursor(CursorShape.POINTER));
        }

        private int currentIndex() {
            return Math.clamp(selectedIndex.getAsInt(), 0, entries.size() - 1);
        }

        private void step(int delta) {
            int n = entries.size();
            int cur = currentIndex();
            int next = loop ? Math.floorMod(cur + delta, n) : Math.clamp(cur + delta, 0, n - 1);
            if (next != cur) onSelect.accept(next);
        }

        private void handleDigit(int digit, long nowNanos) {
            if (!loop) return;
            if (nowNanos - lastTypeNanos > 900_000_000L || typeBuffer.length() >= 2) {
                typeBuffer.setLength(0);
            }
            lastTypeNanos = nowNanos;
            typeBuffer.append(digit);
            String candidate = typeBuffer.toString();
            int exact = matchValue(candidate);
            if (exact >= 0) {
                onSelect.accept(exact);
            } else if (typeBuffer.length() == 2) {
                typeBuffer.setLength(0);
                typeBuffer.append(digit);
                int single = matchValue(typeBuffer.toString());
                if (single >= 0) onSelect.accept(single);
            }
        }

        private int matchValue(String digits) {
            int target = Integer.parseInt(digits);
            for (int i = 0; i < entries.size(); i++) {
                if (Integer.parseInt(entries.get(i)) == target) return i;
            }
            return -1;
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(selectedIndex::getAsInt);
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.SLIDER;
        }

        @Override
        public Double semanticValueMin() {
            return 0.0;
        }

        @Override
        public Double semanticValueMax() {
            return (double) Math.max(0, entries.size() - 1);
        }

        @Override
        public Double semanticValueNow() {
            return (double) currentIndex();
        }
    }

    /// Wheel, click, drag-snap, keyboard arrow, and numeric typing handler for {@link TimeWheelColumn}.
    @NotNullByDefault
    private static final class WheelBehavior implements ControlBehavior<TimeWheelColumn> {
        @Override
        public void pointer(TimeWheelColumn c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.button() > 1) return;
            @Nullable var geom = c.layoutGeometry();
            float localY = geom == null ? e.y() : e.y() - geom.logicalBounds().y();
            switch (e.action()) {
                case DOWN -> {
                    c.focusManager().requestFocus(new FocusTarget(c), FocusOrigin.POINTER);
                    c.dragStartY = localY;
                    c.dragStartIndex = c.currentIndex();
                    cx.preventDefault();
                }
                case MOVE -> {
                    if (Float.isFinite(c.dragStartY)) {
                        int deltaRows = Math.round((c.dragStartY - localY) / TimeWheelColumn.ROW_HEIGHT);
                        int n = c.entries.size();
                        int next = c.loop
                                ? Math.floorMod(c.dragStartIndex + deltaRows, n)
                                : Math.clamp(c.dragStartIndex + deltaRows, 0, n - 1);
                        if (next != c.currentIndex()) c.onSelect.accept(next);
                        cx.preventDefault();
                    }
                }
                case UP -> {
                    if (Float.isFinite(c.dragStartY)) {
                        float moved = Math.abs(localY - c.dragStartY);
                        c.dragStartY = Float.NaN;
                        if (moved < 6f) {
                            int slot = Math.clamp((int) (localY / TimeWheelColumn.ROW_HEIGHT),
                                    0, TimeWheelColumn.VISIBLE_ROWS - 1);
                            int offset = slot - 1;
                            if (offset != 0) c.step(offset);
                        }
                        cx.preventDefault();
                    }
                }
                case CANCEL -> c.dragStartY = Float.NaN;
                case SCROLL -> {
                    float dy = e.scrollDeltaY();
                    if (dy != 0f) {
                        c.step(dy > 0f ? 1 : -1);
                        cx.preventDefault();
                        cx.stopPropagation();
                    }
                }
                default -> {}
            }
        }

        @Override
        public void key(TimeWheelColumn c, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (e.action() != KeyAction.DOWN && e.action() != KeyAction.REPEAT) return;
            switch (e.physicalKey()) {
                case UP -> { c.step(-1); cx.preventDefault(); }
                case DOWN -> { c.step(1); cx.preventDefault(); }
                case PAGE_UP -> { c.step(-5); cx.preventDefault(); }
                case PAGE_DOWN -> { c.step(5); cx.preventDefault(); }
                case HOME -> { c.onSelect.accept(0); cx.preventDefault(); }
                case END -> { c.onSelect.accept(c.entries.size() - 1); cx.preventDefault(); }
                default -> {
                    String text = e.text();
                    if (text != null && text.length() == 1) {
                        char ch = text.charAt(0);
                        if (ch >= '0' && ch <= '9') {
                            c.handleDigit(ch - '0', e.timestampNanos());
                            cx.preventDefault();
                        }
                    }
                }
            }
        }

        @Override
        public boolean perform(TimeWheelColumn c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            return switch (action) {
                case INCREMENT -> { c.step(1); yield true; }
                case DECREMENT -> { c.step(-1); yield true; }
                case SET_VALUE -> {
                    if (value instanceof Number n) {
                        c.onSelect.accept(Math.clamp(n.intValue(), 0, c.entries.size() - 1));
                        yield true;
                    }
                    yield false;
                }
                default -> false;
            };
        }
    }

    /// Paints three stacked wheel rows with a highlighted center selection band.
    @NotNullByDefault
    private static final class WheelSkin implements ControlSkin<TimeWheelColumn> {
        @Override
        public LayoutMetrics measure(TimeWheelColumn c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(56f, TimeWheelColumn.ROW_HEIGHT * TimeWheelColumn.VISIBLE_ROWS));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(TimeWheelColumn c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = Theme.from(c.environment());
            var p = theme.palette();
            boolean focused = (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
            int n = c.entries.size();
            int cur = c.currentIndex();
            var centerBand = new Rect(box.x() + 2f, box.y() + TimeWheelColumn.ROW_HEIGHT,
                    Math.max(0f, box.width() - 4f), TimeWheelColumn.ROW_HEIGHT);
            var pill = RoundedRect.of(centerBand, CornerRadii.all(theme.metrics().radiusSm()));
            canvas.fillRoundedRect(pill, Brush.solid(p.selectionFill()));
            if (hc || focused) {
                canvas.strokeRoundedRect(pill, focused ? 2f : 1f, Brush.solid(focused ? p.focusRing() : p.accent()));
            }
            for (int row = 0; row < TimeWheelColumn.VISIBLE_ROWS; row++) {
                int offset = row - 1;
                int idx = c.loop ? Math.floorMod(cur + offset, n) : cur + offset;
                if (idx < 0 || idx >= n) continue;
                String text = c.entries.get(idx);
                Color ink = offset == 0 ? p.textPrimary() : p.textSecondary();
                float weight = offset == 0 ? 600f : 400f;
                var shaped = c.shapeControlText(text, theme.metrics().fontMd(), weight, 1.2f, 0f);
                if (shaped != null) {
                    float ry = box.y() + row * TimeWheelColumn.ROW_HEIGHT;
                    canvas.drawGlyphRuns(shaped.glyphRuns(),
                            box.centerX() - shaped.extent().width() * 0.5f,
                            ry + (TimeWheelColumn.ROW_HEIGHT - shaped.extent().height()) * 0.5f,
                            Brush.solid(ink));
                }
            }
        }
    }
}
