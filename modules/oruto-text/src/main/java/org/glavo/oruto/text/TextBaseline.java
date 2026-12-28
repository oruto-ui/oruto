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

    /// Converts a design-space displacement to screen Y or column X.
    float shift(FontFace face, TableTag script, boolean vertical, float scale) {
        if (this == AUTO && !face.hasBaselineTable()) return 0;
        var target = this == AUTO ? (vertical ? CENTRAL : ALPHABETIC) : this;
        var metrics = face.metrics();
        float center = (metrics.ascent() + metrics.descent()) * .5f;
        float origin = vertical ? center : 0;
        float factor = vertical ? -scale : scale;
        if (face.hasBaselineTable()) {
            String tag = script.toAscii();
            @Nullable var base = face.defaultBaseline(tag, vertical);
            if (base != null) origin = face.baselineOffset(base, tag, vertical).orElse((int) origin);
            if (target == CENTRAL) {
                var bottom = face.baselineOffset(BaselineTag.IDEOGRAPHIC, tag, vertical);
                var top = face.baselineOffset(BaselineTag.IDEO_TOP, tag, vertical);
                if (bottom.isPresent() && top.isPresent())
                    return ((bottom.getAsInt() + top.getAsInt()) * .5f - origin) * factor;
            } else {
                var coordinate = face.baselineOffset(target.tag(), tag, vertical);
                if (coordinate.isPresent()) return (coordinate.getAsInt() - origin) * factor;
            }
            if (this == AUTO) return 0;
        }
        float value = switch (target) {
            case IDEOGRAPHIC -> metrics.descent();
            case HANGING -> metrics.ascent() * .8f;
            case CENTRAL -> center;
            case MATHEMATICAL -> metrics.xHeight() * .5f;
            default -> 0;
        };
        return (value - origin) * factor;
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
