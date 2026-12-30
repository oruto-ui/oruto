package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Converts picker channels and validates editable color strings.
@NotNullByDefault
final class ColorPickerFormatCodec {
    /// No instances.
    private ColorPickerFormatCodec() {}

    /// Converts HSV degrees [0, 360) and unit saturation/value/alpha to sRGB.
    static Color hsvToColor(float hueDegrees, float sat, float val, float alpha) {
        float h = wrapHue(hueDegrees) / 60f;
        float s = clamp01(sat);
        float v = clamp01(val);
        float c = v * s;
        float x = c * (1f - Math.abs((h % 2f) - 1f));
        float m = v - c;
        float r, g, b;
        int sector = (int) Math.floor(h) % 6;
        switch (sector) {
            case 0 -> { r = c; g = x; b = 0; }
            case 1 -> { r = x; g = c; b = 0; }
            case 2 -> { r = 0; g = c; b = x; }
            case 3 -> { r = 0; g = x; b = c; }
            case 4 -> { r = x; g = 0; b = c; }
            default -> { r = c; g = 0; b = x; }
        }
        return Color.srgb(clamp01(r + m), clamp01(g + m), clamp01(b + m), clamp01(alpha));
    }

    /// Converts a color to HSV `{hueDegrees, saturation, value}`.
    static float[] colorToHsv(Color color) {
        Color rgb = color.toSRGB();
        float r = clamp01(rgb.c0());
        float g = clamp01(rgb.c1());
        float b = clamp01(rgb.c2());
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float h = 0f;
        if (delta > 1e-6f) {
            if (max == r) h = 60f * (((g - b) / delta) % 6f);
            else if (max == g) h = 60f * (((b - r) / delta) + 2f);
            else h = 60f * (((r - g) / delta) + 4f);
            h = wrapHue(h);
        }
        float s = max <= 1e-6f ? 0f : delta / max;
        return new float[]{h, s, max};
    }

    /// Formats a color canonically according to the selected format and alpha toggle.
    static String formatColor(Color color, ColorFormat fmt, boolean showAlpha) {
        Color srgb = color.toSRGB();
        float a = showAlpha ? clamp01(srgb.alpha()) : 1f;
        int r8 = Math.round(clamp01(srgb.c0()) * 255f);
        int g8 = Math.round(clamp01(srgb.c1()) * 255f);
        int b8 = Math.round(clamp01(srgb.c2()) * 255f);
        int a8 = Math.round(a * 255f);
        return switch (fmt) {
            case HEX -> showAlpha && a8 < 255
                    ? String.format(Locale.ROOT, "#%02X%02X%02X%02X", r8, g8, b8, a8)
                    : String.format(Locale.ROOT, "#%02X%02X%02X", r8, g8, b8);
            case RGB -> showAlpha && a8 < 255
                    ? String.format(Locale.ROOT, "rgba(%d, %d, %d, %.2f)", r8, g8, b8, a)
                    : String.format(Locale.ROOT, "%d, %d, %d", r8, g8, b8);
            case OKLCH -> {
                var lch = srgb.toOklch();
                yield showAlpha && a8 < 255
                        ? String.format(Locale.ROOT, "oklch(%.3f %.3f %.1f / %.2f)", lch.l(), lch.c(), lch.hueDegrees(), a)
                        : String.format(Locale.ROOT, "%.3f %.3f %.1f", lch.l(), lch.c(), lch.hueDegrees());
            }
        };
    }

    /// Parses a user-entered color string for the specified format, returning null on invalid input.
    static @Nullable Color parseColor(String raw, ColorFormat fmt, boolean showAlpha, float fallbackAlpha) {
        String text = raw.trim();
        if (text.isEmpty()) return null;
        return switch (fmt) {
            case HEX -> parseHex(text, showAlpha);
            case RGB -> parseRGB(text, showAlpha, fallbackAlpha);
            case OKLCH -> parseOklch(text, showAlpha, fallbackAlpha);
        };
    }

    /// Parses `#RGB`, `#RGBA`, `#RRGGBB`, or `#RRGGBBAA` with optional leading `#`.
    private static @Nullable Color parseHex(String text, boolean showAlpha) {
        String hex = text.startsWith("#") ? text.substring(1) : text;
        int len = hex.length();
        if (len != 3 && len != 4 && len != 6 && len != 8) return null;
        for (int i = 0; i < len; i++) {
            if (Character.digit(hex.charAt(i), 16) < 0) return null;
        }
        int r, g, b, a = 255;
        if (len <= 4) {
            r = Character.digit(hex.charAt(0), 16) * 17;
            g = Character.digit(hex.charAt(1), 16) * 17;
            b = Character.digit(hex.charAt(2), 16) * 17;
            if (len == 4 && showAlpha) a = Character.digit(hex.charAt(3), 16) * 17;
        } else {
            r = Integer.parseInt(hex.substring(0, 2), 16);
            g = Integer.parseInt(hex.substring(2, 4), 16);
            b = Integer.parseInt(hex.substring(4, 6), 16);
            if (len == 8 && showAlpha) a = Integer.parseInt(hex.substring(6, 8), 16);
        }
        return Color.srgb8(r, g, b, showAlpha ? a : 255);
    }

    /// Parses `r, g, b`, `rgb(...)`, or `rgba(...)`.
    private static @Nullable Color parseRGB(String text, boolean showAlpha, float fallbackAlpha) {
        String lower = text.toLowerCase(Locale.ROOT);
        String body = text;
        if (lower.startsWith("rgba(") && text.endsWith(")")) body = text.substring(5, text.length() - 1);
        else if (lower.startsWith("rgb(") && text.endsWith(")")) body = text.substring(4, text.length() - 1);
        String[] parts = body.replace('/', ' ').replace(',', ' ').trim().split("\\s+");
        if (parts.length != 3 && parts.length != 4) return null;
        try {
            float r = Float.parseFloat(parts[0]);
            float g = Float.parseFloat(parts[1]);
            float b = Float.parseFloat(parts[2]);
            if (!Float.isFinite(r) || !Float.isFinite(g) || !Float.isFinite(b)
                    || r < 0 || r > 255 || g < 0 || g > 255 || b < 0 || b > 255) return null;
            float a = showAlpha ? fallbackAlpha : 1f;
            if (parts.length == 4) {
                float parsedAlpha = Float.parseFloat(parts[3]);
                if (!Float.isFinite(parsedAlpha) || parsedAlpha < 0 || parsedAlpha > 1) return null;
                a = showAlpha ? parsedAlpha : 1f;
            }
            return Color.srgb(r / 255f, g / 255f, b / 255f, a);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// Parses `oklch(l c h [/ a])` or space/comma-separated `l c h [/ a]`.
    private static @Nullable Color parseOklch(String text, boolean showAlpha, float fallbackAlpha) {
        String lower = text.toLowerCase(Locale.ROOT);
        String body = text;
        if (lower.startsWith("oklch(") && text.endsWith(")")) body = text.substring(6, text.length() - 1);
        String[] parts = body.replace('/', ' ').replace(',', ' ').trim().split("\\s+");
        if (parts.length != 3 && parts.length != 4) return null;
        try {
            String ls = parts[0];
            float l = ls.endsWith("%")
                    ? Float.parseFloat(ls.substring(0, ls.length() - 1)) / 100f
                    : Float.parseFloat(ls);
            float c = Float.parseFloat(parts[1]);
            String hs = parts[2].toLowerCase(Locale.ROOT);
            float h = hs.endsWith("deg")
                    ? Float.parseFloat(hs.substring(0, hs.length() - 3))
                    : Float.parseFloat(hs);
            if (!Float.isFinite(l) || !Float.isFinite(c) || !Float.isFinite(h) || l < 0f || l > 1f || c < 0f) {
                return null;
            }
            float a = showAlpha ? fallbackAlpha : 1f;
            if (parts.length == 4) {
                String as = parts[3];
                float parsedAlpha = as.endsWith("%")
                        ? Float.parseFloat(as.substring(0, as.length() - 1)) / 100f
                        : Float.parseFloat(as);
                if (!Float.isFinite(parsedAlpha) || parsedAlpha < 0f || parsedAlpha > 1f) return null;
                a = showAlpha ? parsedAlpha : 1f;
            }
            Color srgb = Color.oklch(l, c, wrapHue(h), a).toSRGB();
            return Color.srgb(clamp01(srgb.c0()), clamp01(srgb.c1()), clamp01(srgb.c2()), a);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// Tests whether two colors match at 8-bit sRGB precision.
    static boolean sameQuantized(Color a, @Nullable Color b) {
        return b != null && a.toRGBA8() == b.toRGBA8();
    }

    /// Normalizes hue into `[0, 360)`.
    static float wrapHue(float degrees) {
        float h = degrees % 360f;
        return h < 0f ? h + 360f : h;
    }

    /// Clamps a float into `[0, 1]`.
    static float clamp01(float v) {
        return Float.isNaN(v) ? 0f : Math.clamp(v, 0f, 1f);
    }
}
