package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.WrapWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Interactive vector curve editor supporting single-segment {@link CompositionCurve.CubicBezier} easing
/// and multi-keyframe {@link CurveModel} piecewise editing with on-demand motion preview.
@NotNullByDefault
public final class CurveEditorWidget extends Component {
    /// Preferred logical width of the curve editing canvas.
    static final float DEFAULT_CANVAS_WIDTH = 248f;
    /// Preferred logical height of the curve editing canvas.
    static final float DEFAULT_CANVAS_HEIGHT = 176f;
    /// Inset padding inside the canvas framing handles and overshoot curves cleanly.
    private static final float PLOT_PADDING = 14f;
    /// Visual radius of anchor and control-point handle circles.
    private static final float HANDLE_RADIUS = 5.5f;
    /// Generous outward hit-test expansion applied to handle sub-parts.
    private static final Insets HANDLE_HIT_INSETS = Insets.all(8f);
    /// Maximum vertical pixel distance to count a click/double-click as hitting the curve line.
    private static final float CURVE_HIT_THRESHOLD = 10f;
    /// Padded minimum Y ordinate rendered when overshoot is allowed in easing mode.
    private static final float OVERSHOOT_MIN_Y = -0.35f;
    /// Padded maximum Y ordinate rendered when overshoot is allowed in easing mode.
    private static final float OVERSHOOT_MAX_Y = 1.35f;
    /// Duration of one easing preview playback run in nanoseconds (800ms).
    private static final long PREVIEW_DURATION_NANOS = 800_000_000L;
    /// Number of polyline samples used when rendering piecewise curves without steady-state allocation.
    private static final int SAMPLE_COUNT = 80;
    /// Base arrow-key nudge fraction of the active domain span.
    private static final float KEY_NUDGE = 0.02f;
    /// Fine Shift+Arrow nudge fraction of the active domain span.
    private static final float KEY_NUDGE_FINE = 0.005f;
    /// Double-click interval threshold in nanoseconds (400ms).
    private static final long DOUBLE_CLICK_NANOS = 400_000_000L;
    /// Dashed stroke shared by overshoot reference lines.
    private static final Stroke DASHED_REF_STROKE = Stroke.width(1f).dashed(4f, 4f);
    /// Solid stroke used for the main plotted curve.
    private static final Stroke CURVE_STROKE = Stroke.width(2.2f).capRound().joinRound();
    /// Solid stroke used for tangent handle arms.
    private static final Stroke ARM_STROKE = Stroke.width(1.2f).capRound();
    /// Subtle hairline stroke for grid subdivisions and unit frame.
    private static final Stroke GRID_STROKE = Stroke.width(1f);
    /// Sub-part ID representing easing control point P1.
    public static final PartId HANDLE_P1 = PartId.of("CurveHandleP1");
    /// Sub-part ID representing easing control point P2.
    public static final PartId HANDLE_P2 = PartId.of("CurveHandleP2");
    /// Sub-part ID representing the incoming tangent handle of the selected piecewise keyframe.
    public static final PartId HANDLE_IN = PartId.of("CurveHandleIn");
    /// Sub-part ID representing the outgoing tangent handle of the selected piecewise keyframe.
    public static final PartId HANDLE_OUT = PartId.of("CurveHandleOut");

    /// Drag target kind inside the canvas.
    private enum DragTarget {
        /// No active drag.
        NONE,
        /// Easing control point P1.
        EASING_P1,
        /// Easing control point P2.
        EASING_P2,
        /// Piecewise keyframe anchor.
        KEYFRAME,
        /// Incoming Bezier tangent handle of the selected keyframe.
        IN_TANGENT,
        /// Outgoing Bezier tangent handle of the selected keyframe.
        OUT_TANGENT
    }

    /// Axis lock state updated when Shift is held during a drag.
    private enum AxisLock {
        /// Free two-axis dragging.
        NONE,
        /// Locked to horizontal (time) motion.
        HORIZONTAL,
        /// Locked to vertical (value) motion.
        VERTICAL
    }

    /// True for single-segment cubic Bezier easing mode; false for multi-keyframe piecewise mode.
    private final boolean easingMode;
    /// Authoritative easing curve source in easing mode.
    private final ReadableSignal<CompositionCurve.CubicBezier> bezierSource;
    /// Local storage when easing mode is uncontrolled.
    private final @Nullable Signal<CompositionCurve.CubicBezier> localBezier;
    /// Live easing change listener.
    private final Consumer<CompositionCurve.CubicBezier> onBezierChange;
    /// Optional atomic commit listener fired on release or preset selection in easing mode.
    private @Nullable Consumer<CompositionCurve.CubicBezier> onBezierCommit;

    /// Authoritative piecewise model source in piecewise mode.
    private final ReadableSignal<CurveModel> modelSource;
    /// Local storage when piecewise mode is uncontrolled.
    private final @Nullable Signal<CurveModel> localModel;
    /// Live piecewise change listener.
    private final Consumer<CurveModel> onModelChange;
    /// Optional atomic commit listener fired on release, add, delete, tangent change, or preset selection.
    private @Nullable Consumer<CurveModel> onModelCommit;

    /// Available named presets shown in the toolbar.
    private @Unmodifiable List<CurvePreset> presets = CurvePreset.STANDARD_PRESETS;
    /// Whether easing mode renders padded overshoot Y range {@code [-0.35, 1.35]}.
    private boolean allowOvershoot = true;
    /// Horizontal grid division count.
    private int gridDivisionsX = 4;
    /// Vertical grid division count.
    private int gridDivisionsY = 4;
    /// Whether drags snap to grid intersections even without Ctrl/Meta held.
    private boolean snapToGrid;
    /// Whether tangent arms and handle circles are painted and interactive.
    private boolean showHandles = true;
    /// Whether the on-demand preview play bar is displayed.
    private boolean showPreviewPlayButton = true;
    /// Whether editing gestures are disabled while preserving visual display.
    private boolean readOnly;

    /// Currently selected easing handle index (0 = P1, 1 = P2) or piecewise keyframe index.
    private int selectedIndex;
    /// Active selected tangent handle in piecewise mode when cycling with Tab.
    private DragTarget selectedPiecewiseTarget = DragTarget.KEYFRAME;
    /// Reactive tangent mode mirrored to the quick toolbar in piecewise mode.
    private final Signal<CurveTangentMode> activeTangentMode = Signal.of(CurveTangentMode.AUTO_SMOOTH);
    /// Reactive playing state for the preview button caption.
    private final BooleanSignal previewPlaying = Signal.ofBoolean(false);
    /// Live canvas child widget.
    private @Nullable CurveCanvas canvas;
    /// Live preview strip ticker widget.
    private @Nullable PreviewStrip previewStrip;
    /// Reusable polyline X coordinate scratch buffer for zero steady-state allocations.
    private final float[] sampleX = new float[SAMPLE_COUNT + 1];
    /// Reusable polyline Y coordinate scratch buffer for zero steady-state allocations.
    private final float[] sampleY = new float[SAMPLE_COUNT + 1];

    /// Initializes shared state for either easing or piecewise mode.
    private CurveEditorWidget(
            boolean easingMode,
            @Nullable ReadableSignal<CompositionCurve.CubicBezier> externalBezier,
            CompositionCurve.CubicBezier initialBezier,
            Consumer<CompositionCurve.CubicBezier> onBezierChange,
            @Nullable ReadableSignal<CurveModel> externalModel,
            CurveModel initialModel,
            Consumer<CurveModel> onModelChange
    ) {
        this.easingMode = easingMode;
        this.localBezier = externalBezier == null ? Signal.of(initialBezier) : null;
        this.bezierSource = externalBezier == null ? Objects.requireNonNull(localBezier) : externalBezier;
        this.onBezierChange = Objects.requireNonNull(onBezierChange);
        this.localModel = externalModel == null ? Signal.of(initialModel) : null;
        this.modelSource = externalModel == null ? Objects.requireNonNull(localModel) : externalModel;
        this.onModelChange = Objects.requireNonNull(onModelChange);
        if (!easingMode) {
            selectedIndex = 0;
            syncActiveTangentMode();
        }
        semanticRole(SemanticRole.GROUP);
    }

    /// Creates a controlled single-segment cubic Bezier easing editor.
    public static CurveEditorWidget easing(ReadableSignal<CompositionCurve.CubicBezier> curve,
                                           Consumer<CompositionCurve.CubicBezier> onChange) {
        Objects.requireNonNull(curve, "curve");
        Objects.requireNonNull(onChange, "onChange");
        return new CurveEditorWidget(true, curve, curve.peek(), onChange,
                null, CurveModel.fromBezier(curve.peek()), _ -> {});
    }

    /// Creates an uncontrolled single-segment cubic Bezier easing editor.
    public static CurveEditorWidget easing(CompositionCurve.CubicBezier initial) {
        Objects.requireNonNull(initial, "initial");
        return new CurveEditorWidget(true, null, initial, _ -> {},
                null, CurveModel.fromBezier(initial), _ -> {});
    }

    /// Creates a controlled multi-keyframe piecewise curve editor.
    public static CurveEditorWidget piecewise(ReadableSignal<CurveModel> curve,
                                              Consumer<CurveModel> onChange) {
        Objects.requireNonNull(curve, "curve");
        Objects.requireNonNull(onChange, "onChange");
        return new CurveEditorWidget(false, null, CompositionCurve.CubicBezier.EASE_IN_OUT, _ -> {},
                curve, curve.peek(), onChange);
    }

    /// Creates an uncontrolled multi-keyframe piecewise curve editor.
    public static CurveEditorWidget piecewise(CurveModel initial) {
        Objects.requireNonNull(initial, "initial");
        return new CurveEditorWidget(false, null, CompositionCurve.CubicBezier.EASE_IN_OUT, _ -> {},
                null, initial, _ -> {});
    }

    /// Replaces selectable preset curves; pass an empty list to hide presets.
    public CurveEditorWidget presets(List<CurvePreset> presets) {
        checkMutation();
        this.presets = List.copyOf(Objects.requireNonNull(presets, "presets"));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Toggles padded {@code [-0.35, 1.35]} Y range in easing mode.
    public CurveEditorWidget allowOvershoot(boolean enabled) {
        checkMutation();
        this.allowOvershoot = enabled;
        if (canvas != null) canvas.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets horizontal and vertical grid division counts.
    public CurveEditorWidget gridDivisions(int xDivs, int yDivs) {
        checkMutation();
        if (xDivs < 1 || yDivs < 1) {
            throw new IllegalArgumentException("Grid divisions must be at least 1");
        }
        this.gridDivisionsX = xDivs;
        this.gridDivisionsY = yDivs;
        if (canvas != null) canvas.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Toggles default snapping to grid intersections during pointer drags.
    public CurveEditorWidget snapToGrid(boolean enabled) {
        checkMutation();
        this.snapToGrid = enabled;
        return this;
    }

    /// Toggles tangent arm and control handle visibility.
    public CurveEditorWidget showHandles(boolean visible) {
        checkMutation();
        this.showHandles = visible;
        if (canvas != null) {
            canvas.markDirty(DirtyDomain.PAINT);
            canvas.invalidateHitGeometry();
        }
        return this;
    }

    /// Toggles the on-demand animated motion preview bar.
    public CurveEditorWidget showPreviewPlayButton(boolean visible) {
        checkMutation();
        this.showPreviewPlayButton = visible;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the atomic commit callback for easing mode.
    public CurveEditorWidget onCommit(@Nullable Consumer<CompositionCurve.CubicBezier> listener) {
        checkMutation();
        this.onBezierCommit = listener;
        return this;
    }

    /// Sets the atomic commit callback for piecewise mode.
    public CurveEditorWidget onCommitModel(@Nullable Consumer<CurveModel> listener) {
        checkMutation();
        this.onModelCommit = listener;
        return this;
    }

    /// Toggles read-only presentation.
    public CurveEditorWidget readOnly(boolean enabled) {
        checkMutation();
        this.readOnly = enabled;
        if (canvas != null) canvas.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns whether this editor operates in single-segment easing mode.
    public boolean isEasingMode() {
        return easingMode;
    }

    /// Returns the active easing curve.
    public CompositionCurve.CubicBezier bezier() {
        return bezierSource.peek();
    }

    /// Returns the active piecewise curve model.
    public CurveModel model() {
        return modelSource.peek();
    }

    /// Returns the currently selected handle index (0/1 in easing mode, keyframe index in piecewise mode).
    public int selectedIndex() {
        return selectedIndex;
    }

    /// Returns whether the on-demand preview animation is currently running.
    public boolean isPreviewPlaying() {
        return previewPlaying.peek();
    }

    /// Exposes {@link SemanticRole#GROUP} for the composite curve editor.
    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.GROUP;
    }

    /// Returns whether editing interactions are currently blocked.
    boolean isEditingBlocked() {
        return readOnly || SkinDrawing.isEffectivelyDisabled(this);
    }

    /// Applies {@code preset} and emits both live change and atomic commit notifications.
    public void selectPreset(CurvePreset preset) {
        Objects.requireNonNull(preset, "preset");
        if (isEditingBlocked()) return;
        if (easingMode) {
            emitBezier(preset.bezier(), true);
        } else {
            selectedIndex = 0;
            selectedPiecewiseTarget = DragTarget.KEYFRAME;
            emitModel(preset.toCurveModel(), true);
        }
        if (canvas != null) {
            canvas.markDirty(DirtyDomain.PAINT);
            canvas.invalidateHitGeometry();
        }
    }

    /// Updates the tangent mode of the currently selected keyframe in piecewise mode and commits atomically.
    public void setSelectedTangentMode(CurveTangentMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (easingMode || isEditingBlocked()) return;
        var current = modelSource.peek();
        int idx = Math.clamp(selectedIndex, 0, current.keyframes().size() - 1);
        var kf = current.keyframes().get(idx);
        if (kf.tangentMode() == mode) return;
        CurveKeyframe updated = convertTangentMode(current, idx, mode);
        emitModel(current.withKeyframe(idx, updated), true);
        if (canvas != null) {
            canvas.markDirty(DirtyDomain.PAINT);
            canvas.invalidateHitGeometry();
        }
    }

    /// Starts the on-demand easing preview animation, or snaps immediately under reduced motion.
    public void playPreview() {
        if (previewStrip == null) return;
        previewStrip.start();
    }

    /// Stops any active preview animation immediately.
    public void stopPreview() {
        if (previewStrip == null) return;
        previewStrip.stop();
    }

    /// Returns the interactive curve canvas control once mounted.
    public @Nullable Widget canvasWidget() {
        return canvas;
    }

    /// Converts keyframe {@code idx} to {@code mode}, initializing sensible default Bezier handles when needed.
    private static CurveKeyframe convertTangentMode(CurveModel model, int idx, CurveTangentMode mode) {
        var kf = model.keyframes().get(idx);
        if ((mode == CurveTangentMode.FREE_BEZIER || mode == CurveTangentMode.BROKEN_BEZIER)
                && kf.inTangentX() == 0f && kf.outTangentX() == 0f) {
            float dxPrev = idx > 0 ? kf.time() - model.keyframes().get(idx - 1).time() : 0f;
            float dxNext = idx < model.keyframes().size() - 1 ? model.keyframes().get(idx + 1).time() - kf.time() : 0f;
            float inX = dxPrev > 0f ? -dxPrev / 3f : 0f;
            float outX = dxNext > 0f ? dxNext / 3f : 0f;
            return new CurveKeyframe(kf.time(), kf.value(), mode, inX, 0f, outX, 0f);
        }
        if (mode == CurveTangentMode.FREE_BEZIER) {
            float ox = Math.max(0f, kf.outTangentX() > 0f ? kf.outTangentX() : -kf.inTangentX());
            float oy = kf.outTangentX() > 0f ? kf.outTangentY() : -kf.inTangentY();
            return new CurveKeyframe(kf.time(), kf.value(), mode, -ox, -oy, ox, oy);
        }
        return kf.withTangentMode(mode);
    }

    /// Emits a new easing curve, optionally firing the atomic commit callback.
    void emitBezier(CompositionCurve.CubicBezier next, boolean commit) {
        if (localBezier != null) localBezier.set(next);
        onBezierChange.accept(next);
        if (commit && onBezierCommit != null) onBezierCommit.accept(next);
    }

    /// Emits a new piecewise curve model, optionally firing the atomic commit callback.
    void emitModel(CurveModel next, boolean commit) {
        if (localModel != null) localModel.set(next);
        selectedIndex = Math.clamp(selectedIndex, 0, next.keyframes().size() - 1);
        syncActiveTangentMode(next);
        onModelChange.accept(next);
        if (commit && onModelCommit != null) onModelCommit.accept(next);
    }

    /// Mirrors the currently selected keyframe's tangent mode into {@link #activeTangentMode}.
    private void syncActiveTangentMode() {
        syncActiveTangentMode(modelSource.peek());
    }

    /// Mirrors the selected keyframe's tangent mode from {@code model}.
    private void syncActiveTangentMode(CurveModel model) {
        int idx = Math.clamp(selectedIndex, 0, model.keyframes().size() - 1);
        activeTangentMode.set(model.keyframes().get(idx).tangentMode());
    }

    /// Minimum plotted Y coordinate for the active mode.
    float viewMinY() {
        if (easingMode) {
            return allowOvershoot ? OVERSHOOT_MIN_Y : 0f;
        }
        return modelSource.peek().minValue();
    }

    /// Maximum plotted Y coordinate for the active mode.
    float viewMaxY() {
        if (easingMode) {
            return allowOvershoot ? OVERSHOOT_MAX_Y : 1f;
        }
        return modelSource.peek().maxValue();
    }

    /// Minimum plotted X coordinate for the active mode.
    float viewMinX() {
        return easingMode ? 0f : modelSource.peek().minTime();
    }

    /// Maximum plotted X coordinate for the active mode.
    float viewMaxX() {
        return easingMode ? 1f : modelSource.peek().maxTime();
    }

    /// Builds the composite curve editor layout: canvas, tangent toolbar (piecewise), presets, and preview strip.
    @Override
    protected Widget build(BuildContext cx) {
        var plot = new CurveCanvas(this);
        canvas = plot;
        var rows = new ArrayList<Widget>(4);
        rows.add(plot);

        if (!easingMode) {
            var tangentBar = SegmentedControlWidget.controlled(List.of(
                    SegmentOption.of(CurveTangentMode.AUTO_SMOOTH, "Auto"),
                    SegmentOption.of(CurveTangentMode.FREE_BEZIER, "Free"),
                    SegmentOption.of(CurveTangentMode.BROKEN_BEZIER, "Broken"),
                    SegmentOption.of(CurveTangentMode.LINEAR, "Linear"),
                    SegmentOption.of(CurveTangentMode.CONSTANT_STEP, "Step")),
                    activeTangentMode, this::setSelectedTangentMode)
                    .size(ControlSize.S)
                    .fullWidth(true);
            rows.add(tangentBar);
        }

        if (!presets.isEmpty()) {
            var presetButtons = new ArrayList<Widget>(presets.size());
            for (var preset : presets) {
                var btn = ActionButtonWidget.of(preset.name(), () -> selectPreset(preset))
                        .variant(ControlVariant.SECONDARY)
                        .controlStyle(ControlStyle.OUTLINE)
                        .size(ControlSize.S);
                presetButtons.add(btn);
            }
            rows.add(WrapWidget.create().gap(4f)
                    .children(presetButtons.toArray(Widget[]::new)));
        }

        if (showPreviewPlayButton) {
            var strip = new PreviewStrip(this);
            previewStrip = strip;
            var playBtn = IconButtonWidget.of(
                    () -> previewPlaying.get() ? StandardIcon.CLOSE : StandardIcon.CHEVRON_RIGHT,
                    "Preview", () -> {
                        if (previewPlaying.peek()) stopPreview();
                        else playPreview();
                    }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
            var bar = FlexWidget.create(FlexDirection.INLINE)
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(playBtn, FlexLayoutData.grow(1f).applyTo(strip));
            rows.add(bar);
        }

        return FlexWidget.create(FlexDirection.BLOCK)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rows.toArray(Widget[]::new));
    }

    /// Evaluates the active curve at normalized progress {@code [0, 1]} for preview motion.
    float sampleNormalized(float progress) {
        float clamped = Math.clamp(progress, 0f, 1f);
        if (easingMode) {
            return bezierSource.peek().sample(clamped);
        }
        var m = modelSource.peek();
        float t = m.minTime() + clamped * (m.maxTime() - m.minTime());
        float v = m.sample(t);
        float span = m.maxValue() - m.minValue();
        return span > 0f ? (v - m.minValue()) / span : 0f;
    }

    /// Computes the inner plot rectangle inside canvas bounds {@code box}.
    static Rect plotRect(Rect box) {
        float w = Math.max(1f, box.width() - PLOT_PADDING * 2f);
        float h = Math.max(1f, box.height() - PLOT_PADDING * 2f);
        return new Rect(box.x() + PLOT_PADDING, box.y() + PLOT_PADDING, w, h);
    }

    /// Maps domain X to canvas X inside {@code plot}.
    float toScreenX(Rect plot, float x) {
        float minX = viewMinX();
        float span = Math.max(1e-6f, viewMaxX() - minX);
        return plot.x() + ((x - minX) / span) * plot.width();
    }

    /// Maps domain Y to canvas Y inside {@code plot} (Y grows upward in curve space).
    float toScreenY(Rect plot, float y) {
        float minY = viewMinY();
        float span = Math.max(1e-6f, viewMaxY() - minY);
        return plot.maxY() - ((y - minY) / span) * plot.height();
    }

    /// Maps canvas X to domain X inside {@code plot}.
    float toDomainX(Rect plot, float sx) {
        float minX = viewMinX();
        float maxX = viewMaxX();
        return minX + ((sx - plot.x()) / Math.max(1f, plot.width())) * (maxX - minX);
    }

    /// Maps canvas Y to domain Y inside {@code plot}.
    float toDomainY(Rect plot, float sy) {
        float minY = viewMinY();
        float maxY = viewMaxY();
        return minY + ((plot.maxY() - sy) / Math.max(1f, plot.height())) * (maxY - minY);
    }

    /// Snaps {@code value} to {@code divisions} equal steps across {@code [min, max]}.
    private static float snapValue(float value, float min, float max, int divisions) {
        float span = max - min;
        if (span <= 0f || divisions < 1) return value;
        float step = span / divisions;
        return min + Math.round((value - min) / step) * step;
    }

    /// Interactive curve canvas control handling painting, handle dragging, curve insertion, and keyboard nudging.
    @NotNullByDefault
    static final class CurveCanvas extends ThemedControl<CurveCanvas> {
        /// Owning editor state.
        final CurveEditorWidget owner;
        /// Active pointer capture id or -1 when idle.
        int activePointer = -1;
        /// Active drag target kind.
        DragTarget dragTarget = DragTarget.NONE;
        /// Active Shift axis lock during drag.
        AxisLock axisLock = AxisLock.NONE;
        /// Pointer start coordinates in canvas-local pixels for axis-lock detection.
        float dragStartX, dragStartY;
        /// Pre-drag easing curve snapshot for Right-click / Escape rollback.
        @Nullable CompositionCurve.CubicBezier dragBackupBezier;
        /// Pre-drag piecewise model snapshot for Right-click / Escape rollback.
        @Nullable CurveModel dragBackupModel;
        /// Pre-drag selected keyframe index for rollback.
        int dragBackupIndex;
        /// Timestamp of the last primary click on the curve for double-click insertion.
        long lastClickNanos;
        /// Whether any mutation occurred since drag began.
        boolean dragMutated;

        /// Creates the interactive curve plotting canvas.
        CurveCanvas(CurveEditorWidget owner) {
            super(new CurveBehavior(), new CurveSkin());
            this.owner = owner;
            semanticName("Curve editor");
            style(s -> s.cursor(CursorShape.CROSSHAIR));
        }

        /// Watches active curve signals for repaints and hit-geometry updates.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                if (owner.easingMode) owner.bezierSource.get();
                else owner.modelSource.get();
            });
            mountScope().effect(() -> {
                if (owner.easingMode) owner.bezierSource.get();
                else owner.modelSource.get();
                markHitGeometryDirty();
            });
        }

        /// Clears active drag state on unmount.
        @Override
        protected void onUnmount() {
            activePointer = -1;
            dragTarget = DragTarget.NONE;
            super.onUnmount();
        }

        /// Exposes {@link SemanticRole#GROUP} for the curve canvas.
        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.GROUP;
        }

        /// Publishes a descriptive value summary for assistive technologies.
        @Override
        public String semanticName() {
            if (owner.easingMode) {
                var b = owner.bezierSource.peek();
                return String.format(Locale.ROOT, "Curve cubic-bezier(%.2f, %.2f, %.2f, %.2f)",
                        b.x1(), b.y1(), b.x2(), b.y2());
            }
            var m = owner.modelSource.peek();
            return "Curve piecewise, " + m.keyframes().size() + " keyframes";
        }

        /// Exposes {@link #markHitGeometryDirty()} to the owning editor.
        void invalidateHitGeometry() {
            markHitGeometryDirty();
        }

        /// Requests keyboard focus on the canvas.
        void focusSelf() {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
        }

        /// Returns the local bounding box of this canvas control.
        Rect localBounds() {
            var geom = layoutGeometry();
            if (geom != null) {
                return new Rect(0f, 0f, geom.logicalBounds().width(), geom.logicalBounds().height());
            }
            var entry = hitEntry();
            return new Rect(0f, 0f, entry.worldBounds().width(), entry.worldBounds().height());
        }

        /// Begins a drag gesture for {@code target} capturing the pointer.
        void beginDrag(RoutedEventContext<PointerEvent> cx, DragTarget target) {
            focusSelf();
            activePointer = cx.event().pointerId();
            dragTarget = target;
            axisLock = AxisLock.NONE;
            dragStartX = cx.localX();
            dragStartY = cx.localY();
            dragMutated = false;
            dragBackupIndex = owner.selectedIndex;
            if (owner.easingMode) {
                dragBackupBezier = owner.bezierSource.peek();
                dragBackupModel = null;
            } else {
                dragBackupModel = owner.modelSource.peek();
                dragBackupBezier = null;
            }
            runtime().inputDispatcher().setPointerCapture(activePointer, this, null);
            setPseudoState(PseudoState.PRESSED, true);
            markDirty(DirtyDomain.PAINT);
        }

        /// Updates the active drag target from pointer coordinates and modifier keys.
        void updateDrag(RoutedEventContext<PointerEvent> cx) {
            var box = localBounds();
            var plot = plotRect(box);
            float lx = cx.localX();
            float ly = cx.localY();
            int mods = cx.event().modifiersMask();
            boolean shift = (mods & KeyEvent.SHIFT) != 0;
            boolean snap = owner.snapToGrid || (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;

            if (shift) {
                float dx = Math.abs(lx - dragStartX);
                float dy = Math.abs(ly - dragStartY);
                if (axisLock == AxisLock.NONE && Math.max(dx, dy) > 2f) {
                    axisLock = dx >= dy ? AxisLock.HORIZONTAL : AxisLock.VERTICAL;
                }
                if (axisLock == AxisLock.HORIZONTAL) ly = dragStartY;
                else if (axisLock == AxisLock.VERTICAL) lx = dragStartX;
            } else {
                axisLock = AxisLock.NONE;
            }

            float minX = owner.viewMinX();
            float maxX = owner.viewMaxX();
            float minY = owner.viewMinY();
            float maxY = owner.viewMaxY();
            float dxVal = owner.toDomainX(plot, lx);
            float dyVal = owner.toDomainY(plot, ly);
            if (snap) {
                dxVal = snapValue(dxVal, minX, maxX, owner.gridDivisionsX);
                dyVal = snapValue(dyVal, minY, maxY, owner.gridDivisionsY);
            }

            if (owner.easingMode) {
                var backup = dragBackupBezier != null ? dragBackupBezier : owner.bezierSource.peek();
                float cx1 = Math.clamp(dxVal, 0f, 1f);
                float cy1 = Math.clamp(dyVal, minY, maxY);
                CompositionCurve.CubicBezier next = switch (dragTarget) {
                    case EASING_P1 -> new CompositionCurve.CubicBezier(
                            axisLock == AxisLock.VERTICAL ? backup.x1() : cx1,
                            axisLock == AxisLock.HORIZONTAL ? backup.y1() : cy1,
                            backup.x2(), backup.y2());
                    case EASING_P2 -> new CompositionCurve.CubicBezier(
                            backup.x1(), backup.y1(),
                            axisLock == AxisLock.VERTICAL ? backup.x2() : cx1,
                            axisLock == AxisLock.HORIZONTAL ? backup.y2() : cy1);
                    default -> backup;
                };
                dragMutated = true;
                owner.emitBezier(next, false);
            } else {
                var backup = dragBackupModel != null ? dragBackupModel : owner.modelSource.peek();
                var current = owner.modelSource.peek();
                int idx = Math.clamp(owner.selectedIndex, 0, current.keyframes().size() - 1);
                var kf = current.keyframes().get(idx);
                CurveModel next = switch (dragTarget) {
                    case KEYFRAME -> {
                        float baseT = axisLock == AxisLock.VERTICAL ? backup.keyframes().get(idx).time() : dxVal;
                        float baseV = axisLock == AxisLock.HORIZONTAL ? backup.keyframes().get(idx).value() : dyVal;
                        float clampedV = Math.clamp(baseV, backup.minValue(), backup.maxValue());
                        yield backup.withKeyframe(idx, kf.withPosition(baseT, clampedV));
                    }
                    case IN_TANGENT -> {
                        float relX = Math.min(0f, dxVal - kf.time());
                        float relY = dyVal - kf.value();
                        if (idx > 0) {
                            float maxLen = kf.time() - current.keyframes().get(idx - 1).time();
                            relX = Math.max(-maxLen, relX);
                        }
                        yield current.withKeyframe(idx, kf.withInTangent(relX, relY));
                    }
                    case OUT_TANGENT -> {
                        float relX = Math.max(0f, dxVal - kf.time());
                        float relY = dyVal - kf.value();
                        if (idx < current.keyframes().size() - 1) {
                            float maxLen = current.keyframes().get(idx + 1).time() - kf.time();
                            relX = Math.min(maxLen, relX);
                        }
                        yield current.withKeyframe(idx, kf.withOutTangent(relX, relY));
                    }
                    default -> current;
                };
                dragMutated = true;
                owner.emitModel(next, false);
            }
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
        }

        /// Finishes an active drag, firing the atomic commit callback when a change occurred.
        void finishDrag() {
            if (activePointer >= 0) {
                runtime().inputDispatcher().releasePointerCapture(activePointer);
                activePointer = -1;
            }
            boolean mutated = dragMutated;
            dragTarget = DragTarget.NONE;
            axisLock = AxisLock.NONE;
            dragMutated = false;
            dragBackupBezier = null;
            dragBackupModel = null;
            setPseudoState(PseudoState.PRESSED, false);
            if (mutated) {
                if (owner.easingMode && owner.onBezierCommit != null) {
                    owner.onBezierCommit.accept(owner.bezierSource.peek());
                } else if (!owner.easingMode && owner.onModelCommit != null) {
                    owner.onModelCommit.accept(owner.modelSource.peek());
                }
            }
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
        }

        /// Cancels an active drag and rolls back to the pre-drag curve without firing {@code onCommit}.
        boolean cancelDrag() {
            if (dragTarget == DragTarget.NONE) return false;
            if (activePointer >= 0) {
                runtime().inputDispatcher().releasePointerCapture(activePointer);
                activePointer = -1;
            }
            if (owner.easingMode && dragBackupBezier != null) {
                owner.emitBezier(dragBackupBezier, false);
            } else if (!owner.easingMode && dragBackupModel != null) {
                owner.selectedIndex = dragBackupIndex;
                owner.emitModel(dragBackupModel, false);
            }
            dragTarget = DragTarget.NONE;
            axisLock = AxisLock.NONE;
            dragMutated = false;
            dragBackupBezier = null;
            dragBackupModel = null;
            setPseudoState(PseudoState.PRESSED, false);
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
            return true;
        }

        /// Inserts a new keyframe onto the piecewise curve at canvas position {@code (lx, ly)}.
        boolean tryInsertKeyframeAt(float lx, float ly) {
            if (owner.easingMode || owner.isEditingBlocked()) return false;
            var box = localBounds();
            var plot = plotRect(box);
            float t = owner.toDomainX(plot, lx);
            var model = owner.modelSource.peek();
            if (t <= model.minTime() + CurveModel.MIN_TIME_EPSILON
                    || t >= model.maxTime() - CurveModel.MIN_TIME_EPSILON) {
                return false;
            }
            // Enforce minimum separation from existing keyframes.
            for (var existing : model.keyframes()) {
                if (Math.abs(existing.time() - t) < CurveModel.MIN_TIME_EPSILON * 2f) {
                    return false;
                }
            }
            float curveY = model.sample(t);
            float screenCurveY = owner.toScreenY(plot, curveY);
            if (Math.abs(ly - screenCurveY) > CURVE_HIT_THRESHOLD) {
                return false;
            }
            var inserted = CurveKeyframe.autoSmooth(t, curveY);
            var updated = model.withInserted(inserted);
            int idx = updated.keyframes().indexOf(inserted);
            owner.selectedIndex = idx >= 0 ? idx : 0;
            owner.selectedPiecewiseTarget = DragTarget.KEYFRAME;
            owner.emitModel(updated, true);
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
            return true;
        }

        /// Deletes the currently selected interior keyframe in piecewise mode when more than 2 remain.
        boolean deleteSelectedKeyframe() {
            if (owner.easingMode || owner.isEditingBlocked()) return false;
            var model = owner.modelSource.peek();
            int idx = owner.selectedIndex;
            if (model.keyframes().size() <= 2 || idx <= 0 || idx >= model.keyframes().size() - 1) {
                return false;
            }
            var updated = model.withRemoved(idx);
            owner.selectedIndex = Math.clamp(idx - 1, 0, updated.keyframes().size() - 1);
            owner.selectedPiecewiseTarget = DragTarget.KEYFRAME;
            owner.emitModel(updated, true);
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
            return true;
        }

        /// Hit-tests interactive handles and returns the matching drag target, or {@link DragTarget#NONE}.
        DragTarget hitHandle(float lx, float ly) {
            if (!owner.showHandles) return DragTarget.NONE;
            var plot = plotRect(localBounds());
            float hitRadius = HANDLE_RADIUS + 8f;
            float hitSq = hitRadius * hitRadius;

            if (owner.easingMode) {
                var b = owner.bezierSource.peek();
                if (distSq(lx, ly, owner.toScreenX(plot, b.x1()), owner.toScreenY(plot, b.y1())) <= hitSq) {
                    owner.selectedIndex = 0;
                    return DragTarget.EASING_P1;
                }
                if (distSq(lx, ly, owner.toScreenX(plot, b.x2()), owner.toScreenY(plot, b.y2())) <= hitSq) {
                    owner.selectedIndex = 1;
                    return DragTarget.EASING_P2;
                }
                return DragTarget.NONE;
            }

            var model = owner.modelSource.peek();
            int sel = Math.clamp(owner.selectedIndex, 0, model.keyframes().size() - 1);
            var selKf = model.keyframes().get(sel);
            if (selKf.tangentMode() == CurveTangentMode.FREE_BEZIER
                    || selKf.tangentMode() == CurveTangentMode.BROKEN_BEZIER) {
                if (sel > 0 && distSq(lx, ly,
                        owner.toScreenX(plot, model.inHandleTime(sel)),
                        owner.toScreenY(plot, model.inHandleValue(sel))) <= hitSq) {
                    owner.selectedPiecewiseTarget = DragTarget.IN_TANGENT;
                    return DragTarget.IN_TANGENT;
                }
                if (sel < model.keyframes().size() - 1 && distSq(lx, ly,
                        owner.toScreenX(plot, model.outHandleTime(sel)),
                        owner.toScreenY(plot, model.outHandleValue(sel))) <= hitSq) {
                    owner.selectedPiecewiseTarget = DragTarget.OUT_TANGENT;
                    return DragTarget.OUT_TANGENT;
                }
            }

            var keys = model.keyframes();
            for (int i = 0; i < keys.size(); i++) {
                var kf = keys.get(i);
                if (distSq(lx, ly, owner.toScreenX(plot, kf.time()), owner.toScreenY(plot, kf.value())) <= hitSq) {
                    owner.selectedIndex = i;
                    owner.selectedPiecewiseTarget = DragTarget.KEYFRAME;
                    owner.syncActiveTangentMode(model);
                    return DragTarget.KEYFRAME;
                }
            }
            return DragTarget.NONE;
        }

        /// Nudges the currently selected handle or keyframe by {@code (dxFrac, dyFrac)} of the domain span.
        void nudge(float dxFrac, float dyFrac) {
            if (owner.isEditingBlocked()) return;
            float minX = owner.viewMinX();
            float maxX = owner.viewMaxX();
            float minY = owner.viewMinY();
            float maxY = owner.viewMaxY();
            float dx = (maxX - minX) * dxFrac;
            float dy = (maxY - minY) * dyFrac;

            if (owner.easingMode) {
                var b = owner.bezierSource.peek();
                CompositionCurve.CubicBezier next;
                if (owner.selectedIndex == 0) {
                    next = new CompositionCurve.CubicBezier(
                            Math.clamp(b.x1() + dx, 0f, 1f),
                            Math.clamp(b.y1() + dy, minY, maxY),
                            b.x2(), b.y2());
                } else {
                    next = new CompositionCurve.CubicBezier(
                            b.x1(), b.y1(),
                            Math.clamp(b.x2() + dx, 0f, 1f),
                            Math.clamp(b.y2() + dy, minY, maxY));
                }
                owner.emitBezier(next, true);
            } else {
                var m = owner.modelSource.peek();
                int idx = Math.clamp(owner.selectedIndex, 0, m.keyframes().size() - 1);
                var kf = m.keyframes().get(idx);
                CurveModel next = switch (owner.selectedPiecewiseTarget) {
                    case IN_TANGENT -> m.withKeyframe(idx, kf.withInTangent(kf.inTangentX() + dx, kf.inTangentY() + dy));
                    case OUT_TANGENT -> m.withKeyframe(idx, kf.withOutTangent(kf.outTangentX() + dx, kf.outTangentY() + dy));
                    default -> m.withKeyframe(idx, kf.withPosition(kf.time() + dx,
                            Math.clamp(kf.value() + dy, m.minValue(), m.maxValue())));
                };
                owner.emitModel(next, true);
            }
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
        }

        /// Cycles focused handle or keyframe by {@code delta} (+1 forward, -1 backward).
        boolean cycleSelection(int delta) {
            if (owner.easingMode) {
                int next = owner.selectedIndex + delta;
                if (next < 0 || next > 1) return false;
                owner.selectedIndex = next;
                markDirty(DirtyDomain.PAINT);
                return true;
            }
            var m = owner.modelSource.peek();
            int next = owner.selectedIndex + delta;
            if (next < 0 || next >= m.keyframes().size()) return false;
            owner.selectedIndex = next;
            owner.selectedPiecewiseTarget = DragTarget.KEYFRAME;
            owner.syncActiveTangentMode(m);
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
            return true;
        }

        /// Cycles the tangent mode of the selected keyframe in piecewise mode.
        void cycleTangentMode() {
            if (owner.easingMode || owner.isEditingBlocked()) return;
            var modes = CurveTangentMode.values();
            var m = owner.modelSource.peek();
            int idx = Math.clamp(owner.selectedIndex, 0, m.keyframes().size() - 1);
            var current = m.keyframes().get(idx).tangentMode();
            owner.setSelectedTangentMode(modes[(current.ordinal() + 1) % modes.length]);
        }

        /// Squared Euclidean distance between two 2D points.
        private static float distSq(float x0, float y0, float x1, float y1) {
            float dx = x0 - x1;
            float dy = y0 - y1;
            return dx * dx + dy * dy;
        }
    }

    /// Pointer and keyboard behavior for {@link CurveCanvas}.
    @NotNullByDefault
    private static final class CurveBehavior implements ControlBehavior<CurveCanvas> {
        /// Handles primary drag, Right-click rollback cancel, and double-click keyframe insertion.
        @Override
        public void pointer(CurveCanvas c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() == 2 && c.dragTarget != DragTarget.NONE) {
                c.cancelDrag();
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.activePointer < 0) {
                c.focusSelf();
                if (c.owner.isEditingBlocked()) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                var target = c.hitHandle(cx.localX(), cx.localY());
                if (target != DragTarget.NONE) {
                    c.beginDrag(cx, target);
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                if (!c.owner.easingMode) {
                    long now = e.timestampNanos();
                    boolean isDouble = now - c.lastClickNanos <= DOUBLE_CLICK_NANOS;
                    c.lastClickNanos = now;
                    // Insert directly on click/double-click along the curve line.
                    if (c.tryInsertKeyframeAt(cx.localX(), cx.localY()) || isDouble) {
                        cx.preventDefault();
                        cx.stopPropagation();
                    }
                }
            } else if (e.pointerId() == c.activePointer && e.action() == PointerAction.MOVE) {
                if ((e.buttonsMask() & 2) != 0) {
                    c.cancelDrag();
                } else {
                    c.updateDrag(cx);
                }
                cx.preventDefault();
                cx.stopPropagation();
            } else if (e.pointerId() == c.activePointer
                    && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                if (e.action() == PointerAction.CANCEL) c.cancelDrag();
                else c.finishDrag();
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Handles Escape rollback, Tab handle cycling, Arrow nudging, Delete removal, and Enter/Space action.
        @Override
        public void key(CurveCanvas c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN) return;
            int mods = cx.event().modifiersMask();
            boolean shift = (mods & KeyEvent.SHIFT) != 0;
            float step = shift ? KEY_NUDGE_FINE : KEY_NUDGE;
            switch (cx.event().physicalKey()) {
                case ESCAPE -> {
                    if (c.cancelDrag()) {
                        cx.preventDefault();
                        cx.stopPropagation();
                    }
                }
                case TAB -> {
                    if (c.cycleSelection(shift ? -1 : 1)) {
                        cx.preventDefault();
                        cx.stopPropagation();
                    }
                }
                case LEFT -> {
                    c.nudge(-step, 0f);
                    cx.preventDefault();
                }
                case RIGHT -> {
                    c.nudge(step, 0f);
                    cx.preventDefault();
                }
                case UP -> {
                    c.nudge(0f, step);
                    cx.preventDefault();
                }
                case DOWN -> {
                    c.nudge(0f, -step);
                    cx.preventDefault();
                }
                case DELETE, BACKSPACE -> {
                    if (c.deleteSelectedKeyframe()) {
                        cx.preventDefault();
                    }
                }
                case ENTER, SPACE -> {
                    if (c.owner.easingMode) c.owner.playPreview();
                    else c.cycleTangentMode();
                    cx.preventDefault();
                }
                default -> {}
            }
        }
    }

    /// Vector skin painting the anti-aliased grid, curve path, tangent arms, handles, and sub-parts.
    @NotNullByDefault
    private static final class CurveSkin implements ControlSkin<CurveCanvas> {
        /// Measures the preferred curve editor canvas dimensions.
        @Override
        public LayoutMetrics measure(CurveCanvas c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(DEFAULT_CANVAS_WIDTH, DEFAULT_CANVAS_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Exposes interactive handle sub-parts with generous {@code 8dp} outward hit insets.
        @Override
        public @Unmodifiable List<SubPart> subParts(CurveCanvas c, Rect bounds) {
            if (!c.owner.showHandles || bounds.isEmpty()) return List.of();
            var plot = plotRect(bounds);
            float d = HANDLE_RADIUS * 2f;
            if (c.owner.easingMode) {
                var b = c.owner.bezierSource.peek();
                var r1 = new Rect(c.owner.toScreenX(plot, b.x1()) - HANDLE_RADIUS,
                        c.owner.toScreenY(plot, b.y1()) - HANDLE_RADIUS, d, d);
                var r2 = new Rect(c.owner.toScreenX(plot, b.x2()) - HANDLE_RADIUS,
                        c.owner.toScreenY(plot, b.y2()) - HANDLE_RADIUS, d, d);
                return List.of(
                        new SubPart(HANDLE_P1, r1, false, true, SemanticRole.SLIDER,
                                "Control point 1", 0d, 1d, (double) b.x1(), null, HANDLE_HIT_INSETS),
                        new SubPart(HANDLE_P2, r2, false, true, SemanticRole.SLIDER,
                                "Control point 2", 0d, 1d, (double) b.x2(), null, HANDLE_HIT_INSETS));
            }
            var m = c.owner.modelSource.peek();
            var list = new ArrayList<SubPart>(m.keyframes().size() + 2);
            int sel = Math.clamp(c.owner.selectedIndex, 0, m.keyframes().size() - 1);
            var selKf = m.keyframes().get(sel);
            if (selKf.tangentMode() == CurveTangentMode.FREE_BEZIER
                    || selKf.tangentMode() == CurveTangentMode.BROKEN_BEZIER) {
                if (sel > 0) {
                    var inRect = new Rect(c.owner.toScreenX(plot, m.inHandleTime(sel)) - HANDLE_RADIUS,
                            c.owner.toScreenY(plot, m.inHandleValue(sel)) - HANDLE_RADIUS, d, d);
                    list.add(new SubPart(HANDLE_IN, inRect, false, true, SemanticRole.SLIDER,
                            "In tangent", (double) m.minTime(), (double) m.maxTime(),
                            (double) m.inHandleTime(sel), null, HANDLE_HIT_INSETS));
                }
                if (sel < m.keyframes().size() - 1) {
                    var outRect = new Rect(c.owner.toScreenX(plot, m.outHandleTime(sel)) - HANDLE_RADIUS,
                            c.owner.toScreenY(plot, m.outHandleValue(sel)) - HANDLE_RADIUS, d, d);
                    list.add(new SubPart(HANDLE_OUT, outRect, false, true, SemanticRole.SLIDER,
                            "Out tangent", (double) m.minTime(), (double) m.maxTime(),
                            (double) m.outHandleTime(sel), null, HANDLE_HIT_INSETS));
                }
            }
            for (int i = 0; i < m.keyframes().size(); i++) {
                var kf = m.keyframes().get(i);
                var kr = new Rect(c.owner.toScreenX(plot, kf.time()) - HANDLE_RADIUS,
                        c.owner.toScreenY(plot, kf.value()) - HANDLE_RADIUS, d, d);
                list.add(new SubPart(PartId.of("CurveKey_" + i), kr, false, true, SemanticRole.SLIDER,
                        "Keyframe " + i, (double) m.minTime(), (double) m.maxTime(),
                        (double) kf.time(), null, HANDLE_HIT_INSETS));
            }
            return List.copyOf(list);
        }

        /// Paints background, grid, reference lines, curve path, tangent arms, and handles.
        @Override
        public void paint(CurveCanvas c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            var owner = c.owner;
            var card = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 8f);
            canvas.fillRoundedRect(card, Brush.solid(p.surfaceSubtle()));
            canvas.strokeRoundedRect(card, 1f, Brush.solid(p.borderSubtle()));

            var plot = plotRect(box);
            var gridBrush = Brush.solid(p.borderSubtle());
            var gridBuilder = Path.builder();
            for (int i = 0; i <= owner.gridDivisionsX; i++) {
                float x = plot.x() + plot.width() * i / owner.gridDivisionsX;
                gridBuilder.moveTo(x, plot.y());
                gridBuilder.lineTo(x, plot.maxY());
            }
            for (int j = 0; j <= owner.gridDivisionsY; j++) {
                float y = plot.y() + plot.height() * j / owner.gridDivisionsY;
                gridBuilder.moveTo(plot.x(), y);
                gridBuilder.lineTo(plot.maxX(), y);
            }
            canvas.strokePath(gridBuilder.build(), GRID_STROKE, gridBrush);

            if (owner.easingMode) {
                float y0 = owner.toScreenY(plot, 0f);
                float y1 = owner.toScreenY(plot, 1f);
                float x0 = owner.toScreenX(plot, 0f);
                float x1 = owner.toScreenX(plot, 1f);
                var refBrush = Brush.solid(p.borderStrong());
                if (owner.allowOvershoot) {
                    var ref = Path.builder();
                    ref.moveTo(plot.x(), y0);
                    ref.lineTo(plot.maxX(), y0);
                    ref.moveTo(plot.x(), y1);
                    ref.lineTo(plot.maxX(), y1);
                    canvas.strokePath(ref.build(), DASHED_REF_STROKE, refBrush);
                }
                var diag = Path.builder();
                diag.moveTo(x0, y0);
                diag.lineTo(x1, y1);
                canvas.strokePath(diag.build(), DASHED_REF_STROKE, gridBrush);
            }

            boolean disabled = owner.isEditingBlocked();
            var accent = disabled ? p.textDisabled() : p.accent();
            var accentBrush = Brush.solid(accent);
            var armBrush = Brush.solid(p.textSecondary());

            if (owner.easingMode) {
                paintEasingCurve(c, canvas, plot, accentBrush, armBrush, accent, p.surface(), p.textPrimary());
            } else {
                paintPiecewiseCurve(c, canvas, plot, accentBrush, armBrush, accent, p.surface(), p.textPrimary());
            }
            c.ring(canvas, box, 8f, null);
        }

        /// Paints the single-segment cubic Bezier easing curve and P1/P2 tangent arms.
        private static void paintEasingCurve(CurveCanvas c, Canvas canvas, Rect plot,
                                             Brush accentBrush, Brush armBrush,
                                             Color accent, Color surface, Color ink) {
            var owner = c.owner;
            var b = owner.bezierSource.peek();
            float sx0 = owner.toScreenX(plot, 0f);
            float sy0 = owner.toScreenY(plot, 0f);
            float sx1 = owner.toScreenX(plot, b.x1());
            float sy1 = owner.toScreenY(plot, b.y1());
            float sx2 = owner.toScreenX(plot, b.x2());
            float sy2 = owner.toScreenY(plot, b.y2());
            float sx3 = owner.toScreenX(plot, 1f);
            float sy3 = owner.toScreenY(plot, 1f);

            var curve = Path.builder();
            curve.moveTo(sx0, sy0);
            curve.cubicTo(sx1, sy1, sx2, sy2, sx3, sy3);
            canvas.strokePath(curve.build(), CURVE_STROKE, accentBrush);

            if (owner.showHandles) {
                var arms = Path.builder();
                arms.moveTo(sx0, sy0);
                arms.lineTo(sx1, sy1);
                arms.moveTo(sx3, sy3);
                arms.lineTo(sx2, sy2);
                canvas.strokePath(arms.build(), ARM_STROKE, armBrush);

                canvas.fillCircle(sx0, sy0, 3.5f, Brush.solid(ink));
                canvas.fillCircle(sx3, sy3, 3.5f, Brush.solid(ink));
                drawHandle(canvas, sx1, sy1, owner.selectedIndex == 0, accent, surface);
                drawHandle(canvas, sx2, sy2, owner.selectedIndex == 1, accent, surface);
            }
        }

        /// Paints the piecewise curve reusing scratch buffers and draws keyframes plus active tangent arms.
        private static void paintPiecewiseCurve(CurveCanvas c, Canvas canvas, Rect plot,
                                                Brush accentBrush, Brush armBrush,
                                                Color accent, Color surface, Color ink) {
            var owner = c.owner;
            var model = owner.modelSource.peek();
            float minT = model.minTime();
            float spanT = Math.max(1e-6f, model.maxTime() - minT);

            float[] xs = owner.sampleX;
            float[] ys = owner.sampleY;
            for (int i = 0; i <= SAMPLE_COUNT; i++) {
                float t = minT + (spanT * i) / SAMPLE_COUNT;
                xs[i] = owner.toScreenX(plot, t);
                ys[i] = owner.toScreenY(plot, model.sample(t));
            }
            var curve = Path.builder();
            curve.moveTo(xs[0], ys[0]);
            for (int i = 1; i <= SAMPLE_COUNT; i++) {
                curve.lineTo(xs[i], ys[i]);
            }
            canvas.strokePath(curve.build(), CURVE_STROKE, accentBrush);

            if (!owner.showHandles) return;
            var keys = model.keyframes();
            int sel = Math.clamp(owner.selectedIndex, 0, keys.size() - 1);
            var selKf = keys.get(sel);
            if (selKf.tangentMode() == CurveTangentMode.FREE_BEZIER
                    || selKf.tangentMode() == CurveTangentMode.BROKEN_BEZIER) {
                float kx = owner.toScreenX(plot, selKf.time());
                float ky = owner.toScreenY(plot, selKf.value());
                var arms = Path.builder();
                if (sel > 0) {
                    float ix = owner.toScreenX(plot, model.inHandleTime(sel));
                    float iy = owner.toScreenY(plot, model.inHandleValue(sel));
                    arms.moveTo(kx, ky);
                    arms.lineTo(ix, iy);
                    canvas.strokePath(arms.build(), ARM_STROKE, armBrush);
                    drawHandle(canvas, ix, iy, owner.selectedPiecewiseTarget == DragTarget.IN_TANGENT,
                            accent, surface);
                }
                if (sel < keys.size() - 1) {
                    var outArms = Path.builder();
                    float ox = owner.toScreenX(plot, model.outHandleTime(sel));
                    float oy = owner.toScreenY(plot, model.outHandleValue(sel));
                    outArms.moveTo(kx, ky);
                    outArms.lineTo(ox, oy);
                    canvas.strokePath(outArms.build(), ARM_STROKE, armBrush);
                    drawHandle(canvas, ox, oy, owner.selectedPiecewiseTarget == DragTarget.OUT_TANGENT,
                            accent, surface);
                }
            }
            for (int i = 0; i < keys.size(); i++) {
                var kf = keys.get(i);
                float kx = owner.toScreenX(plot, kf.time());
                float ky = owner.toScreenY(plot, kf.value());
                drawHandle(canvas, kx, ky, i == sel && owner.selectedPiecewiseTarget == DragTarget.KEYFRAME,
                        i == sel ? accent : ink, surface);
            }
        }

        /// Draws a crisp high-contrast circular handle marker.
        private static void drawHandle(Canvas canvas, float cx, float cy, boolean selected,
                                       Color accent, Color surface) {
            float r = selected ? HANDLE_RADIUS + 1f : HANDLE_RADIUS;
            canvas.fillCircle(cx, cy, r, Brush.solid(selected ? accent : surface));
            canvas.strokeCircle(cx, cy, r, selected ? 2f : 1.75f, Brush.solid(selected ? Color.WHITE : accent));
            if (selected) {
                canvas.strokeCircle(cx, cy, r + 1.5f, 1f, Brush.solid(accent));
            }
        }
    }

    /// On-demand animated motion preview bar that registers a ticker strictly during active playback.
    @NotNullByDefault
    static final class PreviewStrip extends ThemedControl<PreviewStrip> implements FrameTicker {
        /// Owning editor state.
        private final CurveEditorWidget owner;
        /// Monotonic start timestamp assigned on the first tick, or -1 before the first tick.
        private long startNanos = -1L;
        /// Non-reactive playback guard safe to clear during unmount reconciliation.
        private boolean playing;
        /// Current normalized animation time in {@code [0, 1]}.
        private float progress;

        /// Creates the passive preview track.
        PreviewStrip(CurveEditorWidget owner) {
            super(new PassiveBehavior(), new PreviewSkin());
            this.owner = owner;
            focusable(false);
            semanticName("Curve preview");
        }

        /// Registers the ticker on mount; {@link #isActive()} stays false until {@link #start()} is invoked.
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
        }

        /// Stops playback cleanly when detached without writing reactive signals during reconciliation.
        @Override
        protected void onUnmount() {
            playing = false;
            startNanos = -1L;
            super.onUnmount();
        }

        /// Starts a single preview playback run, snapping immediately under reduced motion.
        void start() {
            if (!isMounted() || isEffectivelyDisabled()
                    || !animationsEnabled() || theme().motion() == ThemeMotion.REDUCED) {
                playing = false;
                progress = 1f;
                owner.previewPlaying.set(false);
                markDirty(DirtyDomain.PAINT);
                return;
            }
            startNanos = -1L;
            progress = 0f;
            playing = true;
            owner.previewPlaying.set(true);
            runtime().notifyTickerActive();
            markDirty(DirtyDomain.PAINT);
        }

        /// Stops preview playback immediately and frees the ticker slot.
        void stop() {
            playing = false;
            startNanos = -1L;
            owner.previewPlaying.set(false);
            markDirty(DirtyDomain.PAINT);
        }

        /// Returns true strictly while preview playback is active and motion is enabled.
        @Override
        public boolean isActive() {
            return playing
                    && isMounted()
                    && !isEffectivelyDisabled()
                    && animationsEnabled()
                    && theme().motion() != ThemeMotion.REDUCED;
        }

        /// Advances the preview dot and automatically stops at completion.
        @Override
        public void tick(long timeNanos) {
            var guard = mountGuard();
            if (!isActive()) {
                playing = false;
                startNanos = -1L;
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    owner.previewPlaying.set(false);
                    markDirty(DirtyDomain.PAINT);
                });
                return;
            }
            if (startNanos < 0L) {
                startNanos = timeNanos;
            }
            float next = Math.clamp((timeNanos - startNanos) / (float) PREVIEW_DURATION_NANOS, 0f, 1f);
            progress = next;
            if (next >= 1f) {
                playing = false;
                startNanos = -1L;
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    owner.previewPlaying.set(false);
                    markDirty(DirtyDomain.PAINT);
                });
                return;
            }
            runtime().scheduleAfterCommit(() -> {
                if (!guard.isAlive()) return;
                markDirty(DirtyDomain.PAINT);
            });
        }

        /// No-op passive behavior for the preview track.
        @NotNullByDefault
        private static final class PassiveBehavior implements ControlBehavior<PreviewStrip> {}

        /// Paints the horizontal track and eased preview dot.
        @NotNullByDefault
        private static final class PreviewSkin implements ControlSkin<PreviewStrip> {
            /// Reserves a flexible horizontal strip matching compact control height.
            @Override
            public LayoutMetrics measure(PreviewStrip c, LayoutContext cx, BoxConstraints limits) {
                float preferred = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 160f;
                var size = limits.constrain(new Size(Math.max(48f, preferred), 24f));
                return LayoutMetrics.of(size.width(), size.height());
            }

            /// Draws the track rail and positioned dot reflecting {@code sampleNormalized(progress)}.
            @Override
            public void paint(PreviewStrip c, Canvas canvas, Rect box, float scale) {
                if (box.isEmpty()) return;
                var p = c.theme().palette();
                float trackH = 4f;
                float pad = 8f;
                float trackW = Math.max(1f, box.width() - pad * 2f);
                var rail = RoundedRect.of(box.x() + pad, box.centerY() - trackH * 0.5f, trackW, trackH, 2f);
                canvas.fillRoundedRect(rail, Brush.solid(p.surfaceActive()));
                float eased = c.owner.sampleNormalized(c.progress);
                float dotX = box.x() + pad + eased * trackW;
                canvas.fillCircle(dotX, box.centerY(), 6f, Brush.solid(p.accent()));
                canvas.strokeCircle(dotX, box.centerY(), 6f, 1.5f, Brush.solid(Color.WHITE));
            }
        }
    }
}
