package org.glavo.oruto.theme.material3.color;

import org.jetbrains.annotations.NotNullByDefault;

/// CAM16 color appearance model with CAM16-UCS perceptual coordinates.
@NotNullByDefault
public final class Cam16 {
    /// Transform from CIE XYZ D65 to CAM16 CAT16 cone responses.
    static final double[][] XYZ_TO_CAM16RGB = {
            {0.401288, 0.650173, -0.051461},
            {-0.250268, 1.204414, 0.045854},
            {-0.002079, 0.048952, 0.953127}
    };

    /// Inverse transform from CAM16 CAT16 cone responses to CIE XYZ D65.
    static final double[][] CAM16RGB_TO_XYZ = {
            {1.86206786, -1.01125463, 0.14918677},
            {0.38752654, 0.62144744, -0.00897398},
            {-0.01584150, -0.03412294, 1.04996444}
    };

    /// CAM16 hue angle in degrees `[0, 360)`.
    private final double hue;
    /// CAM16 chroma.
    private final double chroma;
    /// CAM16 lightness `J`.
    private final double j;
    /// CAM16 brightness `Q`.
    private final double q;
    /// CAM16 colorfulness `M`.
    private final double m;
    /// CAM16 saturation `s`.
    private final double s;
    /// CAM16-UCS lightness `J*`.
    private final double jstar;
    /// CAM16-UCS red-green coordinate `a*`.
    private final double astar;
    /// CAM16-UCS yellow-blue coordinate `b*`.
    private final double bstar;

    /// Stores computed CAM16 and CAM16-UCS appearance dimensions.
    private Cam16(double hue, double chroma, double j, double q, double m, double s,
                  double jstar, double astar, double bstar) {
        this.hue = hue;
        this.chroma = chroma;
        this.j = j;
        this.q = q;
        this.m = m;
        this.s = s;
        this.jstar = jstar;
        this.astar = astar;
        this.bstar = bstar;
    }

    /// Converts an ARGB color to CAM16 under default sRGB viewing conditions.
    public static Cam16 fromArgb(int argb) {
        return fromArgbInViewingConditions(argb, ViewingConditions.DEFAULT);
    }

    /// Converts an ARGB color to CAM16 under explicit viewing conditions.
    public static Cam16 fromArgbInViewingConditions(int argb, ViewingConditions vc) {
        double[] xyz = ColorMath.xyzFromArgb(argb);
        return fromXyzInViewingConditions(xyz[0], xyz[1], xyz[2], vc);
    }

    /// Converts CIE XYZ D65 coordinates to CAM16 under explicit viewing conditions.
    static Cam16 fromXyzInViewingConditions(double x, double y, double z, ViewingConditions vc) {
        double[][] m = XYZ_TO_CAM16RGB;
        double rT = x * m[0][0] + y * m[0][1] + z * m[0][2];
        double gT = x * m[1][0] + y * m[1][1] + z * m[1][2];
        double bT = x * m[2][0] + y * m[2][1] + z * m[2][2];

        double[] rgbD = vc.rgbD();
        double rD = rgbD[0] * rT;
        double gD = rgbD[1] * gT;
        double bD = rgbD[2] * bT;

        double fl = vc.fl();
        double rAF = Math.pow(fl * Math.abs(rD) / 100.0, 0.42);
        double gAF = Math.pow(fl * Math.abs(gD) / 100.0, 0.42);
        double bAF = Math.pow(fl * Math.abs(bD) / 100.0, 0.42);
        double rA = ColorMath.signum(rD) * 400.0 * rAF / (rAF + 27.13);
        double gA = ColorMath.signum(gD) * 400.0 * gAF / (gAF + 27.13);
        double bA = ColorMath.signum(bD) * 400.0 * bAF / (bAF + 27.13);

        double a = (11.0 * rA + -12.0 * gA + bA) / 11.0;
        double b = (rA + gA - 2.0 * bA) / 9.0;
        double u = (20.0 * rA + 20.0 * gA + 21.0 * bA) / 20.0;
        double p2 = (40.0 * rA + 20.0 * gA + bA) / 20.0;

        double radians = Math.atan2(b, a);
        double hue = ColorMath.sanitizeDegreesDouble(Math.toDegrees(radians));
        double hueRad = Math.toRadians(hue);

        double ac = p2 * vc.nbb();
        double j = 100.0 * Math.pow(ac / vc.aw(), vc.c() * vc.z());
        double q = 4.0 / vc.c() * Math.sqrt(j / 100.0) * (vc.aw() + 4.0) * vc.flRoot();

        double huePrime = hue < 20.14 ? hue + 360.0 : hue;
        double eHue = 0.25 * (Math.cos(Math.toRadians(huePrime) + 2.0) + 3.8);
        double p1 = 50000.0 / 13.0 * eHue * vc.nc() * vc.ncb();
        double t = p1 * Math.hypot(a, b) / (u + 0.305);
        double alpha = Math.pow(1.64 - Math.pow(0.29, vc.n()), 0.73) * Math.pow(t, 0.9);
        double c = alpha * Math.sqrt(j / 100.0);
        double colorfulness = c * vc.flRoot();
        double saturation = 50.0 * Math.sqrt((alpha * vc.c()) / (vc.aw() + 4.0));

        double jstar = (1.0 + 100.0 * 0.007) * j / (1.0 + 0.007 * j);
        double mstar = 1.0 / 0.0228 * Math.log1p(0.0228 * colorfulness);
        double astar = mstar * Math.cos(hueRad);
        double bstar = mstar * Math.sin(hueRad);
        return new Cam16(hue, c, j, q, colorfulness, saturation, jstar, astar, bstar);
    }

    /// Creates a CAM16 color from J, C, and hue under default viewing conditions.
    public static Cam16 fromJch(double j, double c, double h) {
        return fromJchInViewingConditions(j, c, h, ViewingConditions.DEFAULT);
    }

    /// Creates a CAM16 color from J, C, and hue under explicit viewing conditions.
    public static Cam16 fromJchInViewingConditions(double j, double c, double h, ViewingConditions vc) {
        double q = 4.0 / vc.c() * Math.sqrt(j / 100.0) * (vc.aw() + 4.0) * vc.flRoot();
        double m = c * vc.flRoot();
        double alpha = c == 0.0 || j == 0.0 ? 0.0 : c / Math.sqrt(j / 100.0);
        double s = 50.0 * Math.sqrt((alpha * vc.c()) / (vc.aw() + 4.0));
        double hueRad = Math.toRadians(h);
        double jstar = (1.0 + 100.0 * 0.007) * j / (1.0 + 0.007 * j);
        double mstar = 1.0 / 0.0228 * Math.log1p(0.0228 * m);
        return new Cam16(h, c, j, q, m, s, jstar, mstar * Math.cos(hueRad), mstar * Math.sin(hueRad));
    }

    /// Creates a CAM16 color from CAM16-UCS coordinates under default viewing conditions.
    public static Cam16 fromUcs(double jstar, double astar, double bstar) {
        return fromUcsInViewingConditions(jstar, astar, bstar, ViewingConditions.DEFAULT);
    }

    /// Creates a CAM16 color from CAM16-UCS coordinates under explicit viewing conditions.
    public static Cam16 fromUcsInViewingConditions(double jstar, double astar, double bstar, ViewingConditions vc) {
        double m = Math.hypot(astar, bstar);
        double m2 = Math.expm1(m * 0.0228) / 0.0228;
        double c = m2 / vc.flRoot();
        double h = ColorMath.sanitizeDegreesDouble(Math.toDegrees(Math.atan2(bstar, astar)));
        double j = jstar / (1.0 - (jstar - 100.0) * 0.007);
        return fromJchInViewingConditions(j, c, h, vc);
    }

    /// Euclidean perceptual distance in CAM16-UCS space.
    public double distance(Cam16 other) {
        double dJ = jstar - other.jstar;
        double dA = astar - other.astar;
        double dB = bstar - other.bstar;
        return 1.41 * Math.pow(Math.sqrt(dJ * dJ + dA * dA + dB * dB), 0.63);
    }

    /// Converts this color back to opaque ARGB under default viewing conditions.
    public int toArgb() {
        return viewed(ViewingConditions.DEFAULT);
    }

    /// Converts this color to opaque ARGB under explicit viewing conditions.
    public int viewed(ViewingConditions vc) {
        double[] xyz = xyzInViewingConditions(vc);
        return ColorMath.argbFromXyz(xyz[0], xyz[1], xyz[2]);
    }

    /// Converts this color to CIE XYZ D65 under explicit viewing conditions.
    double[] xyzInViewingConditions(ViewingConditions vc) {
        double alpha = chroma == 0.0 || j == 0.0 ? 0.0 : chroma / Math.sqrt(j / 100.0);
        double t = Math.pow(alpha / Math.pow(1.64 - Math.pow(0.29, vc.n()), 0.73), 1.0 / 0.9);
        double hRad = Math.toRadians(hue);
        double eHue = 0.25 * (Math.cos(hRad + 2.0) + 3.8);
        double ac = vc.aw() * Math.pow(j / 100.0, 1.0 / vc.c() / vc.z());
        double p1 = eHue * (50000.0 / 13.0) * vc.nc() * vc.ncb();
        double p2 = ac / vc.nbb();
        double hSin = Math.sin(hRad);
        double hCos = Math.cos(hRad);
        double gamma = 23.0 * (p2 + 0.305) * t / (23.0 * p1 + 11.0 * t * hCos + 108.0 * t * hSin);
        double a = gamma * hCos;
        double b = gamma * hSin;
        double rA = (460.0 * p2 + 451.0 * a + 288.0 * b) / 1403.0;
        double gA = (460.0 * p2 - 891.0 * a - 261.0 * b) / 1403.0;
        double bA = (460.0 * p2 - 220.0 * a - 6300.0 * b) / 1403.0;

        double rC = inverseAdapted(rA, vc.fl());
        double gC = inverseAdapted(gA, vc.fl());
        double bC = inverseAdapted(bA, vc.fl());

        double[] rgbD = vc.rgbD();
        return ColorMath.matrixMultiply(new double[]{rC / rgbD[0], gC / rgbD[1], bC / rgbD[2]}, CAM16RGB_TO_XYZ);
    }

    /// Inverts CAM16 hyperbolic cone response adaptation.
    private static double inverseAdapted(double adapted, double fl) {
        double abs = Math.abs(adapted);
        double base = Math.max(0.0, (27.13 * abs) / (400.0 - abs));
        return ColorMath.signum(adapted) * (100.0 / fl) * Math.pow(base, 1.0 / 0.42);
    }

    /// Hue angle in degrees `[0, 360)`.
    public double hue() { return hue; }

    /// Chroma value.
    public double chroma() { return chroma; }

    /// Lightness `J`.
    public double j() { return j; }

    /// Brightness `Q`.
    public double q() { return q; }

    /// Colorfulness `M`.
    public double m() { return m; }

    /// Saturation `s`.
    public double s() { return s; }

    /// CAM16-UCS lightness `J*`.
    public double jstar() { return jstar; }

    /// CAM16-UCS `a*`.
    public double astar() { return astar; }

    /// CAM16-UCS `b*`.
    public double bstar() { return bstar; }
}
