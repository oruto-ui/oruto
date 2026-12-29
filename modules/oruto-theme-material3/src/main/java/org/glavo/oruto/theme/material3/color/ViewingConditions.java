package org.glavo.oruto.theme.material3.color;

import org.jetbrains.annotations.NotNullByDefault;

/// CAM16 viewing conditions describing white point, luminance, and surround adaptation.
@NotNullByDefault
public final class ViewingConditions {
    /// Standard sRGB D65 viewing conditions used by Material Design 3 HCT.
    public static final ViewingConditions DEFAULT = defaultWithBackgroundLstar(50.0);

    /// Achromatic response to white.
    private final double aw;
    /// Background induction factor.
    private final double nbb;
    /// Chromatic induction factor.
    private final double ncb;
    /// Surround nonlinearity exponent.
    private final double c;
    /// Chromatic induction constant.
    private final double nc;
    /// Background luminance ratio.
    private final double n;
    /// Chromatic adaptation RGB scaling factors.
    private final double[] rgbD;
    /// Luminance level adaptation factor.
    private final double fl;
    /// Fourth root of the luminance level adaptation factor.
    private final double flRoot;
    /// Base exponential nonlinearity parameter.
    private final double z;

    /// Stores precomputed CAM16 viewing-condition constants.
    private ViewingConditions(double n, double aw, double nbb, double ncb, double c, double nc,
                              double[] rgbD, double fl, double flRoot, double z) {
        this.n = n;
        this.aw = aw;
        this.nbb = nbb;
        this.ncb = ncb;
        this.c = c;
        this.nc = nc;
        this.rgbD = rgbD;
        this.fl = fl;
        this.flRoot = flRoot;
        this.z = z;
    }

    /// Creates default sRGB viewing conditions with a custom background CIE L* tone.
    public static ViewingConditions defaultWithBackgroundLstar(double lstar) {
        return make(
                ColorMath.WHITE_POINT_D65,
                200.0 / Math.PI * ColorMath.yFromLstar(50.0) / 100.0,
                lstar,
                2.0,
                false);
    }

    /// Computes CAM16 viewing conditions from explicit white point, adapting luminance, and surround.
    public static ViewingConditions make(double[] whitePoint, double adaptingLuminance,
                                         double backgroundLstar, double surround, boolean discountingIlluminant) {
        double clampedBg = Math.max(0.1, backgroundLstar);
        double[][] matrix = Cam16.XYZ_TO_CAM16RGB;
        double rW = whitePoint[0] * matrix[0][0] + whitePoint[1] * matrix[0][1] + whitePoint[2] * matrix[0][2];
        double gW = whitePoint[0] * matrix[1][0] + whitePoint[1] * matrix[1][1] + whitePoint[2] * matrix[1][2];
        double bW = whitePoint[0] * matrix[2][0] + whitePoint[1] * matrix[2][1] + whitePoint[2] * matrix[2][2];
        double f = 0.8 + surround / 10.0;
        double c = f >= 0.9
                ? ColorMath.lerp(0.59, 0.69, (f - 0.9) * 10.0)
                : ColorMath.lerp(0.525, 0.59, (f - 0.8) * 10.0);
        double d = discountingIlluminant ? 1.0
                : f * (1.0 - (1.0 / 3.6) * Math.exp((-adaptingLuminance - 42.0) / 92.0));
        d = Math.clamp(d, 0.0, 1.0);
        double[] rgbD = {
                d * (100.0 / rW) + 1.0 - d,
                d * (100.0 / gW) + 1.0 - d,
                d * (100.0 / bW) + 1.0 - d
        };
        double k = 1.0 / (5.0 * adaptingLuminance + 1.0);
        double k4 = k * k * k * k;
        double k4F = 1.0 - k4;
        double fl = k4 * adaptingLuminance + 0.1 * k4F * k4F * Math.cbrt(5.0 * adaptingLuminance);
        double n = ColorMath.yFromLstar(clampedBg) / whitePoint[1];
        double z = 1.48 + Math.sqrt(n);
        double nbb = 0.725 / Math.pow(n, 0.2);
        double[] rgbAFactors = {
                Math.pow(fl * rgbD[0] * rW / 100.0, 0.42),
                Math.pow(fl * rgbD[1] * gW / 100.0, 0.42),
                Math.pow(fl * rgbD[2] * bW / 100.0, 0.42)
        };
        double[] rgbA = {
                400.0 * rgbAFactors[0] / (rgbAFactors[0] + 27.13),
                400.0 * rgbAFactors[1] / (rgbAFactors[1] + 27.13),
                400.0 * rgbAFactors[2] / (rgbAFactors[2] + 27.13)
        };
        double aw = (2.0 * rgbA[0] + rgbA[1] + 0.05 * rgbA[2]) * nbb;
        return new ViewingConditions(n, aw, nbb, nbb, c, f, rgbD, fl, Math.pow(fl, 0.25), z);
    }

    /// Background luminance ratio.
    public double n() { return n; }

    /// Achromatic response to white.
    public double aw() { return aw; }

    /// Background brightness induction factor.
    public double nbb() { return nbb; }

    /// Chromatic induction factor.
    public double ncb() { return ncb; }

    /// Surround nonlinearity exponent.
    public double c() { return c; }

    /// Chromatic surround factor.
    public double nc() { return nc; }

    /// Returns a copy of the chromatic adaptation RGB scaling factors.
    public double[] rgbD() { return rgbD.clone(); }

    /// Luminance adaptation factor.
    public double fl() { return fl; }

    /// Fourth root of the luminance adaptation factor.
    public double flRoot() { return flRoot; }

    /// Base exponential nonlinearity parameter.
    public double z() { return z; }
}
