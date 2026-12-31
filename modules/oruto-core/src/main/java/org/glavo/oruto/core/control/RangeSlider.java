package org.glavo.oruto.core.control;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.HitTestEntry;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.surface.CursorShape;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Two ordered values with independently focusable, draggable thumbs.
@NotNullByDefault
public final class RangeSlider extends Control<RangeSlider, ControlBehavior<RangeSlider>> implements FocusEditable {
    /// Only individual thumbs are adjustable.
    @Override public boolean supportsEditMode(@Nullable PartId part) {
        return part == LOWER_THUMB || part == UPPER_THUMB;
    }

    /// Shares accessibility quantization and crossing behavior.
    @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part) || isDisabled() || isPartDisabled(part)) return false;
        var action = delta >= 0 ? SemanticAction.INCREMENT : SemanticAction.DECREMENT;
        for (long i = Math.abs((long) delta); i > 0; i--) BEHAVIOR.perform(this, part, action, null);
        return true;
    }

    /// Shared immutable default keybinding table.
    public static final InputMap<RangeSlider> DEFAULT_INPUT_MAP = buildDefaultInputMap();

    private static InputMap<RangeSlider> buildDefaultInputMap() {
        var mod = ModifierSpec.NONE.withShift(ModifierMatch.ANY);
        var b = InputMap.<RangeSlider>builder();
        for (var action : new KeyAction[]{KeyAction.DOWN, KeyAction.REPEAT}) {
            b.bind(KeyPattern.of(PhysicalKey.LEFT, action, mod), RangeSlider::stepDecrement);
            b.bind(KeyPattern.of(PhysicalKey.DOWN, action, mod), RangeSlider::stepDecrement);
            b.bind(KeyPattern.of(PhysicalKey.RIGHT, action, mod), RangeSlider::stepIncrement);
            b.bind(KeyPattern.of(PhysicalKey.UP, action, mod), RangeSlider::stepIncrement);
            b.bind(KeyPattern.of(PhysicalKey.HOME, action, mod), (c, cx) -> {
                @Nullable PartId part = cx.targetPartId();
                if (part != LOWER_THUMB && part != UPPER_THUMB) return;
                c.adjust(part, c.min);
                cx.preventDefault();
            });
            b.bind(KeyPattern.of(PhysicalKey.END, action, mod), (c, cx) -> {
                @Nullable PartId part = cx.targetPartId();
                if (part != LOWER_THUMB && part != UPPER_THUMB) return;
                c.adjust(part, c.max);
                cx.preventDefault();
            });
        }
        return b.build();
    }

    private static void stepDecrement(RangeSlider c, RoutedEventContext<KeyEvent> cx) {
        @Nullable PartId part = cx.targetPartId();
        if (part != LOWER_THUMB && part != UPPER_THUMB) return;
        BEHAVIOR.perform(c, part, SemanticAction.DECREMENT, null);
        cx.preventDefault();
    }

    private static void stepIncrement(RangeSlider c, RoutedEventContext<KeyEvent> cx) {
        @Nullable PartId part = cx.targetPartId();
        if (part != LOWER_THUMB && part != UPPER_THUMB) return;
        BEHAVIOR.perform(c, part, SemanticAction.INCREMENT, null);
        cx.preventDefault();
    }

    /// Default pointer feedback for this control.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB).build();
    /// Shared stateless interaction handler.
    private static final ControlBehavior<RangeSlider> BEHAVIOR = new Behavior();
    /// Shared stateless default skin.
    private static final ControlSkin<RangeSlider> SKIN = new Skin();

    /// Preserves cursor feedback when the application customizes other properties.
    @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

    /// Lower endpoint supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH, FOREGROUND, SHADOW and OPACITY.
    public static final PartId LOWER_THUMB = PartId.of("Lower");
    /// Upper endpoint supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH, FOREGROUND, SHADOW and OPACITY.
    public static final PartId UPPER_THUMB = PartId.of("Upper");
    /// Rail supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH and CORNER_RADII.
    public static final PartId TRACK = PartId.of("Track");
    /// Selected interval supports BACKGROUND and CORNER_RADII.
    public static final PartId INDICATOR = PartId.of("Indicator");

    /// Each thumb owns its interaction states. The rail and fill share focus-within.
    @Override protected int effectivePartPseudoStateMask(PartId part) {
        int mask = partPseudoStateMask(part);
        boolean disabled = disabledForParts();
        if (part == LOWER_THUMB || part == UPPER_THUMB) disabled |= isPartDisabled(part);
        else mask |= pseudoStateMask() & PseudoState.FOCUS_WITHIN.mask();
        return disabled ? mask | PseudoState.DISABLED.mask() : mask;
    }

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
    /// Keeps the original grab point relative to each thumb center.
    private float lowerGrab, upperGrab;

    /// Starts with local state.
    public RangeSlider(double min, double max, double step, double lower, double upper) {
        this(min, max, step, new Range(lower, upper), null, value -> {});
    }

    /// Validates domain and initial values.
    private RangeSlider(double min, double max, double step, Range initial, @Nullable ReadableSignal<Range> external,
                        Consumer<Range> change) {
        super(BEHAVIOR, SKIN);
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
        super.onMount();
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
        /// Whether an individual thumb part is disabled or blocked from pointer capture.
        private static boolean isThumbDisabled(RangeSlider c, HitTestSnapshot hits, PartId thumb) {
            return c.isPartDisabled(thumb)
                    || (c.partPseudoStateMask(thumb) & PseudoState.DISABLED.mask()) != 0
                    || hits.isBlocked(c, thumb, c.runtime().visualPose());
        }

        /// Chooses the nearest enabled thumb when pressing directly on the rail.
        private static @Nullable PartId nearestThumb(RangeSlider c, HitTestSnapshot hits, double value) {
            boolean lowOff = isThumbDisabled(c, hits, LOWER_THUMB);
            boolean highOff = isThumbDisabled(c, hits, UPPER_THUMB);
            if (lowOff && highOff) return null;
            if (lowOff) return UPPER_THUMB;
            if (highOff) return LOWER_THUMB;
            double low = c.lower(), high = c.upper();
            if (low == high) return value < high ? LOWER_THUMB : UPPER_THUMB;
            return Math.abs(value - low) <= Math.abs(value - high) ? LOWER_THUMB : UPPER_THUMB;
        }

        /// Handles drag state independently for each endpoint.
        @Override
        public void pointer(RangeSlider c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            if (event.button() > 1 && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)) {
                return;
            }
            @Nullable PartId part = cx.targetPartId();
            int id = event.pointerId();
            var dispatcher = c.runtime().inputDispatcher();
            if (event.action() == PointerAction.DOWN && (part == null || part == TRACK)) {
                if (c.isDisabled() || dispatcher.capturedTarget(id) != null
                        || (c.partPseudoStateMask(LOWER_THUMB) & PseudoState.PRESSED.mask()) != 0
                        || (c.partPseudoStateMask(UPPER_THUMB) & PseudoState.PRESSED.mask()) != 0) {
                    return;
                }
                var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                if (hits.isBlocked(c, part, c.runtime().visualPose())) return;
                @Nullable HitTestEntry rail = hits.entry(c, TRACK);
                var bounds = rail == null ? c.hitEntry().worldBounds() : rail.worldBounds();
                if (bounds.width() <= 0) return;
                double fraction = Math.clamp((cx.logicalX() - bounds.x()) / bounds.width(), 0f, 1f);
                double next = c.min + fraction * (c.max - c.min);
                @Nullable PartId chosen = nearestThumb(c, hits, next);
                if (chosen == null || isThumbDisabled(c, hits, chosen)) return;
                c.adjust(chosen, next);
                if (chosen == LOWER_THUMB) c.lowerGrab = 0;
                else c.upperGrab = 0;
                c.runtime().focusManager().requestFocus(new FocusTarget(c, chosen), false);
                dispatcher.setPointerCapture(id, c, chosen);
                c.setPartPseudoState(chosen, PseudoState.PRESSED, true);
                return;
            }
            if (part != LOWER_THUMB && part != UPPER_THUMB) return;
            boolean pressed = (c.partPseudoStateMask(part) & PseudoState.PRESSED.mask()) != 0;
            if (event.action() == PointerAction.DOWN && !pressed) {
                c.runtime().focusManager().requestFocus(new FocusTarget(c, part), false);
                dispatcher.setPointerCapture(id, c, part);
                var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                float grab = cx.logicalX() - Objects.requireNonNull(hits.entry(c, part)).worldBounds().centerX();
                if (part == LOWER_THUMB) c.lowerGrab = grab;
                else c.upperGrab = grab;
                c.setPartPseudoState(part, PseudoState.PRESSED, true);
            } else if (pressed) {
                @Nullable FocusTarget target = dispatcher.capturedTarget(id);
                if (target == null || target.widget() != c || target.partId() != part) return;
                if (event.action() == PointerAction.CANCEL) {
                    dispatcher.releasePointerCapture(id);
                    c.setPartPseudoState(part, PseudoState.PRESSED, false);
                    return;
                }
                if (event.action() == PointerAction.MOVE || event.action() == PointerAction.UP) {
                    var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                    @Nullable HitTestEntry rail = hits.entry(c, TRACK);
                    var bounds = rail == null ? c.hitEntry().worldBounds() : rail.worldBounds();
                    float x = cx.logicalX() - (part == LOWER_THUMB ? c.lowerGrab : c.upperGrab);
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

        /// Exposes the shared immutable default slider keybindings.
        @Override
        public InputMap<RangeSlider> defaultInputMap() {
            return DEFAULT_INPUT_MAP;
        }

        /// Unmatched keys perform no action.
        @Override
        public void key(RangeSlider c, RoutedEventContext<KeyEvent> cx) {}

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

        /// Natural extent so shrinkable flex layouts preserve slider size.
        @Override
        public float intrinsic(RangeSlider c, IntrinsicKind kind, float crossExtent) {
            boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            return inline != c.environment().get(org.glavo.oruto.core.environment.Environment.WRITING_MODE).isVertical()
                    ? 180 : 32;
        }

        /// Positions both thumb centers on the same track used for input.
        /// When both thumbs meet at max, place the lower thumb last so pointer dragging never deadlocks.
        @Override
        public @Unmodifiable List<SubPart> subParts(RangeSlider c, Rect area) {
            float radius = Math.min(8, Math.min(area.height(), area.width()) / 2);
            float length = Math.max(0, area.width() - radius * 2);
            float trackH = Math.min(4, area.height());
            var track = new Rect(radius, area.centerY() - trackH / 2, length, trackH);
            float low = (float) ((c.lower() - c.min) / (c.max - c.min) * length);
            float high = (float) ((c.upper() - c.min) / (c.max - c.min) * length);
            float top = area.centerY() - radius;
            var trackPart = new SubPart(TRACK, track, false, false, SemanticRole.GROUP, "Track", null, null, null)
                    .withHitInsets(org.glavo.oruto.base.geometry.Insets.symmetric(4f, 6f));
            var lowerPart = new SubPart(LOWER_THUMB, new Rect(low, top, radius * 2, radius * 2), true, true,
                    SemanticRole.SLIDER, "Lower", c.min, c.upper(), c.lower())
                    .withHitShape(org.glavo.oruto.core.input.HitShape.inscribedCircle());
            var upperPart = new SubPart(UPPER_THUMB, new Rect(high, top, radius * 2, radius * 2), true, true,
                    SemanticRole.SLIDER, "Upper", c.lower(), c.max, c.upper())
                    .withHitShape(org.glavo.oruto.core.input.HitShape.inscribedCircle());
            if (c.lower() == c.upper() && c.upper() >= c.max()) {
                return List.of(trackPart, upperPart, lowerPart);
            }
            return List.of(trackPart, lowerPart, upperPart);
        }

        /// Draws the rail before the independently styled thumbs.
        @Override
        public void paint(RangeSlider c, Canvas canvas, Rect area, float scale) {
            if (area.isEmpty()) return;
            var parts = subParts(c, area);
            var rail = parts.getFirst().localBounds();
            var low = parts.get(1).id() == LOWER_THUMB ? parts.get(1).localBounds() : parts.get(2).localBounds();
            var high = parts.get(1).id() == UPPER_THUMB ? parts.get(1).localBounds() : parts.get(2).localBounds();
            int lowMask = c.partPseudoStateMask(LOWER_THUMB);
            int highMask = c.partPseudoStateMask(UPPER_THUMB);
            boolean disabled = c.isDisabled();
            boolean lowDisabled = disabled || c.isPartDisabled(LOWER_THUMB)
                    || (lowMask & PseudoState.DISABLED.mask()) != 0;
            boolean highDisabled = disabled || c.isPartDisabled(UPPER_THUMB)
                    || (highMask & PseudoState.DISABLED.mask()) != 0;
            var env = c.environment();
            boolean hc = env.get(Environment.HIGH_CONTRAST);
            boolean dark = env.get(Environment.SYSTEM_APPEARANCE).colorScheme() == ColorScheme.DARK;
            var bgBrush = c.presented(StyleKey.BACKGROUND);
            var border = c.presented(StyleKey.BORDER_COLOR);
            var ringColor = c.presented(StyleKey.FOREGROUND);
            var accent = border.alpha() > 0f ? border
                    : hc ? Color.argb8(0xFFFFEC50) : Color.srgb(0.25f, 0.5f, 1f);
            var trackBase = bgBrush instanceof SolidBrush sb && sb.color().alpha() > 0f ? sb.color()
                    : hc ? Color.srgb(0.45f, 0.45f, 0.45f)
                    : dark ? Color.srgb(0.32f, 0.34f, 0.38f) : Color.srgb(0.75f, 0.78f, 0.85f);
            var trackColor = disabled ? Color.of(trackBase.space(), trackBase.c0(), trackBase.c1(), trackBase.c2(),
                    trackBase.alpha() * 0.45f) : trackBase;
            var activeColor = disabled ? Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), 0.45f)
                    : accent;
            fill(c, TRACK, canvas, rail, trackColor);
            fill(c, INDICATOR, canvas, new Rect(low.centerX(), rail.y(),
                    Math.max(0, high.centerX() - low.centerX()), rail.height()), activeColor);
            if (c.partBorderWidth(TRACK, 0) > 0) {
                c.paintPartBorder(TRACK, canvas, RoundedRect.of(rail, c.partPresented(TRACK,
                        StyleKey.CORNER_RADII, CornerRadii.ZERO)), 0, accent);
            }
            thumb(c, LOWER_THUMB, lowMask, lowDisabled, hc, accent, ringColor, canvas, low);
            thumb(c, UPPER_THUMB, highMask, highDisabled, hc, accent, ringColor, canvas, high);
        }

        /// Keeps the rectangular fast path for square rails.
        private static void fill(RangeSlider c, PartId part, Canvas canvas, Rect bounds, Color fallback) {
            var radii = c.partPresented(part, StyleKey.CORNER_RADII, CornerRadii.ZERO);
            var brush = c.partBrush(part, fallback);
            if (radii.isZero()) canvas.fillRect(bounds, brush);
            else canvas.fillRoundedRect(RoundedRect.of(bounds, radii), brush);
        }

        /// Applies opacity once to the entire thumb including its focus ring.
        private static void thumb(RangeSlider c, PartId part, int state, boolean disabled, boolean hc,
                                  Color accent, Color ring, Canvas canvas, Rect box) {
            @Nullable Float opacity = c.partPresentedOrNull(part, StyleKey.OPACITY);
            if (opacity == null || opacity >= 1) draw(c, part, state, disabled, hc, accent, ring, canvas, box);
            else if (opacity > 0) canvas.withOpacity(opacity,
                    layer -> draw(c, part, state, disabled, hc, accent, ring, layer, box));
        }

        /// A focus ring is independent of press and hover feedback.
        private static void draw(RangeSlider c, PartId part, int state, boolean disabled, boolean hc, Color accent, Color ringColor,
                                 Canvas canvas, Rect box) {
            float radius = box.width() / 2;
            if (radius == 0) return;
            ringColor = c.partInk(part, ringColor);
            boolean down = (state & PseudoState.PRESSED.mask()) != 0;
            boolean hover = (state & PseudoState.HOVERED.mask()) != 0;
            if ((state & PseudoState.EDITED.mask()) != 0 && !disabled) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius + 2.5f, 2.5f, Brush.solid(accent));
                canvas.strokeCircle(box.centerX(), box.centerY(), radius + 0.75f, 1f, Brush.solid(ringColor));
            } else if ((state & PseudoState.FOCUS_VISIBLE.mask()) != 0 && !disabled) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius + 1.5f, 1.5f, Brush.solid(ringColor));
            }
            var fill = disabled ? Color.srgb(0.55f, 0.6f, 0.7f, 0.6f)
                    : down ? shade(accent, 0.72f)
                    : hover ? shade(accent, 1.15f)
                    : accent;
            c.paintPartCircle(part, canvas, box, fill, 0, ringColor, null);
            if (hc && !disabled && !c.hasPartStyle(part, StyleKey.BORDER_COLOR)
                    && !c.hasPartStyle(part, StyleKey.BORDER_WIDTH)) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, 1f, Brush.solid(ringColor));
            }
        }

        /// Adjusts brightness while staying inside the source color space.
        private static Color shade(Color c, float factor) {
            var s = c.toSRGB();
            return Color.srgb(Math.clamp(s.c0() * factor, 0f, 1f),
                    Math.clamp(s.c1() * factor, 0f, 1f),
                    Math.clamp(s.c2() * factor, 0f, 1f), s.alpha());
        }
    }
}
