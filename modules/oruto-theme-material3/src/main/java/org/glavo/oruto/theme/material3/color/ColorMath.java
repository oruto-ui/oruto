package org.glavo.oruto.theme.material3.color;

import org.jetbrains.annotations.NotNullByDefault;

/// Colorimetric conversions between sRGB, linear RGB, CIE XYZ D65, CIE L*, and CIE Lab.
@NotNullByDefault
final class ColorMath {
    /// sRGB to CIE XYZ D65 matrix.
    static final double[][] SRGB_TO_XYZ = {
            {0.41233895, 0.35762064, 0.18051042},
            {0.2126, 0.7152, 0.0722},
            {0.01932141, 0.11916382, 0.95034478}
    };

    /// CIE XYZ D65 to sRGB matrix.
    static final double[][] XYZ_TO_SRGB = {
            {3.2413774792388685, -1.5376652402851851, -0.49885366846268053},
            {-0.9691452513005321, 1.8758853451067872, 0.04156585616912061},
            {0.05562093689691305, -0.20395524564742123, 1.0571799111220335}
    };

    /// D65 standard illuminant white point in XYZ scaled to Y = 100.
    static final double[] WHITE_POINT_D65 = {95.047, 100.0, 108.883};

    /// Static color math utilities only.
    private ColorMath() {}

    /// Packs opaque sRGB channel bytes into 0xAARRGGBB.
    static int argbFromRgb(int red, int green, int blue) {
        return (255 << 24) | ((red & 255) << 16) | ((green & 255) << 8) | (blue & 255);
    }

    /// Extracts the 8-bit red component from ARGB.
    static int redFromArgb(int argb) {
        return (argb >> 16) & 255;
    }

    /// Extracts the 8-bit green component from ARGB.
    static int greenFromArgb(int argb) {
        return (argb >> 8) & 255;
    }

    /// Extracts the 8-bit blue component from ARGB.
    static int blueFromArgb(int argb) {
        return argb & 255;
    }

    /// Converts an 8-bit sRGB channel (0..255) to linear intensity (0..100).
    static double linearized(int rgbComponent) {
        double normalized = rgbComponent / 255.0;
        if (normalized <= 0.040449936) {
            return normalized / 12.92 * 100.0;
        }
        return Math.pow((normalized + 0.055) / 1.055, 2.4) * 100.0;
    }

    /// Converts a linear intensity (0..100) to a clamped 8-bit sRGB channel (0..255).
    static int delinearized(double rgbComponent) {
        double normalized = rgbComponent / 100.0;
        double delinearized = normalized <= 0.0031308
                ? normalized * 12.92
                : 1.055 * Math.pow(normalized, 1.0 / 2.4) - 0.055;
        return Math.clamp((int) Math.round(delinearized * 255.0), 0, 255);
    }

    /// Packs linear RGB values in 0..100 into an opaque ARGB integer.
    static int argbFromLinrgb(double[] linrgb) {
        return argbFromRgb(delinearized(linrgb[0]), delinearized(linrgb[1]), delinearized(linrgb[2]));
    }

    /// Computes CIE Y (0..100) from CIE L* (0..100).
    static double yFromLstar(double lstar) {
        return 100.0 * labInvf((lstar + 16.0) / 116.0);
    }

    /// Computes CIE L* (0..100) from CIE Y (0..100).
    static double lstarFromY(double y) {
        return labF(y / 100.0) * 116.0 - 16.0;
    }

    /// Computes CIE L* tone (0..100) for an ARGB color.
    static double lstarFromArgb(int argb) {
        double y = xyzFromArgb(argb)[1];
        return 116.0 * labF(y / 100.0) - 16.0;
    }

    /// Builds a neutral grayscale ARGB color matching the requested CIE L* tone.
    static int argbFromLstar(double lstar) {
        double y = yFromLstar(lstar);
        int component = delinearized(y);
        return argbFromRgb(component, component, component);
    }

    /// Converts an ARGB color to CIE XYZ D65 scaled to Y = 100.
    static double[] xyzFromArgb(int argb) {
        double r = linearized(redFromArgb(argb));
        double g = linearized(greenFromArgb(argb));
        double b = linearized(blueFromArgb(argb));
        return matrixMultiply(new double[]{r, g, b}, SRGB_TO_XYZ);
    }

    /// Converts CIE XYZ D65 scaled to Y = 100 into an opaque ARGB color.
    static int argbFromXyz(double x, double y, double z) {
        double[] lin = matrixMultiply(new double[]{x, y, z}, XYZ_TO_SRGB);
        return argbFromLinrgb(lin);
    }

    /// Converts an ARGB color into CIE Lab (D65) coordinates.
    static double[] labFromArgb(int argb) {
        double[] xyz = xyzFromArgb(argb);
        double fx = labF(xyz[0] / WHITE_POINT_D65[0]);
        double fy = labF(xyz[1] / WHITE_POINT_D65[1]);
        double fz = labF(xyz[2] / WHITE_POINT_D65[2]);
        return new double[]{116.0 * fy - 16.0, 500.0 * (fx - fy), 200.0 * (fy - fz)};
    }

    /// Converts CIE Lab (D65) coordinates into an opaque ARGB color.
    static int argbFromLab(double l, double a, double b) {
        double fy = (l + 16.0) / 116.0;
        double fx = a / 500.0 + fy;
        double fz = fy - b / 200.0;
        double x = labInvf(fx) * WHITE_POINT_D65[0];
        double y = labInvf(fy) * WHITE_POINT_D65[1];
        double z = labInvf(fz) * WHITE_POINT_D65[2];
        return argbFromXyz(x, y, z);
    }

    /// Forward CIE Lab transfer function.
    private static double labF(double t) {
        double e = 216.0 / 24389.0;
        double kappa = 24389.0 / 27.0;
        return t > e ? Math.cbrt(t) : (kappa * t + 16.0) / 116.0;
    }

    /// Inverse CIE Lab transfer function.
    private static double labInvf(double ft) {
        double e = 216.0 / 24389.0;
        double kappa = 24389.0 / 27.0;
        double ft3 = ft * ft * ft;
        return ft3 > e ? ft3 : (116.0 * ft - 16.0) / kappa;
    }

    /// Linearly interpolates between start and stop.
    static double lerp(double start, double stop, double amount) {
        return (1.0 - amount) * start + amount * stop;
    }

    /// Multiplies a 3-element row vector by a 3x3 matrix.
    static double[] matrixMultiply(double[] row, double[][] matrix) {
        double a = row[0] * matrix[0][0] + row[1] * matrix[0][1] + row[2] * matrix[0][2];
        double b = row[0] * matrix[1][0] + row[1] * matrix[1][1] + row[2] * matrix[1][2];
        double c = row[0] * matrix[2][0] + row[1] * matrix[2][1] + row[2] * matrix[2][2];
        return new double[]{a, b, c};
    }

    /// Normalizes an angle in degrees into [0, 360).
    static double sanitizeDegreesDouble(double degrees) {
        degrees = degrees % 360.0;
        if (degrees < 0.0) {
            degrees += 360.0;
        }
        return degrees;
    }

    /// Shortest angular distance between two angles in degrees (0..180).
    static double differenceDegrees(double a, double b) {
        return 180.0 - Math.abs(Math.abs(a - b) - 180.0);
    }

    /// Sign of the shortest rotation direction from `from` to `to` (+1 or -1).
    static double rotationDirection(double from, double to) {
        double increasing = sanitizeDegreesDouble(to - from);
        return increasing <= 180.0 ? 1.0 : -1.0;
    }

    /// Returns -1, 0, or +1 indicating the sign of `num`.
    static int signum(double num) {
        return num < 0 ? -1 : num == 0 ? 0 : 1;
    }
}
