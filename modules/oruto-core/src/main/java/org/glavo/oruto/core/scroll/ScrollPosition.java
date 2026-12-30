package org.glavo.oruto.core.scroll;

import java.time.Duration;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One logical axis of a viewport, in double-precision logical pixels.
@NotNullByDefault
public interface ScrollPosition {
    /// Direction of travel.
    ScrollAxis axis();

    /// Returns the widget owning this scroll position, or {@code null} when standalone.
    default @Nullable Widget ownerWidget() { return null; }

    /// Current logical offset, independent of the placement origin.
    double offset();

    /// Signed visual displacement beyond the logical boundary.
    default double overscroll() { return 0; }

    /// Absolute offset including boundary stretch.
    default double visualOffset() { return offset() + overscroll(); }

    /// Animates a finite seek or jumps immediately on positions without animation support.
    default void animateTo(double offset, Duration duration) {
        AxisScrollPosition.checkAnimation(offset, duration);
        jumpTo(offset);
    }

    /// Lower travel limit.
    double minScrollExtent();

    /// Upper travel limit.
    double maxScrollExtent();

    /// Visible length.
    double viewportExtent();

    /// Total document length.
    double contentExtent();

    /// Reads the current position, including in-progress layout adjustments.
    default ScrollMetrics metrics() {
        return new ScrollMetrics(offset(), minScrollExtent(), maxScrollExtent(), viewportExtent(), contentExtent());
    }

    /// Seeks using the viewport's programmatic positioning rules.
    void jumpTo(double offset);

    /// Applies bounded movement and returns the unused part of a finite delta.
    default double consumeDelta(double delta) {
        if (!Double.isFinite(delta)) throw new IllegalArgumentException("Nonfinite scroll delta");
        double previous = offset();
        double min = minScrollExtent(), max = maxScrollExtent();
        if (delta == 0 || delta < 0 && previous <= min || delta > 0 && previous >= max) return delta;
        double next = Math.clamp(previous + delta, min, max);
        if (next == previous) return delta;
        jumpTo(next);
        return delta - (offset() - previous);
    }

    /// Whether any movement was consumed.
    default boolean scrollBy(double delta) { return consumeDelta(delta) != delta; }

    /// Reactive snapshot with layout adjustments published after commit.
    ReadableSignal<ScrollMetrics> metricsSignal();

    /// Projects live scroll metrics into a deduplicated signal updating only on distinct values.
    default <T> ReadableSignal<T> deriveGeometry(EffectScope scope, Function<ScrollMetrics, T> transform) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(transform, "transform");
        var source = metricsSignal();
        Signal<T> out = Signal.of(transform.apply(source.peek()));
        scope.effect(() -> {
            T next = transform.apply(source.get());
            if (!Objects.equals(next, out.peek())) {
                out.set(next);
            }
        });
        return out;
    }

    /// Invokes {@code onChange(previous, next)} only when the projected value changes after the initial seed.
    default <T> void onGeometryChange(EffectScope scope, Function<ScrollMetrics, T> transform,
                                      BiConsumer<T, T> onChange) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(transform, "transform");
        Objects.requireNonNull(onChange, "onChange");
        var source = metricsSignal();
        @SuppressWarnings("unchecked")
        T[] prev = (T[]) new Object[1];
        boolean[] initialized = {false};
        scope.effect(() -> {
            T next = transform.apply(source.get());
            if (!initialized[0]) {
                initialized[0] = true;
                prev[0] = next;
                return;
            }
            if (!Objects.equals(prev[0], next)) {
                T old = prev[0];
                prev[0] = next;
                onChange.accept(old, next);
            }
        });
    }

    /// Invokes {@code onChange(next)} only when the projected value changes after the initial seed.
    default <T> void onGeometryChange(EffectScope scope, Function<ScrollMetrics, T> transform, Consumer<T> onChange) {
        Objects.requireNonNull(onChange, "onChange");
        onGeometryChange(scope, transform, (_, next) -> onChange.accept(next));
    }
}
