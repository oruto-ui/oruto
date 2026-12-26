package org.glavo.oruto.text;

import org.jetbrains.annotations.*;
/// Glyph orientation policy for vertical writing.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TextOrientation {
    /// Follow Unicode vertical orientation.
    MIXED,
    /// Keep all glyphs upright.
    UPRIGHT,
    /// Rotate the entire run clockwise.
    SIDEWAYS,
    /// Keep isolated alphanumerics upright and rotate Latin phrases.
    CJK_SMART
}
