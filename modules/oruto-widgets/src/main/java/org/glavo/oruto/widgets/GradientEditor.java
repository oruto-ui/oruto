package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link GradientEditorWidget}.
@NotNullByDefault
public final class GradientEditor extends AbstractWidgetSpec<GradientEditor> {
    /// Initial stops when uncontrolled.
    private final @Nullable @Unmodifiable List<ColorStop> initialStops;
    /// Optional controlled stop list signal.
    private final @Nullable ReadableSignal<@Unmodifiable List<ColorStop>> stopsSource;
    /// Optional live stop change callback.
    private final @Nullable Consumer<@Unmodifiable List<ColorStop>> onChange;
    /// Optional atomic commit callback.
    private final @Nullable Consumer<@Unmodifiable List<ColorStop>> onCommit;
    /// Optional fixed interpolation space.
    private final @Nullable GradientInterpolation interpolation;
    /// Optional controlled interpolation signal.
    private final @Nullable ReadableSignal<GradientInterpolation> interpolationSource;
    /// Optional interpolation change callback.
    private final @Nullable Consumer<GradientInterpolation> onInterpolationChange;
    /// Optional alpha checkerboard toggle.
    private final @Nullable Boolean showAlpha;
    /// Optional inspector row toggle.
    private final @Nullable Boolean showInspectorRow;
    /// Optional add/remove stop toggle.
    private final @Nullable Boolean allowAddRemove;
    /// Optional presets overriding {@link GradientPreset#STANDARD_PRESETS}.
    private final @Nullable @Unmodifiable List<GradientPreset> presets;
    /// Optional read-only toggle.
    private final @Nullable Boolean readOnly;

    /// Full immutable constructor.
    private GradientEditor(
            WidgetModifiers modifiers,
            @Nullable @Unmodifiable List<ColorStop> initialStops,
            @Nullable ReadableSignal<@Unmodifiable List<ColorStop>> stopsSource,
            @Nullable Consumer<@Unmodifiable List<ColorStop>> onChange,
            @Nullable Consumer<@Unmodifiable List<ColorStop>> onCommit,
            @Nullable GradientInterpolation interpolation,
            @Nullable ReadableSignal<GradientInterpolation> interpolationSource,
            @Nullable Consumer<GradientInterpolation> onInterpolationChange,
            @Nullable Boolean showAlpha,
            @Nullable Boolean showInspectorRow,
            @Nullable Boolean allowAddRemove,
            @Nullable @Unmodifiable List<GradientPreset> presets,
            @Nullable Boolean readOnly
    ) {
        super(modifiers);
        this.initialStops = initialStops;
        this.stopsSource = stopsSource;
        this.onChange = onChange;
        this.onCommit = onCommit;
        this.interpolation = interpolation;
        this.interpolationSource = interpolationSource;
        this.onInterpolationChange = onInterpolationChange;
        this.showAlpha = showAlpha;
        this.showInspectorRow = showInspectorRow;
        this.allowAddRemove = allowAddRemove;
        this.presets = presets;
        this.readOnly = readOnly;
    }

    /// Creates an uncontrolled gradient editor seeded with {@code initialStops}.
    public static GradientEditor of(List<ColorStop> initialStops) {
        return new GradientEditor(WidgetModifiers.EMPTY,
                List.copyOf(Objects.requireNonNull(initialStops, "initialStops")),
                null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled gradient editor bound directly to {@code stops}.
    public static GradientEditor controlled(
            ReadableSignal<@Unmodifiable List<ColorStop>> stops,
            Consumer<@Unmodifiable List<ColorStop>> onChange
    ) {
        return new GradientEditor(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(stops, "stops"),
                Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected GradientEditor withModifiers(WidgetModifiers next) {
        return new GradientEditor(next, initialStops, stopsSource, onChange, onCommit,
                interpolation, interpolationSource, onInterpolationChange,
                showAlpha, showInspectorRow, allowAddRemove, presets, readOnly);
    }

    /// Returns a copy setting the initial interpolation working space.
    public GradientEditor interpolation(GradientInterpolation interpolation) {
        return new GradientEditor(modifiers, initialStops, stopsSource, onChange, onCommit,
                Objects.requireNonNull(interpolation, "interpolation"), null, null,
                showAlpha, showInspectorRow, allowAddRemove, presets, readOnly);
    }

    /// Returns a copy binding the interpolation working space to an external signal.
    public GradientEditor controlledInterpolation(
            ReadableSignal<GradientInterpolation> source,
            Consumer<GradientInterpolation> onInterpolationChange
    ) {
        return new GradientEditor(modifiers, initialStops, stopsSource, onChange, onCommit,
                null, Objects.requireNonNull(source, "source"),
                Objects.requireNonNull(onInterpolationChange, "onInterpolationChange"),
                showAlpha, showInspectorRow, allowAddRemove, presets, readOnly);
    }

    /// Returns a copy toggling alpha checkerboard rendering and alpha color editing.
    public GradientEditor showAlpha(boolean enabled) {
        return new GradientEditor(modifiers, initialStops, stopsSource, onChange, onCommit,
                interpolation, interpolationSource, onInterpolationChange,
                enabled, showInspectorRow, allowAddRemove, presets, readOnly);
    }

    /// Returns a copy toggling the stop inspector row (swatch popover, offset field, delete, reverse, distribute).
    public GradientEditor showInspectorRow(boolean visible) {
        return new GradientEditor(modifiers, initialStops, stopsSource, onChange, onCommit,
                interpolation, interpolationSource, onInterpolationChange,
                showAlpha, visible, allowAddRemove, presets, readOnly);
    }

    /// Returns a copy toggling stop insertion and removal (always preserving at least 2 stops).
    public GradientEditor allowAddRemove(boolean enabled) {
        return new GradientEditor(modifiers, initialStops, stopsSource, onChange, onCommit,
                interpolation, interpolationSource, onInterpolationChange,
                showAlpha, showInspectorRow, enabled, presets, readOnly);
    }

    /// Returns a copy replacing selectable gradient presets; pass an empty list to hide presets.
    public GradientEditor presets(List<GradientPreset> presets) {
        return new GradientEditor(modifiers, initialStops, stopsSource, onChange, onCommit,
                interpolation, interpolationSource, onInterpolationChange,
                showAlpha, showInspectorRow, allowAddRemove,
                List.copyOf(Objects.requireNonNull(presets, "presets")), readOnly);
    }

    /// Returns a copy setting the atomic commit listener fired on gesture completion.
    public GradientEditor onCommit(@Nullable Consumer<@Unmodifiable List<ColorStop>> listener) {
        return new GradientEditor(modifiers, initialStops, stopsSource, onChange, listener,
                interpolation, interpolationSource, onInterpolationChange,
                showAlpha, showInspectorRow, allowAddRemove, presets, readOnly);
    }

    /// Returns a copy toggling read-only presentation.
    public GradientEditor readOnly(boolean enabled) {
        return new GradientEditor(modifiers, initialStops, stopsSource, onChange, onCommit,
                interpolation, interpolationSource, onInterpolationChange,
                showAlpha, showInspectorRow, allowAddRemove, presets, enabled);
    }

    @Override
    protected Widget createWidget() {
        GradientEditorWidget widget = stopsSource != null
                ? GradientEditorWidget.controlled(stopsSource, Objects.requireNonNull(onChange))
                : GradientEditorWidget.of(Objects.requireNonNull(initialStops));
        if (stopsSource == null && onChange != null) widget.onChange(onChange);
        if (interpolationSource != null) {
            widget.controlledInterpolation(interpolationSource, Objects.requireNonNull(onInterpolationChange));
        } else if (interpolation != null) {
            widget.interpolation(interpolation);
        }
        if (showAlpha != null) widget.showAlpha(showAlpha);
        if (showInspectorRow != null) widget.showInspectorRow(showInspectorRow);
        if (allowAddRemove != null) widget.allowAddRemove(allowAddRemove);
        if (presets != null) widget.presets(presets);
        if (onCommit != null) widget.onCommit(onCommit);
        if (readOnly != null) widget.readOnly(readOnly);
        return widget;
    }
}
