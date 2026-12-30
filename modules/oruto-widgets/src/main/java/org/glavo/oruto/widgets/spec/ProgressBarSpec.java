package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.ProgressBar;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ProgressBar}.
@NotNullByDefault
public final class ProgressBarSpec extends AbstractWidgetSpec<ProgressBarSpec> {
    /// Indeterminate singleton.
    public static final ProgressBarSpec INDETERMINATE = new ProgressBarSpec(WidgetModifiers.EMPTY, true, 0f, null);

    /// Whether the progress bar is indeterminate.
    private final boolean indeterminate;
    /// Static normalized progress in {@code [0, 1]}.
    private final float value;
    /// Optional reactive normalized progress signal.
    private final @Nullable ReadableFloatSignal signal;

    /// Constructs a progress bar spec.
    private ProgressBarSpec(WidgetModifiers modifiers, boolean indeterminate, float value,
                            @Nullable ReadableFloatSignal signal) {
        super(modifiers);
        this.indeterminate = indeterminate;
        this.value = value;
        this.signal = signal;
    }

    /// Creates a determinate progress bar spec with static {@code value}.
    public static ProgressBarSpec of(float value) {
        return new ProgressBarSpec(WidgetModifiers.EMPTY, false, value, null);
    }

    /// Creates a reactive determinate progress bar spec bound to {@code signal}.
    public static ProgressBarSpec of(ReadableFloatSignal signal) {
        return new ProgressBarSpec(WidgetModifiers.EMPTY, false, 0f, Objects.requireNonNull(signal, "signal"));
    }

    /// Returns an indeterminate progress bar spec.
    public static ProgressBarSpec indeterminate() {
        return INDETERMINATE;
    }

    @Override
    protected ProgressBarSpec withModifiers(WidgetModifiers next) {
        return new ProgressBarSpec(next, indeterminate, value, signal);
    }

    @Override
    protected Widget createWidget() {
        if (indeterminate) return ProgressBar.indeterminate();
        return signal != null ? ProgressBar.controlled(signal) : ProgressBar.of(value);
    }
}
