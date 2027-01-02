package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link CurveEditorWidget} supporting easing and piecewise modes.
@NotNullByDefault
public final class CurveEditor extends AbstractWidgetSpec<CurveEditor> {
    /// True for single-segment cubic Bezier easing mode; false for multi-keyframe piecewise mode.
    private final boolean easingMode;
    /// Initial easing curve when uncontrolled.
    private final @Nullable CompositionCurve.CubicBezier initialBezier;
    /// Controlled easing curve signal.
    private final @Nullable ReadableSignal<CompositionCurve.CubicBezier> bezierSource;
    /// Easing change listener.
    private final @Nullable Consumer<CompositionCurve.CubicBezier> onBezierChange;
    /// Easing atomic commit listener.
    private final @Nullable Consumer<CompositionCurve.CubicBezier> onBezierCommit;
    /// Initial piecewise curve when uncontrolled.
    private final @Nullable CurveModel initialModel;
    /// Controlled piecewise curve signal.
    private final @Nullable ReadableSignal<CurveModel> modelSource;
    /// Piecewise change listener.
    private final @Nullable Consumer<CurveModel> onModelChange;
    /// Piecewise atomic commit listener.
    private final @Nullable Consumer<CurveModel> onModelCommit;
    /// Optional preset list overriding {@link CurvePreset#STANDARD_PRESETS}.
    private final @Nullable @Unmodifiable List<CurvePreset> presets;
    /// Optional overshoot Y-range toggle.
    private final @Nullable Boolean allowOvershoot;
    /// Optional horizontal grid division count.
    private final @Nullable Integer gridDivisionsX;
    /// Optional vertical grid division count.
    private final @Nullable Integer gridDivisionsY;
    /// Optional default snap-to-grid toggle.
    private final @Nullable Boolean snapToGrid;
    /// Optional handle visibility toggle.
    private final @Nullable Boolean showHandles;
    /// Optional animated preview play button toggle.
    private final @Nullable Boolean showPreviewPlayButton;
    /// Optional read-only toggle.
    private final @Nullable Boolean readOnly;

    /// Full immutable constructor.
    private CurveEditor(
            WidgetModifiers modifiers,
            boolean easingMode,
            @Nullable CompositionCurve.CubicBezier initialBezier,
            @Nullable ReadableSignal<CompositionCurve.CubicBezier> bezierSource,
            @Nullable Consumer<CompositionCurve.CubicBezier> onBezierChange,
            @Nullable Consumer<CompositionCurve.CubicBezier> onBezierCommit,
            @Nullable CurveModel initialModel,
            @Nullable ReadableSignal<CurveModel> modelSource,
            @Nullable Consumer<CurveModel> onModelChange,
            @Nullable Consumer<CurveModel> onModelCommit,
            @Nullable @Unmodifiable List<CurvePreset> presets,
            @Nullable Boolean allowOvershoot,
            @Nullable Integer gridDivisionsX,
            @Nullable Integer gridDivisionsY,
            @Nullable Boolean snapToGrid,
            @Nullable Boolean showHandles,
            @Nullable Boolean showPreviewPlayButton,
            @Nullable Boolean readOnly
    ) {
        super(modifiers);
        this.easingMode = easingMode;
        this.initialBezier = initialBezier;
        this.bezierSource = bezierSource;
        this.onBezierChange = onBezierChange;
        this.onBezierCommit = onBezierCommit;
        this.initialModel = initialModel;
        this.modelSource = modelSource;
        this.onModelChange = onModelChange;
        this.onModelCommit = onModelCommit;
        this.presets = presets;
        this.allowOvershoot = allowOvershoot;
        this.gridDivisionsX = gridDivisionsX;
        this.gridDivisionsY = gridDivisionsY;
        this.snapToGrid = snapToGrid;
        this.showHandles = showHandles;
        this.showPreviewPlayButton = showPreviewPlayButton;
        this.readOnly = readOnly;
    }

    /// Creates a controlled single-segment cubic Bezier easing editor.
    public static CurveEditor easing(ReadableSignal<CompositionCurve.CubicBezier> curve,
                                     Consumer<CompositionCurve.CubicBezier> onChange) {
        return new CurveEditor(WidgetModifiers.EMPTY, true, null,
                Objects.requireNonNull(curve, "curve"), Objects.requireNonNull(onChange, "onChange"), null,
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an uncontrolled single-segment cubic Bezier easing editor seeded with {@code initial}.
    public static CurveEditor easing(CompositionCurve.CubicBezier initial) {
        return new CurveEditor(WidgetModifiers.EMPTY, true, Objects.requireNonNull(initial, "initial"),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled multi-keyframe piecewise curve editor.
    public static CurveEditor piecewise(ReadableSignal<CurveModel> curve,
                                        Consumer<CurveModel> onChange) {
        return new CurveEditor(WidgetModifiers.EMPTY, false, null, null, null, null,
                null, Objects.requireNonNull(curve, "curve"), Objects.requireNonNull(onChange, "onChange"), null,
                null, null, null, null, null, null, null, null);
    }

    /// Creates an uncontrolled multi-keyframe piecewise curve editor seeded with {@code initial}.
    public static CurveEditor piecewise(CurveModel initial) {
        return new CurveEditor(WidgetModifiers.EMPTY, false, null, null, null, null,
                Objects.requireNonNull(initial, "initial"), null, null, null,
                null, null, null, null, null, null, null, null);
    }

    @Override
    protected CurveEditor withModifiers(WidgetModifiers next) {
        return new CurveEditor(next, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, onModelCommit, presets, allowOvershoot,
                gridDivisionsX, gridDivisionsY, snapToGrid, showHandles, showPreviewPlayButton, readOnly);
    }

    /// Returns a copy replacing the preset list; pass an empty list to hide the preset selector.
    public CurveEditor presets(List<CurvePreset> presets) {
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, onModelCommit,
                List.copyOf(Objects.requireNonNull(presets, "presets")), allowOvershoot,
                gridDivisionsX, gridDivisionsY, snapToGrid, showHandles, showPreviewPlayButton, readOnly);
    }

    /// Returns a copy toggling padded {@code [-0.35, 1.35]} overshoot range in easing mode.
    public CurveEditor allowOvershoot(boolean enabled) {
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, onModelCommit, presets, enabled,
                gridDivisionsX, gridDivisionsY, snapToGrid, showHandles, showPreviewPlayButton, readOnly);
    }

    /// Returns a copy setting grid subdivision counts along both axes.
    public CurveEditor gridDivisions(int xDivs, int yDivs) {
        if (xDivs < 1 || yDivs < 1) {
            throw new IllegalArgumentException("Grid divisions must be at least 1");
        }
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, onModelCommit, presets, allowOvershoot,
                xDivs, yDivs, snapToGrid, showHandles, showPreviewPlayButton, readOnly);
    }

    /// Returns a copy toggling default grid snapping during drags.
    public CurveEditor snapToGrid(boolean enabled) {
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, onModelCommit, presets, allowOvershoot,
                gridDivisionsX, gridDivisionsY, enabled, showHandles, showPreviewPlayButton, readOnly);
    }

    /// Returns a copy toggling visibility of tangent arms and control handles.
    public CurveEditor showHandles(boolean visible) {
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, onModelCommit, presets, allowOvershoot,
                gridDivisionsX, gridDivisionsY, snapToGrid, visible, showPreviewPlayButton, readOnly);
    }

    /// Returns a copy toggling the on-demand motion preview button and track.
    public CurveEditor showPreviewPlayButton(boolean visible) {
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, onModelCommit, presets, allowOvershoot,
                gridDivisionsX, gridDivisionsY, snapToGrid, showHandles, visible, readOnly);
    }

    /// Returns a copy setting the atomic commit listener for easing mode.
    public CurveEditor onCommit(@Nullable Consumer<CompositionCurve.CubicBezier> listener) {
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, listener,
                initialModel, modelSource, onModelChange, onModelCommit, presets, allowOvershoot,
                gridDivisionsX, gridDivisionsY, snapToGrid, showHandles, showPreviewPlayButton, readOnly);
    }

    /// Returns a copy setting the atomic commit listener for piecewise mode.
    public CurveEditor onCommitModel(@Nullable Consumer<CurveModel> listener) {
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, listener, presets, allowOvershoot,
                gridDivisionsX, gridDivisionsY, snapToGrid, showHandles, showPreviewPlayButton, readOnly);
    }

    /// Returns a copy toggling read-only presentation.
    public CurveEditor readOnly(boolean enabled) {
        return new CurveEditor(modifiers, easingMode, initialBezier, bezierSource, onBezierChange, onBezierCommit,
                initialModel, modelSource, onModelChange, onModelCommit, presets, allowOvershoot,
                gridDivisionsX, gridDivisionsY, snapToGrid, showHandles, showPreviewPlayButton, enabled);
    }

    @Override
    protected Widget createWidget() {
        CurveEditorWidget widget;
        if (easingMode) {
            widget = bezierSource != null
                    ? CurveEditorWidget.easing(bezierSource, Objects.requireNonNull(onBezierChange))
                    : CurveEditorWidget.easing(Objects.requireNonNull(initialBezier));
            if (onBezierCommit != null) widget.onCommit(onBezierCommit);
        } else {
            widget = modelSource != null
                    ? CurveEditorWidget.piecewise(modelSource, Objects.requireNonNull(onModelChange))
                    : CurveEditorWidget.piecewise(Objects.requireNonNull(initialModel));
            if (onModelCommit != null) widget.onCommitModel(onModelCommit);
        }
        if (presets != null) widget.presets(presets);
        if (allowOvershoot != null) widget.allowOvershoot(allowOvershoot);
        if (gridDivisionsX != null && gridDivisionsY != null) widget.gridDivisions(gridDivisionsX, gridDivisionsY);
        if (snapToGrid != null) widget.snapToGrid(snapToGrid);
        if (showHandles != null) widget.showHandles(showHandles);
        if (showPreviewPlayButton != null) widget.showPreviewPlayButton(showPreviewPlayButton);
        if (readOnly != null) widget.readOnly(readOnly);
        return widget;
    }
}
