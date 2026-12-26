package cloud.oruto.render.cpu.internal.sdf;

import cloud.oruto.base.color.Color;
import cloud.oruto.scene.ColorStop;
import cloud.oruto.scene.GradientInterpolation;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.UnmodifiableView;

/// Shares linear premultiplied ramps across paints with the same stops and interpolation.
@NotNullByDefault
public final class GradientCache {
    /// Entries in use stay pinned until all tiles have been composited.
    @NotNullByDefault
    private static final class Entry {
        /// RGBA samples at multiples of 1/1024.
        final float[] samples = new float[4100];
        /// Stop positions and colors, or null if preparation failed.
        @Nullable @Unmodifiable List<ColorStop> stops;
        /// Color space in which adjacent stops are interpolated.
        @Nullable GradientInterpolation mode;
        /// Most recent frame using this ramp.
        long frame;
        /// Other entries with the same bucket index.
        final @Nullable Entry next;

        /// Prepends a reusable slot.
        Entry(@Nullable Entry next) {
            this.next = next;
        }

        /// Offsets, order and duplicate stops are all significant.
        boolean matches(@Unmodifiable List<ColorStop> values, GradientInterpolation interpolation) {
            if (mode != interpolation || stops == null || stops.size() != values.size()) return false;
            if (stops == values) return true;
            for (int i = 0; i < values.size(); i++) if (!stops.get(i).equals(values.get(i))) return false;
            return true;
        }
    }

    /// Keep both sides of an alternating palette available without overwriting live ramps.
    private final @Nullable Entry[] buckets = new Entry[32];
    /// Fast reuse for consecutive draws such as a glyph run.
    private @Nullable Entry last;
    /// Generation for the current render call.
    private long frame;

    /// Starts another frame, making previously used slots available for replacement.
    public void begin() {
        frame++;
    }

    /// Returns a read-only ramp until the next call to [#begin()].
    float @UnmodifiableView [] samples(@Unmodifiable List<ColorStop> stops, GradientInterpolation mode) {
        if (last != null && last.matches(stops, mode)) {
            last.frame = frame;
            return last.samples;
        }
        int hash = 31 * stops.hashCode() + mode.ordinal();
        int bucket = (hash ^ (hash >>> 16)) & (buckets.length - 1);
        @Nullable Entry spare = null;
        for (@Nullable Entry e = buckets[bucket]; e != null; e = e.next) {
            if (e.matches(stops, mode)) {
                e.frame = frame;
                last = e;
                return e.samples;
            }
            if (e.frame < frame - 1 && (spare == null || e.frame < spare.frame)) spare = e;
        }
        if (spare == null) buckets[bucket] = spare = new Entry(buckets[bucket]);
        spare.stops = null;
        ramp(spare.samples, stops, mode);
        spare.stops = stops;
        spare.mode = mode;
        spare.frame = frame;
        last = spare;
        return spare.samples;
    }

    /// Builds a 1025-sample table, converting each pair of stops once per interval.
    private static void ramp(float[] samples, @Unmodifiable List<ColorStop> stops, GradientInterpolation mode) {
        int index = 0, i = 0;
        while (i <= 1024) {
            float t = i / 1024f;
            while (index + 1 < stops.size() && stops.get(index + 1).offset() <= t) index++;
            var a = stops.get(index);
            if (index + 1 == stops.size() || t <= a.offset()) {
                // Exact stops use their original color, including the last of coincident stops.
                int end = index + 1 == stops.size() ? 1025 : (int) (a.offset() * 1024) + 1;
                if (index + 1 < stops.size()) end = Math.min(end, (int) Math.ceil(stops.get(index + 1).offset() * 1024));
                BrushEvaluator.storeLinear(samples, i * 4, a.color());
                for (int k = i + 1; k < end; k++) System.arraycopy(samples, i * 4, samples, k * 4, 4);
                i = end;
            } else {
                var b = stops.get(index + 1);
                int end = (int) Math.ceil(b.offset() * 1024);
                interval(samples, i, end, a, b, mode);
                i = end;
            }
        }
    }

    /// Interpolates premultiplied channels so transparent stops never bleed their tint.
    private static void interval(float[] samples, int first, int end, ColorStop a, ColorStop b,
                                 GradientInterpolation mode) {
        float la = a.color().alpha(), ra = b.color().alpha();
        float l0, l1, l2, r0, r1, r2;
        if (mode == GradientInterpolation.OKLAB) {
            var l = a.color().toOklab();
            var r = b.color().toOklab();
            l0 = l.l() * la;
            l1 = l.a() * la;
            l2 = l.b() * la;
            r0 = r.l() * ra;
            r1 = r.a() * ra;
            r2 = r.b() * ra;
        } else {
            var l = mode == GradientInterpolation.SRGB ? a.color().toSrgb() : a.color().toLinearSrgb();
            var r = mode == GradientInterpolation.SRGB ? b.color().toSrgb() : b.color().toLinearSrgb();
            l0 = l.c0() * la;
            l1 = l.c1() * la;
            l2 = l.c2() * la;
            r0 = r.c0() * ra;
            r1 = r.c1() * ra;
            r2 = r.c2() * ra;
        }
        for (int i = first; i < end; i++) {
            float u = (i / 1024f - a.offset()) / (b.offset() - a.offset());
            float alpha = Math.clamp(la + u * (ra - la), 0f, 1f);
            int p = i * 4;
            if (alpha <= 1e-8f) {
                samples[p] = samples[p + 1] = samples[p + 2] = samples[p + 3] = 0;
                continue;
            }
            float c0 = l0 + u * (r0 - l0);
            float c1 = l1 + u * (r1 - l1);
            float c2 = l2 + u * (r2 - l2);
            if (mode == GradientInterpolation.OKLAB) {
                BrushEvaluator.store(samples, p, Color.oklab(c0 / alpha, c1 / alpha, c2 / alpha, alpha));
            } else {
                boolean encoded = mode == GradientInterpolation.SRGB;
                samples[p] = encoded ? Color.srgbToLinear(c0 / alpha) * alpha : c0;
                samples[p + 1] = encoded ? Color.srgbToLinear(c1 / alpha) * alpha : c1;
                samples[p + 2] = encoded ? Color.srgbToLinear(c2 / alpha) * alpha : c2;
                samples[p + 3] = alpha;
            }
        }
    }
}
