package org.glavo.oruto.widgets;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.DoubleSignal;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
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
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Lookless star-rating control supporting full/half precision, hover preview, scrubbing drag,
/// placeholder aggregate values, clearable toggle, RTL mirroring, keyboard/rotary stepping, and
/// {@link SemanticRole#SLIDER} accessibility.
@NotNullByDefault
public final class RatingWidget extends ThemedControl<RatingWidget> implements FocusEditable {
    /// Local backing signal for uncontrolled ratings.
    private final @Nullable DoubleSignal localValue;
    /// Authoritative rating signal.
    private final ReadableDoubleSignal source;
    /// External listener notified on rating commits.
    private DoubleConsumer listener;
    /// Maximum star count (`>= 1`).
    private int maxRating = 5;
    /// Full- or half-star snapping precision.
    private RatingPrecision precision = RatingPrecision.FULL;
    /// Optional aggregate/average value rendered when {@code value == 0} (`NaN` when absent).
    private double placeholderValue = Double.NaN;
    /// Whether clicking the exact current value clears the rating back to `0`.
    private boolean clearable;
    /// Whether user interaction is disabled while keeping normal read-only contrast.
    private boolean readOnly;
    /// Optional trailing caption text (for example, `"4.5 (128)"`).
    private @Nullable String caption;
    /// Control size tier controlling star diameter.
    private ControlSize size = ControlSize.M;
    /// Active pointer hover preview rating, or {@code Double.NaN} when idle.
    private double hoverValue = Double.NaN;
    /// Whether a pointer drag scrub is currently active.
    private boolean dragging;

    /// Constructs a rating control backed by local or external state.
    private RatingWidget(@Nullable DoubleSignal localValue, ReadableDoubleSignal source, DoubleConsumer listener) {
        super(new Behavior(), new DefaultSkin());
        this.localValue = localValue;
        this.source = source;
        this.listener = Objects.requireNonNull(listener, "listener");
        focusable(true);
        style(s -> s.cursor(CursorShape.POINTER));
    }

    /// Creates an uncontrolled rating control initialized to {@code initial}.
    public static RatingWidget of(double initial) {
        var sig = Signal.ofDouble(Double.isFinite(initial) ? Math.max(0.0, initial) : 0.0);
        return new RatingWidget(sig, sig, _ -> {});
    }

    /// Creates a controlled rating control bound to {@code value}.
    public static RatingWidget controlled(ReadableDoubleSignal value, DoubleConsumer onChange) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(onChange, "onChange");
        return new RatingWidget(null, value, onChange);
    }

    /// Sets the number of stars (`>= 1`, default `5`).
    public RatingWidget maxRating(int stars) {
        checkMutation();
        if (stars < 1) throw new IllegalArgumentException("maxRating must be >= 1: " + stars);
        maxRating = stars;
        if (localValue != null && localValue.peek() > stars) localValue.set(stars);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets full-star or half-star precision.
    public RatingWidget precision(RatingPrecision value) {
        checkMutation();
        precision = Objects.requireNonNull(value, "value");
        if (localValue != null) localValue.set(clampSnap(localValue.peek()));
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets an optional aggregate placeholder rating (`Double.NaN` to clear).
    public RatingWidget placeholderValue(double value) {
        checkMutation();
        placeholderValue = Double.isFinite(value) ? Math.clamp(value, 0.0, maxRating) : Double.NaN;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables clearing back to `0` when clicking the currently committed value.
    public RatingWidget clearable(boolean value) {
        checkMutation();
        clearable = value;
        return this;
    }

    /// Switches read-only display mode (disables edits and focusability without disabled fading).
    public RatingWidget readOnly(boolean value) {
        checkMutation();
        readOnly = value;
        focusable(!value);
        style(s -> s.cursor(value ? CursorShape.DEFAULT : CursorShape.POINTER));
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets an optional trailing caption rendered beside the stars.
    public RatingWidget caption(@Nullable String text) {
        checkMutation();
        caption = text;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets the control density size tier.
    public RatingWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Replaces the change listener.
    public RatingWidget onChange(DoubleConsumer value) {
        checkMutation();
        listener = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Returns the committed rating value clamped to `[0, maxRating]`.
    public double value() {
        double raw = source.peek();
        return Double.isFinite(raw) ? Math.clamp(raw, 0.0, maxRating) : 0.0;
    }

    /// Returns the visual rating currently painted (hover preview, committed value, or placeholder).
    public double displayedValue() {
        if (Double.isFinite(hoverValue)) return hoverValue;
        double v = value();
        if (v > 0.0) return v;
        return Double.isFinite(placeholderValue) ? placeholderValue : 0.0;
    }

    /// Reports whether the painted stars currently reflect {@link #placeholderValue}.
    public boolean isShowingPlaceholder() {
        return !Double.isFinite(hoverValue) && value() == 0.0 && Double.isFinite(placeholderValue);
    }

    /// Returns whether a pointer hover preview is active.
    public boolean isHovering() {
        return Double.isFinite(hoverValue);
    }

    /// Returns the maximum star count.
    public int maxRating() {
        return maxRating;
    }

    /// Returns the active precision granularity.
    public RatingPrecision precision() {
        return precision;
    }

    /// Returns the configured placeholder value, or {@code Double.NaN} when absent.
    public double placeholderValue() {
        return placeholderValue;
    }

    /// Returns whether clicking the current value resets it to `0`.
    public boolean isClearable() {
        return clearable;
    }

    /// Returns whether this control is read-only.
    public boolean isReadOnly() {
        return readOnly;
    }

    /// Returns the optional trailing caption.
    public @Nullable String caption() {
        return caption;
    }

    /// Returns the configured control size tier.
    public ControlSize size() {
        return size;
    }

    /// Returns the logical star diameter in dp for the active size tier.
    public float starSize() {
        return switch (size) {
            case XS -> 12f;
            case S -> 16f;
            case M -> 20f;
            case L -> 26f;
            case XL -> 32f;
        };
    }

    /// Returns horizontal spacing between neighboring stars in dp.
    public float starGap() {
        return switch (size) {
            case XS -> 2f;
            case S -> 3f;
            case M -> 4f;
            case L -> 6f;
            case XL -> 8f;
        };
    }

    /// Updates the committed rating clamped and snapped to {@link #precision}.
    public void setValue(double candidate) {
        double next = clampSnap(candidate);
        if (localValue != null) localValue.set(next);
        listener.accept(next);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Steps the current rating by {@code steps * precision.step()}.
    private void stepBy(int steps) {
        if (readOnly || isEffectivelyDisabled()) return;
        setValue(value() + steps * precision.step());
    }

    /// Clamps and snaps {@code raw} to `[0, maxRating]` at {@link #precision}.
    private double clampSnap(double raw) {
        if (!Double.isFinite(raw)) return 0.0;
        double clamped = Math.clamp(raw, 0.0, maxRating);
        double s = precision.step();
        return Math.clamp(Math.round(clamped / s) * s, 0.0, maxRating);
    }

    /// Maps a local horizontal coordinate inside {@code box} to a snapped star rating honoring RTL.
    private double ratingAt(float localX, float boxWidth) {
        float star = starSize();
        float gap = starGap();
        float pitch = star + gap;
        float starsSpan = maxRating * star + Math.max(0, maxRating - 1) * gap;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float startX = rtl ? Math.max(0f, boxWidth - starsSpan) : 0f;
        float offset = rtl ? (startX + starsSpan - localX) : (localX - startX);
        if (offset <= 0f) return precision.step();
        if (offset >= starsSpan) return maxRating;
        int index = Math.min(maxRating - 1, Math.max(0, (int) (offset / pitch)));
        float inStar = offset - index * pitch;
        if (precision == RatingPrecision.HALF && inStar <= star * 0.5f) {
            return index + 0.5;
        }
        return index + 1.0;
    }

    /// Shared star-row painting helper reusable by Material 3 and Fluent 2 rating skins.
    public static void paintStars(RatingWidget c, Canvas canvas, Rect box,
                                  Color filledColor, Color placeholderColor, Color emptyOutline,
                                  Color captionColor, @Nullable Color focusRingColor) {
        if (box.isEmpty()) return;
        float star = c.starSize();
        float gap = c.starGap();
        float pitch = star + gap;
        int count = c.maxRating();
        float starsSpan = count * star + Math.max(0, count - 1) * gap;
        boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float startX = rtl ? box.maxX() - starsSpan : box.x();
        float sy = box.centerY() - star * 0.5f;
        double shown = c.displayedValue();
        boolean placeholder = c.isShowingPlaceholder();
        Color activeFill = placeholder ? placeholderColor : filledColor;
        var starPath = VectorIcons.path(StandardIcon.STAR);
        float scale = star / 16f;

        for (int i = 0; i < count; i++) {
            float sx = rtl ? startX + (count - 1 - i) * pitch : startX + i * pitch;
            double fillFraction = Math.clamp(shown - i, 0.0, 1.0);
            var mat = new Affine(scale, 0f, sx, 0f, scale, sy);
            // Draw empty star outline.
            canvas.withTransform(mat, g -> g.strokePath(starPath,
                    Stroke.width(1.25f / scale).capRound().joinRound(), Brush.solid(emptyOutline)));
            if (fillFraction >= 0.999) {
                canvas.withTransform(mat, g -> g.fillPath(starPath, FillRule.NON_ZERO, Brush.solid(activeFill)));
            } else if (fillFraction > 0.01) {
                float clipW = (float) (star * fillFraction);
                float clipX = rtl ? sx + (star - clipW) : sx;
                canvas.withClip(new Rect(clipX, sy, clipW, star), clipped ->
                        clipped.withTransform(mat, g -> g.fillPath(starPath, FillRule.NON_ZERO, Brush.solid(activeFill))));
            }
        }

        if (c.caption() != null && !c.caption().isEmpty()) {
            var theme = Theme.from(c.environment());
            var shaped = c.shapeControlText(c.caption(), theme.metrics().fontSm(), 400f, 1.2f, 0f);
            if (shaped != null) {
                float tx = rtl ? startX - 8f - shaped.extent().width() : startX + starsSpan + 8f;
                canvas.drawGlyphRuns(shaped.glyphRuns(), tx,
                        box.centerY() - shaped.extent().height() * 0.5f, Brush.solid(captionColor));
            }
        }

        if (focusRingColor != null && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
            canvas.strokeRoundedRect(RoundedRect.of(box.inset(0.5f, 0.5f), CornerRadii.all(4f)),
                    2f, Brush.solid(focusRingColor));
        }
    }

    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> source.get());
    }

    @Override
    public boolean supportsEditMode(@Nullable PartId part) {
        return part == null && !readOnly && !isEffectivelyDisabled();
    }

    @Override
    public EditModeTrigger editModeTrigger(@Nullable PartId part) {
        return EditModeTrigger.ROTARY_ONLY;
    }

    @Override
    public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        stepBy(delta);
        return true;
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.SLIDER;
    }

    @Override
    public @Nullable String semanticName() {
        @Nullable String explicit = super.semanticName();
        return explicit != null ? explicit : "Rating";
    }

    @Override
    public Double semanticValueMin() {
        return 0.0;
    }

    @Override
    public Double semanticValueMax() {
        return (double) maxRating;
    }

    @Override
    public Double semanticValueNow() {
        return value();
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Pointer hover/click/scrub, RTL-aware arrow keys, Home/End, Space/Enter clear, and slider semantic actions.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<RatingWidget> {
        @Override
        public void pointer(RatingWidget c, RoutedEventContext<PointerEvent> cx) {
            if (c.readOnly || c.isEffectivelyDisabled()) return;
            var e = cx.event();
            @Nullable var geom = c.layoutGeometry();
            float localX = geom == null ? e.x() : e.x() - geom.logicalBounds().x();
            float boxW = geom == null ? c.maxRating * (c.starSize() + c.starGap()) : geom.logicalBounds().width();
            switch (e.action()) {
                case ENTER, MOVE -> {
                    double candidate = c.ratingAt(localX, boxW);
                    if (c.dragging) {
                        if (candidate != c.value()) c.setValue(candidate);
                    }
                    if (Double.compare(c.hoverValue, candidate) != 0) {
                        c.hoverValue = candidate;
                        c.markDirty(DirtyDomain.PAINT);
                    }
                }
                case LEAVE -> {
                    if (!c.dragging && Double.isFinite(c.hoverValue)) {
                        c.hoverValue = Double.NaN;
                        c.markDirty(DirtyDomain.PAINT);
                    }
                }
                case DOWN -> {
                    if (e.button() <= 1) {
                        c.focusManager().requestFocus(new FocusTarget(c), FocusOrigin.POINTER);
                        c.dragging = true;
                        double candidate = c.ratingAt(localX, boxW);
                        c.hoverValue = candidate;
                        c.markDirty(DirtyDomain.PAINT);
                        cx.preventDefault();
                    }
                }
                case UP -> {
                    if (c.dragging && e.button() <= 1) {
                        c.dragging = false;
                        double candidate = c.ratingAt(localX, boxW);
                        double next = (c.clearable && Double.compare(candidate, c.value()) == 0) ? 0.0 : candidate;
                        c.hoverValue = Double.NaN;
                        c.setValue(next);
                        cx.preventDefault();
                    }
                }
                case CANCEL -> {
                    c.dragging = false;
                    c.hoverValue = Double.NaN;
                    c.markDirty(DirtyDomain.PAINT);
                }
                default -> {}
            }
        }

        @Override
        public void key(RatingWidget c, RoutedEventContext<KeyEvent> cx) {
            if (c.readOnly || c.isEffectivelyDisabled()) return;
            var e = cx.event();
            if (e.action() != KeyAction.DOWN && e.action() != KeyAction.REPEAT) return;
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            switch (e.physicalKey()) {
                case RIGHT -> { c.stepBy(rtl ? -1 : 1); cx.preventDefault(); }
                case LEFT -> { c.stepBy(rtl ? 1 : -1); cx.preventDefault(); }
                case UP -> { c.stepBy(1); cx.preventDefault(); }
                case DOWN -> { c.stepBy(-1); cx.preventDefault(); }
                case HOME -> { c.setValue(0.0); cx.preventDefault(); }
                case END -> { c.setValue(c.maxRating); cx.preventDefault(); }
                case SPACE, ENTER -> {
                    if (c.clearable && c.value() > 0.0) {
                        c.setValue(0.0);
                        cx.preventDefault();
                    }
                }
                default -> {}
            }
        }

        @Override
        public boolean perform(RatingWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (c.readOnly || c.isEffectivelyDisabled()) return false;
            return switch (action) {
                case INCREMENT -> { c.stepBy(1); yield true; }
                case DECREMENT -> { c.stepBy(-1); yield true; }
                case SET_VALUE -> {
                    if (value instanceof Number n) {
                        c.setValue(n.doubleValue());
                        yield true;
                    }
                    yield false;
                }
                default -> false;
            };
        }
    }

    /// Default / Spectrum 2 star rating skin.
    @NotNullByDefault
    private static final class DefaultSkin implements ControlSkin<RatingWidget> {
        @Override
        public LayoutMetrics measure(RatingWidget c, LayoutContext cx, BoxConstraints limits) {
            float star = c.starSize();
            float gap = c.starGap();
            float w = c.maxRating * star + Math.max(0, c.maxRating - 1) * gap;
            if (c.caption != null && !c.caption.isEmpty()) {
                var theme = Theme.from(c.environment());
                var shaped = c.shapeControlText(c.caption, theme.metrics().fontSm(), 400f, 1.2f, 0f);
                w += 8f + (shaped == null ? c.caption.length() * 6.5f : shaped.extent().width());
            }
            var size = limits.constrain(new Size(w, Math.max(star + 4f, 24f)));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(RatingWidget c, Canvas canvas, Rect box, float scale) {
            var p = Theme.from(c.environment()).palette();
            boolean disabled = c.isEffectivelyDisabled();
            Color fill = disabled ? p.textDisabled() : p.notice();
            Color placeholder = disabled ? p.textDisabled() : p.textSecondary();
            Color outline = disabled ? p.borderSubtle() : p.borderStrong();
            paintStars(c, canvas, box, fill, placeholder, outline,
                    disabled ? p.textDisabled() : p.textSecondary(), p.focusRing());
        }
    }
}
