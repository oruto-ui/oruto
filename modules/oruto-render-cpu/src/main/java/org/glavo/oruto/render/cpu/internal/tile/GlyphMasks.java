package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.geometry.LineSegmentSink;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.strips.LineBuffer;
import org.glavo.oruto.scene.strips.StripRasterizer;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Small upright glyphs in a bounded four-way cache. Live masks are pinned until the frame ends.
@NotNullByDefault
final class GlyphMasks implements LineSegmentSink {
    /// Number of possible masks per hash bucket.
    private static final int WAYS = 4;
    /// At most 8 MiB of mask payload, allocated on demand.
    private static final int SLOTS = 2048, MAX_BYTES = 4096;
    /// Effective coverage policies stored in the mask cache.
    static final byte NONE = 0, AUTO = 1, NATIVE = 2, LIGHT = 3, RASTER = 4;
    /// Canonical pen location before adding fractional phase.
    static final int ORIGIN = 96;

    /// Device coverage relative to the integral part of the glyph's baseline origin.
    @NotNullByDefault
    static final class Mask {
        /// Font and glyph identity.
        private long font;
        /// Glyph number in the face.
        private int glyph;
        /// Normalized design instance.
        private VariationCoordinates variations = VariationCoordinates.DEFAULT;
        /// Size requested from the outline provider.
        private float size;
        /// Device scales and exact pen phases.
        private double sx, sy, fx, fy;
        /// Grid fitting and horizontal oversampling.
        private boolean lcd;
        /// Effective grid fitting policy.
        private byte hintingKind;
        /// Monotonic access stamp.
        private long used;
        /// Pixel offset and extent including LCD fringes.
        int dx, dy, width, height;
        /// Whether the mask already contains coverage at each physical subpixel.
        boolean resolved;
        /// Bytes per scanline including the neighboring taps for LCD filtering.
        int stride;
        /// Coverage samples before stem darkening and subpixel filtering.
        private byte[] samples = new byte[0];

        /// Returns the same normalized coverage as a sparse strip sample.
        float sample(int p) {
            return (samples[p] & 255) / 255f;
        }

        /// Applies the three-tap horizontal filter with the renderer's byte rounding.
        int filter(int p) {
            return resolved ? samples[p] & 255 : SubpixelLayout.filter(samples, p);
        }
    }

    /// A missing outline contributes no pixels and must not be cached.
    private static final Mask MISSING = new Mask();
    /// Bounds of a glyph that must be consumed from the scratch strips before the next lookup.
    final Mask pending = new Mask();
    /// Lazily allocated cache slots.
    private final @Nullable Mask[] entries = new Mask[SLOTS];
    /// Stable token supplied by the font catalog.
    private @Nullable Object identity;
    /// Last use and oldest pinned generation.
    private long clock, frame;
    /// Shared outline conversion scratch.
    private final LineBuffer lines = new LineBuffer();
    /// Curves are flattened at the renderer's normal precision.
    private final PathFlattener flat = new PathFlattener();
    /// Coverage for the current miss only.
    private final StripRasterizer strips = new StripRasterizer();
    /// Quantized only after sparse coverage has been expanded once per miss.
    private final float[] coverage = new float[MAX_BYTES];
    /// Oversized contours use ordinary device-space rendering.
    private boolean overflow;
    /// Positioned mask references in paint order.
    @Nullable Mask[] masks = new Mask[64];
    /// Device origins of the positioned masks.
    int[] left = new int[64], top = new int[64];
    /// Number of positions in this frame.
    int count;

    /// Starts a frame with a stable catalog identity.
    void begin(Object key) {
        if (key != identity) {
            Arrays.fill(entries, null);
            Arrays.fill(masks, null);
            identity = key;
        }
        count = 0;
        frame = clock;
    }

    /// Records a visible instance without duplicating the paint or transform.
    void append(Mask mask, int x, int y) {
        if (count == masks.length) {
            int capacity = count * 2;
            masks = Arrays.copyOf(masks, capacity);
            left = Arrays.copyOf(left, capacity);
            top = Arrays.copyOf(top, capacity);
        }
        masks[count] = mask;
        left[count] = x;
        top[count] = y;
        count++;
    }

    /// Looks up a quantized mask without rounding the scale or subpixel phase.
    /// Returns null when the normal outline path is required.
    @Nullable Mask lookup(GlyphOutlineResolver resolver, GlyphRun run, int index, double sx, double sy,
                          double fx, double fy, float ppem, byte hintingKind, boolean lcd) {
        long font = run.fontId().value();
        int id = run.glyphId(index);
        int hash = 31 * Long.hashCode(font) + id;
        hash = 31 * hash + Float.hashCode(run.fontSize());
        hash = 31 * hash + run.variations().hashCode();
        hash = 31 * hash + Double.hashCode(sx);
        hash = 31 * hash + Double.hashCode(sy);
        hash = 31 * hash + Double.hashCode(fx);
        hash = 31 * hash + Double.hashCode(fy);
        hash = 31 * hash + hintingKind + (lcd ? 8 : 0);
        hash = (hash ^ (hash >>> 16)) * 0x9e3779b9;
        int start = ((hash ^ (hash >>> 16)) & (SLOTS / WAYS - 1)) * WAYS;
        int slot = -1;
        long oldest = Long.MAX_VALUE;
        for (int i = start; i < start + WAYS; i++) {
            @Nullable Mask mask = entries[i];
            if (mask == null) {
                slot = i;
                break;
            }
            if (mask.font == font && mask.glyph == id && mask.size == run.fontSize()
                    && mask.sx == sx && mask.sy == sy && mask.fx == fx && mask.fy == fy
                    && mask.hintingKind == hintingKind && mask.lcd == lcd && mask.variations.equals(run.variations())) {
                mask.used = ++clock;
                return mask;
            }
            if (mask.used <= frame && mask.used < oldest) {
                oldest = mask.used;
                slot = i;
            }
        }
        overflow = false;
        lines.reset(0, 0, 2 * ORIGIN, 2 * ORIGIN);
        boolean found;
        if (hintingKind == RASTER) {
            flat.begin(1, 0, ORIGIN + fx, 0, 1, ORIGIN + fy, 0.003f, true, this);
            found = resolver.emitUnhintedRasterOutline(run.fontId(), id, ppem, run.variations(), flat.hintedGlyph(false));
        } else if (hintingKind == NATIVE || hintingKind == LIGHT) {
            flat.begin(1, 0, ORIGIN + fx, 0, 1, ORIGIN, 0.003f, true, this);
            found = hintingKind == LIGHT
                    ? resolver.emitAutoLightOutline(run.fontId(), id, ppem, run.variations(), flat.hintedGlyph(lcd))
                    : resolver.emitHintedOutline(run.fontId(), id, ppem, run.variations(), flat.hintedGlyph(lcd));
        } else {
            flat.begin(sx, 0, ORIGIN + fx, 0, sy, ORIGIN + fy, 0.003f, true, this);
            if (hintingKind == AUTO) resolver.beginHinting(run.fontId(), ppem, (float) (ORIGIN + fy), lines);
            found = resolver.emitOutline(run.fontId(), id, run.fontSize(), run.variations(), flat);
        }
        flat.finish();
        if (!found) return MISSING;
        if (overflow) return null;
        strips.reset();
        boolean resolved = (hintingKind == NATIVE || hintingKind == LIGHT || hintingKind == RASTER)
                && strips.appendHintedGlyph(lines, lcd, flat.oversampledGlyph());
        if (!resolved) {
            lines.finishGlyph(lcd);
            strips.append(lines, FillRule.NON_ZERO);
        }
        int l = 2 * ORIGIN, a = 2 * ORIGIN, r = 0, b = 0;
        for (int i = 0; i < strips.size(); i++) {
            l = Math.min(l, lcd ? (strips.left(i) - 1) / 3 : strips.left(i));
            r = Math.max(r, lcd ? (strips.right(i) + 3) / 3 : strips.right(i));
            a = Math.min(a, strips.top(i));
            b = Math.max(b, strips.top(i) + 4);
        }
        if (strips.size() == 0) l = a = 0;
        int stride = lcd ? 3 * (r - l) + 2 : r - l;
        int length = stride * (b - a);
        @Nullable Mask mask = slot < 0 || length > MAX_BYTES ? pending : entries[slot];
        if (mask == null) entries[slot] = mask = new Mask();
        mask.dx = l - ORIGIN;
        mask.dy = a - ORIGIN;
        mask.width = r - l;
        mask.height = b - a;
        mask.lcd = lcd;
        mask.resolved = resolved;
        if (mask == pending) return mask;
        if (mask.samples.length < length) mask.samples = new byte[length];
        strips.copy(0, strips.size(), lcd ? 3 * l - 1 : l, a, stride, b - a, coverage);
        for (int i = 0; i < length; i++) mask.samples[i] = (byte) Math.round(coverage[i] * 255);
        mask.font = font;
        mask.glyph = id;
        mask.variations = run.variations();
        mask.size = run.fontSize();
        mask.sx = sx;
        mask.sy = sy;
        mask.fx = fx;
        mask.fy = fy;
        mask.hintingKind = hintingKind;
        mask.stride = stride;
        mask.used = ++clock;
        return mask;
    }

    /// Copies the current glyph at its device origin without retaining a mask.
    void copyPending(StripRasterizer output, int x, int y) {
        output.appendTranslated(strips, (x - ORIGIN) * (pending.lcd ? 3 : 1), y - ORIGIN);
    }

    /// Tracks contours that would be clipped by the canonical scratch viewport.
    @Override
    public void accept(float ax, float ay, float bx, float by) {
        if (Math.min(ax, bx) < 1 || Math.min(ay, by) < 1
                || Math.max(ax, bx) > 2 * ORIGIN - 1 || Math.max(ay, by) > 2 * ORIGIN - 1) overflow = true;
        lines.accept(ax, ay, bx, by);
    }
}
