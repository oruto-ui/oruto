package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Treatment of the last visible line when content does not fit.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TextOverflow {
    CLIP, ELLIPSIS
}
