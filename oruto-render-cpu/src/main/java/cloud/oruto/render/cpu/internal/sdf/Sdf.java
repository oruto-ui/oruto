package cloud.oruto.render.cpu.internal.sdf;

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
    private static double inset(double r, double y) {
        return y >= r ? 0 : r - Math.sqrt(Math.max(0, y*(2*r-y)));
    }

    /// Integrates horizontal Gaussian spans with vertical quadrature near curved edges.
    public static float blur(double x, double y, double w, double h, double tl, double tr,
                             double br, double bl, double sigma, double scale) {
        if (w <= 0 || h <= 0) return 0;
        double d = distance(x, y, w, h, tl, tr, br, bl);
        if (sigma == 0) return cover(0.5 - d*scale);
        if (d >= 4*sigma) return 0;
        if (d <= -4*sigma) return 1;
        double lo = Math.max(0, y - 4*sigma), hi = Math.min(h, y + 4*sigma);
        double vertical = cdf((h-y)/sigma) - cdf(-y/sigma);
        if ((lo >= Math.max(tl, tr) && h-hi >= Math.max(bl, br))
                || (x >= Math.max(tl, bl) + 4*sigma && w-x >= Math.max(tr, br) + 4*sigma)) {
            return cover(vertical * (cdf((w-x)/sigma) - cdf(-x/sigma)));
        }
        double sum = 0, prev = cdf((lo-y)/sigma);
        for (int i = 0; i < 8; i++) {
            double v = lo + (hi-lo)*(i+0.5)/8;
            double l = inset(tl, v) + inset(bl, h-v), r = w - inset(tr, v) - inset(br, h-v);
            double next = cdf((lo + (hi-lo)*(i+1)/8 - y)/sigma);
            sum += (next-prev) * (cdf((r-x)/sigma) - cdf((l-x)/sigma));
            prev = next;
        }
        return cover(sum);
    }
}
