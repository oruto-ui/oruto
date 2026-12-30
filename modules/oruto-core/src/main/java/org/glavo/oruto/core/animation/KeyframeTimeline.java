package org.glavo.oruto.core.animation;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.GradientInterpolation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Zero-reflection multi-track keyframe timeline assembling any immutable type {@code T}
/// through a pure-Java {@link Function}&lt;{@link KeyframeSample}, T&gt; lambda.
@NotNullByDefault
public final class KeyframeTimeline<T> {
    /// Immutable float track definition.
    @NotNullByDefault
    private record FloatTrack(float initial, @Unmodifiable List<KeyframeSegment> segments, long durationNanos) {
        /// Evaluates this track at {@code elapsedNanos}.
        float sample(long elapsedNanos) {
            float value = initial;
            long cursor = 0L;
            for (var segment : segments) {
                long segNanos = segment.duration().toNanos();
                long end = cursor + segNanos;
                if (elapsedNanos >= end) {
                    value = switch (segment) {
                        case KeyframeSegment.Linear l -> l.target();
                        case KeyframeSegment.Eased e -> e.target();
                        case KeyframeSegment.Spring s -> {
                            var spring = new SpringState(s.spec(), value, 0f, s.target());
                            advanceSpring(spring, segNanos / 1_000_000_000f);
                            yield spring.position();
                        }
                        case KeyframeSegment.Hold ignored -> value;
                    };
                    cursor = end;
                    continue;
                }
                float t = segNanos <= 0L ? 1f : Math.clamp((float) (elapsedNanos - cursor) / segNanos, 0f, 1f);
                return switch (segment) {
                    case KeyframeSegment.Linear l -> value + (l.target() - value) * t;
                    case KeyframeSegment.Eased e -> {
                        float eased = e.easing().apply(t);
                        yield value + (e.target() - value) * eased;
                    }
                    case KeyframeSegment.Spring s -> {
                        var spring = new SpringState(s.spec(), value, 0f, s.target());
                        advanceSpring(spring, (elapsedNanos - cursor) / 1_000_000_000f);
                        yield spring.position();
                    }
                    case KeyframeSegment.Hold ignored -> value;
                };
            }
            return value;
        }

        /// Advances an analytical spring in bounded sub-steps for numerical accuracy.
        private static void advanceSpring(SpringState spring, float seconds) {
            float remaining = Math.max(0f, seconds);
            while (remaining > 0f && !spring.isAtRest()) {
                float step = Math.min(remaining, 0.016f);
                spring.advance(step);
                remaining -= step;
            }
        }
    }

    /// Immutable color track definition.
    @NotNullByDefault
    private record ColorTrack(Color initial, @Unmodifiable List<ColorKeyframeSegment> segments,
                              GradientInterpolation interpolation, long durationNanos) {
        /// Evaluates this track at {@code elapsedNanos}.
        Color sample(long elapsedNanos) {
            Color value = initial;
            long cursor = 0L;
            for (var segment : segments) {
                long segNanos = segment.duration().toNanos();
                long end = cursor + segNanos;
                if (elapsedNanos >= end) {
                    value = switch (segment) {
                        case ColorKeyframeSegment.Linear l -> l.target();
                        case ColorKeyframeSegment.Eased e -> e.target();
                        case ColorKeyframeSegment.Hold ignored -> value;
                    };
                    cursor = end;
                    continue;
                }
                float t = segNanos <= 0L ? 1f : Math.clamp((float) (elapsedNanos - cursor) / segNanos, 0f, 1f);
                return switch (segment) {
                    case ColorKeyframeSegment.Linear l -> interpolate(value, l.target(), t);
                    case ColorKeyframeSegment.Eased e -> interpolate(value, e.target(), e.easing().apply(t));
                    case ColorKeyframeSegment.Hold ignored -> value;
                };
            }
            return value;
        }

        /// Interpolates between two colors in this track's configured color space.
        private Color interpolate(Color a, Color b, float t) {
            if (t <= 0f) return a;
            if (t >= 1f) return b;
            return switch (interpolation) {
                case OKLAB -> a.lerpOklab(b, t);
                case LINEAR_SRGB -> {
                    var la = a.toLinearSRGB();
                    var lb = b.toLinearSRGB();
                    yield Color.linearSRGB(
                            la.c0() + (lb.c0() - la.c0()) * t,
                            la.c1() + (lb.c1() - la.c1()) * t,
                            la.c2() + (lb.c2() - la.c2()) * t,
                            Math.clamp(la.alpha() + (lb.alpha() - la.alpha()) * t, 0f, 1f));
                }
                case SRGB -> {
                    var sa = a.toSRGB();
                    var sb = b.toSRGB();
                    yield Color.srgb(
                            Math.clamp(sa.c0() + (sb.c0() - sa.c0()) * t, 0f, 1f),
                            Math.clamp(sa.c1() + (sb.c1() - sa.c1()) * t, 0f, 1f),
                            Math.clamp(sa.c2() + (sb.c2() - sa.c2()) * t, 0f, 1f),
                            Math.clamp(sa.alpha() + (sb.alpha() - sa.alpha()) * t, 0f, 1f));
                }
            };
        }
    }

    /// Float tracks in key index order.
    private final @Unmodifiable List<FloatTrack> floatTracks;
    /// Color tracks in key index order.
    private final @Unmodifiable List<ColorTrack> colorTracks;
    /// Pure-Java assembler producing {@code T} from evaluated samples.
    private final Function<KeyframeSample, T> assembler;
    /// Total duration equal to the longest track.
    private final Duration totalDuration;
    /// Total duration in nanoseconds.
    private final long totalDurationNanos;

    /// Stores validated immutable tracks and assembler.
    private KeyframeTimeline(List<FloatTrack> floatTracks, List<ColorTrack> colorTracks,
                             Function<KeyframeSample, T> assembler, long totalDurationNanos) {
        this.floatTracks = List.copyOf(floatTracks);
        this.colorTracks = List.copyOf(colorTracks);
        this.assembler = Objects.requireNonNull(assembler, "assembler");
        this.totalDurationNanos = Math.max(0L, totalDurationNanos);
        this.totalDuration = Duration.ofNanos(this.totalDurationNanos);
    }

    /// Creates a new timeline builder.
    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    /// Returns the maximum cumulative duration across all tracks.
    public Duration totalDuration() {
        return totalDuration;
    }

    /// Returns the maximum cumulative duration in nanoseconds.
    long totalDurationNanos() {
        return totalDurationNanos;
    }

    /// Deterministically samples the timeline at {@code elapsed}.
    public T sampleAt(Duration elapsed) {
        Objects.requireNonNull(elapsed, "elapsed");
        return sampleNanos(elapsed.isNegative() ? 0L : elapsed.toNanos());
    }

    /// Deterministically samples the timeline at normalized {@code progress} in `[0, 1]`.
    public T sample(float progress) {
        float clamped = Math.clamp(progress, 0f, 1f);
        long nanos = Math.round(totalDurationNanos * (double) clamped);
        return sampleNanos(nanos);
    }

    /// Evaluates every track at {@code elapsedNanos} and invokes {@link #assembler}.
    T sampleNanos(long elapsedNanos) {
        long clamped = Math.clamp(elapsedNanos, 0L, totalDurationNanos);
        var sample = new KeyframeSample(floatTracks.size(), colorTracks.size());
        sample.progress = totalDurationNanos == 0L ? 1f : (float) ((double) clamped / totalDurationNanos);
        for (int i = 0; i < floatTracks.size(); i++) {
            sample.floats[i] = floatTracks.get(i).sample(clamped);
        }
        for (int i = 0; i < colorTracks.size(); i++) {
            sample.colors[i] = colorTracks.get(i).sample(clamped);
        }
        return assembler.apply(sample);
    }

    /// Fluent builder for float track segments.
    @NotNullByDefault
    public static final class FloatTrackBuilder {
        /// Accumulated segments in playback order.
        private final List<KeyframeSegment> segments = new ArrayList<>();
        /// Cumulative duration in nanoseconds.
        private long totalNanos;

        /// Creates an empty builder.
        private FloatTrackBuilder() {}

        /// Appends a linear segment toward {@code target}.
        public FloatTrackBuilder linear(float target, Duration duration) {
            return add(new KeyframeSegment.Linear(target, duration));
        }

        /// Appends an eased segment toward {@code target}.
        public FloatTrackBuilder eased(float target, Duration duration, Easing easing) {
            return add(new KeyframeSegment.Eased(target, duration, easing));
        }

        /// Appends a spring segment toward {@code target}.
        public FloatTrackBuilder spring(float target, Duration duration, SpringSpec spec) {
            return add(new KeyframeSegment.Spring(target, duration, spec));
        }

        /// Appends a constant hold segment.
        public FloatTrackBuilder hold(Duration duration) {
            return add(new KeyframeSegment.Hold(duration));
        }

        /// Adds a segment and accumulates its duration.
        private FloatTrackBuilder add(KeyframeSegment segment) {
            segments.add(segment);
            totalNanos += segment.duration().toNanos();
            return this;
        }
    }

    /// Fluent builder for color track segments.
    @NotNullByDefault
    public static final class ColorTrackBuilder {
        /// Accumulated segments in playback order.
        private final List<ColorKeyframeSegment> segments = new ArrayList<>();
        /// Color interpolation space (defaults to {@link GradientInterpolation#OKLAB}).
        private GradientInterpolation interpolation = GradientInterpolation.OKLAB;
        /// Cumulative duration in nanoseconds.
        private long totalNanos;

        /// Creates an empty builder.
        private ColorTrackBuilder() {}

        /// Selects the color interpolation space for this track.
        public ColorTrackBuilder interpolation(GradientInterpolation interpolation) {
            this.interpolation = Objects.requireNonNull(interpolation, "interpolation");
            return this;
        }

        /// Appends a linear color segment toward {@code target}.
        public ColorTrackBuilder linear(Color target, Duration duration) {
            return add(new ColorKeyframeSegment.Linear(target, duration));
        }

        /// Appends an eased color segment toward {@code target}.
        public ColorTrackBuilder eased(Color target, Duration duration, Easing easing) {
            return add(new ColorKeyframeSegment.Eased(target, duration, easing));
        }

        /// Appends a constant color hold segment.
        public ColorTrackBuilder hold(Duration duration) {
            return add(new ColorKeyframeSegment.Hold(duration));
        }

        /// Adds a segment and accumulates its duration.
        private ColorTrackBuilder add(ColorKeyframeSegment segment) {
            segments.add(segment);
            totalNanos += segment.duration().toNanos();
            return this;
        }
    }

    /// Builder accumulating typed float and color tracks before sealing an immutable timeline.
    @NotNullByDefault
    public static final class Builder<T> {
        /// Declared float tracks.
        private final List<FloatTrack> floatTracks = new ArrayList<>();
        /// Declared color tracks.
        private final List<ColorTrack> colorTracks = new ArrayList<>();
        /// Maximum duration across all declared tracks.
        private long maxDurationNanos;

        /// Creates an empty builder.
        private Builder() {}

        /// Registers a float track and returns its typed index handle.
        public FloatTrackKey floatTrack(float initial, Consumer<FloatTrackBuilder> config) {
            if (!Float.isFinite(initial)) throw new IllegalArgumentException("Nonfinite initial value");
            Objects.requireNonNull(config, "config");
            var tb = new FloatTrackBuilder();
            config.accept(tb);
            maxDurationNanos = Math.max(maxDurationNanos, tb.totalNanos);
            var key = new FloatTrackKey(floatTracks.size());
            floatTracks.add(new FloatTrack(initial, tb.segments, tb.totalNanos));
            return key;
        }

        /// Registers a color track and returns its typed index handle.
        public ColorTrackKey colorTrack(Color initial, Consumer<ColorTrackBuilder> config) {
            Objects.requireNonNull(initial, "initial");
            Objects.requireNonNull(config, "config");
            var tb = new ColorTrackBuilder();
            config.accept(tb);
            maxDurationNanos = Math.max(maxDurationNanos, tb.totalNanos);
            var key = new ColorTrackKey(colorTracks.size());
            colorTracks.add(new ColorTrack(initial, tb.segments, tb.interpolation, tb.totalNanos));
            return key;
        }

        /// Seals the immutable timeline with a pure-Java sample assembler.
        public KeyframeTimeline<T> build(Function<KeyframeSample, T> assembler) {
            return new KeyframeTimeline<>(floatTracks, colorTracks, assembler, maxDurationNanos);
        }
    }
}
