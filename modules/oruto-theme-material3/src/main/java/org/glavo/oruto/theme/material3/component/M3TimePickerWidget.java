package org.glavo.oruto.theme.material3.component;

import java.time.LocalTime;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.IntSignal;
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
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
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
import org.glavo.oruto.widgets.ModalWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 Time Picker providing both an interactive 12h/24h radial clock dial
/// ({@link M3TimeDial}) and validated numeric keyboard input fields in Modal and Inline layouts.
@NotNullByDefault
public final class M3TimePickerWidget extends ContainerWidget {
    /// Whether this picker renders inside a {@link ModalWidget}.
    private final boolean modalMode;
    /// Authoritative open state signal (modal mode).
    private final ReadableBooleanSignal open;
    /// Open state change handler (modal mode).
    private final Consumer<Boolean> onOpenChange;
    /// Authoritative selected time signal.
    private final ReadableSignal<LocalTime> value;
    /// Time commit/change handler.
    private final Consumer<LocalTime> onCommit;

    /// Clock display format (`HOUR_12` default).
    private M3TimeFormat format = M3TimeFormat.HOUR_12;
    /// Initial input mode (`DIAL` default).
    private M3TimePickerInputMode initialInputMode = M3TimePickerInputMode.DIAL;
    /// Whether Dial↔Input toggle button is shown.
    private boolean allowInputModeToggle = true;
    /// Minute snapping step (`1..30`).
    private int minuteStep = 1;
    /// Optional header title override.
    private @Nullable String title;
    /// Confirm button label.
    private String confirmLabel = "OK";
    /// Cancel button label.
    private String cancelLabel = "Cancel";

    /// Active input mode (`DIAL` or `INPUT`).
    private final Signal<M3TimePickerInputMode> inputMode = Signal.of(M3TimePickerInputMode.DIAL);
    /// Active selected unit (`HOUR` or `MINUTE`).
    private final Signal<M3TimeUnit> activeUnit = Signal.of(M3TimeUnit.HOUR);
    /// Draft 24-hour value (`0..23`).
    private final IntSignal draftHour24 = Signal.ofInt(9);
    /// Draft minute value (`0..59`).
    private final IntSignal draftMinute = Signal.ofInt(0);
    /// Raw hour input text (in `INPUT` mode).
    private final Signal<String> hourText = Signal.of("09");
    /// Raw minute input text (in `INPUT` mode).
    private final Signal<String> minuteText = Signal.of("00");
    /// Validation error message (`null` when valid).
    private final Signal<@Nullable String> inputError = Signal.of(null);
    /// Whether current draft/input is valid for commit.
    private final BooleanSignal inputValid = Signal.ofBoolean(true);

    /// Active radial dial reference while mounted.
    private @Nullable M3TimeDial activeDial;
    /// Active hour text input while mounted in `INPUT` mode.
    private @Nullable TextInput hourInput;
    /// Active minute text input while mounted in `INPUT` mode.
    private @Nullable TextInput minuteInput;
    /// Active modal confirm button updated reactively without leaking effects across reopens.
    private @Nullable ActionButtonWidget activeOkButton;
    /// Suppresses recursive text-to-draft feedback when syncing fields.
    private boolean syncingInputs;

    /// Constructs a modal or inline time picker widget.
    private M3TimePickerWidget(boolean modalMode, ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                               ReadableSignal<LocalTime> value, Consumer<LocalTime> onCommit) {
        this.modalMode = modalMode;
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.value = Objects.requireNonNull(value, "value");
        this.onCommit = Objects.requireNonNull(onCommit, "onCommit");
        loadDraft(value.peek());
        if (modalMode) {
            children(ModalWidget.controlled(open, onOpenChange, this::buildCard)
                    .framed(false)
                    .maxWidth(360f));
        } else {
            children(buildCard());
        }
    }

    /// Creates a modal MD3 time picker dialog.
    public static M3TimePickerWidget modal(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                           ReadableSignal<LocalTime> value, Consumer<LocalTime> onConfirm) {
        return new M3TimePickerWidget(true, open, onOpenChange, value, onConfirm);
    }

    /// Creates an inline embeddable MD3 time picker.
    public static M3TimePickerWidget inline(ReadableSignal<LocalTime> value, Consumer<LocalTime> onChange) {
        var stub = Signal.ofBoolean(false);
        return new M3TimePickerWidget(false, stub, stub::set, value, onChange);
    }

    /// Sets the clock format (`HOUR_12` or `HOUR_24`).
    public M3TimePickerWidget format(M3TimeFormat value) {
        checkMutation();
        format = Objects.requireNonNull(value, "value");
        syncTextFromDraft();
        if (activeDial != null) {
            activeDial.sync(format, activeUnit.peek(), minuteStep, draftHour24.peek(), draftMinute.peek(), true);
        }
        return this;
    }

    /// Sets the initial input mode (`DIAL` or `INPUT`).
    public M3TimePickerWidget initialInputMode(M3TimePickerInputMode value) {
        checkBeforeMount();
        initialInputMode = Objects.requireNonNull(value, "value");
        inputMode.set(value);
        return this;
    }

    /// Shows or hides the Dial/Input toggle button in the footer.
    public M3TimePickerWidget allowInputModeToggle(boolean value) {
        checkBeforeMount();
        allowInputModeToggle = value;
        return this;
    }

    /// Sets the minute snapping step (`1..30`, default `1`).
    public M3TimePickerWidget minuteStep(int step) {
        checkMutation();
        minuteStep = Math.clamp(step, 1, 30);
        if (activeDial != null) {
            activeDial.sync(format, activeUnit.peek(), minuteStep, draftHour24.peek(), draftMinute.peek(), true);
        }
        return this;
    }

    /// Sets an optional header title override.
    public M3TimePickerWidget title(@Nullable String value) {
        checkBeforeMount();
        title = value;
        return this;
    }

    /// Sets the confirm button label (`"OK"` default).
    public M3TimePickerWidget confirmLabel(String value) {
        checkBeforeMount();
        confirmLabel = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Sets the cancel button label (`"Cancel"` default).
    public M3TimePickerWidget cancelLabel(String value) {
        checkBeforeMount();
        cancelLabel = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Returns the active draft {@link LocalTime}.
    public LocalTime draftTime() {
        return LocalTime.of(draftHour24.peek(), draftMinute.peek());
    }

    /// Returns the active input mode (`DIAL` or `INPUT`).
    public M3TimePickerInputMode inputMode() {
        return inputMode.peek();
    }

    /// Returns the active unit (`HOUR` or `MINUTE`).
    public M3TimeUnit activeUnit() {
        return activeUnit.peek();
    }

    /// Reports whether the current input fields are valid.
    public boolean isInputValid() {
        return inputValid.peek();
    }

    /// Returns the mounted radial clock dial widget when in `DIAL` mode.
    public @Nullable Widget dial() {
        return activeDial;
    }

    /// Steps the active dial unit forward or backward by {@code delta} increments (rotary helper).
    public boolean stepDial(int delta) {
        if (activeDial == null) return false;
        return activeDial.handleEditStep(null, delta);
    }

    /// Toggles between {@link M3TimePickerInputMode#DIAL} and {@link M3TimePickerInputMode#INPUT}.
    public void toggleInputMode() {
        var next = inputMode.peek() == M3TimePickerInputMode.DIAL
                ? M3TimePickerInputMode.INPUT : M3TimePickerInputMode.DIAL;
        if (next == M3TimePickerInputMode.INPUT) {
            syncTextFromDraft();
            revalidateInputs();
        } else if (activeDial != null) {
            activeDial.sync(format, activeUnit.peek(), minuteStep, draftHour24.peek(), draftMinute.peek(), true);
        }
        inputMode.set(next);
    }

    /// Loads authoritative time into draft fields.
    private void loadDraft(LocalTime t) {
        draftHour24.set(t.getHour());
        draftMinute.set(t.getMinute());
        syncTextFromDraft();
    }

    /// Formats the hour display string according to {@link #format}.
    private String formattedHour(int h24) {
        if (format == M3TimeFormat.HOUR_24) return String.format("%02d", h24);
        int h12 = h24 % 12;
        return String.format("%02d", h12 == 0 ? 12 : h12);
    }

    /// Updates raw text signals from current draft numbers.
    private void syncTextFromDraft() {
        syncingInputs = true;
        try {
            hourText.set(formattedHour(draftHour24.peek()));
            minuteText.set(String.format("%02d", draftMinute.peek()));
        } finally {
            syncingInputs = false;
        }
    }

    /// Commits draft to inline listener immediately if not in modal mode.
    private void emitInlineIfNeeded() {
        if (!modalMode) {
            onCommit.accept(draftTime());
        }
    }

    /// Commits draft in modal mode and closes.
    private void confirmModal() {
        if (!inputValid.peek()) return;
        onCommit.accept(draftTime());
        onOpenChange.accept(false);
    }

    /// Validates numeric hour/minute input fields and updates draft time when valid.
    private void revalidateInputs() {
        if (inputMode.peek() != M3TimePickerInputMode.INPUT) {
            inputError.set(null);
            inputValid.set(true);
            syncOkButton(true);
            return;
        }
        int minH = format == M3TimeFormat.HOUR_24 ? 0 : 1;
        int maxH = format == M3TimeFormat.HOUR_24 ? 23 : 12;
        @Nullable Integer parsedH = parseInt(hourText.peek());
        @Nullable Integer parsedM = parseInt(minuteText.peek());
        if (parsedH == null || parsedH < minH || parsedH > maxH) {
            inputError.set("Hour must be " + minH + "–" + maxH);
            inputValid.set(false);
            syncOkButton(false);
            return;
        }
        if (parsedM == null || parsedM < 0 || parsedM > 59) {
            inputError.set("Minute must be 0–59");
            inputValid.set(false);
            syncOkButton(false);
            return;
        }
        inputError.set(null);
        inputValid.set(true);
        syncOkButton(true);
        int h24 = format == M3TimeFormat.HOUR_24 ? parsedH
                : (draftHour24.peek() >= 12 ? (parsedH == 12 ? 12 : parsedH + 12) : (parsedH == 12 ? 0 : parsedH));
        draftHour24.set(h24);
        draftMinute.set(parsedM);
        emitInlineIfNeeded();
    }

    /// Synchronizes the modal OK button's disabled state with {@link #inputValid}.
    private void syncOkButton(boolean valid) {
        var btn = activeOkButton;
        if (btn != null && btn.isMounted() && btn.isDisabled() == valid) {
            btn.disabled(!valid);
        }
    }

    /// Parses an integer strictly containing ASCII digits, or returns `null`.
    private static @Nullable Integer parseInt(String raw) {
        String s = raw.trim();
        if (s.isEmpty()) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return null;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @Override
    public boolean isOverlay() {
        return modalMode && open.peek();
    }

    @Override
    protected void onMount() {
        super.onMount();
        if (modalMode) {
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
                        loadDraft(value.peek());
                        activeUnit.set(M3TimeUnit.HOUR);
                        inputMode.set(initialInputMode);
                        revalidateInputs();
                    } else {
                        activeOkButton = null;
                    }
                });
            });
        } else {
            mountScope().effect(() -> {
                var t = value.get();
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    if (t.getHour() != draftHour24.peek() || t.getMinute() != draftMinute.peek()) {
                        loadDraft(t);
                        if (activeDial != null) {
                            activeDial.sync(format, activeUnit.peek(), minuteStep, t.getHour(), t.getMinute(), true);
                        }
                    }
                });
            });
        }
    }

    /// Builds the MD3 time picker card surface.
    private Widget buildCard() {
        var headerCaption = TextWidget.bind(() -> title != null ? title
                : (inputMode.get() == M3TimePickerInputMode.DIAL ? "Select time" : "Enter time")).maxLines(1);
        M3Typography.apply(headerCaption, t -> t.labelMedium());
        headerCaption.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));

        // Time display header (either clickable cards in DIAL mode or editable inputs in INPUT mode).
        var dialHeader = ShowWidget.when(() -> inputMode.get() == M3TimePickerInputMode.DIAL,
                () -> buildTimeDisplayRow(false));
        var inputHeader = ShowWidget.when(() -> inputMode.get() == M3TimePickerInputMode.INPUT,
                () -> buildTimeDisplayRow(true));

        var errorSlot = ShowWidget.when(() -> inputError.get() != null, () -> {
            var err = TextWidget.bind(() -> Objects.requireNonNullElse(inputError.get(), "")).maxLines(1);
            M3Typography.apply(err, t -> t.bodySmall());
            err.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().error()));
            return err;
        });

        var dialSlot = ShowWidget.when(() -> inputMode.get() == M3TimePickerInputMode.DIAL, () -> {
            var dial = new M3TimeDial(format, activeUnit.peek(), minuteStep,
                    draftHour24.peek(), draftMinute.peek(),
                    h24 -> {
                        draftHour24.set(h24);
                        syncTextFromDraft();
                        emitInlineIfNeeded();
                    },
                    m -> {
                        draftMinute.set(m);
                        syncTextFromDraft();
                        emitInlineIfNeeded();
                    },
                    () -> {
                        activeUnit.set(M3TimeUnit.MINUTE);
                        if (activeDial != null) {
                            activeDial.sync(format, M3TimeUnit.MINUTE, minuteStep,
                                    draftHour24.peek(), draftMinute.peek(), false);
                        }
                    });
            activeDial = dial;
            return BoxWidget.create().child(dial)
                    .style(s -> s.paddingBlock(8f));
        });

        // Footer bar: mode-toggle vector icon button + optional Cancel/OK actions.
        var footerItems = new java.util.ArrayList<Widget>(4);
        if (allowInputModeToggle) {
            footerItems.add(new TimeModeToggleButton(
                    () -> inputMode.get() == M3TimePickerInputMode.DIAL,
                    this::toggleInputMode));
        }
        footerItems.add(FlexLayoutData.grow(1f).applyTo(BoxWidget.create()));
        if (modalMode) {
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
            footerItems.add(cancelBtn);
            footerItems.add(okBtn);
        }
        var footer = FlexWidget.create(FlexDirection.INLINE)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(footerItems.toArray(Widget[]::new));

        var col = ColumnWidget.create()
                .gap(16f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(headerCaption, dialHeader, inputHeader, errorSlot, dialSlot, footer);
        return new TimeCard(col);
    }

    /// Builds the `HH : MM [AM/PM]` header row in either clickable display mode or editable input mode.
    private Widget buildTimeDisplayRow(boolean editable) {
        float cardH = editable ? 72f : 80f;
        Widget hourSlot = editable ? buildNumericInput(M3TimeUnit.HOUR, cardH)
                : buildUnitCard(M3TimeUnit.HOUR, cardH);
        Widget minuteSlot = editable ? buildNumericInput(M3TimeUnit.MINUTE, cardH)
                : buildUnitCard(M3TimeUnit.MINUTE, cardH);
        var colon = TextWidget.of(":").maxLines(1);
        M3Typography.apply(colon, t -> t.displayLarge());
        colon.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurface()));
        var items = new java.util.ArrayList<Widget>(4);
        items.add(hourSlot);
        items.add(colon);
        items.add(minuteSlot);
        if (format == M3TimeFormat.HOUR_12) {
            items.add(new PeriodToggle(draftHour24, h24 -> {
                draftHour24.set(h24);
                if (activeDial != null) {
                    activeDial.sync(format, activeUnit.peek(), minuteStep, h24, draftMinute.peek(), true);
                }
                emitInlineIfNeeded();
            }, cardH));
        }
        return FlexWidget.create(FlexDirection.INLINE)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .mainAxisAlignment(MainAxisAlignment.CENTER)
                .children(items.toArray(Widget[]::new));
    }

    /// Builds a clickable `96x80dp` display card for hour or minute selection.
    private Widget buildUnitCard(M3TimeUnit unit, float h) {
        var card = new FixedSizeBox(96f, h);
        var digits = TextWidget.bind(() -> unit == M3TimeUnit.HOUR
                ? formattedHour(draftHour24.get())
                : String.format("%02d", draftMinute.get())).maxLines(1);
        M3Typography.apply(digits, t -> t.displayLarge());
        digits.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
            var colors = Material3Tokens.from(environment()).colors();
            return activeUnit.get() == unit ? colors.onPrimaryContainer() : colors.onSurface();
        }));
        card.child(digits);
        card.style(s -> s
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Material3Tokens.from(environment()).shapes().small()))
                .bind(StyleKey.BACKGROUND, () -> {
                    var colors = Material3Tokens.from(environment()).colors();
                    return Brush.solid(activeUnit.get() == unit
                            ? colors.primaryContainer() : colors.surfaceContainerHighest());
                }));
        card.focusable(true);
        card.semanticName(unit == M3TimeUnit.HOUR ? "Hour" : "Minute");
        card.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                activeUnit.set(unit);
                if (activeDial != null) {
                    activeDial.sync(format, unit, minuteStep, draftHour24.peek(), draftMinute.peek(), true);
                }
                cx.stopPropagation();
            }
        });
        card.onKey(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == KeyAction.DOWN
                    && (cx.event().physicalKey() == PhysicalKey.ENTER
                    || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                activeUnit.set(unit);
                if (activeDial != null) {
                    activeDial.sync(format, unit, minuteStep, draftHour24.peek(), draftMinute.peek(), true);
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
        return card;
    }

    /// Builds an editable numeric `96x72dp` input card with caption below.
    private Widget buildNumericInput(M3TimeUnit unit, float h) {
        boolean isHour = unit == M3TimeUnit.HOUR;
        var textSig = isHour ? hourText : minuteText;
        TextValidator validator = candidate -> {
            @Nullable Integer v = parseInt(candidate);
            if (v == null) return ValidationState.INTERMEDIATE;
            int min = isHour ? (format == M3TimeFormat.HOUR_24 ? 0 : 1) : 0;
            int max = isHour ? (format == M3TimeFormat.HOUR_24 ? 23 : 12) : 59;
            return (v >= min && v <= max) ? ValidationState.ACCEPTABLE : ValidationState.INTERMEDIATE;
        };
        var input = TextInput.controlled(textSig, next -> {
            textSig.set(next);
            revalidateInputs();
            if (isHour && next.length() == 2 && parseInt(next) != null && inputValid.peek() && minuteInput != null) {
                var target = minuteInput;
                runtime().scheduleAfterCommit(() -> {
                    if (target.isMounted()) {
                        focusManager().requestFocus(new FocusTarget(target), FocusOrigin.KEYBOARD);
                    }
                });
            }
        }).chromeless(true).validator(validator);
        input.semanticName(isHour ? "Hour" : "Minute");
        input.style(s -> s
                .bind(StyleKey.FONT_SIZE, () -> Material3Tokens.from(environment()).typography().displayLarge().fontSize())
                .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurface()));
        if (isHour) hourInput = input;
        else minuteInput = input;

        var box = new FixedSizeBox(96f, h);
        box.child(input);
        box.style(s -> s
                .paddingInline(12f).paddingBlock(8f)
                .borderWidth(2f)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Material3Tokens.from(environment()).shapes().small()))
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var colors = Material3Tokens.from(environment()).colors();
                    return inputError.get() != null ? colors.error() : colors.primary();
                })
                .bind(StyleKey.BACKGROUND, () -> {
                    var colors = Material3Tokens.from(environment()).colors();
                    return Brush.solid(colors.surfaceContainerHighest());
                }));
        var caption = TextWidget.of(isHour ? "Hour" : "Minute").maxLines(1);
        M3Typography.apply(caption, t -> t.bodySmall());
        caption.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
        return ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.START)
                .children(box, caption);
    }

    @Override
    public SemanticRole semanticRole() {
        return modalMode ? SemanticRole.DIALOG : SemanticRole.GROUP;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var child = children().getFirst();
        var m = cx.layout(child, limits, false);
        cx.place(child, 0f, 0f);
        return m;
    }

    /// Fixed-size container wrapping a centered {@link BoxWidget} with exact logical card dimensions.
    @NotNullByDefault
    private static final class FixedSizeBox extends ContainerWidget {
        /// Fixed logical width in dp.
        private final float width;
        /// Fixed logical height in dp.
        private final float height;
        /// Inner styled box filling the fixed card bounds.
        private final BoxWidget box = BoxWidget.create();

        FixedSizeBox(float width, float height) {
            this.width = width;
            this.height = height;
            children(box);
        }

        FixedSizeBox child(Widget child) {
            box.child(child);
            return this;
        }

        @Override
        public Widget style(java.util.function.Consumer<org.glavo.oruto.core.style.StyleBuilder> body) {
            box.style(body);
            return this;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var tight = limits.constrain(new Size(width, height));
            var m = cx.layout(box, BoxConstraints.tightFor(tight.width(), tight.height()), false);
            cx.place(box, 0f, 0f);
            return m;
        }
    }

    /// Elevated `surfaceContainerHigh` `28dp` card container.
    @NotNullByDefault
    private static final class TimeCard extends ContainerWidget implements UnderlayPainter {
        TimeCard(Widget content) {
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var shape = RoundedRect.of(bounds, CornerRadii.all(tokens.shapes().extraLarge()));
            Material3Elevation.drawElevation(canvas, shape, tokens.colors(), Material3Elevation.LEVEL_3, 1f);
            canvas.fillRoundedRect(shape, Brush.solid(tokens.colors().surfaceContainerHigh()));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float pad = 24f;
            float maxW = Float.isFinite(limits.maxWidth()) ? Math.min(360f, limits.maxWidth()) : 360f;
            float innerMaxH = Float.isFinite(limits.maxHeight()) ? Math.max(0f, limits.maxHeight() - pad * 2f)
                    : Float.POSITIVE_INFINITY;
            var m = cx.layout(children().getFirst(),
                    new BoxConstraints(0f, Math.max(0f, maxW - pad * 2f), 0f, innerMaxH),
                    false);
            var size = limits.constrain(new Size(Math.max(304f, m.width() + pad * 2f), m.height() + pad * 2f));
            cx.place(children().getFirst(), (size.width() - m.width()) * 0.5f, pad);
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Vertical two-segment `AM`/`PM` toggle (`52x80dp`, `tertiaryContainer` active fill).
    @NotNullByDefault
    private static final class PeriodToggle extends Widget implements OverlayPainter {
        /// Reactive 24-hour signal.
        private final IntSignal hour24;
        /// Callback invoked when switching AM/PM.
        private final Consumer<Integer> onChange;
        /// Component height (`80dp` dial, `72dp` input).
        private final float height;

        PeriodToggle(IntSignal hour24, Consumer<Integer> onChange, float height) {
            this.hour24 = hour24;
            this.onChange = onChange;
            this.height = height;
            focusable(true);
            semanticName("AM or PM");
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    boolean selectPm = cx.localY() >= height * 0.5f;
                    applyPeriod(selectPm);
                    cx.stopPropagation();
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                var e = cx.event();
                if (e.action() != KeyAction.DOWN) return;
                if (e.physicalKey() == PhysicalKey.UP) {
                    applyPeriod(false);
                    cx.preventDefault();
                } else if (e.physicalKey() == PhysicalKey.DOWN) {
                    applyPeriod(true);
                    cx.preventDefault();
                } else if (e.physicalKey() == PhysicalKey.ENTER || e.physicalKey() == PhysicalKey.SPACE) {
                    applyPeriod(hour24.peek() < 12);
                    cx.preventDefault();
                }
            });
        }

        private void applyPeriod(boolean pm) {
            int cur = hour24.peek();
            int next = pm ? (cur < 12 ? cur + 12 : cur) : (cur >= 12 ? cur - 12 : cur);
            if (next != cur) {
                onChange.accept(next);
                markDirty(DirtyDomain.PAINT);
            }
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.RADIO_GROUP;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(52f, height));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            float r = tokens.shapes().small();
            boolean isPm = hour24.peek() >= 12;
            var outer = RoundedRect.of(bounds, CornerRadii.all(r));
            var halfH = bounds.height() * 0.5f;
            var topShape = RoundedRect.of(new Rect(bounds.x(), bounds.y(), bounds.width(), halfH),
                    new CornerRadii(r, r, 0f, 0f));
            var botShape = RoundedRect.of(new Rect(bounds.x(), bounds.y() + halfH, bounds.width(), halfH),
                    new CornerRadii(0f, 0f, r, r));
            if (!isPm) canvas.fillRoundedRect(topShape, Brush.solid(colors.tertiaryContainer()));
            else canvas.fillRoundedRect(botShape, Brush.solid(colors.tertiaryContainer()));
            canvas.strokeRoundedRect(RoundedRect.of(bounds.inset(0.5f, 0.5f), CornerRadii.all(Math.max(0f, r - 0.5f))),
                    1f, Brush.solid(colors.outline()));
            canvas.fillRect(new Rect(bounds.x(), bounds.y() + halfH - 0.5f, bounds.width(), 1f),
                    Brush.solid(colors.outline()));
            drawPeriodLabel(canvas, "AM", bounds.x(), bounds.y(), bounds.width(), halfH,
                    !isPm ? colors.onTertiaryContainer() : colors.onSurfaceVariant(), tokens);
            drawPeriodLabel(canvas, "PM", bounds.x(), bounds.y() + halfH, bounds.width(), halfH,
                    isPm ? colors.onTertiaryContainer() : colors.onSurfaceVariant(), tokens);
            M3Typography.outerFocusRing(this, canvas, bounds.outset(4f, 4f), bounds, r);
        }

        private void drawPeriodLabel(Canvas canvas, String text, float x, float y, float w, float h,
                                     Color ink, Material3Tokens tokens) {
            if (!environment().containsLocal(TextWidget.FONTS)) return;
            var role = tokens.typography().titleMedium();
            var style = org.glavo.oruto.text.TextStyle.builder(environment().get(TextWidget.FONTS), role.fontSize())
                    .variations(java.util.List.of(org.glavo.oruto.font.VariationSetting.weight(role.fontWeight())))
                    .build();
            var limits = new org.glavo.oruto.text.TextLayoutConstraints(Float.POSITIVE_INFINITY,
                    org.glavo.oruto.text.WritingMode.HORIZONTAL_TB, org.glavo.oruto.text.TextDirection.LTR,
                    org.glavo.oruto.text.TextAlign.START, 0L, 1);
            var shaped = runtime().textLayoutEngine().layout(org.glavo.oruto.text.TextParagraph.of(text, style), limits);
            canvas.drawGlyphRuns(shaped.glyphRuns(),
                    x + (w - shaped.extent().width()) * 0.5f,
                    y + (h - shaped.extent().height()) * 0.5f,
                    Brush.solid(ink));
        }
    }

    /// Footer mode-toggle icon button drawing crisp vector keyboard (in Dial mode) or clock (in Input mode).
    @NotNullByDefault
    private static final class TimeModeToggleButton extends Widget implements OverlayPainter {
        private final java.util.function.BooleanSupplier showKeyboard;
        private final Runnable onToggle;

        TimeModeToggleButton(java.util.function.BooleanSupplier showKeyboard, Runnable onToggle) {
            this.showKeyboard = showKeyboard;
            this.onToggle = onToggle;
            focusable(true);
            semanticName("Toggle dial or keyboard input");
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
                var body = RoundedRect.of(new Rect(cx - 10f, cy - 7f, 20f, 14f), CornerRadii.all(2f));
                canvas.strokeRoundedRect(body, 1.6f, b);
                for (int r = 0; r < 2; r++) {
                    for (int c = 0; c < 4; c++) {
                        canvas.fillRect(new Rect(cx - 7f + c * 4f, cy - 3.5f + r * 3.5f, 2f, 2f), b);
                    }
                }
                canvas.fillRect(new Rect(cx - 5f, cy + 3.5f, 10f, 1.6f), b);
            } else {
                canvas.strokeCircle(cx, cy, 9f, 1.6f, b);
                var pb = org.glavo.oruto.scene.Path.builder();
                pb.moveTo(cx, cy);
                pb.lineTo(cx, cy - 5f);
                pb.moveTo(cx, cy);
                pb.lineTo(cx + 4f, cy + 2f);
                canvas.strokePath(pb.build(), org.glavo.oruto.scene.Stroke.width(1.6f), b);
            }
            M3Typography.outerFocusRing(this, canvas, bounds.outset(4f, 4f), bounds, 20f);
        }
    }
}
