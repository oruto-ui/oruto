package org.glavo.oruto.svg;

import org.glavo.oruto.base.geometry.Affine;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Parses SVG `transform` and `gradientTransform` attribute lists into {@link Affine}.
@NotNullByDefault
final class SvgTransformParser {
    /// Static utility class.
    private SvgTransformParser() {
    }

    /// Parses a chained transform string, returning {@link Affine#IDENTITY} for null or blank input.
    static Affine parse(@Nullable String input) {
        if (input == null || input.isBlank()) {
            return Affine.IDENTITY;
        }
        Affine result = Affine.IDENTITY;
        int i = 0;
        int n = input.length();
        while (i < n) {
            i = skipSep(input, i, n);
            if (i >= n) {
                break;
            }
            int nameStart = i;
            while (i < n && Character.isLetter(input.charAt(i))) {
                i++;
            }
            String fn = input.substring(nameStart, i);
            while (i < n && Character.isWhitespace(input.charAt(i))) {
                i++;
            }
            if (i >= n || input.charAt(i) != '(') {
                throw new SvgException("Expected '(' in transform: " + input, -1, i);
            }
            int close = input.indexOf(')', i + 1);
            if (close < 0) {
                throw new SvgException("Unterminated transform function: " + fn, -1, i);
            }
            var args = parseNumbers(input.substring(i + 1, close));
            result = result.multiply(toAffine(fn, args));
            i = close + 1;
        }
        return result;
    }

    /// Converts one named SVG transform function and its arguments into an {@link Affine}.
    private static Affine toAffine(String fn, ArrayList<Float> args) {
        return switch (fn) {
            case "matrix" -> {
                if (args.size() != 6) {
                    throw new SvgException("matrix() expects 6 arguments");
                }
                yield new Affine(args.get(0), args.get(2), args.get(4), args.get(1), args.get(3), args.get(5));
            }
            case "translate" -> {
                if (args.isEmpty() || args.size() > 2) {
                    throw new SvgException("translate() expects 1 or 2 arguments");
                }
                float tx = args.get(0);
                float ty = args.size() == 2 ? args.get(1) : 0f;
                yield Affine.translate(tx, ty);
            }
            case "scale" -> {
                if (args.isEmpty() || args.size() > 2) {
                    throw new SvgException("scale() expects 1 or 2 arguments");
                }
                float sx = args.get(0);
                float sy = args.size() == 2 ? args.get(1) : sx;
                yield Affine.scale(sx, sy);
            }
            case "rotate" -> {
                if (args.size() != 1 && args.size() != 3) {
                    throw new SvgException("rotate() expects 1 or 3 arguments");
                }
                float rad = (float) Math.toRadians(args.get(0));
                if (args.size() == 1) {
                    yield Affine.rotate(rad);
                }
                float cx = args.get(1);
                float cy = args.get(2);
                yield Affine.translate(cx, cy).multiply(Affine.rotate(rad)).multiply(Affine.translate(-cx, -cy));
            }
            case "skewX" -> {
                if (args.size() != 1) {
                    throw new SvgException("skewX() expects 1 argument");
                }
                yield Affine.skew((float) Math.tan(Math.toRadians(args.get(0))), 0f);
            }
            case "skewY" -> {
                if (args.size() != 1) {
                    throw new SvgException("skewY() expects 1 argument");
                }
                yield Affine.skew(0f, (float) Math.tan(Math.toRadians(args.get(0))));
            }
            default -> throw new SvgException("Unsupported transform function: " + fn);
        };
    }

    /// Reads comma- or whitespace-separated floating-point numbers.
    private static ArrayList<Float> parseNumbers(String text) {
        var list = new ArrayList<Float>(6);
        int i = 0;
        int n = text.length();
        while (i < n) {
            i = skipSep(text, i, n);
            if (i >= n) {
                break;
            }
            int start = i;
            if (text.charAt(i) == '+' || text.charAt(i) == '-') {
                i++;
            }
            boolean dot = false;
            while (i < n) {
                char ch = text.charAt(i);
                if (ch >= '0' && ch <= '9') {
                    i++;
                } else if (ch == '.' && !dot) {
                    dot = true;
                    i++;
                } else {
                    break;
                }
            }
            if (i < n && (text.charAt(i) == 'e' || text.charAt(i) == 'E')) {
                i++;
                if (i < n && (text.charAt(i) == '+' || text.charAt(i) == '-')) {
                    i++;
                }
                while (i < n && text.charAt(i) >= '0' && text.charAt(i) <= '9') {
                    i++;
                }
            }
            if (i == start) {
                throw new SvgException("Invalid number in transform: " + text, -1, i);
            }
            float value;
            try {
                value = Float.parseFloat(text.substring(start, i));
            } catch (NumberFormatException ex) {
                throw new SvgException("Invalid number in transform: " + text, ex);
            }
            if (!Float.isFinite(value)) {
                throw new SvgException("Non-finite number in transform: " + text, -1, start);
            }
            list.add(value);
        }
        return list;
    }

    /// Advances past whitespace and optional commas.
    private static int skipSep(String s, int i, int n) {
        while (i < n) {
            char ch = s.charAt(i);
            if (ch == ',' || Character.isWhitespace(ch)) {
                i++;
            } else {
                break;
            }
        }
        return i;
    }
}
