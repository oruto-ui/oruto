package org.glavo.oruto.svg;

import org.glavo.oruto.scene.Path;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Complete SVG path `d` parser supporting all 20 commands, SVGO compact arc flags,
/// and exact W3C SVG 1.1 Appendix F.6.5/F.6.6 elliptical arc to cubic Bezier conversion.
@NotNullByDefault
final class SvgPathParser {
    /// Input path data string.
    private final String data;
    /// Length of {@link #data}.
    private final int len;
    /// Current cursor position.
    private int pos;

    /// Initializes a parser for one path data string.
    private SvgPathParser(String data) {
        this.data = data;
        this.len = data.length();
    }

    /// Parses an SVG `d` attribute into an immutable {@link Path}.
    static Path parse(@Nullable String d) {
        if (d == null || d.isBlank()) {
            return Path.EMPTY;
        }
        var builder = Path.builder();
        new SvgPathParser(d).parseInto(builder);
        return builder.build();
    }

    /// Executes the path command loop and writes verbs directly into `builder`.
    private void parseInto(Path.Builder builder) {
        char cmd = 0;
        char prevCmd = 0;
        float curX = 0f, curY = 0f;
        float startX = 0f, startY = 0f;
        float lastC2X = 0f, lastC2Y = 0f;
        float lastQcx = 0f, lastQcy = 0f;

        while (true) {
            skipWhitespaceAndCommas();
            if (pos >= len) {
                break;
            }
            char ch = data.charAt(pos);
            if (isCommand(ch)) {
                cmd = ch;
                pos++;
            } else if (cmd == 0) {
                throw new SvgException("Path data must start with a command", -1, pos);
            }

            switch (cmd) {
                case 'M', 'm' -> {
                    float x = readNumber();
                    float y = readNumber();
                    if (cmd == 'm') {
                        x += curX;
                        y += curY;
                    }
                    builder.moveTo(x, y);
                    curX = x;
                    curY = y;
                    startX = x;
                    startY = y;
                    prevCmd = cmd;
                    // Subsequent implicit coordinate pairs behave as line-to.
                    cmd = cmd == 'M' ? 'L' : 'l';
                }
                case 'L', 'l' -> {
                    float x = readNumber();
                    float y = readNumber();
                    if (cmd == 'l') {
                        x += curX;
                        y += curY;
                    }
                    builder.lineTo(x, y);
                    curX = x;
                    curY = y;
                    prevCmd = cmd;
                }
                case 'H', 'h' -> {
                    float x = readNumber();
                    if (cmd == 'h') {
                        x += curX;
                    }
                    builder.lineTo(x, curY);
                    curX = x;
                    prevCmd = cmd;
                }
                case 'V', 'v' -> {
                    float y = readNumber();
                    if (cmd == 'v') {
                        y += curY;
                    }
                    builder.lineTo(curX, y);
                    curY = y;
                    prevCmd = cmd;
                }
                case 'C', 'c' -> {
                    float x1 = readNumber(), y1 = readNumber();
                    float x2 = readNumber(), y2 = readNumber();
                    float x = readNumber(), y = readNumber();
                    if (cmd == 'c') {
                        x1 += curX;
                        y1 += curY;
                        x2 += curX;
                        y2 += curY;
                        x += curX;
                        y += curY;
                    }
                    builder.cubicTo(x1, y1, x2, y2, x, y);
                    lastC2X = x2;
                    lastC2Y = y2;
                    curX = x;
                    curY = y;
                    prevCmd = cmd;
                }
                case 'S', 's' -> {
                    float x1, y1;
                    if (prevCmd == 'C' || prevCmd == 'c' || prevCmd == 'S' || prevCmd == 's') {
                        x1 = 2f * curX - lastC2X;
                        y1 = 2f * curY - lastC2Y;
                    } else {
                        x1 = curX;
                        y1 = curY;
                    }
                    float x2 = readNumber(), y2 = readNumber();
                    float x = readNumber(), y = readNumber();
                    if (cmd == 's') {
                        x2 += curX;
                        y2 += curY;
                        x += curX;
                        y += curY;
                    }
                    builder.cubicTo(x1, y1, x2, y2, x, y);
                    lastC2X = x2;
                    lastC2Y = y2;
                    curX = x;
                    curY = y;
                    prevCmd = cmd;
                }
                case 'Q', 'q' -> {
                    float qx = readNumber(), qy = readNumber();
                    float x = readNumber(), y = readNumber();
                    if (cmd == 'q') {
                        qx += curX;
                        qy += curY;
                        x += curX;
                        y += curY;
                    }
                    builder.quadTo(qx, qy, x, y);
                    lastQcx = qx;
                    lastQcy = qy;
                    curX = x;
                    curY = y;
                    prevCmd = cmd;
                }
                case 'T', 't' -> {
                    float qx, qy;
                    if (prevCmd == 'Q' || prevCmd == 'q' || prevCmd == 'T' || prevCmd == 't') {
                        qx = 2f * curX - lastQcx;
                        qy = 2f * curY - lastQcy;
                    } else {
                        qx = curX;
                        qy = curY;
                    }
                    float x = readNumber(), y = readNumber();
                    if (cmd == 't') {
                        x += curX;
                        y += curY;
                    }
                    builder.quadTo(qx, qy, x, y);
                    lastQcx = qx;
                    lastQcy = qy;
                    curX = x;
                    curY = y;
                    prevCmd = cmd;
                }
                case 'A', 'a' -> {
                    float rx = readNumber();
                    float ry = readNumber();
                    float xAxisRotation = readNumber();
                    boolean largeArcFlag = readFlag();
                    boolean sweepFlag = readFlag();
                    float x = readNumber();
                    float y = readNumber();
                    if (cmd == 'a') {
                        x += curX;
                        y += curY;
                    }
                    appendEllipticalArc(builder, curX, curY, rx, ry, xAxisRotation, largeArcFlag, sweepFlag, x, y);
                    curX = x;
                    curY = y;
                    prevCmd = cmd;
                }
                case 'Z', 'z' -> {
                    builder.closePath();
                    curX = startX;
                    curY = startY;
                    prevCmd = cmd;
                    cmd = 0;
                }
                default -> throw new SvgException("Unsupported path command: " + cmd, -1, pos);
            }
        }
    }

    /// Converts an SVG elliptical arc to cubic Bezier segments using W3C SVG 1.1 Appendix F.6.5/F.6.6.
    static void appendEllipticalArc(
            Path.Builder builder,
            double x1, double y1,
            double rxIn, double ryIn,
            double angleDegrees,
            boolean largeArcFlag, boolean sweepFlag,
            double x2, double y2) {
        if (x1 == x2 && y1 == y2) {
            return;
        }
        double rx = Math.abs(rxIn);
        double ry = Math.abs(ryIn);
        if (rx == 0.0 || ry == 0.0) {
            builder.lineTo((float) x2, (float) y2);
            return;
        }

        double phi = Math.toRadians(angleDegrees % 360.0);
        double cosPhi = Math.cos(phi);
        double sinPhi = Math.sin(phi);

        // Step 1: Compute (x1', y1')
        double dx2 = (x1 - x2) * 0.5;
        double dy2 = (y1 - y2) * 0.5;
        double x1p = cosPhi * dx2 + sinPhi * dy2;
        double y1p = -sinPhi * dx2 + cosPhi * dy2;

        // F.6.6: Ensure radii are large enough.
        double rxSq = rx * rx;
        double rySq = ry * ry;
        double x1pSq = x1p * x1p;
        double y1pSq = y1p * y1p;
        double lambda = x1pSq / rxSq + y1pSq / rySq;
        if (lambda > 1.0) {
            double scale = Math.sqrt(lambda);
            rx *= scale;
            ry *= scale;
            rxSq = rx * rx;
            rySq = ry * ry;
        }

        // Step 2: Compute (cx', cy')
        double num = rxSq * rySq - rxSq * y1pSq - rySq * x1pSq;
        double den = rxSq * y1pSq + rySq * x1pSq;
        double factor = den == 0.0 ? 0.0 : Math.sqrt(Math.max(0.0, num / den));
        if (largeArcFlag == sweepFlag) {
            factor = -factor;
        }
        double cxp = factor * (rx * y1p / ry);
        double cyp = factor * (-ry * x1p / rx);

        // Step 3: Compute (cx, cy) from (cx', cy')
        double cx = cosPhi * cxp - sinPhi * cyp + (x1 + x2) * 0.5;
        double cy = sinPhi * cxp + cosPhi * cyp + (y1 + y2) * 0.5;

        // Step 4: Compute theta1 and deltaTheta
        double ux = (x1p - cxp) / rx;
        double uy = (y1p - cyp) / ry;
        double vx = (-x1p - cxp) / rx;
        double vy = (-y1p - cyp) / ry;

        double theta1 = vectorAngle(1.0, 0.0, ux, uy);
        double deltaTheta = vectorAngle(ux, uy, vx, vy);
        if (!sweepFlag && deltaTheta > 0.0) {
            deltaTheta -= 2.0 * Math.PI;
        } else if (sweepFlag && deltaTheta < 0.0) {
            deltaTheta += 2.0 * Math.PI;
        }

        // Split arc into segments of at most 90 degrees.
        int segments = Math.max(1, (int) Math.ceil(Math.abs(deltaTheta) / (Math.PI * 0.5)));
        double segAngle = deltaTheta / segments;
        double t = (4.0 / 3.0) * Math.tan(segAngle * 0.25);

        double startAngle = theta1;
        for (int i = 0; i < segments; i++) {
            double endAngle = startAngle + segAngle;
            double cosA = Math.cos(startAngle);
            double sinA = Math.sin(startAngle);
            double cosB = Math.cos(endAngle);
            double sinB = Math.sin(endAngle);

            // Unit-circle cubic endpoints and control points.
            double p1x = cosA - t * sinA;
            double p1y = sinA + t * cosA;
            double p2x = cosB + t * sinB;
            double p2y = sinB - t * cosB;

            double c1x = cx + cosPhi * (rx * p1x) - sinPhi * (ry * p1y);
            double c1y = cy + sinPhi * (rx * p1x) + cosPhi * (ry * p1y);
            double c2x = cx + cosPhi * (rx * p2x) - sinPhi * (ry * p2y);
            double c2y = cy + sinPhi * (rx * p2x) + cosPhi * (ry * p2y);
            double ex = (i == segments - 1) ? x2 : (cx + cosPhi * (rx * cosB) - sinPhi * (ry * sinB));
            double ey = (i == segments - 1) ? y2 : (cy + sinPhi * (rx * cosB) + cosPhi * (ry * sinB));

            builder.cubicTo((float) c1x, (float) c1y, (float) c2x, (float) c2y, (float) ex, (float) ey);
            startAngle = endAngle;
        }
    }

    /// Computes the signed angle from vector `u` to vector `v`.
    private static double vectorAngle(double ux, double uy, double vx, double vy) {
        double dot = ux * vx + uy * vy;
        double lenProduct = Math.sqrt((ux * ux + uy * uy) * (vx * vx + vy * vy));
        if (lenProduct == 0.0) {
            return 0.0;
        }
        double angle = Math.acos(Math.clamp(dot / lenProduct, -1.0, 1.0));
        return (ux * vy - uy * vx) < 0.0 ? -angle : angle;
    }

    /// Reads one compact SVG arc flag strictly as a single `'0'` or `'1'` character.
    private boolean readFlag() {
        skipWhitespaceAndCommas();
        if (pos >= len) {
            throw new SvgException("Unexpected end of path data while reading arc flag", -1, pos);
        }
        char ch = data.charAt(pos++);
        if (ch == '0') {
            return false;
        }
        if (ch == '1') {
            return true;
        }
        throw new SvgException("Invalid arc flag '" + ch + "'", -1, pos - 1);
    }

    /// Reads one floating-point number, stopping cleanly before adjacent signs, dots, or commands.
    private float readNumber() {
        skipWhitespaceAndCommas();
        if (pos >= len) {
            throw new SvgException("Unexpected end of path data while reading number", -1, pos);
        }
        int start = pos;
        char ch = data.charAt(pos);
        if (ch == '+' || ch == '-') {
            pos++;
        }
        boolean hasDigits = false;
        while (pos < len && isDigit(data.charAt(pos))) {
            hasDigits = true;
            pos++;
        }
        if (pos < len && data.charAt(pos) == '.') {
            pos++;
            while (pos < len && isDigit(data.charAt(pos))) {
                hasDigits = true;
                pos++;
            }
        }
        if (!hasDigits) {
            throw new SvgException("Expected number in path data", -1, start);
        }
        if (pos < len && (data.charAt(pos) == 'e' || data.charAt(pos) == 'E')) {
            pos++;
            if (pos < len && (data.charAt(pos) == '+' || data.charAt(pos) == '-')) {
                pos++;
            }
            int expStart = pos;
            while (pos < len && isDigit(data.charAt(pos))) {
                pos++;
            }
            if (pos == expStart) {
                throw new SvgException("Invalid exponent in path data", -1, start);
            }
        }
        float value;
        try {
            value = Float.parseFloat(data.substring(start, pos));
        } catch (NumberFormatException ex) {
            throw new SvgException("Invalid number in path data", ex);
        }
        if (!Float.isFinite(value)) {
            throw new SvgException("Non-finite coordinate in path data", -1, start);
        }
        return value;
    }

    /// Skips whitespace and optional commas separating arguments.
    private void skipWhitespaceAndCommas() {
        while (pos < len) {
            char ch = data.charAt(pos);
            if (ch == ',' || ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                pos++;
            } else {
                break;
            }
        }
    }

    /// Returns true if `ch` is one of the 20 SVG path command letters.
    private static boolean isCommand(char ch) {
        return switch (ch) {
            case 'M', 'm', 'L', 'l', 'H', 'h', 'V', 'v',
                 'C', 'c', 'S', 's', 'Q', 'q', 'T', 't',
                 'A', 'a', 'Z', 'z' -> true;
            default -> false;
        };
    }

    /// Returns true for ASCII decimal digits.
    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }
}
