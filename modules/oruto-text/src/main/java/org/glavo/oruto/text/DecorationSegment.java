package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.Nullable;

/// A decoration in paragraph coordinates. Null color inherits the foreground.
@SuppressWarnings("exports")
@NotNullByDefault
public record DecorationSegment(TextDecorationLine line, TextDecorationStyle style, float x, float y,
                                float width, float thickness, @Nullable Color color) {}
