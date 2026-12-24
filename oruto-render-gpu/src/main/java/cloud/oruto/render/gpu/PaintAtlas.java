package cloud.oruto.render.gpu;

import cloud.oruto.base.color.Color;
import cloud.oruto.scene.*;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import java.lang.foreign.MemorySegment;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Caches 256-sample linear premultiplied ramps and solid paint conversions.
@NotNullByDefault
final class PaintAtlas {
    /// Stable page height keeps previously emitted V coordinates valid.
    private static final int ROWS = 256;
    /// One reusable RGBA scanline.
    private final byte[] row = new byte[256 * 4];
    /// Upload view.
    private final MemorySegment pixels = MemorySegment.ofArray(row);
    /// Each page stores up to 256 distinct immutable gradients.
    private final ArrayList<GpuTexture> pages = new ArrayList<>();
    /// Gradient identities at each row.
    private @Nullable Brush[] ramps = new Brush[ROWS];
    /// Distinct rows referenced this frame.
    private int count;
    /// Cached conversions by draw order.
    private @Nullable Color[] solids = new Color[64], converted = new Color[64];
    /// Next solid slot.
    private int cursor;
    /// Device for lazy uploads.
    private final GpuDevice device;
    /// Gradient sampler for the current draw.
    @Nullable GpuTexture texture;
    /// Normalized row center.
    float v;

    /// Borrows the device.
    PaintAtlas(GpuDevice device) {
        this.device = device;
    }

    /// Starts matching the new frame against resident paint.
    void reset() {
        count = cursor = 0;
        texture = null;
        v = 0;
    }

    /// Converts once while the paint remains stable.
    Color linear(Color color) {
        if (cursor == solids.length) {
            solids = Arrays.copyOf(solids, cursor * 2);
            converted = Arrays.copyOf(converted, cursor * 2);
        }
        if (solids[cursor] != color) {
            converted[cursor] = color.toLinearSrgb();
            solids[cursor] = color;
        }
        return Objects.requireNonNull(converted[cursor++]);
    }

    /// Finds or fills the row for a gradient.
    void prepare(Brush brush) {
        texture = null;
        v = 0;
        if (brush instanceof SolidBrush) return;
        int i = 0;
        while (i < count && ramps[i] != brush) i++;
        if (i == count) count++;
        if (i == ramps.length) ramps = Arrays.copyOf(ramps, i * 2);
        int y = i % ROWS;
        if (i / ROWS == pages.size()) {
            pages.add(device.createTexture(new GpuTextureDescriptor(256, ROWS, GpuTextureFormat.RGBA8_UNORM,
                    GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.COPY_DST.mask(), "Gradient LUT")));
        }
        texture = pages.get(i / ROWS);
        v = (y + 0.5f) / ROWS;
        if (ramps[i] == brush) return;
        if (brush instanceof LinearGradient g) sample(g.stops(), g.interpolation());
        else if (brush instanceof RadialGradient g) sample(g.stops(), g.interpolation());
        texture.uploadRegion(0, y, 256, 1, pixels, row.length);
        ramps[i] = brush;
    }

    /// Interpolates straight stops before conversion and premultiplication.
    private void sample(@Unmodifiable List<ColorStop> stops, GradientInterpolation space) {
        int next = 0;
        for (int i = 0; i < 256; i++) {
            float t = i / 255f;
            while (next < stops.size() && stops.get(next).offset() <= t) next++;
            Color c;
            if (next == 0) c = stops.getFirst().color().toLinearSrgb();
            else if (next == stops.size()) c = stops.getLast().color().toLinearSrgb();
            else {
                ColorStop a = stops.get(next - 1), b = stops.get(next);
                c = mix(a.color(), b.color(), (t - a.offset()) / (b.offset() - a.offset()), space);
            }
            row[i * 4] = channel(c.c0() * c.alpha());
            row[i * 4 + 1] = channel(c.c1() * c.alpha());
            row[i * 4 + 2] = channel(c.c2() * c.alpha());
            row[i * 4 + 3] = channel(c.alpha());
        }
    }

    /// Maps the selected interpolation space back to linear RGB using premultiplied alpha.
    private static Color mix(Color a, Color b, float t, GradientInterpolation space) {
        if (space == GradientInterpolation.OKLAB) {
            var l = a.toOklab();
            var r = b.toOklab();
            float la = a.alpha(), ra = b.alpha();
            float alpha = Math.clamp(la + t * (ra - la), 0f, 1f);
            if (alpha <= 1e-8f) return Color.TRANSPARENT.toLinearSrgb();
            float L = (l.l() * la + t * (r.l() * ra - l.l() * la)) / alpha;
            float A = (l.a() * la + t * (r.a() * ra - l.a() * la)) / alpha;
            float B = (l.b() * la + t * (r.b() * ra - l.b() * la)) / alpha;
            return Color.oklab(L, A, B, alpha);
        }
        boolean encoded = space == GradientInterpolation.SRGB;
        a = encoded ? a.toSrgb() : a.toLinearSrgb();
        b = encoded ? b.toSrgb() : b.toLinearSrgb();
        float la = a.alpha(), ra = b.alpha();
        float alpha = la + t * (ra - la);
        if (alpha <= 1e-8f) return Color.TRANSPARENT.toLinearSrgb();
        float c0 = (a.c0() * la + t * (b.c0() * ra - a.c0() * la)) / alpha;
        float c1 = (a.c1() * la + t * (b.c1() * ra - a.c1() * la)) / alpha;
        float c2 = (a.c2() * la + t * (b.c2() * ra - a.c2() * la)) / alpha;
        return Color.of(a.space(), c0, c1, c2, alpha).toLinearSrgb();
    }

    /// Quantizes one UNORM component.
    private static byte channel(float c) {
        return (byte) Math.round(Math.clamp(c, 0f, 1f) * 255);
    }

    /// Retires ramp pages and drops paint references.
    void purge(ResourceLifecycleTracker tracker, long fence) {
        for (GpuTexture page : pages) tracker.retireOwned(device.primaryQueue(), fence, page::close);
        pages.clear();
        Arrays.fill(ramps, null);
        Arrays.fill(solids, null);
        Arrays.fill(converted, null);
        reset();
    }
}
