package org.glavo.oruto.render.gpu;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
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
    /// One reusable RGBA8 scanline.
    private final byte[] row = new byte[256 * 4];
    /// Upload view for 8-bit SDR ramps.
    private final MemorySegment pixels = MemorySegment.ofArray(row);
    /// One reusable RGBA16_FLOAT scanline for wide-gamut and HDR ramps.
    private final byte[] hdrRow = new byte[256 * 8];
    /// Upload view for FP16 ramps.
    private final MemorySegment hdrPixels = MemorySegment.ofArray(hdrRow);
    /// Each page stores up to 256 distinct immutable SDR gradients.
    private final ArrayList<GpuTexture> pages = new ArrayList<>();
    /// Gradient identities at each SDR row.
    private @Nullable Brush[] ramps = new Brush[ROWS];
    /// Identity lookup avoiding linear scans across active SDR gradients.
    private final IdentityHashMap<Brush, Integer> rampIndex = new IdentityHashMap<>();
    /// Each page stores up to 256 distinct immutable wide-gamut or HDR gradients.
    private final ArrayList<GpuTexture> hdrPages = new ArrayList<>();
    /// Gradient identities at each FP16 row.
    private @Nullable Brush[] hdrRamps = new Brush[ROWS];
    /// Identity lookup avoiding linear scans across active FP16 gradients.
    private final IdentityHashMap<Brush, Integer> hdrRampIndex = new IdentityHashMap<>();
    /// Distinct rows referenced this frame and the previous frame's high-water mark.
    private int count, prevCount, hdrCount, prevHdrCount;
    /// Cached conversions by draw order.
    private @Nullable Color[] solids = new Color[64], converted = new Color[64];
    /// Next solid slot and previous frame's high-water mark.
    private int cursor, prevCursor;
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

    /// Starts matching the new frame against resident paint, releasing stale tail references.
    void reset() {
        for (int i = count; i < prevCount; i++) {
            @Nullable Brush stale = ramps[i];
            if (stale != null) {
                rampIndex.remove(stale);
                ramps[i] = null;
            }
        }
        for (int i = hdrCount; i < prevHdrCount; i++) {
            @Nullable Brush stale = hdrRamps[i];
            if (stale != null) {
                hdrRampIndex.remove(stale);
                hdrRamps[i] = null;
            }
        }
        if (cursor < prevCursor) {
            Arrays.fill(solids, cursor, prevCursor, null);
            Arrays.fill(converted, cursor, prevCursor, null);
        }
        prevCount = count;
        prevHdrCount = hdrCount;
        prevCursor = cursor;
        count = hdrCount = cursor = 0;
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
            converted[cursor] = color.toExtendedLinearSrgb();
            solids[cursor] = color;
        }
        return Objects.requireNonNull(converted[cursor++]);
    }

    /// Returns true when any gradient stop needs floating-point storage to avoid gamut or highlight clipping.
    private static boolean needsHdrRamp(@Unmodifiable List<ColorStop> stops) {
        for (int i = 0; i < stops.size(); i++) {
            Color c = stops.get(i).color();
            ColorSpace s = c.space();
            if (s != ColorSpace.SRGB && s != ColorSpace.LINEAR_SRGB) return true;
            if (s == ColorSpace.LINEAR_SRGB
                    && (c.c0() < 0f || c.c0() > 1f || c.c1() < 0f || c.c1() > 1f || c.c2() < 0f || c.c2() > 1f)) {
                return true;
            }
        }
        return false;
    }

    /// Finds or fills the row for a gradient, choosing RGBA16_FLOAT pages only for wide-gamut or HDR stops.
    void prepare(Brush brush) {
        texture = null;
        v = 0;
        if (brush instanceof SolidBrush) return;
        @Unmodifiable List<ColorStop> stops;
        GradientInterpolation space;
        if (brush instanceof LinearGradient g) {
            stops = g.stops();
            space = g.interpolation();
        } else if (brush instanceof RadialGradient g) {
            stops = g.stops();
            space = g.interpolation();
        } else {
            return;
        }
        boolean hdr = needsHdrRamp(stops);
        if (hdr) prepareHdr(brush, stops, space);
        else prepareSdr(brush, stops, space);
    }

    /// Prepares a row in the 8-bit SDR LUT atlas.
    private void prepareSdr(Brush brush, @Unmodifiable List<ColorStop> stops, GradientInterpolation space) {
        @Nullable Integer existing = rampIndex.get(brush);
        int i;
        if (existing != null) {
            i = existing;
            if (i >= count) {
                int slot = count++;
                if (i != slot) {
                    @Nullable Brush displaced = ramps[slot];
                    if (displaced != null) rampIndex.remove(displaced);
                    ramps[i] = null;
                    ramps[slot] = null;
                    i = slot;
                }
            }
        } else {
            i = count++;
            if (i >= ramps.length) ramps = Arrays.copyOf(ramps, Math.max(i + 1, ramps.length * 2));
            @Nullable Brush displaced = ramps[i];
            if (displaced != null) rampIndex.remove(displaced);
            ramps[i] = null;
        }
        ensurePage(i, false);
        int y = i % ROWS;
        texture = pages.get(i / ROWS);
        v = (y + 0.5f) / ROWS;
        if (ramps[i] == brush) return;
        sample(stops, space, false);
        texture.uploadRegion(0, y, 256, 1, pixels, row.length);
        ramps[i] = brush;
        rampIndex.put(brush, i);
    }

    /// Prepares a row in the lazy RGBA16_FLOAT LUT atlas.
    private void prepareHdr(Brush brush, @Unmodifiable List<ColorStop> stops, GradientInterpolation space) {
        @Nullable Integer existing = hdrRampIndex.get(brush);
        int i;
        if (existing != null) {
            i = existing;
            if (i >= hdrCount) {
                int slot = hdrCount++;
                if (i != slot) {
                    @Nullable Brush displaced = hdrRamps[slot];
                    if (displaced != null) hdrRampIndex.remove(displaced);
                    hdrRamps[i] = null;
                    hdrRamps[slot] = null;
                    i = slot;
                }
            }
        } else {
            i = hdrCount++;
            if (i >= hdrRamps.length) hdrRamps = Arrays.copyOf(hdrRamps, Math.max(i + 1, hdrRamps.length * 2));
            @Nullable Brush displaced = hdrRamps[i];
            if (displaced != null) hdrRampIndex.remove(displaced);
            hdrRamps[i] = null;
        }
        ensurePage(i, true);
        int y = i % ROWS;
        texture = hdrPages.get(i / ROWS);
        v = (y + 0.5f) / ROWS;
        if (hdrRamps[i] == brush) return;
        sample(stops, space, true);
        texture.uploadRegion(0, y, 256, 1, hdrPixels, hdrRow.length);
        hdrRamps[i] = brush;
        hdrRampIndex.put(brush, i);
    }

    /// Allocates gradient LUT pages on demand up to the page covering slot `index`.
    private void ensurePage(int index, boolean hdr) {
        var list = hdr ? hdrPages : pages;
        var format = hdr ? GpuTextureFormat.RGBA16_FLOAT : GpuTextureFormat.RGBA8_UNORM;
        String label = hdr ? "Gradient LUT FP16" : "Gradient LUT";
        while (index / ROWS >= list.size()) {
            var page = device.createTexture(new GpuTextureDescriptor(256, ROWS, format,
                    GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.COPY_DST.mask(), label));
            if (hdr) {
                // Zero-initialize unused rows so linear filtering on row 0 cannot bleed FP16 NaN/Inf.
                page.uploadRegion(0, 0, 256, ROWS, MemorySegment.ofArray(new byte[256 * ROWS * 8]), 256 * 8);
            }
            list.add(page);
        }
    }

    /// Interpolates straight stops before conversion and premultiplication.
    private void sample(@Unmodifiable List<ColorStop> stops, GradientInterpolation space, boolean hdr) {
        int next = 0;
        for (int i = 0; i < 256; i++) {
            float t = i / 255f;
            while (next < stops.size() && stops.get(next).offset() <= t) next++;
            Color c;
            if (next == 0) c = stops.getFirst().color().toExtendedLinearSrgb();
            else if (next == stops.size()) c = stops.getLast().color().toExtendedLinearSrgb();
            else {
                ColorStop a = stops.get(next - 1), b = stops.get(next);
                c = mix(a.color(), b.color(), (t - a.offset()) / (b.offset() - a.offset()), space);
            }
            float a = c.alpha();
            if (hdr) {
                int o = i * 8;
                short hr = Float.floatToFloat16(c.c0() * a);
                short hg = Float.floatToFloat16(c.c1() * a);
                short hb = Float.floatToFloat16(c.c2() * a);
                short ha = Float.floatToFloat16(a);
                hdrRow[o] = (byte) hr;
                hdrRow[o + 1] = (byte) (hr >>> 8);
                hdrRow[o + 2] = (byte) hg;
                hdrRow[o + 3] = (byte) (hg >>> 8);
                hdrRow[o + 4] = (byte) hb;
                hdrRow[o + 5] = (byte) (hb >>> 8);
                hdrRow[o + 6] = (byte) ha;
                hdrRow[o + 7] = (byte) (ha >>> 8);
            } else {
                row[i * 4] = channel(c.c0() * a);
                row[i * 4 + 1] = channel(c.c1() * a);
                row[i * 4 + 2] = channel(c.c2() * a);
                row[i * 4 + 3] = channel(a);
            }
        }
    }

    /// Maps the selected interpolation space back to extended linear RGB using premultiplied alpha.
    private static Color mix(Color a, Color b, float t, GradientInterpolation space) {
        if (a.space().isHdr()) a = a.toExtendedLinearSrgb();
        if (b.space().isHdr()) b = b.toExtendedLinearSrgb();
        if (space == GradientInterpolation.OKLAB) {
            var l = a.toOklab();
            var r = b.toOklab();
            float la = a.alpha(), ra = b.alpha();
            float alpha = Math.clamp(la + t * (ra - la), 0f, 1f);
            if (alpha <= 1e-8f) return Color.TRANSPARENT.toExtendedLinearSrgb();
            float L = (l.l() * la + t * (r.l() * ra - l.l() * la)) / alpha;
            float A = (l.a() * la + t * (r.a() * ra - l.a() * la)) / alpha;
            float B = (l.b() * la + t * (r.b() * ra - l.b() * la)) / alpha;
            return Color.oklab(L, A, B, alpha).toExtendedLinearSrgb();
        }
        boolean encoded = space == GradientInterpolation.SRGB;
        a = encoded ? a.toSrgb() : a.toExtendedLinearSrgb();
        b = encoded ? b.toSrgb() : b.toExtendedLinearSrgb();
        float la = a.alpha(), ra = b.alpha();
        float alpha = Math.clamp(la + t * (ra - la), 0f, 1f);
        if (alpha <= 1e-8f) return Color.TRANSPARENT.toExtendedLinearSrgb();
        float c0 = (a.c0() * la + t * (b.c0() * ra - a.c0() * la)) / alpha;
        float c1 = (a.c1() * la + t * (b.c1() * ra - a.c1() * la)) / alpha;
        float c2 = (a.c2() * la + t * (b.c2() * ra - a.c2() * la)) / alpha;
        return Color.of(a.space(), c0, c1, c2, alpha).toExtendedLinearSrgb();
    }

    /// Quantizes one UNORM component.
    private static byte channel(float c) {
        return (byte) Math.round(Math.clamp(c, 0f, 1f) * 255);
    }

    /// Retires ramp pages and drops paint references.
    void purge(ResourceLifecycleTracker tracker, long fence) {
        for (GpuTexture page : pages) tracker.retireOwned(device.primaryQueue(), fence, page::close);
        for (GpuTexture page : hdrPages) tracker.retireOwned(device.primaryQueue(), fence, page::close);
        pages.clear();
        hdrPages.clear();
        rampIndex.clear();
        hdrRampIndex.clear();
        Arrays.fill(ramps, null);
        Arrays.fill(hdrRamps, null);
        Arrays.fill(solids, null);
        Arrays.fill(converted, null);
        count = prevCount = hdrCount = prevHdrCount = cursor = prevCursor = 0;
        texture = null;
        v = 0;
    }
}
