package org.glavo.oruto.svg;

import org.glavo.oruto.base.color.Color;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Parses CSS/SVG colors including hex, `rgb`/`rgba`, `hsl`/`hsla`, all 148 W3C named colors,
/// `none`, and dynamic `currentColor`.
@NotNullByDefault
final class SVGColorParser {
    /// Parsed color value distinguishing `none`, `currentColor`, and concrete RGBA colors.
    sealed interface ColorValue permits ColorValue.None, ColorValue.CurrentColor, ColorValue.Solid, ColorValue.Palette {
        /// A dynamic palette entry with an optional fallback expression.
        @NotNullByDefault
        record Palette(int index, @Nullable ColorValue fallback) implements ColorValue {
            /// Resolves against the active font palette and foreground.
            Color resolve(SVGRenderOptions options) {
                if (index < options.paletteColors().size()) return options.paletteColors().get(index);
                if (fallback instanceof Palette p) return p.resolve(options);
                if (fallback instanceof Solid s) return s.color();
                return fallback instanceof None ? Color.TRANSPARENT : options.currentColor();
            }
        }

        /// Represents `none`.
        record None() implements ColorValue {}
        /// Represents dynamic `currentColor`.
        record CurrentColor() implements ColorValue {}
        /// Represents a concrete color.
        record Solid(Color color) implements ColorValue {}

        /// Shared `none` singleton.
        None NONE = new None();
        /// Shared `currentColor` singleton.
        CurrentColor CURRENT_COLOR = new CurrentColor();
    }

    /// Complete W3C CSS Color / SVG 1.1 named color table (148 keywords).
    private static final @Unmodifiable Map<String, Integer> NAMED = buildNamedColors();

    /// Static utility class.
    private SVGColorParser() {
    }

    /// Parses a color string, returning `null` if empty or unrecognized.
    static @Nullable ColorValue parse(@Nullable String raw) {
        return parse(raw, 0);
    }

    /// Limits nesting independently of the XML depth.
    private static @Nullable ColorValue parse(@Nullable String raw, int depth) {
        if (raw == null || depth >= 16) {
            return null;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return null;
        }
        if (s.startsWith("var(") && s.endsWith(")")) {
            int comma = s.indexOf(',', 4);
            String name = s.substring(4, comma < 0 ? s.length() - 1 : comma).trim();
            if (!name.startsWith("--color")) return null;
            try {
                int index = Integer.parseInt(name.substring(7).trim());
                return index < 0 ? null : new ColorValue.Palette(index, comma < 0 ? null
                        : parse(s.substring(comma + 1, s.length() - 1), depth + 1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        if (s.equals("none")) {
            return ColorValue.NONE;
        }
        if (s.equals("currentcolor")) {
            return ColorValue.CURRENT_COLOR;
        }
        if (s.equals("transparent")) {
            return new ColorValue.Solid(Color.TRANSPARENT);
        }
        if (s.startsWith("#")) {
            Color hex = parseHex(s);
            return hex != null ? new ColorValue.Solid(hex) : null;
        }
        if (s.startsWith("rgb(") || s.startsWith("rgba(")) {
            Color rgb = parseRGB(s);
            return rgb != null ? new ColorValue.Solid(rgb) : null;
        }
        if (s.startsWith("hsl(") || s.startsWith("hsla(")) {
            Color hsl = parseHsl(s);
            return hsl != null ? new ColorValue.Solid(hsl) : null;
        }
        Integer rgb = NAMED.get(s);
        if (rgb != null) {
            int v = rgb;
            return new ColorValue.Solid(Color.srgb8((v >>> 16) & 255, (v >>> 8) & 255, v & 255, 255));
        }
        return null;
    }

    /// Parses `#RGB`, `#RGBA`, `#RRGGBB`, or `#RRGGBBAA`.
    private static @Nullable Color parseHex(String s) {
        try {
            return switch (s.length()) {
                case 4 -> Color.srgb8(
                        dupHex(s.charAt(1)), dupHex(s.charAt(2)), dupHex(s.charAt(3)), 255);
                case 5 -> Color.srgb8(
                        dupHex(s.charAt(1)), dupHex(s.charAt(2)), dupHex(s.charAt(3)), dupHex(s.charAt(4)));
                case 7 -> Color.srgb8(
                        Integer.parseInt(s.substring(1, 3), 16),
                        Integer.parseInt(s.substring(3, 5), 16),
                        Integer.parseInt(s.substring(5, 7), 16),
                        255);
                case 9 -> Color.srgb8(
                        Integer.parseInt(s.substring(1, 3), 16),
                        Integer.parseInt(s.substring(3, 5), 16),
                        Integer.parseInt(s.substring(5, 7), 16),
                        Integer.parseInt(s.substring(7, 9), 16));
                default -> null;
            };
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// Expands a single hex nibble to a full byte (`f` -> `0xff`).
    private static int dupHex(char ch) {
        int d = Character.digit(ch, 16);
        if (d < 0) {
            throw new NumberFormatException("Invalid hex digit");
        }
        return d * 17;
    }

    /// Parses comma or CSS Color 4 space/`/` `rgb(...)` / `rgba(...)`.
    private static @Nullable Color parseRGB(String s) {
        int open = s.indexOf('(');
        int close = s.indexOf(')', open + 1);
        if (open < 0 || close <= open || close != s.length() - 1) {
            return null;
        }
        String[] parts = splitFuncArgs(s.substring(open + 1, close));
        if (parts.length != 3 && parts.length != 4) {
            return null;
        }
        try {
            float r = parseRGBComponent(parts[0]);
            float g = parseRGBComponent(parts[1]);
            float b = parseRGBComponent(parts[2]);
            float a = parts.length == 4 ? parseAlpha(parts[3]) : 1f;
            if (!Float.isFinite(r) || !Float.isFinite(g) || !Float.isFinite(b) || !Float.isFinite(a)) {
                return null;
            }
            return Color.srgb(r, g, b, a);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// Parses one RGB channel (`0..255` or `0%..100%`).
    private static float parseRGBComponent(String token) {
        float value = token.endsWith("%")
                ? Float.parseFloat(token.substring(0, token.length() - 1)) / 100f
                : Float.parseFloat(token) / 255f;
        if (!Float.isFinite(value)) {
            throw new NumberFormatException("Non-finite RGB component");
        }
        return Math.clamp(value, 0f, 1f);
    }

    /// Parses comma or CSS Color 4 space/`/` `hsl(...)` / `hsla(...)`.
    private static @Nullable Color parseHsl(String s) {
        int open = s.indexOf('(');
        int close = s.indexOf(')', open + 1);
        if (open < 0 || close <= open || close != s.length() - 1) {
            return null;
        }
        String[] parts = splitFuncArgs(s.substring(open + 1, close));
        if (parts.length != 3 && parts.length != 4) {
            return null;
        }
        try {
            float h = parseHue(parts[0]);
            float sat = parseUnitClamped(parts[1]);
            float lig = parseUnitClamped(parts[2]);
            float a = parts.length == 4 ? parseAlpha(parts[3]) : 1f;
            return hslToColor(h, sat, lig, a);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// Parses hue angle in degrees (`deg`, `rad`, `turn`, `grad`, or unitless degrees).
    private static float parseHue(String token) {
        float deg;
        if (token.endsWith("deg")) {
            deg = Float.parseFloat(token.substring(0, token.length() - 3));
        } else if (token.endsWith("rad")) {
            deg = (float) Math.toDegrees(Float.parseFloat(token.substring(0, token.length() - 3)));
        } else if (token.endsWith("turn")) {
            deg = Float.parseFloat(token.substring(0, token.length() - 4)) * 360f;
        } else if (token.endsWith("grad")) {
            deg = Float.parseFloat(token.substring(0, token.length() - 4)) * 0.9f;
        } else {
            deg = Float.parseFloat(token);
        }
        if (!Float.isFinite(deg)) {
            throw new NumberFormatException("Non-finite hue");
        }
        float mod = deg % 360f;
        return mod < 0f ? mod + 360f : mod;
    }

    /// Parses a finite unit or percentage token clamped to `[0, 1]`.
    private static float parseUnitClamped(String token) {
        float value = parsePercent(token);
        if (!Float.isFinite(value)) {
            throw new NumberFormatException("Non-finite percentage");
        }
        return Math.clamp(value, 0f, 1f);
    }

    /// Parses a percentage token as a unit float (`50%` -> `0.5f`).
    private static float parsePercent(String token) {
        if (token.endsWith("%")) {
            return Float.parseFloat(token.substring(0, token.length() - 1)) / 100f;
        }
        return Float.parseFloat(token);
    }

    /// Parses an alpha token (`0..1` or `0%..100%`).
    private static float parseAlpha(String token) {
        return parseUnitClamped(token);
    }

    /// Converts HSL (`h` in `[0, 360)`, `s`/`l` in `[0, 1]`) to sRGB {@link Color}.
    private static Color hslToColor(float h, float s, float l, float a) {
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float x = c * (1f - Math.abs(((h / 60f) % 2f) - 1f));
        float m = l - c * 0.5f;
        float r, g, b;
        if (h < 60f) {
            r = c; g = x; b = 0f;
        } else if (h < 120f) {
            r = x; g = c; b = 0f;
        } else if (h < 180f) {
            r = 0f; g = c; b = x;
        } else if (h < 240f) {
            r = 0f; g = x; b = c;
        } else if (h < 300f) {
            r = x; g = 0f; b = c;
        } else {
            r = c; g = 0f; b = x;
        }
        return Color.srgb(Math.clamp(r + m, 0f, 1f), Math.clamp(g + m, 0f, 1f), Math.clamp(b + m, 0f, 1f), a);
    }

    /// Splits CSS color function arguments supporting both comma and space+`/` syntax.
    private static String[] splitFuncArgs(String inner) {
        String normalized = inner.replace(',', ' ').replace('/', ' ').trim();
        if (normalized.isEmpty()) {
            return new String[0];
        }
        return normalized.split("\\s+");
    }

    /// Builds the complete table of 148 standard W3C SVG/CSS named colors.
    private static @Unmodifiable Map<String, Integer> buildNamedColors() {
        var m = new HashMap<String, Integer>(256);
        m.put("aliceblue", 0xF0F8FF); m.put("antiquewhite", 0xFAEBD7); m.put("aqua", 0x00FFFF);
        m.put("aquamarine", 0x7FFFD4); m.put("azure", 0xF0FFFF); m.put("beige", 0xF5F5DC);
        m.put("bisque", 0xFFE4C4); m.put("black", 0x000000); m.put("blanchedalmond", 0xFFEBCD);
        m.put("blue", 0x0000FF); m.put("blueviolet", 0x8A2BE2); m.put("brown", 0xA52A2A);
        m.put("burlywood", 0xDEB887); m.put("cadetblue", 0x5F9EA0); m.put("chartreuse", 0x7FFF00);
        m.put("chocolate", 0xD2691E); m.put("coral", 0xFF7F50); m.put("cornflowerblue", 0x6495ED);
        m.put("cornsilk", 0xFFF8DC); m.put("crimson", 0xDC143C); m.put("cyan", 0x00FFFF);
        m.put("darkblue", 0x00008B); m.put("darkcyan", 0x008B8B); m.put("darkgoldenrod", 0xB8860B);
        m.put("darkgray", 0xA9A9A9); m.put("darkgreen", 0x006400); m.put("darkgrey", 0xA9A9A9);
        m.put("darkkhaki", 0xBDB76B); m.put("darkmagenta", 0x8B008B); m.put("darkolivegreen", 0x556B2F);
        m.put("darkorange", 0xFF8C00); m.put("darkorchid", 0x9932CC); m.put("darkred", 0x8B0000);
        m.put("darksalmon", 0xE9967A); m.put("darkseagreen", 0x8FBC8F); m.put("darkslateblue", 0x483D8B);
        m.put("darkslategray", 0x2F4F4F); m.put("darkslategrey", 0x2F4F4F); m.put("darkturquoise", 0x00CED1);
        m.put("darkviolet", 0x9400D3); m.put("deeppink", 0xFF1493); m.put("deepskyblue", 0x00BFFF);
        m.put("dimgray", 0x696969); m.put("dimgrey", 0x696969); m.put("dodgerblue", 0x1E90FF);
        m.put("firebrick", 0xB22222); m.put("floralwhite", 0xFFFAF0); m.put("forestgreen", 0x228B22);
        m.put("fuchsia", 0xFF00FF); m.put("gainsboro", 0xDCDCDC); m.put("ghostwhite", 0xF8F8FF);
        m.put("gold", 0xFFD700); m.put("goldenrod", 0xDAA520); m.put("gray", 0x808080);
        m.put("green", 0x008000); m.put("greenyellow", 0xADFF2F); m.put("grey", 0x808080);
        m.put("honeydew", 0xF0FFF0); m.put("hotpink", 0xFF69B4); m.put("indianred", 0xCD5C5C);
        m.put("indigo", 0x4B0082); m.put("ivory", 0xFFFFF0); m.put("khaki", 0xF0E68C);
        m.put("lavender", 0xE6E6FA); m.put("lavenderblush", 0xFFF0F5); m.put("lawngreen", 0x7CFC00);
        m.put("lemonchiffon", 0xFFFACD); m.put("lightblue", 0xADD8E6); m.put("lightcoral", 0xF08080);
        m.put("lightcyan", 0xE0FFFF); m.put("lightgoldenrodyellow", 0xFAFAD2); m.put("lightgray", 0xD3D3D3);
        m.put("lightgreen", 0x90EE90); m.put("lightgrey", 0xD3D3D3); m.put("lightpink", 0xFFB6C1);
        m.put("lightsalmon", 0xFFA07A); m.put("lightseagreen", 0x20B2AA); m.put("lightskyblue", 0x87CEFA);
        m.put("lightslategray", 0x778899); m.put("lightslategrey", 0x778899); m.put("lightsteelblue", 0xB0C4DE);
        m.put("lightyellow", 0xFFFFE0); m.put("lime", 0x00FF00); m.put("limegreen", 0x32CD32);
        m.put("linen", 0xFAF0E6); m.put("magenta", 0xFF00FF); m.put("maroon", 0x800000);
        m.put("mediumaquamarine", 0x66CDAA); m.put("mediumblue", 0x0000CD); m.put("mediumorchid", 0xBA55D3);
        m.put("mediumpurple", 0x9370DB); m.put("mediumseagreen", 0x3CB371); m.put("mediumslateblue", 0x7B68EE);
        m.put("mediumspringgreen", 0x00FA9A); m.put("mediumturquoise", 0x48D1CC); m.put("mediumvioletred", 0xC71585);
        m.put("midnightblue", 0x191970); m.put("mintcream", 0xF5FFFA); m.put("mistyrose", 0xFFE4E1);
        m.put("moccasin", 0xFFE4B5); m.put("navajowhite", 0xFFDEAD); m.put("navy", 0x000080);
        m.put("oldlace", 0xFDF5E6); m.put("olive", 0x808000); m.put("olivedrab", 0x6B8E23);
        m.put("orange", 0xFFA500); m.put("orangered", 0xFF4500); m.put("orchid", 0xDA70D6);
        m.put("palegoldenrod", 0xEEE8AA); m.put("palegreen", 0x98FB98); m.put("paleturquoise", 0xAFEEEE);
        m.put("palevioletred", 0xDB7093); m.put("papayawhip", 0xFFEFD5); m.put("peachpuff", 0xFFDAB9);
        m.put("peru", 0xCD853F); m.put("pink", 0xFFC0CB); m.put("plum", 0xDDA0DD);
        m.put("powderblue", 0xB0E0E6); m.put("purple", 0x800080); m.put("rebeccapurple", 0x663399);
        m.put("red", 0xFF0000); m.put("rosybrown", 0xBC8F8F); m.put("royalblue", 0x4169E1);
        m.put("saddlebrown", 0x8B4513); m.put("salmon", 0xFA8072); m.put("sandybrown", 0xF4A460);
        m.put("seagreen", 0x2E8B57); m.put("seashell", 0xFFF5EE); m.put("sienna", 0xA0522D);
        m.put("silver", 0xC0C0C0); m.put("skyblue", 0x87CEEB); m.put("slateblue", 0x6A5ACD);
        m.put("slategray", 0x708090); m.put("slategrey", 0x708090); m.put("snow", 0xFFFAFA);
        m.put("springgreen", 0x00FF7F); m.put("steelblue", 0x4682B4); m.put("tan", 0xD2B48C);
        m.put("teal", 0x008080); m.put("thistle", 0xD8BFD8); m.put("tomato", 0xFF6347);
        m.put("turquoise", 0x40E0D0); m.put("violet", 0xEE82EE); m.put("wheat", 0xF5DEB3);
        m.put("white", 0xFFFFFF); m.put("whitesmoke", 0xF5F5F5); m.put("yellow", 0xFFFF00);
        m.put("yellowgreen", 0x9ACD32);
        return Map.copyOf(m);
    }
}
