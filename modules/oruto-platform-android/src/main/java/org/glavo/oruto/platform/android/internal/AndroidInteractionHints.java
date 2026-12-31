package org.glavo.oruto.platform.android.internal;

import java.time.Duration;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stores live Android interaction hints and notifies observers on the platform thread.
@NotNullByDefault
public final class AndroidInteractionHints implements InteractionHintsCapability {
    /// Most recent interaction hints snapshot.
    private InteractionHints current;
    /// Active listener registered by `WindowHostSession`.
    private @Nullable Consumer<InteractionHints> listener;

    /// Initializes the snapshot from the Activity bridge.
    public AndroidInteractionHints(InteractionHints initial) {
        this.current = initial;
    }

    /// Maps Android `ViewConfiguration` pixel/ms metrics into logical {@link InteractionHints}.
    public static InteractionHints fromViewConfiguration(int doubleTapTimeoutMs, float scaledTouchSlopPx,
                                                         float scaledDoubleTapSlopPx, int longPressTimeoutMs,
                                                         float density) {
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 1f;
        Duration doubleClick = doubleTapTimeoutMs > 0
                ? InteractionHints.clampDoubleClickInterval(Duration.ofMillis(doubleTapTimeoutMs))
                : InteractionHints.DEFAULT.doubleClickInterval();
        float touchDragDp = InteractionHints.clampDistanceDp(
                scaledTouchSlopPx / safeDensity, InteractionHints.DEFAULT.touchDragDistanceDp());
        float touchDoubleClickDp = InteractionHints.clampDistanceDp(
                scaledDoubleTapSlopPx / safeDensity, InteractionHints.DEFAULT.touchDoubleClickDistanceDp());
        Duration longPress = longPressTimeoutMs > 0
                ? Duration.ofMillis(longPressTimeoutMs)
                : InteractionHints.DEFAULT.longPressDuration();
        return InteractionHints.DEFAULT
                .withDoubleClickInterval(doubleClick)
                .withTouchDragDistanceDp(touchDragDp)
                .withTouchDoubleClickDistanceDp(touchDoubleClickDp)
                .withLongPressDuration(longPress);
    }

    /// Returns the most recent interaction hints snapshot.
    @Override
    public InteractionHints currentHints() {
        return current;
    }

    /// Installs or clears the interaction-hints listener.
    @Override
    public void setListener(@Nullable Consumer<InteractionHints> next) {
        listener = next;
    }

    /// Updates the snapshot and notifies the listener when a preference changed.
    public void update(InteractionHints next) {
        if (current.equals(next)) return;
        current = next;
        if (listener != null) listener.accept(next);
    }
}
