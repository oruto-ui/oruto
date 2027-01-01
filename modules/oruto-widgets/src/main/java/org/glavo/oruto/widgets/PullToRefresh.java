package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.BooleanProp;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative pull-to-refresh container spec backed by {@link PullToRefreshWidget}.
@NotNullByDefault
public final class PullToRefresh extends AbstractWidgetSpec<PullToRefresh> {
    /// Controlled refreshing state signal.
    private final ReadableBooleanSignal refreshing;
    /// Refresh callback invoked when released past {@link #threshold}.
    private final Runnable onRefresh;
    /// Scrollable content spec.
    private final WidgetSpec content;
    /// Pull threshold in dp.
    private final float threshold;
    /// Maximum damped pull offset in dp.
    private final float maxPull;
    /// Optional static or reactive enabled override.
    private final @Nullable BooleanProp enabled;

    /// Constructs an immutable pull-to-refresh spec.
    private PullToRefresh(
            WidgetModifiers modifiers,
            ReadableBooleanSignal refreshing,
            Runnable onRefresh,
            WidgetSpec content,
            float threshold,
            float maxPull,
            @Nullable BooleanProp enabled
    ) {
        super(modifiers);
        this.refreshing = Objects.requireNonNull(refreshing, "refreshing");
        this.onRefresh = Objects.requireNonNull(onRefresh, "onRefresh");
        this.content = Objects.requireNonNull(content, "content");
        this.threshold = threshold;
        this.maxPull = maxPull;
        this.enabled = enabled;
    }

    /// Creates a pull-to-refresh spec wrapping {@code content}.
    public static PullToRefresh of(ReadableBooleanSignal refreshing, Runnable onRefresh, WidgetSpec content) {
        return new PullToRefresh(WidgetModifiers.EMPTY, refreshing, onRefresh, content,
                PullToRefreshWidget.DEFAULT_THRESHOLD, PullToRefreshWidget.DEFAULT_MAX_PULL, null);
    }

    /// Returns a copy with a custom pull threshold in dp.
    public PullToRefresh threshold(float dp) {
        return new PullToRefresh(modifiers, refreshing, onRefresh, content, dp, Math.max(maxPull, dp), enabled);
    }

    /// Returns a copy with a custom maximum damped pull offset in dp.
    public PullToRefresh maxPull(float dp) {
        return new PullToRefresh(modifiers, refreshing, onRefresh, content, threshold, dp, enabled);
    }

    /// Returns a copy enabling or disabling pull gestures statically.
    public PullToRefresh enabled(boolean value) {
        return new PullToRefresh(modifiers, refreshing, onRefresh, content, threshold, maxPull, BooleanProp.of(value));
    }

    /// Returns a copy binding pull gesture enablement to a reactive signal.
    public PullToRefresh enabled(ReadableBooleanSignal signal) {
        return new PullToRefresh(modifiers, refreshing, onRefresh, content, threshold, maxPull, BooleanProp.bind(signal));
    }

    /// Returns a copy carrying updated modifiers.
    @Override
    protected PullToRefresh withModifiers(WidgetModifiers next) {
        return new PullToRefresh(next, refreshing, onRefresh, content, threshold, maxPull, enabled);
    }

    /// Materializes a fresh {@link PullToRefreshWidget}.
    @Override
    protected Widget createWidget() {
        var widget = PullToRefreshWidget.of(refreshing, onRefresh, content.materialize())
                .threshold(threshold)
                .maxPull(maxPull);
        if (enabled != null) {
            enabled.apply(widget, widget::enabled);
        }
        return widget;
    }
}
