package org.glavo.oruto.font;

import org.jetbrains.annotations.*;

/// A four-character OpenType baseline identifier.
@NotNullByDefault
public record BaselineTag(int value) {
    /// Alphabetic baseline.
    public static final BaselineTag ROMAN = of("romn");
    /// Ideographic em-box bottom or left.
    public static final BaselineTag IDEOGRAPHIC = of("ideo");
    /// Ideographic character face bottom or left.
    public static final BaselineTag IDEO_EM_BOTTOM = of("icfb");
    /// Ideographic character face top or right.
    public static final BaselineTag IDEO_EM_TOP = of("icft");
    /// Ideographic em-box top or right.
    public static final BaselineTag IDEO_TOP = of("idtp");
    /// Hanging baseline.
    public static final BaselineTag HANGING = of("hang");
    /// Mathematical axis.
    public static final BaselineTag MATH = of("math");

    /// Requires a printable ASCII tag.
    public BaselineTag {
        TableTag.of(new TableTag(value).toAscii());
    }

    /// Packs a baseline tag, retaining padding spaces.
    public static BaselineTag of(String name) { return new BaselineTag(TableTag.of(name).value()); }

    /// Returns the four-character spelling.
    @Override public String toString() { return new TableTag(value).toAscii(); }
}
