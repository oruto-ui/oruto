package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.text.TextLayoutResult;

/// A paragraph accessible to ancestor selection regions.
@NotNullByDefault
@SuppressWarnings("exports")
public abstract sealed class TextBlock extends Widget permits TextWidget, RichTextWidget {
    /// Only built-in paragraphs participate in layout projection.
    TextBlock() {}

    /// Plain UTF-16 text with object replacement characters for embeds.
    public abstract String text();

    /// Whether this paragraph allows selection.
    public abstract boolean isSelectable();

    /// Last measured layout, absent before measurement.
    public abstract @Nullable TextLayoutResult lastLayoutResult();
}
