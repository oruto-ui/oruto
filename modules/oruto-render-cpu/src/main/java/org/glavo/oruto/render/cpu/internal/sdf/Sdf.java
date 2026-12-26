package org.glavo.oruto.render.cpu.internal.sdf;

import org.jetbrains.annotations.NotNullByDefault;

/// Signed rounded-box distances and Gaussian shadow coverage in box coordinates.
@NotNullByDefault
public final class Sdf {
    /// No instances.
    private Sdf() {
    }

    /// Saturates a coverage fraction.
    public static float cover(double c) {
        return (float) Math.clamp(c, 0, 1);
    }

    /// Signed distance for independent normalized corners, taking the max over edges and all corner quadrants.
    public static double distance(double x, double y, double w, double h,
                                  double tl, double tr, double br, double bl) {
        double d = Math.max(Math.max(-x, x - w), Math.max(-y, y - h));
        if (x < tl && y < tl) d = Math.max(d, length(tl - x, tl - y) - tl);
        if (x > w - tr && y < tr) d = Math.max(d, length(x - w + tr, tr - y) - tr);
        if (x > w - br && y > h - br) d = Math.max(d, length(x - w + br, y - h + br) - br);
        if (x < bl && y > h - bl) d = Math.max(d, length(bl - x, y - h + bl) - bl);
        return d;
    }

    /// Euclidean corner distance.
    private static double length(double a, double b) {
        return Math.sqrt(a*a + b*b);
    }

    /// Refines pixels straddling a curved boundary by integrating horizontal spans.
    public static float coverage(double x, double y, double w, double h, double tl, double tr,
                                 double br, double bl, double dx, double dy, double distance) {
        double halfDiagonal = 0.5 * length(dx, dy);
        if (distance >= halfDiagonal) return 0;
        if (distance <= -halfDiagonal) return 1;
        double left = x - dx/2, right = x + dx/2;
        double top = Math.max(0, y - dy/2), bottom = Math.min(h, y + dy/2);
        if (bottom <= top) return 0;
        if ((top >= Math.max(tl, tr) && h-bottom >= Math.max(bl, br))
                || (left >= Math.max(tl, bl) && w-right >= Math.max(tr, br))) {
            return cover((Math.min(right, w)-Math.max(left, 0))*(bottom-top)/(dx*dy));
        }
        double sum = 0;
        for (int i = 0; i < 16; i++) {
            double v = top + (bottom-top)*(i+0.5)/16;
            double l = inset(tl, v) + inset(bl, h-v), r = w - inset(tr, v) - inset(br, h-v);
            sum += Math.max(0, Math.min(r, right) - Math.max(l, left));
        }
        return cover(sum*(bottom-top)/(16*dx*dy));
    }

    /// Normal CDF via a rational approximation of erf.
    private static double cdf(double x) {
        if (x >= 5) return 1;
        if (x <= -5) return 0;
        double t = Math.abs(x) * 0.7071067811865476;
        double v = 1 + t * (0.278393 + t * (0.230389 + t * (0.000972 + t * 0.078108)));
        double tail = 0.5 / (v*v*v*v);
        return x < 0 ? tail : 1 - tail;
    }

    /// Horizontal inset of a circular corner at a given scanline.
    public static double inset(double r, double y) {
        return y >= r ? 0 : r - Math.sqrt(Math.max(0, y*(2*r-y)));
    }

    /// Scanline workspace for a rounded shadow with signed spread.
    @NotNullByDefault
    public static final class Shadow {
        /// Normalized silhouette in local coordinates.
        private double w, h, tl, tr, br, bl;
        /// Signed spread, Gaussian deviation and device scale.
        private double pad, sigma, scale;
        /// Local row and its integration limits.
        private double row, lo, hi;
        /// Whether corners are outside the vertical integration band.
        private boolean straight;
        /// Cached vertical coverage for the unrounded span.
        private double vertical;
        /// Whether the corner quadrature has been sampled for this row.
        private boolean sampled;
        /// Horizontal limits and weights of the eight Gaussian slices.
        private final double[] left = new double[8], right = new double[8], weight = new double[8];

        /// Creates reusable storage for one active shadow.
        public Shadow() {}

        /// Prepares the spread-adjusted silhouette for subsequent coverage queries.
        public void prepare(double width, double height, double ul, double ur, double lr, double ll,
                            double spread, double deviation, double deviceScale) {
            pad = spread;
            sigma = deviation;
            scale = deviceScale;
            w = width + 2 * pad;
            h = height + 2 * pad;
            tl = Math.max(0, ul + pad);
            tr = Math.max(0, ur + pad);
            br = Math.max(0, lr + pad);
            bl = Math.max(0, ll + pad);
            double k = 1;
            if (tl + tr > w) k = Math.min(k, w / (tl + tr));
            if (bl + br > w) k = Math.min(k, w / (bl + br));
            if (tl + bl > h) k = Math.min(k, h / (tl + bl));
            if (tr + br > h) k = Math.min(k, h / (tr + br));
            k = Math.max(0, k);
            tl *= k;
            tr *= k;
            br *= k;
            bl *= k;
            row = Double.NaN;
        }

        /// Computes corner slices only for rows and columns where rounding matters.
        private void sample() {
            double prev = cdf((lo - row) / sigma);
            for (int i = 0; i < 8; i++) {
                double v = lo + (hi - lo) * (i + 0.5) / 8;
                left[i] = inset(tl, v) + inset(bl, h - v);
                right[i] = w - inset(tr, v) - inset(br, h - v);
                double next = cdf((lo + (hi - lo) * (i + 1) / 8 - row) / sigma);
                weight[i] = next - prev;
                prev = next;
            }
            sampled = true;
        }

        /// Returns Gaussian coverage at an offset-corrected local position.
        public float coverage(double u, double v) {
            if (w <= 0 || h <= 0) return 0;
            double x = u + pad, y = v + pad;
            double d = distance(x, y, w, h, tl, tr, br, bl);
            if (sigma == 0) return cover(0.5 - d * scale);
            if (d >= 4 * sigma) return 0;
            if (d <= -4 * sigma) return 1;
            if (y != row) {
                row = y;
                lo = Math.max(0, y - 4 * sigma);
                hi = Math.min(h, y + 4 * sigma);
                straight = lo >= Math.max(tl, tr) && h - hi >= Math.max(bl, br);
                vertical = -1;
                sampled = false;
            }
            if (straight || (x >= Math.max(tl, bl) + 4 * sigma && w - x >= Math.max(tr, br) + 4 * sigma)) {
                if (vertical < 0) vertical = cdf((h - y) / sigma) - cdf(-y / sigma);
                return cover(vertical * (cdf((w - x) / sigma) - cdf(-x / sigma)));
            }
            if (!sampled) sample();
            double sum = 0;
            for (int i = 0; i < 8; i++) {
                sum += weight[i] * (cdf((right[i] - x) / sigma) - cdf((left[i] - x) / sigma));
            }
            return cover(sum);
        }
    }
}
