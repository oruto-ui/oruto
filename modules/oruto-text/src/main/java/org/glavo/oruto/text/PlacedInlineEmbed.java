package org.glavo.oruto.text;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Position of an atomic object in paragraph coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
public record PlacedInlineEmbed(InlineEmbed embed, int utf16Offset, int lineIndex, Rect bounds) {}
