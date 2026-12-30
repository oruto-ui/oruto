package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.MemorySegment;
import static org.glavo.oruto.font.internal.Bytes.u8;

/// Reusable vertical Type 2 hint map. Stem indices include vertical and implicit declarations.
@NotNullByDefault
public final class CFFHintMap {
    /// Maximum number of Type 2 hints in one charstring.
    private static final int LIMIT = 96;
    /// Ideographic em box in Type 2 design coordinates, just outside its boundary hints.
    private static final double EM_BOTTOM = -120 - 1.0 / 65536, EM_TOP = 880 + 1.0 / 65536;
    /// Units per pixel in a 16.16 device coordinate.
    private static final double ONE = 65536;
    /// Private dictionary alignment zones and family counterparts in design units.
    private final double[][] blues = {new double[14], new double[10], new double[14], new double[10]};
    /// Number of valid zone boundaries in each array.
    private final int[] lengths = new int[4];
    /// Standard horizontal widths and alignment parameters.
    private final double[] widths = new double[13];
    /// Blue zone activation threshold, overshoot and matching tolerance.
    private double blueScale, shift, fuzz;
    /// Number of additional standard widths.
    private int snaps;
    /// Stem positions and mask indices in declaration order.
    private final double[] bottom = new double[LIMIT], top = new double[LIMIT];
    /// Original indices and the active subset sorted by lower edge.
    private final int[] bits = new int[LIMIT], order = new int[LIMIT];
    /// Single-edge ghost type, zero for regular stems.
    private final int[] ghost = new int[LIMIT];
    /// Ordered stem edges in design and device coordinates.
    private final double[] source = new double[2 * LIMIT + 2], fitted = new double[2 * LIMIT + 2];
    /// Device positions defining interpolation slopes before the last counter adjustment.
    private final double[] firstPass = new double[2 * LIMIT + 2];
    /// Blue-zone anchors shared by every mask, including inactive stems.
    private final double[] anchors = new double[LIMIT];
    /// Initial interpolation map for unanchored stem centers.
    private final double[] initialSource = new double[2 * LIMIT + 2], initialFitted = new double[2 * LIMIT + 2];
    /// Negative until the initial map has been built.
    private int initialEdges;
    /// Whether synthetic ideographic anchors replace the blue zones.
    private boolean emBox;
    /// Outward adjustment for small sizes, negative when overshoots are visible.
    private double boost;
    /// Active dimensions and number of anchors.
    private int count, edges;
    /// Edge count through the last ghost or blue-zone anchor.
    private int locked;
    /// Positive size factor and baseline translation before screen reflection.
    private double scale, offset;
    /// Original scale for outlines with no applicable hints.
    private double designScale;
    /// Whether a new map is pending or the hint set is unusable.
    private boolean dirty, disabled;

    /// Workspace for preserving fractional stem widths across masks.
    private final CFFStemGrid grid = new CFFStemGrid(LIMIT + 2);
    /// Smooth fitting translates paired edges together.
    private boolean smooth;

    /// LanguageGroup 1 requests ideographic alignment in the absence of usable blue zones.
    private boolean ideographic;

    /// Starts a Private DICT without carrying hints across glyphs.
    public void reset(double factor, double origin) {
        reset(factor, origin, false);
    }

    /// Selects smooth or whole-pixel fitting for a new glyph.
    public void reset(double factor, double origin, boolean smooth) {
        this.smooth = smooth;
        if (smooth) grid.reset();
        java.util.Arrays.fill(lengths, 0);
        designScale = factor;
        scale = smooth ? fixedScale(factor) : factor;
        offset = origin;
        blueScale = 0.039625;
        shift = 7;
        fuzz = 1;
        widths[0] = 0;
        snaps = count = edges = 0;
        ideographic = false;
        initialEdges = -1;
        dirty = smooth;
        disabled = !(factor > 0 && Double.isFinite(factor) && Double.isFinite(origin));
    }

    /// Converts the 26.6 size to a 16.16 scale without collapsing very small outlines.
    public static double fixedScale(double factor) {
        double units = Math.floor(factor * 64 * ONE + .5);
        double rounded = Math.floor((units + 32) / 64) / ONE;
        return rounded > 0 ? rounded : factor;
    }

    /// Uses the device scale outside active stems, including masks with no selected edges.
    public void useDeviceScale() {
        designScale = scale;
    }

    /// Whether this glyph uses the smooth device grid, independent of the active mask.
    public boolean usesSmoothGrid() {
        return smooth && !disabled && (count > 0 || usesEmBox());
    }

    /// Accepts only complete, ordered delta arrays. Operands may already include blend deltas.
    public void parameter(int op, double[] stack, int n) {
        if (op >= 6 && op <= 9 || op == 1212) {
            boolean stem = op == 1212;
            double[] values = stem ? widths : blues[op - 6];
            int start = stem ? 1 : 0;
            if (n + start > values.length || !stem && (n & 1) != 0) return;
            if (stem) snaps = 0;
            else lengths[op - 6] = 0;
            double v = 0;
            for (int i = 0; i < n; i++) {
                v += stack[i];
                if (!Double.isFinite(v) || i > 0 && stack[i] < 0 || stem && v <= 0) return;
                values[i + start] = v;
            }
            if (stem) snaps = n;
            else lengths[op - 6] = n;
        } else if (n == 1 && stack[0] >= 0 && Double.isFinite(stack[0])) {
            switch (op) {
                case 10 -> widths[0] = stack[0];
                case 1209 -> blueScale = stack[0];
                case 1210 -> shift = stack[0];
                case 1211 -> fuzz = stack[0];
                case 1217 -> ideographic = stack[0] == 1;
                default -> { }
            }
        }
    }

    /// Registers one declaration, excluding any optional initial width.
    public void declare(int previous, double[] stack, int n, boolean horizontal) {
        if (previous + n / 2 > LIMIT) disabled = true;
        if (disabled || !horizontal) return;
        double cursor = 0;
        for (int i = n & 1; i < n; i += 2) {
            double start = cursor + stack[i], width = stack[i + 1];
            cursor = start + width;
            if (!Double.isFinite(start) || !Double.isFinite(cursor)) continue;
            if (width <= 0 && width != -20 && width != -21) continue;
            ghost[count] = width == -20 ? 1 : width == -21 ? -1 : 0;
            bottom[count] = width == -21 ? cursor : start;
            top[count] = width == -20 ? start : cursor;
            bits[count++] = previous + i / 2;
        }
        initialEdges = -1;
        dirty = true;
    }

    /// Selects active horizontal stems. A negative mask position activates every hint.
    public void mask(MemorySegment data, long pos) {
        dirty = false;
        edges = locked = 0;
        if (disabled) return;
        if (smooth) {
            smoothMask(data, pos, true);
            return;
        }
        int used = 0;
        for (int i = 0; i < count; i++) {
            int bit = bits[i];
            if (pos >= 0 && (u8(data, pos + bit / 8) & (128 >> (bit & 7))) == 0) continue;
            int j = used++;
            while (j > 0 && bottom[order[j - 1]] > bottom[i]) {
                order[j] = order[j - 1];
                j--;
            }
            order[j] = i;
        }
        for (int j = 0; j < used; j++) fit(order[j]);
    }

    /// Fits a counter group once without replacing the current drawing mask.
    public void counter(MemorySegment data, long pos) {
        if (smooth && !disabled) smoothMask(data, pos, false);
    }

    /// Whether ideographic alignment supplies hints even without stem declarations.
    private boolean usesEmBox() {
        return ideographic && (lengths[0] == 0 || lengths[0] == 4
                && blues[0][1] < EM_BOTTOM && blues[0][2] > EM_TOP);
    }

    /// Fixed products round half units away from zero before adding the anchor.
    private static double fixedProduct(double distance, double scale) {
        double product = distance * scale;
        return Math.copySign(Math.floor(Math.abs(product) * ONE + .5) / ONE, product);
    }

    /// Blue-zone stems use the difference of the two independently scaled edges.
    private double anchoredHeight(double lo, double hi) {
        return fixedProduct(hi, scale) - fixedProduct(lo, scale);
    }

    /// Computes the initial alignment from all declarations before applying any hint mask.
    private void initializeSmooth() {
        emBox = usesEmBox();
        if (emBox) {
            // Leave half a pixel of clearance for stems touching the ideographic box.
            initialSource[0] = EM_BOTTOM;
            initialSource[1] = EM_TOP;
            initialFitted[0] = Math.floor(EM_BOTTOM * scale + offset + .5) - .5;
            initialFitted[1] = Math.floor(EM_TOP * scale + offset + .5) + .5;
            initialEdges = 2;
            return;
        }
        double threshold = blueScale;
        for (int set = 0; set < 2; set++) {
            for (int i = 0; i < lengths[set]; i += 2) {
                double height = blues[set][i + 1] - blues[set][i];
                if (height > 0) threshold = Math.min(threshold, 1 / height);
            }
        }
        boost = scale < threshold ? Math.min(.5 - 1 / ONE, .6 * (1 - scale / threshold)) : -1;
        grid.clear();
        for (int i = 0; i < count; i++) {
            double height = anchoredHeight(bottom[i], top[i]);
            double y = ghost[i] <= 0 ? blue(bottom[i], false) : Double.NaN;
            if (Double.isNaN(y) && ghost[i] >= 0) y = blue(top[i], true) - height;
            anchors[i] = y;
            if (Double.isFinite(y)) grid.add(i, bottom[i], top[i], y, height, true);
        }
        initialEdges = grid.write(initialSource, initialFitted);
        // A one-sided set of zones must not translate the baseline.
        if (initialEdges == 0 || initialSource[0] > 0 || initialSource[initialEdges - 1] < 0) {
            grid.add(LIMIT, 0, 0, offset, 0, true);
            initialEdges = grid.write(initialSource, initialFitted);
        }
    }

    /// Places cached and blue-aligned stems before fitting the remaining active stems.
    private void smoothMask(MemorySegment data, long pos, boolean active) {
        if (initialEdges < 0) initializeSmooth();
        grid.clear();
        if (emBox) {
            grid.add(LIMIT, EM_BOTTOM, EM_BOTTOM, initialFitted[0], 0, true);
            grid.add(LIMIT + 1, EM_TOP, EM_TOP, initialFitted[1], 0, true);
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < count; i++) {
                int bit = bits[i];
                if (pos >= 0 && (u8(data, pos + bit / 8) & (128 >> (bit & 7))) == 0) continue;
                double lo = bottom[i], hi = top[i], height = (hi - lo) * scale;
                double y = grid.position(i);
                if (!Double.isNaN(y)) height = grid.topPosition(i) - y;
                else if (!emBox) {
                    y = anchors[i];
                    if (Double.isFinite(y)) height = anchoredHeight(lo, hi);
                }
                boolean anchored = Double.isFinite(y);
                if (anchored != (pass == 0)) continue;
                if (!anchored) {
                    // Round the center and half-width independently so both edges remain on the 16.16 grid.
                    double mid = map((lo + hi) * .5, initialSource, initialFitted, initialFitted, initialEdges);
                    double half = Math.floor(height * .5 * ONE + .5) / ONE;
                    height = 2 * half;
                    y = Math.floor(mid * ONE + .5) / ONE - half;
                }
                grid.add(i, lo, hi, y, height, anchored);
            }
        }
        grid.align(active ? firstPass : null);
        if (active) edges = grid.write(source, fitted);
    }

    /// Matches family zones by flat edge even when the face omits a zone.
    private double familyEdge(double flat, boolean upper) {
        double result = flat, nearest = 1;
        for (int set = 2; set <= 3; set++) {
            for (int i = 0; i < lengths[set]; i += 2) {
                if (upper != (set == 2 && i > 0)) continue;
                double candidate = blues[set][upper ? i : i + 1];
                double distance = Math.abs(candidate - flat) * scale;
                if (distance < nearest) {
                    nearest = distance;
                    result = candidate;
                }
            }
        }
        return result;
    }

    /// Finds a matching flat edge, preferring a family alignment within one pixel.
    private double blue(double v, boolean upper) {
        for (int set = 0; set < 2; set++) {
            for (int i = 0; i < lengths[set]; i += 2) {
                if (upper != (set == 0 && i > 0)) continue;
                if (v < blues[set][i] - fuzz || v > blues[set][i + 1] + fuzz) continue;
                int index = upper ? i : i + 1;
                double flat = blues[set][index];
                double target = familyEdge(flat, upper) * scale + offset;
                double over = upper ? v - flat : flat - v;
                if (smooth && boost >= 0) return Math.floor(target + (upper ? boost : -boost) + .5);
                double row = Math.floor(target + .5);
                if (smooth) {
                    double actual = Math.floor(v * scale + offset + .5);
                    if (over < shift) return actual;
                    return upper ? Math.max(row + 1, actual) : Math.min(row - 1, actual);
                }
                if (scale >= blueScale && over >= shift && over > 0)
                    row += Math.copySign(Math.max(1, Math.floor(over * scale + .5)), upper ? 1 : -1);
                return row;
            }
        }
        return Double.NaN;
    }

    /// Fits a non-overlapping stem while respecting any blue anchors.
    private void fit(int i) {
        double lo = bottom[i], hi = top[i];
        if (edges > 0 && lo <= source[edges - 1]) return;
        double lower = ghost[i] > 0 ? Double.NaN : blue(lo, false);
        double upper = ghost[i] < 0 ? Double.NaN : blue(hi, true);
        boolean aligned = !Double.isNaN(lower) || !Double.isNaN(upper);
        double width = (hi - lo) * scale, best = .5;
        double target = width;
        for (int k = 0; k <= snaps; k++) {
            double difference = Math.abs(widths[k] * scale - width);
            if (widths[k] > 0 && difference < best) {
                best = difference;
                target = widths[k] * scale;
            }
        }
        target = ghost[i] == 0 ? Math.max(1, Math.floor(target + .5)) : 0;
        if (Double.isNaN(lower)) lower = Double.isNaN(upper)
                ? Math.floor(lo * scale + offset + (width - target) / 2 + .5) : upper - target;
        if (Double.isNaN(upper)) upper = lower + target;
        if (!Double.isFinite(lower) || !Double.isFinite(upper)) return;
        // A shared pixel row would erase the counter and push every later stem up.
        // Keep blue anchors in preference to unlocked stems when space runs out.
        int keep = edges;
        while (keep > 0 && lower <= fitted[keep - 1]) {
            if (!aligned || keep <= locked) return;
            keep -= 2;
        }
        edges = keep;
        source[edges] = lo;
        fitted[edges++] = lower;
        if (hi > lo) {
            source[edges] = hi;
            fitted[edges++] = Math.max(lower + 1, upper);
        }
        if (aligned || hi == lo) locked = edges;
    }

    /// Interpolates interior positions and translates exterior points without changing their scale.
    public double mapY(double y) {
        if (dirty) mask(MemorySegment.NULL, -1);
        if (disabled || edges == 0) return y * designScale + offset;
        double result = map(y, source, fitted, smooth ? firstPass : fitted, edges);
        // Interpolation from a fractional em boundary must not leave a sub-unit gap at contour closure.
        return smooth ? Math.floor(result * ONE + .5) / ONE : result;
    }

    /// Evaluates a nonempty map with linear extrapolation beyond its anchors.
    private double map(double y, double[] source, double[] fitted, double[] original, int edges) {
        int lo = 0, hi = edges;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (source[mid] < y) lo = mid + 1;
            else hi = mid;
        }
        if (lo == 0 || lo == edges) {
            int anchor = lo == 0 ? 0 : lo - 1;
            double distance = y - source[anchor];
            return fitted[anchor] + (smooth ? fixedProduct(distance, scale) : distance * scale);
        }
        if (y == source[lo]) return fitted[lo];
        double slope = (original[lo] - original[lo - 1]) / (source[lo] - source[lo - 1]);
        if (smooth) slope = Math.floor(slope * ONE + .5) / ONE;
        // A second-pass move shifts the interval origin without clipping its interior to the next edge.
        return fitted[lo - 1] + (y - source[lo - 1]) * slope;
    }
}
