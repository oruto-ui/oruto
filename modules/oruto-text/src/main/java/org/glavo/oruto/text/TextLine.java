package org.glavo.oruto.text;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// A row or column, excluding trailing mandatory separators. Baseline is a physical y or x.
@SuppressWarnings("exports")
@NotNullByDefault
public record TextLine(int startUtf16, int endUtf16, Rect bounds, float baseline) {}
