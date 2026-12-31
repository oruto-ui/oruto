package org.glavo.oruto.text;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;

/// Common line or column reference for runs of different scripts and sizes.
@NotNullByDefault
public enum TextBaseline {
    /// Alphabetic for horizontal lines, central for columns.
    AUTO,
    /// Roman writing line.
    ALPHABETIC,
    /// Ideographic lower or left edge.
    IDEOGRAPHIC,
    /// Hanging writing line.
    HANGING,
    /// Midpoint of the ideographic em box.
    CENTRAL,
    /// Mathematical axis.
    MATHEMATICAL;

    /// Converts a design-space baseline coordinate to a screen Y (horizontal) or column X (vertical) displacement.
    /// OpenType {@code BASE} coordinates are relative to the axis origin ({@code y = 0} for horizontal {@code HorizAxis};
    /// left em-box edge {@code x = 0} for vertical {@code VertAxis}), never relative to {@code defaultBaselineIndex}.
    float shift(FontFace face, TableTag script, boolean vertical, boolean rotated, float scale) {
        if (this == AUTO && !face.hasBaselineTable()) return 0f;
        var target = this == AUTO ? (vertical ? CENTRAL : ALPHABETIC) : this;
        var metrics = face.metrics();
        float horizCenter = (metrics.ascent() + metrics.descent()) * 0.5f;
        if (!vertical) {
            return resolveHorizontalCoordinate(face, script, target, metrics, horizCenter) * scale;
        }
        if (rotated) {
            // Sideways-rotated glyphs originate from horizontal outlines, so align against HorizAxis.
            float horizCoord = resolveHorizontalCoordinate(face, script, target, metrics, horizCenter);
            return (horizCenter - horizCoord) * scale;
        }
        float vertCenter = metrics.unitsPerEm() * 0.5f;
        if (face.hasBaselineTable()) {
            float baseCoord = resolveBaseCoordinate(face, script.toAscii(), target, true, metrics);
            if (!Float.isNaN(baseCoord)) {
                return (vertCenter - baseCoord) * scale;
            }
            if (this == AUTO) return 0f;
        }
        return (horizCenter - fallbackHorizontalCoordinate(target, metrics, horizCenter)) * scale;
    }

    /// Resolves {@code target} on the horizontal axis using {@code BASE.HorizAxis} or font metric fallbacks.
    private static float resolveHorizontalCoordinate(FontFace face, TableTag script, TextBaseline target,
                                                     FontMetrics metrics, float horizCenter) {
        if (face.hasBaselineTable()) {
            float baseCoord = resolveBaseCoordinate(face, script.toAscii(), target, false, metrics);
            if (!Float.isNaN(baseCoord)) return baseCoord;
        }
        return fallbackHorizontalCoordinate(target, metrics, horizCenter);
    }

    /// Reads {@code target} from the requested {@code BASE} axis, returning {@link Float#NaN} when absent.
    private static float resolveBaseCoordinate(FontFace face, String scriptTag, TextBaseline target,
                                               boolean verticalAxis, FontMetrics metrics) {
        if (target == CENTRAL) {
            var ideo = face.baselineOffset(BaselineTag.IDEOGRAPHIC, scriptTag, verticalAxis);
            var idtp = face.baselineOffset(BaselineTag.IDEO_TOP, scriptTag, verticalAxis);
            if (ideo.isPresent() && idtp.isPresent()) {
                return (ideo.getAsInt() + idtp.getAsInt()) * 0.5f;
            }
            var icfb = face.baselineOffset(BaselineTag.IDEO_EM_BOTTOM, scriptTag, verticalAxis);
            var icft = face.baselineOffset(BaselineTag.IDEO_EM_TOP, scriptTag, verticalAxis);
            if (icfb.isPresent() && icft.isPresent()) {
                return (icfb.getAsInt() + icft.getAsInt()) * 0.5f;
            }
            if (ideo.isPresent()) {
                return ideo.getAsInt() + metrics.unitsPerEm() * 0.5f;
            }
            return Float.NaN;
        }
        var coordinate = face.baselineOffset(target.tag(), scriptTag, verticalAxis);
        return coordinate.isPresent() ? coordinate.getAsInt() : Float.NaN;
    }

    /// Computes horizontal design-unit baseline fallbacks when {@code BASE} is missing or omits {@code target}.
    private static float fallbackHorizontalCoordinate(TextBaseline target, FontMetrics metrics, float horizCenter) {
        return switch (target) {
            case IDEOGRAPHIC -> metrics.descent();
            case HANGING -> metrics.ascent() * 0.8f;
            case CENTRAL -> horizCenter;
            case MATHEMATICAL -> metrics.xHeight() * 0.5f;
            default -> 0f;
        };
    }

    /// Maps noncentral references to OpenType tags.
    private BaselineTag tag() {
        return switch (this) {
            case IDEOGRAPHIC -> BaselineTag.IDEOGRAPHIC;
            case HANGING -> BaselineTag.HANGING;
            case MATHEMATICAL -> BaselineTag.MATH;
            default -> BaselineTag.ROMAN;
        };
    }
}
