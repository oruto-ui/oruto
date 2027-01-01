package org.glavo.oruto.widgets;

import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.*;

import java.util.function.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;

/// Locale-aware numeric editor. Drafts are committed on Enter, stepping or focus loss.
@NotNullByDefault
public final class NumberFieldWidget extends Component implements org.glavo.oruto.core.focus.FocusEditable {
    @Override public boolean supportsEditMode(@Nullable PartId part) {
        return part == null && !SkinDrawing.isEffectivelyDisabled(this) && !locked.peek();
    }

    @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part) || delta == 0) return supportsEditMode(part);
        commit(delta);
        return true;
    }
    private final ReadableDoubleSignal source;
    private final @Nullable DoubleSignal local;
    private final Signal<@Nullable String> draft = Signal.of(null);
    private DoubleConsumer change;
    private double min = -Double.MAX_VALUE;
    private double max = Double.MAX_VALUE;
    private double step = 1;
    private int minDigits;
    private int maxDigits = -1;
    private String unit = "";
    private ControlSize size = ControlSize.M;
    private final Signal<Boolean> locked = Signal.of(false);
    private ReadableBooleanSignal invalid = Signal.ofBoolean(false);
    private boolean evaluateExpressions = true;
    /// Controls whether mouse-wheel events modify this field while unfocused.
    private WheelFocusPolicy wheelFocusPolicy = WheelFocusPolicy.STRONG_FOCUS;
    /// Enables decimal-decade adaptive stepping matching Qt's `AdaptiveDecimalStepType`.
    private boolean adaptiveStep;
    /// Spin-button placement mode inside the trailing accessory area.
    private NumberFieldSpinMode spinMode = NumberFieldSpinMode.INLINE;
    private @Nullable TextFieldWidget field;

    private NumberFieldWidget(double initial, @Nullable ReadableDoubleSignal external, DoubleConsumer listener) {
        if (!Double.isFinite(initial)) throw new IllegalArgumentException("Non-finite value");
        local = external == null ? Signal.ofDouble(initial) : null;
        source = external == null ? java.util.Objects.requireNonNull(local) : external;
        change = java.util.Objects.requireNonNull(listener, "listener");
        onKey(EventPhase.CAPTURING, this::key);
        onPointer(EventPhase.CAPTURING, this::wheel);
        onFocusOut(event -> {
            var next = event.relatedTarget();
            for (@Nullable Widget w = next == null ? null : next.widget(); w != null; w = w.parent()) {
                if (w == this) return;
            }
            if (isMounted()) commit(0);
        });
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, java.util.List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, "Adjust")));
    }

    public static NumberFieldWidget of(double initial) { return new NumberFieldWidget(initial, null, ignored -> {}); }
    /// Creates a controlled number field bound directly to an unboxed {@link ReadableDoubleSignal}.
    public static NumberFieldWidget controlled(ReadableDoubleSignal source, DoubleConsumer change) {
        java.util.Objects.requireNonNull(source, "source");
        return new NumberFieldWidget(source.peek(), source, change);
    }
    public static NumberFieldWidget controlled(ReadableSignal<Double> source, Consumer<Double> change) {
        java.util.Objects.requireNonNull(source, "source");
        java.util.Objects.requireNonNull(change, "change");
        return new NumberFieldWidget(source.peek(), new ReadableDoubleSignal() {
            @Override public double get() { return source.get(); }
            @Override public double peek() { return source.peek(); }
        }, change::accept);
    }

    public NumberFieldWidget min(double value) { return range(value, max); }
    public NumberFieldWidget max(double value) { return range(min, value); }
    public NumberFieldWidget range(double lower, double upper) {
        checkMutation();
        if (!Double.isFinite(lower) || !Double.isFinite(upper) || lower > upper)
            throw new IllegalArgumentException("Invalid bounds");
        min = lower;
        max = upper;
        return this;
    }
    public NumberFieldWidget step(double value) {
        checkMutation();
        if (!Double.isFinite(value) || value <= 0) throw new IllegalArgumentException("Invalid step");
        step = value;
        return this;
    }
    public NumberFieldWidget fractionDigits(int lower, int upper) {
        checkMutation();
        if (lower < 0 || upper < lower || upper > 340) throw new IllegalArgumentException("Invalid precision");
        minDigits = lower;
        maxDigits = upper;
        return this;
    }
    public NumberFieldWidget suffix(String value) { checkBeforeMount(); unit = value; return this; }
    public NumberFieldWidget size(ControlSize value) { checkBeforeMount(); size = value; return this; }
    public NumberFieldWidget readOnly(boolean value) {
        checkMutation();
        locked.set(value);
        if (field != null) field.readOnly(value);
        return this;
    }
    public NumberFieldWidget invalid(boolean value) { return invalid(Signal.ofBoolean(value)); }
    /// Binds unboxed reactive validation state.
    public NumberFieldWidget invalid(ReadableBooleanSignal signal) {
        checkMutation();
        invalid = java.util.Objects.requireNonNull(signal, "signal");
        if (field != null) field.invalid(invalid);
        return this;
    }
    public NumberFieldWidget invalid(ReadableSignal<Boolean> signal) {
        java.util.Objects.requireNonNull(signal, "signal");
        return invalid(new ReadableBooleanSignal() {
            @Override public boolean get() { return signal.get(); }
            @Override public boolean peek() { return signal.peek(); }
        });
    }
    /// Enables or disables safe arithmetic expression evaluation (`+ - * / ( )`) on commit.
    public NumberFieldWidget evaluateExpressions(boolean enabled) {
        checkMutation();
        evaluateExpressions = enabled;
        return this;
    }

    /// Reports whether safe arithmetic expression evaluation is enabled.
    public boolean evaluatesExpressions() {
        return evaluateExpressions;
    }

    /// Configures whether mouse-wheel events adjust this field while unfocused (default {@link WheelFocusPolicy#STRONG_FOCUS}).
    public NumberFieldWidget wheelFocusPolicy(WheelFocusPolicy policy) {
        checkMutation();
        wheelFocusPolicy = java.util.Objects.requireNonNull(policy, "policy");
        return this;
    }

    /// Returns the active mouse-wheel focus policy.
    public WheelFocusPolicy wheelFocusPolicy() {
        return wheelFocusPolicy;
    }

    /// Enables or disables decimal-decade adaptive step sizing (Qt `AdaptiveDecimalStepType`).
    public NumberFieldWidget adaptiveStep(boolean enabled) {
        checkMutation();
        adaptiveStep = enabled;
        return this;
    }

    /// Reports whether decimal-decade adaptive step sizing is enabled.
    public boolean isAdaptiveStep() {
        return adaptiveStep;
    }

    /// Configures spin-button placement mode (`INLINE`, `COMPACT`, or `HIDDEN`). Must be set before mounting.
    public NumberFieldWidget spinMode(NumberFieldSpinMode mode) {
        checkBeforeMount();
        spinMode = java.util.Objects.requireNonNull(mode, "mode");
        return this;
    }

    /// Returns the configured spin-button placement mode.
    public NumberFieldSpinMode spinMode() {
        return spinMode;
    }

    /// Computes the effective step magnitude for {@code currentValue} when stepping by {@code steps}.
    private BigDecimal effectiveStep(double currentValue, int steps) {
        if (!adaptiveStep || steps == 0) return BigDecimal.valueOf(step);
        double absVal = Math.abs(currentValue);
        if (absVal == 0.0) return BigDecimal.valueOf(step);
        boolean movingAway = (currentValue >= 0.0 && steps > 0) || (currentValue <= 0.0 && steps < 0);
        double eps = 1e-12;
        double probe = movingAway ? (absVal + eps) : Math.max(absVal - eps, eps);
        int exponent = (int) Math.floor(Math.log10(probe)) - 1;
        double decadeStep = Math.pow(10.0, exponent);
        return BigDecimal.valueOf(Math.max(step, decadeStep));
    }

    /// Handles mouse-wheel stepping according to {@link #wheelFocusPolicy}.
    private void wheel(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.action() != PointerAction.SCROLL || event.scrollDeltaY() == 0f) return;
        if (locked.peek() || SkinDrawing.isEffectivelyDisabled(this)) return;
        if (wheelFocusPolicy == WheelFocusPolicy.STRONG_FOCUS
                && (pseudoStateMask() & PseudoState.FOCUS_WITHIN.mask()) == 0) {
            return;
        }
        int direction = event.scrollDeltaY() > 0f ? 1 : -1;
        commit(direction);
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Replaces the primitive value change listener.
    public NumberFieldWidget onChange(DoubleConsumer listener) {
        checkMutation();
        change = java.util.Objects.requireNonNull(listener, "listener");
        return this;
    }
    public double value() { return Math.clamp(source.peek(), min, max); }

    /// Returns the editor while mounted.
    public TextInput input() { return java.util.Objects.requireNonNull(field).input(); }

    private int precision() {
        return maxDigits >= 0 ? maxDigits : Math.max(0, BigDecimal.valueOf(step).stripTrailingZeros().scale());
    }

    private String display() {
        var editing = draft.get();
        if (editing != null) return editing;
        var format = NumberFormat.getNumberInstance(environment().get(Environment.LOCALE));
        format.setGroupingUsed(false);
        format.setMinimumFractionDigits(minDigits);
        format.setMaximumFractionDigits(precision());
        return format.format(Math.clamp(source.get(), min, max));
    }

    private void commit(int steps) {
        var editing = draft.peek();
        if (editing == null && steps == 0 || locked.peek() || SkinDrawing.isEffectivelyDisabled(this)) return;
        var number = BigDecimal.valueOf(value());
        if (editing != null) {
            var symbols = DecimalFormatSymbols.getInstance(environment().get(Environment.LOCALE));
            String raw = editing.replace("\u061c", "").replace("\u200e", "").strip();
            if (!unit.isEmpty() && raw.endsWith(unit)) raw = raw.substring(0, raw.length() - unit.length()).strip();
            raw = raw.replace(symbols.getDecimalSeparator(), '.').replace(symbols.getMinusSign(), '-').replace('−', '-');
            try {
                if (raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) throw new NumberFormatException();
                if (evaluateExpressions && ArithmeticExpressionParser.looksLikeExpression(raw)) {
                    @Nullable BigDecimal evaluated = ArithmeticExpressionParser.evaluate(raw);
                    if (evaluated == null) throw new NumberFormatException();
                    number = evaluated;
                } else {
                    number = new BigDecimal(raw);
                }
            } catch (NumberFormatException ignored) {
                if (evaluateExpressions) {
                    @Nullable BigDecimal evaluated = ArithmeticExpressionParser.evaluate(raw);
                    if (evaluated != null) {
                        number = evaluated;
                    } else {
                        draft.set(null);
                        if (steps == 0) return;
                    }
                } else {
                    draft.set(null);
                    if (steps == 0) return;
                }
            }
        }
        var stepAmount = effectiveStep(number.doubleValue(), steps);
        double result = number.add(stepAmount.multiply(BigDecimal.valueOf(steps)))
                .setScale(Math.max(precision(), stepAmount.stripTrailingZeros().scale()), RoundingMode.HALF_UP)
                .doubleValue();
        double next = Math.clamp(result, min, max);
        if (next != source.peek()) {
            if (local != null) local.set(next);
            change.accept(next);
        }
        draft.set(null);
    }

    private void key(RoutedEventContext<KeyEvent> cx) {
        var event = cx.event();
        if (cx.target() != input() || input().hasPreedit() || !input().acceptsEdits()
                || event.action() == KeyAction.UP) return;
        int jump = (event.modifiersMask() & KeyEvent.SHIFT) != 0 ? 10 : 1;
        int steps = switch (event.physicalKey()) {
            case UP -> jump;
            case DOWN -> -jump;
            case PAGE_UP -> 10;
            case PAGE_DOWN -> -10;
            default -> 0;
        };
        if (steps != 0) {
            commit(steps);
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    private void stepFromButton(TextFieldWidget editor, int direction) {
        commit(direction);
        if (focusManager().currentFocus() == null) {
            focusManager().requestFocus(
                    new org.glavo.oruto.core.focus.FocusTarget(editor.input()),
                    org.glavo.oruto.core.focus.FocusOrigin.POINTER);
        }
    }

    private Widget stepper(TextFieldWidget editor, int direction) {
        boolean up = direction > 0;
        return SwitchWidget.of(Signal.computed(() -> locked.get() || (up ? source.get() >= max : source.get() <= min)),
                disabled -> {
                    var btn = ActionButtonWidget.of("", () -> stepFromButton(editor, direction))
                            .controlStyle(ControlStyle.QUIET)
                            .size(ControlSize.S)
                            .leadingIcon(up ? StandardIcon.PLUS : StandardIcon.MINUS)
                            .disabled(disabled);
                    btn.semanticName(up ? "Increment" : "Decrement");
                    btn.focusPolicy(org.glavo.oruto.core.focus.FocusPolicy.KEYBOARD_ONLY);
                    return btn;
                });
    }

    private Widget compactStepper(TextFieldWidget editor, int direction) {
        boolean up = direction > 0;
        return SwitchWidget.of(Signal.computed(() -> locked.get() || (up ? source.get() >= max : source.get() <= min)),
                disabled -> new CompactSpinButton(
                        up ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                        up ? "Increment" : "Decrement",
                        () -> stepFromButton(editor, direction),
                        disabled));
    }

    /// Compact stacked chevron stepper button matching WinUI 3 `NumberBox` compact placement.
    @NotNullByDefault
    private static final class CompactSpinButton extends FormControl<CompactSpinButton> {
        /// Chevron glyph (`CHEVRON_UP` or `CHEVRON_DOWN`).
        private final StandardIcon icon;
        /// Step invocation callback.
        private final Runnable action;

        CompactSpinButton(StandardIcon icon, String accessibleName, Runnable action, boolean disabled) {
            super(new SpinSkin());
            this.icon = icon;
            this.action = action;
            semanticName(accessibleName);
            focusPolicy(org.glavo.oruto.core.focus.FocusPolicy.KEYBOARD_ONLY);
            disabled(disabled);
        }

        @Override public org.glavo.oruto.core.semantics.SemanticRole semanticRole() {
            return org.glavo.oruto.core.semantics.SemanticRole.BUTTON;
        }

        @Override void activate(@Nullable PartId part) {
            if (!isEffectivelyDisabled()) action.run();
        }

        @Override public boolean hasDynamicHitGeometry() { return false; }
    }

    /// Compact `22x14` chevron skin for {@link CompactSpinButton}.
    @NotNullByDefault
    private static final class SpinSkin implements ControlSkin<CompactSpinButton> {
        @Override public LayoutMetrics measure(CompactSpinButton c, LayoutContext cx, BoxConstraints limits) {
            return SkinDrawing.measureBox(c, limits, 22f, 14f);
        }

        @Override public void paint(CompactSpinButton c, org.glavo.oruto.scene.Canvas canvas,
                                      org.glavo.oruto.base.geometry.Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
            boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
            if (hovered || pressed) {
                canvas.fillRoundedRect(SkinDrawing.rounded(box, 3f),
                        org.glavo.oruto.scene.Brush.solid(pressed ? p.surfaceActive() : p.surfaceHover()));
            }
            var ink = disabled ? p.textDisabled() : p.textSecondary();
            float edge = Math.min(10f, Math.min(box.width(), box.height()) - 2f);
            var iconRect = new org.glavo.oruto.base.geometry.Rect(
                    box.centerX() - edge * 0.5f, box.centerY() - edge * 0.5f, edge, edge);
            org.glavo.oruto.widgets.icon.VectorIcons.paint(canvas, c.icon, iconRect, ink, 1.4f);
            DefaultSkinDrawing.focus(c, canvas, box, box, 3f, null);
        }
    }

    @Override protected Widget build(BuildContext cx) {
        var editor = TextFieldWidget.controlled(Signal.computed(this::display), draft::set)
                .inputMode(IMEInputMode.NUMERIC).size(size).invalid(invalid).readOnly(locked.peek())
                .onSubmit(() -> commit(0));
        field = editor;
        editor.input().focusEditable(this);
        if (semanticName() != null) editor.input().semanticName(semanticName());
        var suffix = FormFieldWidget.caption(environment(), () -> unit);
        suffix.style(s -> s.fontSize(12).bind(StyleKey.FOREGROUND,
                () -> Theme.from(environment()).palette().textSecondary()));
        Widget accessory = switch (spinMode) {
            case INLINE -> FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(suffix, stepper(editor, -1), stepper(editor, 1));
            case COMPACT -> FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(suffix, ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .gap(1f).children(compactStepper(editor, 1), compactStepper(editor, -1)));
            case HIDDEN -> suffix;
        };
        editor.accessory(accessory);
        return editor;
    }
}
