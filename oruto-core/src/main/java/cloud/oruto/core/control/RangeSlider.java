package cloud.oruto.core.control;

import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.HitTestEntry;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.RoutedEventContext;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.semantics.SemanticAction;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Two ordered values with independently focusable, draggable thumbs.
@SuppressWarnings("exports")
@NotNullByDefault
public final class RangeSlider extends Control<RangeSlider, ControlBehavior<RangeSlider>> {
    /// Default pointer feedback for this control.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB).build();

    /// Preserves cursor feedback when the application customizes other properties.
    @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

    /// Stable identity of the lower endpoint.
    public static final PartId LOWER_THUMB = PartId.of("Lower");
    /// Stable identity of the upper endpoint.
    public static final PartId UPPER_THUMB = PartId.of("Upper");
    /// Stable identity of the rail.
    public static final PartId TRACK = PartId.of("Track");

    /// Atomic pair used by both controlled and local models.
    @NotNullByDefault
    public record Range(double lower, double upper) {
        /// Rejects reversed or indeterminate endpoints.
        public Range {
            if (!Double.isFinite(lower) || !Double.isFinite(upper) || lower > upper) {
                throw new IllegalArgumentException("Invalid range");
            }
        }
    }

    /// Domain lower bound.
    private final double min;
    /// Domain upper bound.
    private final double max;
    /// Quantization interval or zero for continuous dragging.
    private final double step;
    /// Source of authoritative values.
    private final ReadableSignal<Range> source;
    /// Writable only in local mode.
    private final @Nullable Signal<Range> local;
    /// Called once per distinct requested change, never from source synchronization.
    private Consumer<Range> change;

    /// Starts with local state.
    public RangeSlider(double min, double max, double step, double lower, double upper) {
        this(min, max, step, new Range(lower, upper), null, value -> {});
    }

    /// Validates domain and initial values.
    private RangeSlider(double min, double max, double step, Range initial, @Nullable ReadableSignal<Range> external,
                        Consumer<Range> change) {
        super(new Behavior(), new Skin());
        if (!(min < max && step >= 0) || !Double.isFinite(max - min) || !Double.isFinite(step)
                || initial.lower < min || initial.upper > max) {
            throw new IllegalArgumentException("Invalid slider domain");
        }
        this.min = min;
        this.max = max;
        this.step = step;
        this.change = Objects.requireNonNull(change);
        local = external == null ? Signal.of(initial) : null;
        source = external == null ? Objects.requireNonNull(local) : external;
        focusable(false);
        touchSlopEnabled(false);
    }

    /// Creates an uncontrolled slider.
    public static RangeSlider of(double min, double max, double step, double lower, double upper) {
        return new RangeSlider(min, max, step, lower, upper);
    }

    /// Requests changes through the listener. The supplied source remains authoritative.
    public static RangeSlider controlled(double min, double max, double step, ReadableSignal<Range> source,
                                         Consumer<Range> change) {
        return new RangeSlider(min, max, step, source.peek(), source, change);
    }

    /// Replaces the change listener.
    public RangeSlider onChange(Consumer<Range> listener) {
        checkMutation();
        change = Objects.requireNonNull(listener);
        return this;
    }

    /// Invalidates part geometry when the authoritative model changes.
    @Override
    protected void onMount() {
        watchLayout(source::get);
    }

    /// Domain lower bound.
    public double min() {
        return min;
    }

    /// Domain upper bound.
    public double max() {
        return max;
    }

    /// Step size. Zero allows continuous motion.
    public double step() {
        return step;
    }

    /// Current lower endpoint, clamped without writing to external state.
    public double lower() {
        return Math.clamp(source.peek().lower, min, max);
    }

    /// Current upper endpoint, clamped without writing to external state.
    public double upper() {
        return Math.clamp(source.peek().upper, min, max);
    }

    /// Quantizes around the domain origin, preserving exact endpoints.
    private void adjust(PartId part, double next) {
        next = Math.clamp(next, min, max);
        if (step > 0 && next > min && next < max) {
            double steps = (next - min) / step;
            if (Double.isFinite(steps)) next = Math.clamp(min + Math.floor(steps + 0.5) * step, min, max);
        }
        double low = lower(), high = upper();
        var range = part == LOWER_THUMB ? new Range(Math.min(next, high), high)
                : new Range(low, Math.max(next, low));
        if (range.lower == low && range.upper == high) return;
        if (local != null) local.set(range);
        change.accept(range);
    }

    /// One pointer per thumb. Input capture carries the thumb identity across moves.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<RangeSlider> {
        /// Keeps the original grab point relative to the thumb center.
        private float lowerGrab, upperGrab;

        /// Handles drag state independently for each endpoint.
        @Override
        public void pointer(RangeSlider c, RoutedEventContext<PointerEvent> cx) {
            @Nullable PartId part = cx.targetPartId();
            if (part != LOWER_THUMB && part != UPPER_THUMB) return;
            var event = cx.event();
            int id = event.pointerId();
            boolean pressed = (c.partPseudoStateMask(part) & PseudoState.PRESSED.mask()) != 0;
            if (event.action() == PointerAction.DOWN && !pressed) {
                c.runtime().focusManager().requestFocus(new FocusTarget(c, part), false);
                c.runtime().inputDispatcher().setPointerCapture(id, c, part);
                var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                float grab = event.x() - Objects.requireNonNull(hits.entry(c, part)).worldBounds().centerX();
                if (part == LOWER_THUMB) lowerGrab = grab;
                else upperGrab = grab;
                c.setPartPseudoState(part, PseudoState.PRESSED, true);
            } else if (pressed) {
                var dispatcher = c.runtime().inputDispatcher();
                if (event.action() == PointerAction.CANCEL) {
                    c.setPartPseudoState(part, PseudoState.PRESSED, false);
                    return;
                }
                @Nullable FocusTarget target = dispatcher.capturedTarget(id);
                if (target == null || target.widget() != c || target.partId() != part) return;
                if (event.action() == PointerAction.MOVE || event.action() == PointerAction.UP) {
                    var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                    @Nullable HitTestEntry rail = hits.entry(c, TRACK);
                    var bounds = rail == null ? c.hitEntry().worldBounds() : rail.worldBounds();
                    float x = event.x() - (part == LOWER_THUMB ? lowerGrab : upperGrab);
                    if (bounds.width() > 0) {
                        double fraction = Math.clamp((x - bounds.x()) / bounds.width(), 0f, 1f);
                        c.adjust(part, c.min + fraction * (c.max - c.min));
                    }
                }
                if (event.action() == PointerAction.UP) {
                    dispatcher.releasePointerCapture(id);
                    c.setPartPseudoState(part, PseudoState.PRESSED, false);
                }
            }
        }

        /// Keyboard navigation follows the focused endpoint and consumes its own arrows.
        @Override
        public void key(RangeSlider c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.UP) return;
            @Nullable PartId part = cx.targetPartId();
            if (part != LOWER_THUMB && part != UPPER_THUMB) return;
            switch (cx.event().physicalKey()) {
                case LEFT, DOWN -> perform(c, part, SemanticAction.DECREMENT, null);
                case RIGHT, UP -> perform(c, part, SemanticAction.INCREMENT, null);
                case HOME -> c.adjust(part, c.min);
                case END -> c.adjust(part, c.max);
                default -> { return; }
            }
            cx.preventDefault();
        }

        /// Accessibility changes obey the same quantization and crossing rules as dragging.
        @Override
        public boolean perform(RangeSlider c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (part != LOWER_THUMB && part != UPPER_THUMB) return false;
            double value = part == LOWER_THUMB ? c.lower() : c.upper();
            double amount = c.step > 0 ? c.step : (c.max - c.min) / 100;
            switch (action) {
                case INCREMENT -> c.adjust(part, value + amount);
                case DECREMENT -> c.adjust(part, value - amount);
                case SET_VALUE -> {
                    if (!(arg instanceof Number n) || !Double.isFinite(n.doubleValue())) return false;
                    c.adjust(part, n.doubleValue());
                }
                default -> { return false; }
            }
            return true;
        }
    }

    /// Compact horizontal presentation with a 16-unit thumb diameter.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<RangeSlider> {
        /// Preferred area including a margin around the thumbs.
        @Override
        public LayoutMetrics measure(RangeSlider c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(180, 32));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Positions both thumb centers on the same track used for input.
        @Override
        public @Unmodifiable List<SubPart> subParts(RangeSlider c, Rect area) {
            float radius = Math.min(8, Math.min(area.height(), area.width()) / 2);
            float length = area.width() - radius * 2;
            var track = new Rect(radius, area.centerY() - 2, length, 4);
            float low = (float) ((c.lower() - c.min) / (c.max - c.min) * length);
            float high = (float) ((c.upper() - c.min) / (c.max - c.min) * length);
            float top = area.centerY() - radius;
            return List.of(new SubPart(TRACK, track, false, false, SemanticRole.GROUP, "Track", null, null, null),
                    new SubPart(LOWER_THUMB, new Rect(low, top, radius * 2, radius * 2), true, true,
                            SemanticRole.SLIDER, "Lower", c.min, c.upper(), c.lower()),
                    new SubPart(UPPER_THUMB, new Rect(high, top, radius * 2, radius * 2), true, true,
                            SemanticRole.SLIDER, "Upper", c.lower(), c.max, c.upper()));
        }

        /// Draws the rail before the independently styled thumbs.
        @Override
        public void paint(RangeSlider c, Canvas canvas, Rect area, float scale) {
            var parts = subParts(c, area);
            var low = parts.get(1).localBounds();
            var high = parts.get(2).localBounds();
            var rail = parts.getFirst().localBounds();
            canvas.fillRect(rail, Brush.solid(Color.srgb(0.75f, 0.78f, 0.85f)));
            canvas.fillRect(new Rect(low.centerX(), rail.y(), high.centerX() - low.centerX(), rail.height()),
                    Brush.solid(Color.srgb(0.25f, 0.5f, 1)));
            draw(c.partPseudoStateMask(LOWER_THUMB), canvas, low);
            draw(c.partPseudoStateMask(UPPER_THUMB), canvas, high);
        }

        /// A focus ring is independent of press and hover feedback.
        private static void draw(int state, Canvas canvas, Rect box) {
            float radius = box.width() / 2;
            if (radius == 0) return;
            boolean down = (state & PseudoState.PRESSED.mask()) != 0;
            boolean hover = (state & PseudoState.HOVERED.mask()) != 0;
            if ((state & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius + 2, 1, Brush.solid(Color.BLACK));
            }
            canvas.fillCircle(box.centerX(), box.centerY(), radius, Brush.solid(
                    Color.srgb(0.1f, down ? 0.24f : hover ? 0.6f : 0.42f, 0.84f)));
        }
    }
}
