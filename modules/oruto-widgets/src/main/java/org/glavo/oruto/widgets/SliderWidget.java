package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.*;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.function.*;

/// Single-value slider. A zero step enables continuous motion.
@NotNullByDefault
public final class SliderWidget extends ThemedControl<SliderWidget> implements FocusEditable {
    /// Shared immutable default keybinding table for {@link SliderWidget}.
    public static final InputMap<SliderWidget> DEFAULT_INPUT_MAP = buildDefaultInputMap();

    /// Constructs the immutable default key bindings honoring reading direction.
    private static InputMap<SliderWidget> buildDefaultInputMap() {
        var mod = ModifierSpec.NONE.withShift(ModifierMatch.ANY);
        var b = InputMap.<SliderWidget>builder();
        for (var action : new KeyAction[]{KeyAction.DOWN, KeyAction.REPEAT}) {
            b.bind(KeyPattern.of(PhysicalKey.HOME, action, mod), c -> c.update(c.min));
            b.bind(KeyPattern.of(PhysicalKey.END, action, mod), c -> c.update(c.max));
            b.bind(KeyPattern.of(PhysicalKey.PAGE_UP, action, mod), c -> c.move(10));
            b.bind(KeyPattern.of(PhysicalKey.PAGE_DOWN, action, mod), c -> c.move(-10));
            b.bind(KeyPattern.of(PhysicalKey.UP, action, mod), c -> c.move(1));
            b.bind(KeyPattern.of(PhysicalKey.DOWN, action, mod), c -> c.move(-1));
            b.bind(KeyPattern.of(PhysicalKey.RIGHT, action, mod), c -> c.move(c.rtl() ? -1 : 1));
            b.bind(KeyPattern.of(PhysicalKey.LEFT, action, mod), c -> c.move(c.rtl() ? 1 : -1));
        }
        return b.build();
    }

    /// Track supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH and CORNER_RADII.
    public static final PartId TRACK = PartId.of("Track");
    /// Indicator supports BACKGROUND and CORNER_RADII.
    public static final PartId INDICATOR = PartId.of("Indicator");
    /// Thumb supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH, FOREGROUND and SHADOW.
    public static final PartId THUMB = PartId.of("Thumb");
    /// Value bubble supports BACKGROUND, FOREGROUND and CORNER_RADII.
    public static final PartId VALUE_BUBBLE = PartId.of("ValueBubble");

    /// Keeps the drag cursor when an application supplies a local sheet.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB)
            .pseudo(PseudoState.PRESSED, p -> p.cursor(CursorShape.GRABBING)).build();

    /// Supplies the default grab and drag cursors.
    @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

    /// The enabled slider edits as a single stop.
    @Override public boolean supportsEditMode(@Nullable PartId part) {
        return part == null && !isEffectivelyDisabled();
    }

    /// Applies steps using the configured keyboard increment.
    @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        move(delta);
        return true;
    }

    /// Applies high-resolution continuous rotary adjustment in fractional detents.
    @Override public boolean handleRotaryDelta(@Nullable PartId part, float deltaDetents) {
        if (!supportsEditMode(part)) return false;
        double inc = step == 0 ? (max - min) / 100 : step;
        update(value() + deltaDetents * inc);
        return true;
    }

    private final double min, max, step;
    private final ReadableDoubleSignal source;
    private final @Nullable DoubleSignal local;
    private DoubleConsumer change;
    private boolean ticks, bubble, wheel;
    private int pointer = -1;
    private DoubleFunction<String> format = v -> BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString();

    private SliderWidget(double min, double max, double step, double initial,
                   @Nullable ReadableDoubleSignal external, DoubleConsumer listener) {
        super(new Behavior(), new Skin());
        if (!(max > min) || !Double.isFinite(max - min) || !Double.isFinite(step)
                || step < 0 || !Double.isFinite(initial)) throw new IllegalArgumentException("Invalid slider range");
        this.min = min;
        this.max = max;
        this.step = step;
        local = external == null ? Signal.ofDouble(snap(initial)) : null;
        source = external == null ? java.util.Objects.requireNonNull(local) : external;
        change = java.util.Objects.requireNonNull(listener, "listener");
        hitInsets(Insets.symmetric(4f, 6f));
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, java.util.List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, "Adjust"),
                org.glavo.oruto.core.focus.GamepadHint.of(org.glavo.oruto.spi.controller.UINavigationAction.LEFT, "Decrease"),
                org.glavo.oruto.core.focus.GamepadHint.of(org.glavo.oruto.spi.controller.UINavigationAction.RIGHT, "Increase")));
    }

    public static SliderWidget of(double min, double max, double step, double initial) {
        return new SliderWidget(min, max, step, initial, null, ignored -> {});
    }
    /// Creates a controlled slider bound directly to an unboxed {@link ReadableDoubleSignal}.
    public static SliderWidget controlled(double min, double max, double step,
                                    ReadableDoubleSignal source, DoubleConsumer listener) {
        java.util.Objects.requireNonNull(source, "source");
        return new SliderWidget(min, max, step, source.peek(), source, listener);
    }
    public static SliderWidget controlled(double min, double max, double step,
                                    ReadableSignal<Double> source, Consumer<Double> listener) {
        java.util.Objects.requireNonNull(source, "source");
        java.util.Objects.requireNonNull(listener, "listener");
        return new SliderWidget(min, max, step, source.peek(), new ReadableDoubleSignal() {
            @Override public double get() { return source.get(); }
            @Override public double peek() { return source.peek(); }
        }, listener::accept);
    }

    /// Replaces the primitive value change callback. May be updated before or after mounting.
    public SliderWidget onChange(DoubleConsumer listener) {
        checkMutation();
        change = java.util.Objects.requireNonNull(listener, "listener");
        return this;
    }
    /// Toggles tick mark rendering. May be updated before or after mounting.
    public SliderWidget showTicks(boolean enabled) { checkMutation(); ticks = enabled; markDirty(DirtyDomain.PAINT); return this; }
    /// Toggles floating value bubble rendering. May be updated before or after mounting.
    public SliderWidget showValueBubble(boolean enabled) { checkMutation(); bubble = enabled; markDirty(DirtyDomain.PAINT); return this; }
    /// Sets the value formatter. May be updated before or after mounting.
    public SliderWidget formatValue(DoubleFunction<String> formatter) { checkMutation(); format = formatter; markDirty(DirtyDomain.PAINT); return this; }
    /// Toggles mouse-wheel adjustments. May be updated before or after mounting.
    public SliderWidget wheelEnabled(boolean enabled) { checkMutation(); wheel = enabled; return this; }
    public double value() { return Math.clamp(source.peek(), min, max); }

    /// Inclusive lower endpoint.
    public double min() { return min; }

    /// Inclusive upper endpoint.
    public double max() { return max; }

    /// Snap interval, or zero for continuous values.
    public double step() { return step; }

    /// Whether tick marks are requested.
    public boolean showTicks() { return ticks; }

    /// Whether the value bubble is enabled.
    public boolean showValueBubble() { return bubble; }

    /// Current value formatted for display.
    public String formattedValue() { return format.apply(value()); }

    /// Whether a pointer is adjusting the value.
    public boolean isDragging() { return pointer >= 0; }

    @Override protected void onMount() {
        super.onMount();
        watchPaint(source::get);
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }
    @Override protected void onUnmount() { pointer = -1; super.onUnmount(); }
    @Override public SemanticRole semanticRole() { return SemanticRole.SLIDER; }
    @Override public Double semanticValueMin() { return min; }
    @Override public Double semanticValueMax() { return max; }
    @Override public Double semanticValueNow() { return value(); }
    @Override public boolean isOverlay() {
        return bubble && (pointer >= 0 || (pseudoStateMask() & (PseudoState.FOCUS_VISIBLE.mask() | PseudoState.EDITED.mask())) != 0);
    }

    private boolean vertical() { return environment().get(Environment.WRITING_MODE).isVertical(); }
    private boolean rtl() { return !vertical() && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL; }
    private double snap(double raw) {
        if (raw <= min || raw >= max || step == 0) return Math.clamp(raw, min, max);
        var start = BigDecimal.valueOf(min);
        var increment = BigDecimal.valueOf(step);
        var count = BigDecimal.valueOf(raw).subtract(start).divide(increment, 0, RoundingMode.HALF_UP);
        return Math.min(max, start.add(increment.multiply(count)).doubleValue());
    }
    private void update(double raw) {
        double next = snap(raw);
        if (next == value()) return;
        if (local != null) local.set(next);
        change.accept(next);
    }
    private void move(int count) {
        update(value() + count * (step == 0 ? (max - min) / 100 : step));
    }
    /// Projects a captured press onto the untransformed track.
    private void track(RoutedEventContext<PointerEvent> cx) {
        var b = hitEntry().worldBounds();
        float offset = vertical() ? b.height() - cx.localY() : rtl() ? b.width() - cx.localX() : cx.localX();
        double fraction = (offset - 10) / Math.max(1d, (vertical() ? b.height() : b.width()) - 20);
        update(min + fraction * (max - min));
    }

    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<SliderWidget> {
        @Override public void pointer(SliderWidget c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            var dispatcher = c.runtime().inputDispatcher();
            if (e.action() == PointerAction.SCROLL && c.wheel && e.scrollDeltaY() != 0) {
                c.move(e.scrollDeltaY() < 0 ? 1 : -1);
            } else if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.pointer < 0) {
                c.runtime().focusManager().requestFocus(new FocusTarget(c), false);
                c.pointer = e.pointerId();
                dispatcher.setPointerCapture(c.pointer, c, null);
                c.setPseudoState(PseudoState.PRESSED, true);
                c.track(cx);
            } else if (e.pointerId() == c.pointer && e.action() == PointerAction.MOVE) {
                c.track(cx);
            } else if (e.pointerId() == c.pointer && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                dispatcher.releasePointerCapture(c.pointer);
                c.pointer = -1;
                c.setPseudoState(PseudoState.PRESSED, false);
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }

        @Override public InputMap<SliderWidget> defaultInputMap() {
            return DEFAULT_INPUT_MAP;
        }

        @Override public void key(SliderWidget c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.UP) return;
            switch (cx.event().physicalKey()) {
                case HOME -> c.update(c.min);
                case END -> c.update(c.max);
                case PAGE_UP -> c.move(10);
                case PAGE_DOWN -> c.move(-10);
                case UP -> c.move(1);
                case DOWN -> c.move(-1);
                case RIGHT -> c.move(c.rtl() ? -1 : 1);
                case LEFT -> c.move(c.rtl() ? 1 : -1);
                default -> { return; }
            }
            cx.preventDefault();
        }

        @Override public boolean perform(SliderWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            switch (action) {
                case INCREMENT -> c.move(1);
                case DECREMENT -> c.move(-1);
                case SET_VALUE -> {
                    if (!(arg instanceof Number n) || !Double.isFinite(n.doubleValue())) return false;
                    c.update(n.doubleValue());
                }
                default -> { return false; }
            }
            return true;
        }
    }

    @NotNullByDefault
    private static final class Skin implements ControlSkin<SliderWidget> {
        @Override public LayoutMetrics measure(SliderWidget c, LayoutContext cx, BoxConstraints limits) {
            float block = c.theme().height(ControlSize.S);
            var size = limits.constrain(c.vertical() ? new Size(block, 180) : new Size(180, block));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(SliderWidget c, Canvas canvas, Rect box, float scale) {
            boolean v = c.vertical(), reverse = v || c.rtl();
            var theme = c.theme();
            var p = theme.palette();
            float length = Math.max(0, (v ? box.height() : box.width()) - 20);
            float t = (float) ((c.value() - c.min) / (c.max - c.min));
            float pos = (reverse ? 1 - t : t) * length;
            float x = v ? box.centerX() : box.x() + 10 + pos;
            float y = v ? box.y() + 10 + pos : box.centerY();
            var accent = Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
            var track = c.partShape(TRACK, v ? RoundedRect.of(x - 2, box.y() + 10, 4, length, 2)
                    : RoundedRect.of(box.x() + 10, y - 2, length, 4, 2));
            canvas.fillRoundedRect(track, c.partBrush(TRACK,
                    theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.surfaceActive()));
            canvas.fillRoundedRect(c.partShape(INDICATOR, v ? RoundedRect.of(x - 2, y, 4, length * t, 2)
                    : RoundedRect.of(reverse ? x : box.x() + 10, y - 2, length * t, 4, 2)),
                    c.partPresented(INDICATOR, StyleKey.BACKGROUND, accent));
            c.paintPartBorder(TRACK, canvas, track, 0, p.border());
            double count = (c.max - c.min) / c.step;
            if (c.ticks && count > 0 && count <= 24) {
                for (int i = 0; i <= count; i++) {
                    float d = (float) (length * (reverse ? 1 - i / count : i / count));
                    canvas.fillCircle(v ? x : box.x() + 10 + d, v ? box.y() + 10 + d : y, 1,
                            Brush.solid(i / count <= t ? p.onAccent() : p.borderStrong()));
                }
            }
            float r = (c.pseudoStateMask() & (PseudoState.HOVERED.mask() | PseudoState.PRESSED.mask())) != 0 ? 9 : 8;
            var thumb = new Rect(x - r, y - r, 2 * r, 2 * r);
            c.paintPartCircle(THUMB, canvas, thumb, p.surfaceElevated(), 2,
                    c.isEffectivelyDisabled() ? p.textDisabled() : p.accent(), theme.metrics().elevationSm());
            c.ring(canvas, thumb, r, null, c.partInk(THUMB, p.focusRing()));
            if (!c.isOverlay()) return;
            var label = c.shape(c.format.apply(c.value()), 0, WritingMode.HORIZONTAL_TB, theme.fontSize(ControlSize.S));
            if (label == null) return;
            float w = label.extent().width(), h = label.extent().height();
            float left = v ? x + 20 : x - w / 2, top = v ? y - h / 2 : y - 18 - h;
            canvas.fillRoundedRect(c.partShape(VALUE_BUBBLE, RoundedRect.of(left - 6, top - 3, w + 12, h + 6, 6)),
                    c.partPresented(VALUE_BUBBLE, StyleKey.BACKGROUND, accent));
            canvas.drawGlyphRuns(label.glyphRuns(), left, top, Brush.solid(c.partInk(VALUE_BUBBLE, p.onAccent())));
        }
    }
}
