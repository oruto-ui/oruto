package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// OS/2 weight, width and slant with fixed-pitch information from post.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontStyle(int weightClass, int widthClass, boolean italic, boolean oblique, boolean monospace) {
}
