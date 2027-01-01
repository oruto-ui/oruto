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
    private @Nullable Double originOverride;
    private ControlSize size = ControlSize.M;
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
    /// Toggles bidirectional centered fill originating at `(min + max) / 2`. May be updated before or after mounting.
    public SliderWidget centered(boolean enabled) {
        checkMutation();
        originOverride = enabled ? min + (max - min) * 0.5 : null;
        markDirty(DirtyDomain.PAINT);
        return this;
    }
    /// Sets the track fill origin clamped to `[min, max]`. May be updated before or after mounting.
    public SliderWidget origin(double value) {
        checkMutation();
        if (!Double.isFinite(value)) throw new IllegalArgumentException("origin must be finite");
        originOverride = Math.clamp(value, min, max);
        markDirty(DirtyDomain.PAINT);
        return this;
    }
    /// Sets the control size tier. May be updated before or after mounting.
    public SliderWidget size(ControlSize value) {
        checkMutation();
        size = java.util.Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }
    public double value() { return Math.clamp(source.peek(), min, max); }

    /// Active fill origin clamped to `[min, max]`, defaulting to {@link #min()}.
    public double origin() { return originOverride == null ? min : Math.clamp(originOverride, min, max); }

    /// Whether the active track fills bidirectionally from an origin above {@link #min()}.
    public boolean isCentered() { return origin() > min; }

    /// Configured control size tier.
    public ControlSize size() { return size; }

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

    /// Single-entry cache for the slider's value bubble text layout.
    private @Nullable String cachedBubbleText;
    private float cachedBubbleFontSize = Float.NaN;
    private @Nullable WritingMode cachedBubbleMode;
    private @Nullable FontFallbackChain cachedBubbleFonts;
    private long cachedBubbleRevision = -1L;
    private @Nullable java.util.Locale cachedBubbleLocale;
    private @Nullable TextLayoutResult cachedBubbleLayout;

    /// Returns a cached value bubble layout or shapes and caches it on change.
    private @Nullable TextLayoutResult bubbleLabel(String text) {
        var env = environment();
        float fontSize = theme().fontSize(ControlSize.S);
        var mode = env.get(Environment.WRITING_MODE);
        @Nullable var fonts = env.containsLocal(Environment.FONTS) ? env.get(Environment.FONTS) : null;
        long rev = env.containsLocal(Environment.FONT_MANAGER) ? env.get(Environment.FONT_MANAGER).revision() : 0L;
        var loc = env.get(Environment.LOCALE);
        if (text.equals(cachedBubbleText) && Float.compare(fontSize, cachedBubbleFontSize) == 0
                && mode == cachedBubbleMode && fonts == cachedBubbleFonts
                && rev == cachedBubbleRevision && java.util.Objects.equals(loc, cachedBubbleLocale)) {
            return cachedBubbleLayout;
        }
        var shaped = SkinDrawing.label(this, text, ControlSize.S, 600);
        cachedBubbleText = text;
        cachedBubbleFontSize = fontSize;
        cachedBubbleMode = mode;
        cachedBubbleFonts = fonts;
        cachedBubbleRevision = rev;
        cachedBubbleLocale = loc;
        cachedBubbleLayout = shaped;
        return shaped;
    }

    /// Slider with a hollow handle and optional tick marks and value pill.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<SliderWidget> {
        /// Reserves a line at block-start for the value pill when requested.
        @Override public LayoutMetrics measure(SliderWidget c, LayoutContext cx, BoxConstraints limits) {
            return SkinDrawing.measureBox(c, limits, 180, Math.max(26, c.theme().height(ControlSize.S)) + bubbleSpace(c));
        }

        /// Includes text leading, padding and separation from the handle.
        private float bubbleSpace(SliderWidget c) {
            return c.showValueBubble() ? c.theme().fontSize(ControlSize.S) * 1.5f + 12 : 0;
        }

        /// Mirrors the behavior's ten-unit end stops and bottom-to-top vertical range.
        @Override public void paint(SliderWidget c, Canvas canvas, Rect bounds, float scale) {
            if (bounds.isEmpty()) return;
            var p = c.theme().palette();
            boolean vertical = c.isVerticalWriting();
            boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
            float reserve = SkinDrawing.thickness(c, bounds) >= 26 + bubbleSpace(c) ? bubbleSpace(c) : 0;
            var box = vertical
                    ? new Rect(bounds.x() + (reverse ? 0 : reserve), bounds.y(), bounds.width() - reserve, bounds.height())
                    : new Rect(bounds.x(), bounds.y() + reserve, bounds.width(), bounds.height() - reserve);
            float span = Math.max(0, SkinDrawing.length(c, box) - 20);
            float t = (float) ((c.value() - c.min) / (c.max - c.min));
            float t0 = c.isCentered() ? (float) ((c.origin() - c.min) / (c.max - c.min)) : 0f;
            float fillLow = Math.min(t0, t);
            float fillHigh = Math.max(t0, t);
            float start = Math.min(10, SkinDrawing.length(c, box) / 2);
            float at = start + (vertical ? 1 - t : t) * span;
            var track = SkinDrawing.slot(c, box, start, span, 4);
            float fillStart = start + (vertical ? 1 - fillHigh : fillLow) * span;
            float fillSpan = span * (fillHigh - fillLow);
            var fill = SkinDrawing.slot(c, box, fillStart, fillSpan, 4);
            var ink = DefaultSkinDrawing.accent(c);
            var rail = c.partShape(TRACK, SkinDrawing.rounded(track, 2));
            canvas.fillRoundedRect(rail, c.partBrush(TRACK, c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST
                    ? p.border() : p.surfaceActive()));
            if (!fill.isEmpty()) {
                canvas.fillRoundedRect(c.partShape(INDICATOR, SkinDrawing.rounded(fill, 2)), c.partBrush(INDICATOR, ink));
            }
            c.paintPartBorder(TRACK, canvas, rail, 0, p.border());
            if (c.ticks && c.step > 0) {
                double count = (c.max - c.min) / c.step;
                if (count > 0 && count <= 24) {
                    for (int i = 0; i <= count; i++) {
                        float fraction = (float) (i / count);
                        var tick = SkinDrawing.slot(c, box, start + span * (vertical ? 1 - fraction : fraction), 0, 0);
                        canvas.fillCircle(tick.centerX(), tick.centerY(), 1,
                                Brush.solid(fraction <= t ? p.onAccent() : p.borderStrong()));
                    }
                }
            }
            boolean hot = !c.isEffectivelyDisabled() && (c.hasPseudoState(PseudoState.HOVERED) || c.isDragging());
            var thumb = SkinDrawing.slot(c, box, at - 9, 18, 18);
            float x = thumb.centerX(), y = thumb.centerY();
            if (c.hasPartStyle(THUMB, StyleKey.BORDER_WIDTH) || c.hasPartStyle(THUMB, StyleKey.BORDER_COLOR)
                    || c.hasPartStyle(THUMB, StyleKey.SHADOW) || c.hasPartStyle(THUMB, StyleKey.BACKGROUND)) {
                c.paintPartCircle(THUMB, canvas, thumb, p.surface(), hot ? 3 : 2, ink, null);
            } else {
                canvas.fillCircle(x, y, 9, Brush.solid(ink));
                canvas.fillCircle(x, y, hot ? 6 : 7, Brush.solid(p.surface()));
            }
            DefaultSkinDrawing.focus(c, canvas, box, thumb, 9, null, c.partInk(THUMB, p.focusRing()));

            // Under a tight block constraint only show the overlay during interaction.
            if (reserve == 0 && !c.isOverlay()) return;
            @Nullable var text = c.bubbleLabel(c.formattedValue());
            if (text == null) return;
            float inline = Math.min(SkinDrawing.length(c, bounds), SkinDrawing.advance(c, text, "") + 16);
            float block = (vertical ? text.extent().width() : text.extent().height()) + 8;
            if (reserve > 0) block = Math.min(block, reserve - 3);
            float offset = Math.clamp(at - inline / 2, 0, SkinDrawing.length(c, bounds) - inline);
            var anchor = SkinDrawing.slot(c, box, offset, inline, block);
            float distance = 16 + block / 2;
            var pill = vertical ? new Rect(anchor.x() + (reverse ? distance : -distance), anchor.y(), block, inline)
                    : new Rect(anchor.x(), anchor.y() - distance, inline, block);
            var shape = c.partShape(VALUE_BUBBLE, SkinDrawing.rounded(pill, block / 2));
            canvas.fillRoundedRect(shape, c.partBrush(VALUE_BUBBLE, ink));
            canvas.withClip(shape, clip -> SkinDrawing.centered(clip, pill, text, c.partInk(VALUE_BUBBLE, p.onAccent())));
        }
    }
}
