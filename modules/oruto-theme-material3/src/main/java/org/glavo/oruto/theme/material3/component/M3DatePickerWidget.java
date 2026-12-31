package org.glavo.oruto.theme.material3.component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.control.TextValidator;
import org.glavo.oruto.core.control.ValidationState;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.ModalWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 Date Picker supporting Modal (`28dp`), Docked (`16dp` popover), and Inline modes
/// for single {@link LocalDate} and inclusive {@link DateRange} selection with Calendar/Input toggle.
@NotNullByDefault
public final class M3DatePickerWidget extends ContainerWidget {
    /// Card width in dp.
    private static final float CARD_WIDTH = 360f;
    /// Default ISO formatter for keyboard input parsing/display.
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;

    /// Presentation mode.
    private final M3DatePickerMode mode;
    /// Whether range mode is enabled.
    private final boolean rangeMode;
    /// Authoritative open state signal (modal mode).
    private final ReadableBooleanSignal open;
    /// Open state change callback (modal mode).
    private final Consumer<Boolean> onOpenChange;
    /// Authoritative single date signal.
    private final ReadableSignal<@Nullable LocalDate> singleValue;
    /// Single date confirm/change callback.
    private final Consumer<@Nullable LocalDate> onSingleCommit;
    /// Authoritative date range signal.
    private final ReadableSignal<@Nullable DateRange> rangeValue;
    /// Date range confirm/change callback.
    private final Consumer<@Nullable DateRange> onRangeCommit;

    /// Initial input mode (`CALENDAR` or `INPUT`).
    private M3DatePickerInputMode initialInputMode = M3DatePickerInputMode.CALENDAR;
    /// Whether Calendar↔Input toggle button is shown.
    private boolean allowInputModeToggle = true;
    /// Optional inclusive min date.
    private @Nullable LocalDate minDate;
    /// Optional inclusive max date.
    private @Nullable LocalDate maxDate;
    /// Optional disabled date predicate.
    private @Nullable Predicate<LocalDate> disabledDates;
    /// Formatter used in header/trigger display and input mode.
    private DateTimeFormatter formatter = ISO;
    /// Supporting title text.
    private @Nullable String title;
    /// Confirm button label.
    private String confirmLabel = "OK";
    /// Cancel button label.
    private String cancelLabel = "Cancel";

    /// Active draft input mode.
    private final Signal<M3DatePickerInputMode> inputMode = Signal.of(M3DatePickerInputMode.CALENDAR);
    /// Draft single date while editing inside modal/input.
    private final Signal<@Nullable LocalDate> draftSingle = Signal.of(null);
    /// Draft range while editing inside modal/input.
    private final Signal<@Nullable DateRange> draftRange = Signal.of(null);
    /// Docked popover open state.
    private final BooleanSignal dockedOpen = Signal.ofBoolean(false);
    /// Input mode raw text signals.
    private final Signal<String> singleInputText = Signal.of("");
    private final Signal<String> rangeStartText = Signal.of("");
    private final Signal<String> rangeEndText = Signal.of("");
    /// Live validation error signals.
    private final Signal<@Nullable String> singleError = Signal.of(null);
    private final Signal<@Nullable String> rangeStartError = Signal.of(null);
    private final Signal<@Nullable String> rangeEndError = Signal.of(null);
    /// Whether current input draft is valid to confirm.
    private final BooleanSignal inputValid = Signal.ofBoolean(true);

    /// Cached calendar grid when mounted inside the active card.
    private @Nullable M3CalendarGrid activeGrid;
    /// Anchored docked overlay node.
    private @Nullable ShowWidget dockedOverlay;
    /// Trigger text field in docked mode.
    private @Nullable M3TextFieldWidget dockedTrigger;
    /// Optional modal wrapper when in `MODAL` mode.
    private @Nullable ModalWidget modal;
    /// Active modal confirm button updated reactively without leaking effects across reopens.
    private @Nullable ActionButtonWidget activeOkButton;

    /// Constructs a single or range date picker widget.
    private M3DatePickerWidget(
            M3DatePickerMode mode, boolean rangeMode,
            ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
            ReadableSignal<@Nullable LocalDate> singleValue, Consumer<@Nullable LocalDate> onSingleCommit,
            ReadableSignal<@Nullable DateRange> rangeValue, Consumer<@Nullable DateRange> onRangeCommit) {
        this.mode = Objects.requireNonNull(mode, "mode");
        this.rangeMode = rangeMode;
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.singleValue = Objects.requireNonNull(singleValue, "singleValue");
        this.onSingleCommit = Objects.requireNonNull(onSingleCommit, "onSingleCommit");
        this.rangeValue = Objects.requireNonNull(rangeValue, "rangeValue");
        this.onRangeCommit = Objects.requireNonNull(onRangeCommit, "onRangeCommit");
        this.draftSingle.set(singleValue.peek());
        this.draftRange.set(rangeValue.peek());
        syncTextFromDraft();
        rebuildRoot();
    }

    /// Creates a modal single-date picker.
    public static M3DatePickerWidget modal(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                           ReadableSignal<@Nullable LocalDate> value,
                                           Consumer<@Nullable LocalDate> onConfirm) {
        return new M3DatePickerWidget(M3DatePickerMode.MODAL, false, open, onOpenChange,
                value, onConfirm, Signal.of(null), _ -> {});
    }

    /// Creates a docked single-date picker with an outlined trigger field and calendar popover.
    public static M3DatePickerWidget docked(ReadableSignal<@Nullable LocalDate> value,
                                            Consumer<@Nullable LocalDate> onChange) {
        var stubOpen = Signal.ofBoolean(false);
        return new M3DatePickerWidget(M3DatePickerMode.DOCKED, false, stubOpen, stubOpen::set,
                value, onChange, Signal.of(null), _ -> {});
    }

    /// Creates an inline single-date picker.
    public static M3DatePickerWidget inline(ReadableSignal<@Nullable LocalDate> value,
                                            Consumer<@Nullable LocalDate> onChange) {
        var stubOpen = Signal.ofBoolean(false);
        return new M3DatePickerWidget(M3DatePickerMode.INLINE, false, stubOpen, stubOpen::set,
                value, onChange, Signal.of(null), _ -> {});
    }

    /// Creates a modal inclusive date-range picker.
    public static M3DatePickerWidget rangeModal(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                                ReadableSignal<@Nullable DateRange> value,
                                                Consumer<@Nullable DateRange> onConfirm) {
        return new M3DatePickerWidget(M3DatePickerMode.MODAL, true, open, onOpenChange,
                Signal.of(null), _ -> {}, value, onConfirm);
    }

    /// Creates an inline inclusive date-range picker.
    public static M3DatePickerWidget rangeInline(ReadableSignal<@Nullable DateRange> value,
                                                 Consumer<@Nullable DateRange> onChange) {
        var stubOpen = Signal.ofBoolean(false);
        return new M3DatePickerWidget(M3DatePickerMode.INLINE, true, stubOpen, stubOpen::set,
                Signal.of(null), _ -> {}, value, onChange);
    }

    /// Sets the initial input mode (`CALENDAR` or `INPUT`).
    public M3DatePickerWidget initialInputMode(M3DatePickerInputMode value) {
        checkBeforeMount();
        initialInputMode = Objects.requireNonNull(value, "value");
        inputMode.set(value);
        return this;
    }

    /// Shows or hides the Calendar/Input toggle button in the header.
    public M3DatePickerWidget allowInputModeToggle(boolean value) {
        checkBeforeMount();
        allowInputModeToggle = value;
        return this;
    }

    /// Sets the inclusive minimum selectable date.
    public M3DatePickerWidget minDate(@Nullable LocalDate value) {
        checkMutation();
        minDate = value;
        if (activeGrid != null) activeGrid.setConstraints(minDate, maxDate, disabledDates);
        revalidateInputs();
        return this;
    }

    /// Sets the inclusive maximum selectable date.
    public M3DatePickerWidget maxDate(@Nullable LocalDate value) {
        checkMutation();
        maxDate = value;
        if (activeGrid != null) activeGrid.setConstraints(minDate, maxDate, disabledDates);
        revalidateInputs();
        return this;
    }

    /// Sets a custom predicate disabling specific dates.
    public M3DatePickerWidget disabledDates(@Nullable Predicate<LocalDate> predicate) {
        checkMutation();
        disabledDates = predicate;
        if (activeGrid != null) activeGrid.setConstraints(minDate, maxDate, disabledDates);
        revalidateInputs();
        return this;
    }

    /// Sets the formatter used for header/trigger display and input parsing.
    public M3DatePickerWidget formatter(DateTimeFormatter value) {
        checkMutation();
        formatter = Objects.requireNonNull(value, "value");
        syncTextFromDraft();
        revalidateInputs();
        return this;
    }

    /// Overrides the supporting title text (`"Select date"` / `"Select dates"` default).
    public M3DatePickerWidget title(@Nullable String value) {
        checkBeforeMount();
        title = value;
        return this;
    }

    /// Sets the confirm button label (`"OK"` default).
    public M3DatePickerWidget confirmLabel(String value) {
        checkBeforeMount();
        confirmLabel = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Sets the cancel button label (`"Cancel"` default).
    public M3DatePickerWidget cancelLabel(String value) {
        checkBeforeMount();
        cancelLabel = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Returns the active input mode (`CALENDAR` or `INPUT`).
    public M3DatePickerInputMode inputMode() {
        return inputMode.peek();
    }

    /// Toggles between {@link M3DatePickerInputMode#CALENDAR} and {@link M3DatePickerInputMode#INPUT}.
    public void toggleInputMode() {
        var next = inputMode.peek() == M3DatePickerInputMode.CALENDAR
                ? M3DatePickerInputMode.INPUT : M3DatePickerInputMode.CALENDAR;
        if (next == M3DatePickerInputMode.INPUT) {
            syncTextFromDraft();
            revalidateInputs();
        }
        inputMode.set(next);
    }

    /// Returns whether the current draft/input satisfies all date constraints.
    public boolean isInputValid() {
        return inputValid.peek();
    }

    /// Returns the calendar grid widget when currently mounted.
    public @Nullable Widget activeCalendarGrid() {
        return activeGrid;
    }

    /// Returns whether the docked popover is currently open.
    public boolean isDockedOpen() {
        return dockedOpen.peek();
    }

    /// Returns the current single-date draft value.
    public @Nullable LocalDate draftSingle() {
        return draftSingle.peek();
    }

    /// Returns the current range draft value.
    public @Nullable DateRange draftRange() {
        return draftRange.peek();
    }

    /// Builds the root widget subtree matching {@link #mode}.
    private void rebuildRoot() {
        switch (mode) {
            case MODAL -> {
                var m = ModalWidget.controlled(open, onOpenChange, () -> buildCard(true))
                        .framed(false)
                        .maxWidth(CARD_WIDTH);
                this.modal = m;
                children(m);
            }
            case DOCKED -> {
                var field = M3TextFieldWidget.of(M3TextFieldVariant.OUTLINED, title != null ? title : "Date");
                field.input().readOnly(true);
                field.trailingIcon(StandardIcon.CALENDAR);
                field.onPointer(EventPhase.CAPTURING, cx -> {
                    if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                        dockedOpen.set(!dockedOpen.peek());
                        cx.stopPropagation();
                    }
                });
                field.onKey(EventPhase.AT_TARGET, cx -> {
                    var e = cx.event();
                    if (e.action() == KeyAction.DOWN
                            && (e.physicalKey() == PhysicalKey.ENTER || e.physicalKey() == PhysicalKey.SPACE
                            || e.physicalKey() == PhysicalKey.DOWN)) {
                        dockedOpen.set(true);
                        cx.preventDefault();
                        cx.stopPropagation();
                    } else if (e.action() == KeyAction.DOWN && e.physicalKey() == PhysicalKey.ESCAPE && dockedOpen.peek()) {
                        dockedOpen.set(false);
                        cx.preventDefault();
                        cx.stopPropagation();
                    }
                });
                this.dockedTrigger = field;
                var overlay = ShowWidget.when(dockedOpen, () -> buildCard(false));
                this.dockedOverlay = overlay;
                children(field, overlay);
            }
            case INLINE -> children(buildCard(false));
        }
    }

    @Override
    public void onOutsidePress() {
        if (mode == M3DatePickerMode.DOCKED && dockedOpen.peek()) {
            dockedOpen.set(false);
        }
    }

    @Override
    public boolean isOverlay() {
        return (mode == M3DatePickerMode.MODAL && open.peek())
                || (mode == M3DatePickerMode.DOCKED && dockedOpen.peek());
    }

    @Override
    protected void onMount() {
        super.onMount();
        if (mode == M3DatePickerMode.MODAL) {
            boolean[] first = {true};
            mountScope().effect(() -> {
                boolean isOpen = open.get();
                if (first[0]) {
                    first[0] = false;
                    return;
                }
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    if (isOpen) {
                        draftSingle.set(singleValue.peek());
                        draftRange.set(rangeValue.peek());
                        inputMode.set(initialInputMode);
                        syncTextFromDraft();
                        revalidateInputs();
                    } else {
                        activeOkButton = null;
                    }
                });
            });
        } else {
            boolean[] firstSingle = {true};
            mountScope().effect(() -> {
                var v = singleValue.get();
                if (firstSingle[0]) {
                    firstSingle[0] = false;
                    return;
                }
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive() || rangeMode) return;
                    draftSingle.set(v);
                    if (dockedTrigger != null) {
                        dockedTrigger.input().requestText(v == null ? "" : formatter.format(v));
                    }
                    if (activeGrid != null) activeGrid.setSelection(v);
                });
            });
            boolean[] firstRange = {true};
            mountScope().effect(() -> {
                var r = rangeValue.get();
                if (firstRange[0]) {
                    firstRange[0] = false;
                    return;
                }
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive() || !rangeMode) return;
                    draftRange.set(r);
                    if (activeGrid != null) activeGrid.setRangeSelection(r);
                });
            });
        }
    }

    /// Synchronizes the modal OK button's disabled state with {@link #inputValid}.
    private void syncOkButton(boolean valid) {
        var btn = activeOkButton;
        if (btn != null && btn.isMounted() && btn.isDisabled() == valid) {
            btn.disabled(!valid);
        }
    }

    /// Formats the headline date string for the modal/inline header.
    private String formatHeadline() {
        var loc = isMounted() ? environment().get(Environment.LOCALE) : Locale.getDefault();
        var shortFmt = DateTimeFormatter.ofPattern("EEE, MMM d", loc);
        var rangeFmt = DateTimeFormatter.ofPattern("MMM d", loc);
        if (rangeMode) {
            var r = draftRange.get();
            if (r == null) return "Start date – End date";
            return rangeFmt.format(r.start()) + " – " + rangeFmt.format(r.end());
        }
        var d = draftSingle.get();
        return d == null ? "Selected date" : shortFmt.format(d);
    }

    /// Synchronizes keyboard input fields from the current draft date/range.
    private void syncTextFromDraft() {
        if (rangeMode) {
            var r = draftRange.peek();
            rangeStartText.set(r == null ? "" : formatter.format(r.start()));
            rangeEndText.set(r == null ? "" : formatter.format(r.end()));
        } else {
            var d = draftSingle.peek();
            singleInputText.set(d == null ? "" : formatter.format(d));
        }
    }

    /// Validates a parsed date against min/max/disabled rules and returns a message or `null`.
    private @Nullable String checkDateConstraints(LocalDate date) {
        if (minDate != null && date.isBefore(minDate)) return "Date before " + formatter.format(minDate);
        if (maxDate != null && date.isAfter(maxDate)) return "Date after " + formatter.format(maxDate);
        if (disabledDates != null && disabledDates.test(date)) return "Date not allowed";
        return null;
    }

    /// Parses a candidate string with {@link #formatter} (falling back to ISO-8601).
    private @Nullable LocalDate parseDate(String text) {
        var trimmed = text.trim();
        if (trimmed.isEmpty()) return null;
        try {
            return LocalDate.parse(trimmed, formatter);
        } catch (DateTimeParseException first) {
            if (!formatter.equals(ISO)) {
                try {
                    return LocalDate.parse(trimmed, ISO);
                } catch (DateTimeParseException ignored) {}
            }
            return null;
        }
    }

    /// Revalidates input mode fields and updates draft + {@link #inputValid}.
    private void revalidateInputs() {
        if (inputMode.peek() != M3DatePickerInputMode.INPUT) {
            singleError.set(null);
            rangeStartError.set(null);
            rangeEndError.set(null);
            inputValid.set(true);
            syncOkButton(true);
            return;
        }
        if (!rangeMode) {
            String raw = singleInputText.peek().trim();
            if (raw.isEmpty()) {
                singleError.set("Enter a date");
                inputValid.set(false);
                syncOkButton(false);
                return;
            }
            var parsed = parseDate(raw);
            if (parsed == null) {
                singleError.set("Invalid format (YYYY-MM-DD)");
                inputValid.set(false);
                syncOkButton(false);
                return;
            }
            var err = checkDateConstraints(parsed);
            singleError.set(err);
            boolean ok = err == null;
            inputValid.set(ok);
            syncOkButton(ok);
            if (ok) {
                draftSingle.set(parsed);
                if (mode != M3DatePickerMode.MODAL) onSingleCommit.accept(parsed);
            }
        } else {
            String rawStart = rangeStartText.peek().trim();
            String rawEnd = rangeEndText.peek().trim();
            var start = parseDate(rawStart);
            var end = parseDate(rawEnd);
            @Nullable String sErr = rawStart.isEmpty() ? "Enter start date"
                    : start == null ? "Invalid format" : checkDateConstraints(start);
            @Nullable String eErr = rawEnd.isEmpty() ? "Enter end date"
                    : end == null ? "Invalid format" : checkDateConstraints(end);
            if (sErr == null && eErr == null && start != null && end != null && end.isBefore(start)) {
                eErr = "End precedes start";
            }
            rangeStartError.set(sErr);
            rangeEndError.set(eErr);
            boolean ok = sErr == null && eErr == null && start != null && end != null;
            inputValid.set(ok);
            syncOkButton(ok);
            if (ok) {
                var next = new DateRange(start, end);
                draftRange.set(next);
                if (mode != M3DatePickerMode.MODAL) onRangeCommit.accept(next);
            }
        }
    }

    /// Commits current draft values in modal mode and closes.
    private void confirmModal() {
        if (!inputValid.peek()) return;
        if (rangeMode) {
            onRangeCommit.accept(draftRange.peek());
        } else {
            onSingleCommit.accept(draftSingle.peek());
        }
        onOpenChange.accept(false);
    }

    /// Builds the MD3 card content (`360dp` wide, `28dp` modal/inline or `16dp` docked).
    private Widget buildCard(boolean isModal) {
        String titleText = title != null ? title : (rangeMode ? "Select dates" : "Select date");
        var caption = TextWidget.of(titleText).maxLines(1);
        M3Typography.apply(caption, t -> t.labelMedium());
        caption.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));

        var headline = TextWidget.bind(this::formatHeadline).maxLines(1);
        M3Typography.apply(headline, t -> t.headlineLarge());
        headline.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurface()));

        var headerText = ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.START)
                .children(caption, headline);

        var headerItems = new java.util.ArrayList<Widget>(2);
        headerItems.add(FlexLayoutData.grow(1f).applyTo(headerText));
        if (allowInputModeToggle) {
            var toggleBtn = new ModeToggleGlyphButton(
                    () -> inputMode.get() == M3DatePickerInputMode.CALENDAR,
                    this::toggleInputMode);
            headerItems.add(toggleBtn);
        }
        var headerRow = FlexWidget.create(FlexDirection.INLINE)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(headerItems.toArray(Widget[]::new));
        var headerBox = BoxWidget.create().child(headerRow)
                .style(s -> s.paddingInline(24f).paddingBlock(16f));

        var divider = new HairlineVariantRule();

        var calendarBody = ShowWidget.when(() -> inputMode.get() == M3DatePickerInputMode.CALENDAR, () -> {
            var grid = new M3CalendarGrid(rangeMode, draftSingle.peek(), draftRange.peek(),
                    picked -> {
                        draftSingle.set(picked);
                        syncTextFromDraft();
                        if (!isModal) {
                            onSingleCommit.accept(picked);
                            if (mode == M3DatePickerMode.DOCKED) dockedOpen.set(false);
                        }
                    },
                    pickedRange -> {
                        draftRange.set(pickedRange);
                        syncTextFromDraft();
                        if (!isModal) onRangeCommit.accept(pickedRange);
                    });
            grid.setConstraints(minDate, maxDate, disabledDates);
            activeGrid = grid;
            return BoxWidget.create().child(grid).style(s -> s.paddingInline(12f).paddingBlock(8f));
        });

        var inputBody = ShowWidget.when(() -> inputMode.get() == M3DatePickerInputMode.INPUT, this::buildInputBody);

        var colItems = new java.util.ArrayList<Widget>(5);
        if (mode != M3DatePickerMode.DOCKED) {
            colItems.add(headerBox);
            colItems.add(divider);
        }
        colItems.add(calendarBody);
        colItems.add(inputBody);

        if (isModal) {
            var cancelBtn = ActionButtonWidget.of(cancelLabel, () -> onOpenChange.accept(false))
                    .controlStyle(ControlStyle.QUIET)
                    .variant(ControlVariant.ACCENT)
                    .size(ControlSize.M);
            var okBtn = ActionButtonWidget.of(confirmLabel, this::confirmModal)
                    .controlStyle(ControlStyle.QUIET)
                    .variant(ControlVariant.ACCENT)
                    .size(ControlSize.M);
            okBtn.disabled(!inputValid.peek());
            activeOkButton = okBtn;
            var actions = FlexWidget.create(FlexDirection.INLINE)
                    .gap(8f)
                    .mainAxisAlignment(MainAxisAlignment.END)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(cancelBtn, okBtn);
            colItems.add(BoxWidget.create().child(actions).style(s -> s.paddingInline(12f).paddingBlock(12f)));
        }

        var col = ColumnWidget.create()
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(colItems.toArray(Widget[]::new));
        return new PickerCard(col, mode == M3DatePickerMode.DOCKED);
    }

    /// Builds keyboard input mode fields using outlined {@link M3TextFieldWidget}s with live error state.
    private Widget buildInputBody() {
        TextValidator permissive = candidate -> {
            var parsed = parseDate(candidate);
            return parsed != null && checkDateConstraints(parsed) == null
                    ? ValidationState.ACCEPTABLE : ValidationState.INTERMEDIATE;
        };
        if (!rangeMode) {
            var input = TextInput.controlled(singleInputText, next -> {
                        singleInputText.set(next);
                        revalidateInputs();
                    })
                    .placeholder("YYYY-MM-DD")
                    .validator(permissive);
            var field = new M3TextFieldWidget(M3TextFieldVariant.OUTLINED, "Date", input)
                    .errorText(singleError)
                    .supportingText("YYYY-MM-DD");
            return BoxWidget.create().child(field).style(s -> s.paddingInline(24f).paddingBlock(16f));
        }
        var startInput = TextInput.controlled(rangeStartText, next -> {
                    rangeStartText.set(next);
                    revalidateInputs();
                })
                .placeholder("YYYY-MM-DD")
                .validator(permissive);
        var startField = new M3TextFieldWidget(M3TextFieldVariant.OUTLINED, "Start date", startInput)
                .errorText(rangeStartError)
                .supportingText("YYYY-MM-DD");
        var endInput = TextInput.controlled(rangeEndText, next -> {
                    rangeEndText.set(next);
                    revalidateInputs();
                })
                .placeholder("YYYY-MM-DD")
                .validator(permissive);
        var endField = new M3TextFieldWidget(M3TextFieldVariant.OUTLINED, "End date", endInput)
                .errorText(rangeEndError)
                .supportingText("YYYY-MM-DD");
        var row = FlexWidget.create(FlexDirection.INLINE)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(FlexLayoutData.grow(1f).applyTo(startField), FlexLayoutData.grow(1f).applyTo(endField));
        return BoxWidget.create().child(row).style(s -> s.paddingInline(24f).paddingBlock(16f));
    }

    @Override
    public SemanticRole semanticRole() {
        return mode == M3DatePickerMode.MODAL ? SemanticRole.DIALOG : SemanticRole.GROUP;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (mode == M3DatePickerMode.DOCKED && dockedTrigger != null && dockedOverlay != null) {
            var m = cx.layout(dockedTrigger, limits, false);
            cx.place(dockedTrigger, 0f, 0f);
            var snap = runtime().lastHitTestSnapshot();
            var ac = M3OverlayPlacement.resolveAnchorAndClip(this, snap, m.width(), m.height());
            var om = cx.layout(dockedOverlay, BoxConstraints.loose(new Size(CARD_WIDTH, 460f)), false);
            float y = m.height() + 4f;
            if (snap != null && ac.anchor().y() + y + om.height() > snap.viewportSize().height() - 8f) {
                y = Math.max(-ac.anchor().y() + 8f, -om.height() - 4f);
            }
            cx.place(dockedOverlay, 0f, y);
            return m;
        }
        var child = children().getFirst();
        var m = cx.layout(child, limits, false);
        cx.place(child, 0f, 0f);
        return m;
    }

    /// Elevated `surfaceContainerHigh` card for modal (`28dp`), inline (`28dp`), or docked (`16dp`).
    @NotNullByDefault
    private static final class PickerCard extends ContainerWidget implements UnderlayPainter {
        /// Whether docked radius (`16dp`) should be used instead of modal (`28dp`).
        private final boolean docked;

        PickerCard(Widget content, boolean docked) {
            this.docked = docked;
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            float r = docked ? tokens.shapes().large() : tokens.shapes().extraLarge();
            var shape = RoundedRect.of(bounds, CornerRadii.all(r));
            Material3Elevation.drawElevation(canvas, shape, tokens.colors(), Material3Elevation.LEVEL_3, 1f);
            canvas.fillRoundedRect(shape, Brush.solid(tokens.colors().surfaceContainerHigh()));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float targetW = Float.isFinite(limits.maxWidth()) ? Math.min(CARD_WIDTH, limits.maxWidth()) : CARD_WIDTH;
            var m = cx.layout(children().getFirst(),
                    new BoxConstraints(0f, targetW, 0f, limits.maxHeight()), false);
            var size = limits.constrain(new Size(targetW, m.height()));
            cx.place(children().getFirst(), 0f, 0f);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// `1dp` horizontal rule colored with `colors().outlineVariant()`.
    @NotNullByDefault
    private static final class HairlineVariantRule extends Widget implements OverlayPainter {
        HairlineVariantRule() {
            focusable(false);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 0f;
            var size = limits.constrain(new Size(w, 1f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (!bounds.isEmpty()) {
                canvas.fillRect(bounds, Brush.solid(Material3Tokens.from(environment()).colors().outlineVariant()));
            }
        }
    }

    /// Header icon button toggling Calendar ↔ Keyboard Input with crisp vector glyphs.
    @NotNullByDefault
    static final class ModeToggleGlyphButton extends Widget implements OverlayPainter {
        /// Returns `true` when showing keyboard icon (switching to input), `false` for calendar/clock icon.
        private final java.util.function.BooleanSupplier showKeyboard;
        /// Click handler.
        private final Runnable onToggle;

        ModeToggleGlyphButton(java.util.function.BooleanSupplier showKeyboard, Runnable onToggle) {
            this.showKeyboard = showKeyboard;
            this.onToggle = onToggle;
            focusable(true);
            semanticName("Toggle input mode");
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    cx.stopPropagation();
                    onToggle.run();
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == KeyAction.DOWN
                        && (cx.event().physicalKey() == PhysicalKey.ENTER
                        || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    onToggle.run();
                }
            });
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.BUTTON;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(40f, 40f));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var ink = Material3Tokens.from(environment()).colors().onSurfaceVariant();
            var b = Brush.solid(ink);
            float cx = bounds.centerX();
            float cy = bounds.centerY();
            if (showKeyboard.getAsBoolean()) {
                // Crisp vector keyboard glyph.
                var body = RoundedRect.of(new Rect(cx - 10f, cy - 7f, 20f, 14f), CornerRadii.all(2f));
                canvas.strokeRoundedRect(body, 1.6f, b);
                for (int r = 0; r < 2; r++) {
                    for (int c = 0; c < 4; c++) {
                        canvas.fillRect(new Rect(cx - 7f + c * 4f, cy - 3.5f + r * 3.5f, 2f, 2f), b);
                    }
                }
                canvas.fillRect(new Rect(cx - 5f, cy + 3.5f, 10f, 1.6f), b);
            } else {
                // Calendar icon when returning from keyboard mode.
                var body = RoundedRect.of(new Rect(cx - 9f, cy - 8f, 18f, 16f), CornerRadii.all(2f));
                canvas.strokeRoundedRect(body, 1.6f, b);
                canvas.fillRect(new Rect(cx - 9f, cy - 3.75f, 18f, 1.5f), b);
                canvas.fillRect(new Rect(cx - 5.8f, cy - 10.5f, 1.6f, 4f), b);
                canvas.fillRect(new Rect(cx + 4.2f, cy - 10.5f, 1.6f, 4f), b);
            }
            M3Typography.outerFocusRing(this, canvas, bounds.outset(4f, 4f), bounds, 20f);
        }
    }
}
