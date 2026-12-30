package org.glavo.oruto.widgets;

import java.util.Objects;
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
    public static final ProgressBar INDETERMINATE = new ProgressBar(WidgetModifiers.EMPTY, true, 0f, null);

    /// Whether the progress bar is indeterminate.
    private final boolean indeterminate;
    /// Static normalized progress in {@code [0, 1]}.
    private final float value;
    /// Optional reactive normalized progress signal.
    private final @Nullable ReadableFloatSignal signal;

    /// Constructs a progress bar spec.
    private ProgressBar(WidgetModifiers modifiers, boolean indeterminate, float value,
                            @Nullable ReadableFloatSignal signal) {
        super(modifiers);
        this.indeterminate = indeterminate;
        this.value = value;
        this.signal = signal;
    }

    /// Creates a determinate progress bar spec with static {@code value}.
    public static ProgressBar of(float value) {
        return new ProgressBar(WidgetModifiers.EMPTY, false, value, null);
    }

    /// Creates a reactive determinate progress bar spec bound to {@code signal}.
    public static ProgressBar of(ReadableFloatSignal signal) {
        return new ProgressBar(WidgetModifiers.EMPTY, false, 0f, Objects.requireNonNull(signal, "signal"));
    }

    /// Returns an indeterminate progress bar spec.
    public static ProgressBar indeterminate() {
        return INDETERMINATE;
    }

    @Override
    protected ProgressBar withModifiers(WidgetModifiers next) {
        return new ProgressBar(next, indeterminate, value, signal);
    }

    @Override
    protected Widget createWidget() {
        if (indeterminate) return ProgressBarWidget.indeterminate();
        return signal != null ? ProgressBarWidget.controlled(signal) : ProgressBarWidget.of(value);
    }
}
