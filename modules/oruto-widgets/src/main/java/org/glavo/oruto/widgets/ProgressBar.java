package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ProgressBarWidget}.
@NotNullByDefault
public final class ProgressBar extends AbstractWidgetSpec<ProgressBar> {
    /// Indeterminate singleton.
    public static final ProgressBar INDETERMINATE = new ProgressBar(WidgetModifiers.EMPTY, true, 0f, null, null);

    /// Whether the progress bar is indeterminate.
    private final boolean indeterminate;
    /// Static normalized progress in {@code [0, 1]}.
    private final float value;
    /// Optional reactive normalized float progress signal.
    private final @Nullable ReadableFloatSignal floatSignal;
    /// Optional reactive normalized double progress signal.
    private final @Nullable ReadableDoubleSignal doubleSignal;

    /// Constructs a progress bar spec.
    private ProgressBar(WidgetModifiers modifiers, boolean indeterminate, float value,
                        @Nullable ReadableFloatSignal floatSignal,
                        @Nullable ReadableDoubleSignal doubleSignal) {
        super(modifiers);
        this.indeterminate = indeterminate;
        this.value = value;
        this.floatSignal = floatSignal;
        this.doubleSignal = doubleSignal;
    }

    /// Creates a determinate progress bar spec with static float {@code value}.
    public static ProgressBar of(float value) {
        return new ProgressBar(WidgetModifiers.EMPTY, false, value, null, null);
    }

    /// Creates a determinate progress bar spec with static double {@code value}.
    public static ProgressBar of(double value) {
        return of((float) value);
    }

    /// Creates a reactive determinate progress bar spec bound to a float {@code signal}.
    public static ProgressBar of(ReadableFloatSignal signal) {
        return new ProgressBar(WidgetModifiers.EMPTY, false, 0f, Objects.requireNonNull(signal, "signal"), null);
    }

    /// Creates a reactive determinate progress bar spec bound to a double {@code signal}.
    public static ProgressBar of(ReadableDoubleSignal signal) {
        return new ProgressBar(WidgetModifiers.EMPTY, false, 0f, null, Objects.requireNonNull(signal, "signal"));
    }

    /// Alias matching {@link ProgressRing#controlled(ReadableFloatSignal)} and {@link ProgressBarWidget#controlled(ReadableFloatSignal)}.
    public static ProgressBar controlled(ReadableFloatSignal signal) {
        return of(signal);
    }

    /// Alias for {@link #of(ReadableDoubleSignal)}.
    public static ProgressBar controlled(ReadableDoubleSignal signal) {
        return of(signal);
    }

    /// Returns an indeterminate progress bar spec.
    public static ProgressBar indeterminate() {
        return INDETERMINATE;
    }

    @Override
    protected ProgressBar withModifiers(WidgetModifiers next) {
        return new ProgressBar(next, indeterminate, value, floatSignal, doubleSignal);
    }

    @Override
    protected Widget createWidget() {
        if (indeterminate) return ProgressBarWidget.indeterminate();
        if (floatSignal != null) return ProgressBarWidget.controlled(floatSignal);
        if (doubleSignal != null) {
            var d = doubleSignal;
            return ProgressBarWidget.controlled(new ReadableFloatSignal() {
                @Override public float get() { return (float) d.get(); }
                @Override public float peek() { return (float) d.peek(); }
            });
        }
        return ProgressBarWidget.of(value);
    }
}
