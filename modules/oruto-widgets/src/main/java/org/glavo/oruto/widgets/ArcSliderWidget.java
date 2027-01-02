package org.glavo.oruto.widgets;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.DoubleSignal;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.input.ClickSequenceTracker;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive polar arc slider and compact rotary knob control with circular/vertical-linear drag,
/// gap wrap-jump protection, symmetric centered origin, annular hollow-center passthrough,
/// optional composed {@link ScaleWidget}, and direct hardware rotary integration.
@NotNullByDefault
public final class ArcSliderWidget extends ThemedControl<ArcSliderWidget> implements FocusEditable {
    /// Default circular start angle in degrees (7:30 clock position).
    public static final float DEFAULT_START_DEGREES = 135f;
    /// Default circular sweep angle in degrees (270-degree clockwise gauge).
    public static final float DEFAULT_SWEEP_DEGREES = 270f;
    /// Vertical drag distance in logical dp corresponding to a full {@code 0..1} sweep.
    private static final float VERTICAL_DRAG_SPAN = 150f;
    /// Zero-hit mask assigned to ring-mode roots so only the annular {@link #TRACK} subpart accepts clicks.
    private static final HitShape EMPTY_HIT_SHAPE = HitShape.circle(-1_000_000f, -1_000_000f, 0f);
    /// Default value formatter trimming trailing decimal zeros.
    private static final DoubleFunction<String> DEFAULT_FORMATTER = v ->
            BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();

    /// Track supports BACKGROUND and BORDER_COLOR styling.
    public static final PartId TRACK = PartId.of("Track");
    /// Indicator supports BACKGROUND styling.
    public static final PartId INDICATOR = PartId.of("Indicator");
    /// Thumb supports BACKGROUND, BORDER_COLOR, and FOREGROUND styling.
    public static final PartId THUMB = PartId.of("Thumb");
    /// ValueLabel supports FOREGROUND styling.
    public static final PartId VALUE_LABEL = PartId.of("ValueLabel");

    /// Shared immutable default keybinding table honoring clockwise rotary dial semantics.
    public static final InputMap<ArcSliderWidget> DEFAULT_INPUT_MAP = buildDefaultInputMap();

    /// Keeps grab/grabbing cursor feedback when applications supply local styles.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB)
            .pseudo(PseudoState.PRESSED, p -> p.cursor(CursorShape.GRABBING)).build();

    /// Builds default keyboard bindings for {@link ArcSliderWidget}.
    private static InputMap<ArcSliderWidget> buildDefaultInputMap() {
        var mod = ModifierSpec.NONE.withShift(ModifierMatch.ANY);
        var b = InputMap.<ArcSliderWidget>builder();
        for (var action : new KeyAction[]{KeyAction.DOWN, KeyAction.REPEAT}) {
            b.bind(KeyPattern.of(PhysicalKey.HOME, action, mod), c -> c.update(c.min));
            b.bind(KeyPattern.of(PhysicalKey.END, action, mod), c -> c.update(c.max));
            b.bind(KeyPattern.of(PhysicalKey.PAGE_UP, action, mod), c -> c.move(10));
            b.bind(KeyPattern.of(PhysicalKey.PAGE_DOWN, action, mod), c -> c.move(-10));
            b.bind(KeyPattern.of(PhysicalKey.UP, action, mod), c -> c.move(1));
            b.bind(KeyPattern.of(PhysicalKey.RIGHT, action, mod), c -> c.move(1));
            b.bind(KeyPattern.of(PhysicalKey.DOWN, action, mod), c -> c.move(-1));
            b.bind(KeyPattern.of(PhysicalKey.LEFT, action, mod), c -> c.move(-1));
        }
        return b.build();
    }

    /// Inclusive lower bound.
    private final double min;
    /// Inclusive upper bound.
    private final double max;
    /// Whether this instance renders as a compact rotary knob dial rather than a hollow ring slider.
    private final boolean knob;
    /// Authoritative reactive value source.
    private final ReadableDoubleSignal source;
    /// Locally owned writable value signal when uncontrolled.
    private final @Nullable DoubleSignal local;
    /// Value change listener.
    private DoubleConsumer change;
    /// Pointer drag behavior.
    private ArcDragMode dragMode;
    /// Arc start angle in degrees.
    private float startDegrees = DEFAULT_START_DEGREES;
    /// Arc sweep angle in degrees (negative sweeps counter-clockwise).
    private float sweepDegrees = DEFAULT_SWEEP_DEGREES;
    /// Snap interval, or {@code 0} for continuous motion.
    private double step;
    /// Optional explicit fill origin clamped to {@code [min, max]}.
    private @Nullable Double originOverride;
    /// Whether a centered value label is painted when no {@link #centerChild} is present.
    private boolean showValueLabel;
    /// Value readout formatter.
    private DoubleFunction<String> formatter = DEFAULT_FORMATTER;
    /// Optional widget mounted centered inside the hollow arc interior.
    private @Nullable Widget centerChild;
    /// Optional composed rim scale widget mounted behind the arc.
    private @Nullable ScaleWidget scaleChild;
    /// Immutable list of colored/toned range sections.
    private @Unmodifiable List<ScaleSection> sections = List.of();
    /// Preferred control size tier.
    private ControlSize size = ControlSize.M;
    /// Explicit track stroke width override in logical dp, or {@code Float.NaN} for skin default.
    private float trackWidth = Float.NaN;
    /// Optional value restored on double-click.
    private @Nullable Double doubleClickReset;
    /// Whether mouse-wheel events adjust this control.
    private boolean wheelEnabled = true;
    /// Focus guard applied to mouse-wheel events.
    private WheelFocusPolicy wheelFocusPolicy = WheelFocusPolicy.STRONG_FOCUS;
    /// Active drag pointer ID, or {@code -1} when idle.
    private int pointer = -1;
    /// Active drag mode resolved on pointer DOWN for the current gesture.
    private ArcDragMode activeDragMode = ArcDragMode.CIRCULAR;
    /// Last pointer Y coordinate observed during a {@link ArcDragMode#VERTICAL_LINEAR} drag.
    private float lastDragY;
    /// Incremental normalized value fraction tracked during a {@link ArcDragMode#VERTICAL_LINEAR} drag.
    private double dragCurrentFraction;
    /// Last monotonic normalized fraction tracked during a {@link ArcDragMode#CIRCULAR} drag for wrap-jump clamping.
    private double lastCircularFraction;
    /// Double-click detector for optional reset.
    private final ClickSequenceTracker clicks = new ClickSequenceTracker(Duration.ofMillis(450), 6f, 16f);
    /// Cached formatted value text for zero-churn label rendering.
    private @Nullable String cachedLabelText;
    /// Cached font size associated with {@link #cachedLabelText}.
    private float cachedLabelFontSize = Float.NaN;
    /// Cached shaped value label layout.
    private @Nullable TextLayoutResult cachedLabelLayout;

    /// Creates an arc slider or rotary knob with fixed ownership semantics.
    private ArcSliderWidget(double min, double max, double initial, boolean knob,
                            @Nullable ReadableDoubleSignal external, DoubleConsumer listener) {
        super(new Behavior(), new Skin());
        if (!(max > min) || !Double.isFinite(max - min) || !Double.isFinite(initial)) {
            throw new IllegalArgumentException("Invalid arc slider range");
        }
        this.min = min;
        this.max = max;
        this.knob = knob;
        this.dragMode = knob ? ArcDragMode.VERTICAL_LINEAR : ArcDragMode.CIRCULAR;
        this.local = external == null ? Signal.ofDouble(Math.clamp(initial, min, max)) : null;
        this.source = external == null ? Objects.requireNonNull(local) : external;
        this.change = Objects.requireNonNull(listener, "listener");
        if (knob) {
            hitShape(HitShape.inscribedCircle());
            hitInsets(Insets.all(4f));
        } else {
            // Ring mode delegates hit testing solely to the annular TRACK subpart so the hollow center passes through.
            hitShape(EMPTY_HIT_SHAPE);
        }
        focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Adjust"),
                GamepadHint.of(UINavigationAction.LEFT, "Decrease"),
                GamepadHint.of(UINavigationAction.RIGHT, "Increase")));
    }

    /// Creates an uncontrolled polar arc slider.
    public static ArcSliderWidget of(double min, double max, double initial) {
        return new ArcSliderWidget(min, max, initial, false, null, _ -> {});
    }

    /// Creates a controlled polar arc slider bound directly to an unboxed {@link ReadableDoubleSignal}.
    public static ArcSliderWidget controlled(double min, double max,
                                             ReadableDoubleSignal source, DoubleConsumer listener) {
        Objects.requireNonNull(source, "source");
        return new ArcSliderWidget(min, max, source.peek(), false, source, listener);
    }

    /// Creates a controlled polar arc slider bound to a boxed {@link ReadableSignal}.
    public static ArcSliderWidget controlled(double min, double max,
                                             ReadableSignal<Double> source, Consumer<Double> listener) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(listener, "listener");
        return new ArcSliderWidget(min, max, source.peek(), false, new ReadableDoubleSignal() {
            @Override public double get() { return source.get(); }
            @Override public double peek() { return source.peek(); }
        }, listener::accept);
    }

    /// Creates an uncontrolled rotary knob dial preset.
    public static ArcSliderWidget knob(double min, double max, double initial) {
        return new ArcSliderWidget(min, max, initial, true, null, _ -> {});
    }

    /// Creates a controlled rotary knob preset backed by an unboxed {@link ReadableDoubleSignal}.
    public static ArcSliderWidget controlledKnob(double min, double max,
                                                 ReadableDoubleSignal source, DoubleConsumer listener) {
        Objects.requireNonNull(source, "source");
        return new ArcSliderWidget(min, max, source.peek(), true, source, listener);
    }

    /// Creates a controlled rotary knob preset backed by a boxed {@link ReadableSignal}.
    public static ArcSliderWidget controlledKnob(double min, double max,
                                                 ReadableSignal<Double> source, Consumer<Double> listener) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(listener, "listener");
        return new ArcSliderWidget(min, max, source.peek(), true, new ReadableDoubleSignal() {
            @Override public double get() { return source.get(); }
            @Override public double peek() { return source.peek(); }
        }, listener::accept);
    }

    @Override
    protected StyleSheet defaultStyle() {
        return DEFAULT_STYLE;
    }

    @Override
    public boolean supportsEditMode(@Nullable PartId part) {
        return part == null && !isEffectivelyDisabled();
    }

    @Override
    public EditModeTrigger editModeTrigger(@Nullable PartId part) {
        return EditModeTrigger.ALL_NON_POINTER;
    }

    @Override
    public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        move(delta);
        return true;
    }

    @Override
    public boolean handleRotaryDelta(@Nullable PartId part, float deltaDetents) {
        if (!supportsEditMode(part)) return false;
        double inc = step == 0.0 ? (max - min) / 100.0 : step;
        update(value() + deltaDetents * inc);
        return true;
    }

    /// Replaces the primitive value change listener.
    public ArcSliderWidget onChange(DoubleConsumer listener) {
        checkMutation();
        change = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Configures pointer dragging ergonomics (`CIRCULAR`, `VERTICAL_LINEAR`, or `AUTO`).
    public ArcSliderWidget dragMode(ArcDragMode mode) {
        checkMutation();
        dragMode = Objects.requireNonNull(mode, "mode");
        return this;
    }

    /// Configures the circular arc start and sweep angles in degrees.
    public ArcSliderWidget angleRange(float startDeg, float sweepDeg) {
        checkMutation();
        if (!Float.isFinite(startDeg) || !Float.isFinite(sweepDeg)
                || sweepDeg == 0f || Math.abs(sweepDeg) > 360f) {
            throw new IllegalArgumentException("Invalid angle range: start=" + startDeg + ", sweep=" + sweepDeg);
        }
        startDegrees = startDeg;
        sweepDegrees = sweepDeg;
        markHitGeometryDirty();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the value snap interval ({@code 0} enables continuous motion).
    public ArcSliderWidget step(double value) {
        checkMutation();
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException("step must be finite and >= 0: " + value);
        }
        step = value;
        return this;
    }

    /// Toggles bidirectional symmetric fill from {@code (min + max) / 2}.
    public ArcSliderWidget centered(boolean enabled) {
        checkMutation();
        originOverride = enabled ? min + (max - min) * 0.5 : null;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an explicit fill origin clamped to {@code [min, max]}.
    public ArcSliderWidget origin(double value) {
        checkMutation();
        if (!Double.isFinite(value)) throw new IllegalArgumentException("origin must be finite");
        originOverride = Math.clamp(value, min, max);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Toggles centered value label rendering when no {@link #centerContent(WidgetSpec)} is mounted.
    public ArcSliderWidget showValueLabel(boolean enabled) {
        checkMutation();
        showValueLabel = enabled;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the formatter used for display readouts and accessibility value text.
    public ArcSliderWidget formatter(DoubleFunction<String> value) {
        checkMutation();
        formatter = Objects.requireNonNull(value, "value");
        cachedLabelText = null;
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Mounts or clears optional content centered inside the hollow arc interior. Must be set before mounting.
    public ArcSliderWidget centerContent(@Nullable WidgetSpec content) {
        checkBeforeMount();
        centerChild = content == null ? null : content.materialize();
        rebuildChildList();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Composes or clears a circular {@link Scale} rim around this control. Must be set before mounting.
    public ArcSliderWidget scale(@Nullable Scale spec) {
        checkBeforeMount();
        scaleChild = spec == null ? null : spec.createScaleWidget();
        rebuildChildList();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Replaces colored/toned alert sections drawn along the arc track.
    public ArcSliderWidget sections(List<ScaleSection> value) {
        checkMutation();
        sections = List.copyOf(Objects.requireNonNull(value, "value"));
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the preferred control size tier.
    public ArcSliderWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        markHitGeometryDirty();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets an explicit track stroke width in logical dp, or {@code Float.NaN} for skin defaults.
    public ArcSliderWidget trackWidth(float width) {
        checkMutation();
        if (!Float.isNaN(width) && (!Float.isFinite(width) || width <= 0f)) {
            throw new IllegalArgumentException("trackWidth must be finite and > 0 (or NaN): " + width);
        }
        trackWidth = width;
        markHitGeometryDirty();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the default value restored when double-clicking the control.
    public ArcSliderWidget doubleClickReset(double defaultValue) {
        checkMutation();
        if (!Double.isFinite(defaultValue)) throw new IllegalArgumentException("defaultValue must be finite");
        doubleClickReset = Math.clamp(defaultValue, min, max);
        return this;
    }

    /// Toggles mouse-wheel adjustments.
    public ArcSliderWidget wheelEnabled(boolean enabled) {
        checkMutation();
        wheelEnabled = enabled;
        return this;
    }

    /// Sets the mouse-wheel focus policy (default {@link WheelFocusPolicy#STRONG_FOCUS}).
    public ArcSliderWidget wheelFocusPolicy(WheelFocusPolicy policy) {
        checkMutation();
        wheelFocusPolicy = Objects.requireNonNull(policy, "policy");
        return this;
    }

    /// Sets the accessible label.
    public ArcSliderWidget label(String text) {
        checkMutation();
        semanticName(Objects.requireNonNull(text, "text"));
        return this;
    }

    /// Synchronizes child list ordering so the scale sits behind center content.
    private void rebuildChildList() {
        var list = new ArrayList<Widget>(2);
        if (scaleChild != null) list.add(scaleChild);
        if (centerChild != null) list.add(centerChild);
        replaceChildren(list);
    }

    /// Returns the inclusive lower bound.
    public double min() { return min; }

    /// Returns the inclusive upper bound.
    public double max() { return max; }

    /// Returns the snap increment, or {@code 0} for continuous values.
    public double step() { return step; }

    /// Returns the current clamped value.
    public double value() { return Math.clamp(source.peek(), min, max); }

    /// Returns the active fill origin clamped to {@code [min, max]}.
    public double origin() { return originOverride == null ? min : Math.clamp(originOverride, min, max); }

    /// Reports whether symmetric/origin-based bidirectional fill is active.
    public boolean isCentered() { return origin() > min; }

    /// Reports whether this control uses the compact rotary knob preset.
    public boolean isKnob() { return knob; }

    /// Returns the configured pointer drag mode.
    public ArcDragMode dragMode() { return dragMode; }

    /// Returns the circular start angle in degrees.
    public float startDegrees() { return startDegrees; }

    /// Returns the circular sweep angle in degrees.
    public float sweepDegrees() { return sweepDegrees; }

    /// Returns the preferred size tier.
    public ControlSize size() { return size; }

    /// Returns the explicit track stroke width override, or {@code Float.NaN} if defaulted.
    public float explicitTrackWidth() { return trackWidth; }

    /// Returns the configured alert sections.
    public @Unmodifiable List<ScaleSection> sections() { return sections; }

    /// Reports whether the centered value readout is enabled.
    public boolean showsValueLabel() { return showValueLabel; }

    /// Reports whether optional center content is attached.
    public boolean hasCenterContent() { return centerChild != null; }

    /// Reports whether a pointer drag is currently active.
    public boolean isDragging() { return pointer >= 0; }

    /// Returns the normalized value fraction in {@code [0, 1]}.
    public double fraction() {
        return Math.clamp((value() - min) / (max - min), 0.0, 1.0);
    }

    /// Returns the normalized origin fraction in {@code [0, 1]}.
    public double originFraction() {
        return Math.clamp((origin() - min) / (max - min), 0.0, 1.0);
    }

    /// Returns the formatted display string for the current value.
    public String formattedValue() {
        return formatter.apply(value());
    }

    /// Resolves the effective outer diameter given a skin's medium-size default.
    public float resolvedDiameter(float mediumDefault) {
        return switch (size) {
            case XS -> Math.max(36f, mediumDefault * 0.5f);
            case S -> Math.max(48f, mediumDefault * 0.72f);
            case M -> mediumDefault;
            case L -> mediumDefault * 1.32f;
            case XL -> mediumDefault * 1.68f;
        };
    }

    /// Resolves the effective track width given a skin's default.
    public float resolvedTrackWidth(float defaultWidth) {
        return Float.isNaN(trackWidth) ? defaultWidth : trackWidth;
    }

    /// Resolves the arc centerline radius inside {@code bounds}, accounting for track width and optional rim scale.
    public float resolvedRadius(Rect bounds, float defaultTrackWidth) {
        float w = resolvedTrackWidth(defaultTrackWidth);
        float halfMin = Math.min(bounds.width(), bounds.height()) * 0.5f;
        float scaleInset = scaleChild != null ? 18f : 0f;
        float thumbPad = knob ? 4f : Math.max(6f, w * 0.75f);
        return Math.max(8f, halfMin - Math.max(thumbPad, w * 0.5f + 2f) - scaleInset);
    }

    /// Builds the annular {@link HitShape} for ring sliders matching the painted track and touch density.
    public HitShape ringHitShape(Rect bounds, float defaultTrackWidth) {
        float r = resolvedRadius(bounds, defaultTrackWidth);
        float w = resolvedTrackWidth(defaultTrackWidth);
        boolean touch = theme().density() == Density.TOUCH;
        float halfBand = touch ? Math.max(w * 0.5f + 10f, 16f) : Math.max(w * 0.5f + 6f, 10f);
        float innerR = Math.max(0f, r - halfBand);
        float outerR = r + halfBand;
        float cx = bounds.width() * 0.5f;
        float cy = bounds.height() * 0.5f;
        if (Math.abs(sweepDegrees) >= 359f) {
            return HitShape.annulus(cx, cy, innerR, outerR);
        }
        float padDeg = 10f;
        float sign = Math.signum(sweepDegrees);
        float startRad = (float) Math.toRadians(startDegrees - sign * padDeg);
        float paddedSweep = Math.min(360f, Math.abs(sweepDegrees) + 2f * padDeg) * sign;
        return HitShape.annulus(cx, cy, innerR, outerR, startRad, (float) Math.toRadians(paddedSweep));
    }

    /// Returns the annular {@link #TRACK} subpart for ring sliders (empty in knob mode).
    public @Unmodifiable List<SubPart> ringSubParts(Rect bounds, float defaultTrackWidth) {
        if (knob || bounds.isEmpty()) return List.of();
        return List.of(new SubPart(
                TRACK,
                new Rect(0f, 0f, bounds.width(), bounds.height()),
                false,
                false,
                SemanticRole.GROUP,
                "",
                null,
                null,
                null,
                ringHitShape(bounds, defaultTrackWidth),
                null));
    }

    /// Shared single-pass layout helper placing optional rim {@link ScaleWidget} and centered {@link #centerChild}.
    public LayoutMetrics measureWithContent(LayoutContext cx, BoxConstraints limits,
                                            float defaultDiameter, float defaultTrackWidth) {
        float d = resolvedDiameter(defaultDiameter);
        Size resolved = limits.constrain(new Size(d, d));
        if (scaleChild != null) {
            cx.layout(scaleChild, BoxConstraints.tight(resolved), false);
            cx.place(scaleChild, 0f, 0f);
        }
        if (centerChild != null) {
            float r = resolvedRadius(new Rect(0f, 0f, resolved.width(), resolved.height()), defaultTrackWidth);
            float w = resolvedTrackWidth(defaultTrackWidth);
            float inner = Math.max(0f, 2f * (r - w * 0.5f - 6f));
            var cm = cx.layout(centerChild, BoxConstraints.loose(new Size(inner, inner)), false);
            cx.place(centerChild, (resolved.width() - cm.width()) * 0.5f, (resolved.height() - cm.height()) * 0.5f);
        }
        return LayoutMetrics.of(resolved.width(), resolved.height());
    }

    /// Returns a cached shaped layout for the centered formatted value label.
    public @Nullable TextLayoutResult valueLabelLayout(float fontSize) {
        String text = formattedValue();
        if (text.equals(cachedLabelText) && Float.compare(fontSize, cachedLabelFontSize) == 0) {
            return cachedLabelLayout;
        }
        @Nullable TextLayoutResult shaped = shapeText(text, fontSize);
        cachedLabelText = text;
        cachedLabelFontSize = fontSize;
        cachedLabelLayout = shaped;
        return shaped;
    }

    /// Paints colored/toned {@link ScaleSection} arcs along the centerline radius.
    public void paintSections(Canvas canvas, float cx, float cy, float radius, float baseTrackWidth) {
        if (sections.isEmpty()) return;
        var p = theme().palette();
        boolean disabled = isEffectivelyDisabled();
        double startRad = Math.toRadians(startDegrees);
        double sweepRad = Math.toRadians(sweepDegrees);
        for (var s : sections) {
            double t0 = Math.clamp((s.start() - min) / (max - min), 0.0, 1.0);
            double t1 = Math.clamp((s.end() - min) / (max - min), 0.0, 1.0);
            if (t1 <= t0) continue;
            Color color = disabled ? p.textDisabled()
                    : s.color() != null ? s.color()
                    : s.tone() != null ? SkinDrawing.tone(s.tone(), p)
                    : p.accent();
            Path arc = ScaleWidget.buildArcPath(cx, cy, radius, startRad + sweepRad * t0, sweepRad * (t1 - t0));
            canvas.strokePath(arc, Stroke.width(baseTrackWidth * s.trackWidthScale()).capButt(), Brush.solid(color));
        }
    }

    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(source::get);
    }

    @Override
    protected void onUnmount() {
        pointer = -1;
        clicks.reset();
        super.onUnmount();
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return !knob;
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.SLIDER;
    }

    @Override
    public Double semanticValueMin() {
        return min;
    }

    @Override
    public Double semanticValueMax() {
        return max;
    }

    @Override
    public Double semanticValueNow() {
        return value();
    }

    /// Returns the formatted value text exposed for display and semantics.
    public @Nullable String semanticValueText() {
        return formattedValue();
    }

    /// Snaps {@code raw} to {@link #step} within {@code [min, max]}.
    private double snap(double raw) {
        if (raw <= min || raw >= max || step == 0.0) return Math.clamp(raw, min, max);
        var start = BigDecimal.valueOf(min);
        var increment = BigDecimal.valueOf(step);
        var count = BigDecimal.valueOf(raw).subtract(start).divide(increment, 0, RoundingMode.HALF_UP);
        return Math.min(max, start.add(increment.multiply(count)).doubleValue());
    }

    /// Applies a new candidate value if snapping produces a change.
    private void update(double raw) {
        double next = snap(raw);
        if (Double.compare(next, value()) == 0) return;
        if (local != null) local.set(next);
        change.accept(next);
    }

    /// Moves the value by {@code count} discrete steps (or {@code 1%} of range when continuous).
    private void move(int count) {
        update(value() + count * (step == 0.0 ? (max - min) / 100.0 : step));
    }

    /// Resolves {@link ArcDragMode#AUTO} using the initiating pointer kind.
    private ArcDragMode resolveDragMode(PointerKind kind) {
        if (dragMode == ArcDragMode.AUTO) {
            return kind == PointerKind.TOUCH ? ArcDragMode.CIRCULAR : ArcDragMode.VERTICAL_LINEAR;
        }
        return dragMode;
    }

    /// Maps a pointer coordinate onto {@code [0, 1]} with strict wrap-jump clamping across the dead gap.
    private void applyCircularDrag(float localX, float localY, boolean initialDown) {
        var b = hitEntry().worldBounds();
        float cx = b.width() * 0.5f;
        float cy = b.height() * 0.5f;
        double theta = Math.atan2(localY - cy, localX - cx);
        double startRad = Math.toRadians(startDegrees);
        double absSweep = Math.toRadians(Math.abs(sweepDegrees));
        boolean cw = sweepDegrees >= 0f;
        double rel = cw ? theta - startRad : startRad - theta;
        double norm = ((rel % Math.TAU) + Math.TAU) % Math.TAU;
        double gap = Math.max(0.0, Math.TAU - absSweep);

        double nextFrac;
        if (norm <= absSweep) {
            double arcFrac = norm / absSweep;
            if (!initialDown) {
                // Prevent crossing from 99% to 1% (or vice versa) directly through the dead gap or seam.
                if (lastCircularFraction > 0.75 && arcFrac < 0.25) {
                    nextFrac = 1.0;
                } else if (lastCircularFraction < 0.25 && arcFrac > 0.75) {
                    nextFrac = 0.0;
                } else {
                    nextFrac = arcFrac;
                }
            } else {
                nextFrac = arcFrac;
            }
        } else {
            if (initialDown) {
                double distToEnd = norm - absSweep;
                double distToStart = gap - distToEnd;
                nextFrac = distToEnd <= distToStart ? 1.0 : 0.0;
            } else {
                // Inside the dead gap, remain strictly clamped to whichever endpoint we approached from.
                nextFrac = lastCircularFraction >= 0.5 ? 1.0 : 0.0;
            }
        }
        lastCircularFraction = nextFrac;
        update(min + nextFrac * (max - min));
    }

    /// Accumulates incremental vertical drag delta with {@code 0.1x} Shift fine-tuning and no mid-drag jump.
    private void applyVerticalLinearDrag(float localY, int modifiersMask) {
        double sensitivity = (modifiersMask & KeyEvent.SHIFT) != 0 ? 0.1 : 1.0;
        double deltaFrac = ((lastDragY - localY) / VERTICAL_DRAG_SPAN) * sensitivity;
        lastDragY = localY;
        dragCurrentFraction = Math.clamp(dragCurrentFraction + deltaFrac, 0.0, 1.0);
        update(min + dragCurrentFraction * (max - min));
    }

    /// Shared stateless interaction behavior for {@link ArcSliderWidget}.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<ArcSliderWidget> {
        @Override
        public void pointer(ArcSliderWidget c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            var dispatcher = c.runtime().inputDispatcher();
            if (e.action() == PointerAction.SCROLL && c.wheelEnabled && e.scrollDeltaY() != 0f) {
                if (c.isEffectivelyDisabled()) return;
                if (c.wheelFocusPolicy == WheelFocusPolicy.STRONG_FOCUS
                        && (c.pseudoStateMask() & PseudoState.FOCUS_WITHIN.mask()) == 0) {
                    return;
                }
                c.move(e.scrollDeltaY() < 0f ? 1 : -1);
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.pointer < 0) {
                if (c.isEffectivelyDisabled()) return;
                c.runtime().focusManager().requestFocus(new FocusTarget(c), false);
                if (c.doubleClickReset != null && c.clicks.record(c.mountId(), e) >= 2) {
                    c.update(c.doubleClickReset);
                    c.clicks.reset();
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                c.pointer = e.pointerId();
                c.activeDragMode = c.resolveDragMode(e.kind());
                dispatcher.setPointerCapture(c.pointer, c, null);
                c.setPseudoState(PseudoState.PRESSED, true);
                if (c.activeDragMode == ArcDragMode.VERTICAL_LINEAR) {
                    c.lastDragY = cx.localY();
                    c.dragCurrentFraction = c.fraction();
                } else {
                    c.lastCircularFraction = c.fraction();
                    c.applyCircularDrag(cx.localX(), cx.localY(), true);
                }
            } else if (e.pointerId() == c.pointer && e.action() == PointerAction.MOVE) {
                if (c.activeDragMode == ArcDragMode.VERTICAL_LINEAR) {
                    c.applyVerticalLinearDrag(cx.localY(), e.modifiersMask());
                } else {
                    c.applyCircularDrag(cx.localX(), cx.localY(), false);
                }
            } else if (e.pointerId() == c.pointer
                    && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                dispatcher.releasePointerCapture(c.pointer);
                c.pointer = -1;
                c.setPseudoState(PseudoState.PRESSED, false);
            } else {
                return;
            }
            cx.preventDefault();
            cx.stopPropagation();
        }

        @Override
        public InputMap<ArcSliderWidget> defaultInputMap() {
            return DEFAULT_INPUT_MAP;
        }

        @Override
        public boolean perform(ArcSliderWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (c.isEffectivelyDisabled()) return false;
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

    /// Default / Spectrum 2 skin rendering both hollow arc sliders and compact rotary knobs.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ArcSliderWidget> {
        /// Default track stroke thickness in logical dp.
        private static final float DEFAULT_TRACK = 6f;

        @Override
        public LayoutMetrics measure(ArcSliderWidget c, LayoutContext cx, BoxConstraints limits) {
            return c.measureWithContent(cx, limits, c.isKnob() ? 72f : 112f, DEFAULT_TRACK);
        }

        @Override
        public @Unmodifiable List<SubPart> subParts(ArcSliderWidget c, Rect box) {
            return c.ringSubParts(box, DEFAULT_TRACK);
        }

        @Override
        public void paint(ArcSliderWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean hc = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
            float cx = box.centerX();
            float cy = box.centerY();
            float trackW = c.resolvedTrackWidth(c.isKnob() ? 4f : DEFAULT_TRACK);
            float radius = c.resolvedRadius(box, trackW);
            double startRad = Math.toRadians(c.startDegrees);
            double sweepRad = Math.toRadians(c.sweepDegrees);
            double t = c.fraction();
            double t0 = c.isCentered() ? c.originFraction() : 0.0;
            double lo = Math.min(t0, t);
            double hi = Math.max(t0, t);
            Color trackColor = hc ? p.border() : p.surfaceActive();
            Color accentColor = c.partInk(INDICATOR, disabled ? p.textDisabled() : DefaultSkinDrawing.accent(c));

            // Base arc track.
            Path baseArc = ScaleWidget.buildArcPath(cx, cy, radius, startRad, sweepRad);
            canvas.strokePath(baseArc, Stroke.width(trackW).capRound(), c.partBrush(TRACK, trackColor));

            // Optional alert sections.
            c.paintSections(canvas, cx, cy, radius, trackW);

            // Active value arc.
            if (hi > lo) {
                Path activeArc = ScaleWidget.buildArcPath(cx, cy, radius,
                        startRad + sweepRad * lo, sweepRad * (hi - lo));
                canvas.strokePath(activeArc, Stroke.width(trackW).capRound(), Brush.solid(accentColor));
            }

            double theta = startRad + sweepRad * t;
            float cos = (float) Math.cos(theta);
            float sin = (float) Math.sin(theta);

            if (c.isKnob()) {
                float dialR = Math.max(8f, radius - trackW - 4f);
                canvas.fillCircle(cx, cy, dialR, Brush.solid(disabled ? p.surfaceSubtle() : p.surfaceElevated()));
                canvas.strokeCircle(cx, cy, dialR, 1f, Brush.solid(hc ? p.borderStrong() : p.border()));
                float n0 = dialR * 0.35f;
                float n1 = dialR * 0.85f;
                Path notch = ScaleWidget.linePath(cx + cos * n0, cy + sin * n0, cx + cos * n1, cy + sin * n1);
                canvas.strokePath(notch, Stroke.width(2.5f).capRound(), Brush.solid(accentColor));
                DefaultSkinDrawing.focus(c, canvas, box,
                        new Rect(cx - dialR, cy - dialR, dialR * 2f, dialR * 2f), dialR, null, p.focusRing());
            } else {
                float tx = cx + cos * radius;
                float ty = cy + sin * radius;
                boolean hot = !disabled && (c.hasPseudoState(PseudoState.HOVERED) || c.isDragging());
                float thumbR = Math.max(7f, trackW * 0.9f + 2f);
                canvas.fillCircle(tx, ty, thumbR, Brush.solid(accentColor));
                canvas.fillCircle(tx, ty, hot ? thumbR - 3f : thumbR - 2f, Brush.solid(p.surface()));
                DefaultSkinDrawing.focus(c, canvas, box,
                        new Rect(tx - thumbR, ty - thumbR, thumbR * 2f, thumbR * 2f), thumbR, null,
                        c.partInk(THUMB, p.focusRing()));
            }

            if (c.showValueLabel && !c.hasCenterContent()) {
                @Nullable TextLayoutResult shaped = c.valueLabelLayout(c.theme().fontSize(ControlSize.S));
                if (shaped != null) {
                    Color labelColor = c.partInk(VALUE_LABEL, disabled ? p.textDisabled() : p.textPrimary());
                    SkinDrawing.centered(canvas, box, shaped, labelColor);
                }
            }
        }
    }
}
