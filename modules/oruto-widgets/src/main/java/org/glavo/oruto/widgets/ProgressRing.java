package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ProgressRingWidget}.
@NotNullByDefault
public final class ProgressRing extends AbstractWidgetSpec<ProgressRing> {
    /// Indeterminate singleton with default styling.
    public static final ProgressRing INDETERMINATE = new ProgressRing(
            WidgetModifiers.EMPTY, true, 0f, null, ControlSize.M, Float.NaN, Float.NaN, true, Tone.ACCENT, null, null);

    /// Whether the ring spins indefinitely.
    private final boolean indeterminate;
    /// Static normalized progress in {@code [0, 1]}.
    private final float value;
    /// Optional external reactive progress signal.
    private final @Nullable ReadableFloatSignal signal;
    /// Standard size preset.
    private final ControlSize size;
    /// Optional explicit outer diameter override.
    private final float diameter;
    /// Optional explicit stroke width override.
    private final float strokeWidth;
    /// Whether the background circular track is visible.
    private final boolean trackVisible;
    /// Semantic tone tinting the active arc.
    private final Tone tone;
    /// Optional accessible label.
    private final @Nullable String label;
    /// Optional centered content specification.
    private final @Nullable WidgetSpec center;

    /// Full immutable constructor.
    private ProgressRing(
            WidgetModifiers modifiers,
            boolean indeterminate,
            float value,
            @Nullable ReadableFloatSignal signal,
            ControlSize size,
            float diameter,
            float strokeWidth,
            boolean trackVisible,
            Tone tone,
            @Nullable String label,
            @Nullable WidgetSpec center
    ) {
        super(modifiers);
        this.indeterminate = indeterminate;
        this.value = value;
        this.signal = signal;
        this.size = Objects.requireNonNull(size, "size");
        this.diameter = diameter;
        this.strokeWidth = strokeWidth;
        this.trackVisible = trackVisible;
        this.tone = Objects.requireNonNull(tone, "tone");
        this.label = label;
        this.center = center;
    }

    /// Creates a determinate progress ring with static progress in {@code [0, 1]}.
    public static ProgressRing of(float value) {
        return new ProgressRing(WidgetModifiers.EMPTY, false, value, null, ControlSize.M,
                Float.NaN, Float.NaN, true, Tone.ACCENT, null, null);
    }

    /// Creates a determinate progress ring observing {@code signal}.
    public static ProgressRing controlled(ReadableFloatSignal signal) {
        return new ProgressRing(WidgetModifiers.EMPTY, false, 0f, Objects.requireNonNull(signal, "signal"),
                ControlSize.M, Float.NaN, Float.NaN, true, Tone.ACCENT, null, null);
    }

    /// Returns an indeterminate spinning progress ring specification.
    public static ProgressRing indeterminate() {
        return INDETERMINATE;
    }

    @Override
    protected ProgressRing withModifiers(WidgetModifiers next) {
        return new ProgressRing(next, indeterminate, value, signal, size, diameter, strokeWidth,
                trackVisible, tone, label, center);
    }

    /// Returns a copy with the specified standard size preset.
    public ProgressRing size(ControlSize value) {
        return new ProgressRing(modifiers, indeterminate, this.value, signal,
                Objects.requireNonNull(value, "value"), diameter, strokeWidth, trackVisible, tone, label, center);
    }

    /// Returns a copy with an explicit outer diameter in logical dp.
    public ProgressRing diameter(float value) {
        return new ProgressRing(modifiers, indeterminate, this.value, signal,
                size, value, strokeWidth, trackVisible, tone, label, center);
    }

    /// Returns a copy with an explicit stroke width in logical dp.
    public ProgressRing strokeWidth(float value) {
        return new ProgressRing(modifiers, indeterminate, this.value, signal,
                size, diameter, value, trackVisible, tone, label, center);
    }

    /// Returns a copy toggling visibility of the background circular track.
    public ProgressRing trackVisible(boolean value) {
        return new ProgressRing(modifiers, indeterminate, this.value, signal,
                size, diameter, strokeWidth, value, tone, label, center);
    }

    /// Returns a copy with the specified semantic tone.
    public ProgressRing tone(Tone value) {
        return new ProgressRing(modifiers, indeterminate, this.value, signal,
                size, diameter, strokeWidth, trackVisible, Objects.requireNonNull(value, "value"), label, center);
    }

    /// Returns a copy with an accessible label.
    public ProgressRing label(@Nullable String value) {
        return new ProgressRing(modifiers, indeterminate, this.value, signal,
                size, diameter, strokeWidth, trackVisible, tone, value, center);
    }

    /// Returns a copy displaying {@code content} centered inside the ring.
    public ProgressRing center(@Nullable WidgetSpec content) {
        return centerContent(content);
    }

    /// Returns a copy displaying {@code content} centered inside the ring (matches {@link ProgressRingWidget#centerContent}).
    public ProgressRing centerContent(@Nullable WidgetSpec content) {
        return new ProgressRing(modifiers, indeterminate, value, signal,
                size, diameter, strokeWidth, trackVisible, tone, label, content);
    }

    @Override
    protected Widget createWidget() {
        var ring = indeterminate
                ? ProgressRingWidget.indeterminate()
                : signal != null ? ProgressRingWidget.controlled(signal) : ProgressRingWidget.of(value);
        ring.size(size)
                .diameter(diameter)
                .strokeWidth(strokeWidth)
                .trackVisible(trackVisible)
                .tone(tone);
        if (label != null) ring.label(label);
        if (center != null) ring.centerContent(center);
        return ring;
    }
}
