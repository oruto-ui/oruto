package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable floating obstacle placed along a logical edge inside an {@link ExclusionFlowWidget}.
///
/// @param content      reusable widget specification rendered as the floating obstacle
/// @param edge         logical anchor edge ({@link FloatEdge#START} or {@link FloatEdge#END})
/// @param marginInline horizontal breathing space separating text from the float
/// @param marginBlock  bottom spacing separating wrapped text below the float
@NotNullByDefault
public record FloatingItem(WidgetSpec content, FloatEdge edge, float marginInline, float marginBlock) {
    /// Validates non-null content/edge and finite non-negative margins.
    public FloatingItem {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(edge, "edge");
        if (!(marginInline >= 0f && Float.isFinite(marginInline))) {
            throw new IllegalArgumentException("Invalid inline margin: " + marginInline);
        }
        if (!(marginBlock >= 0f && Float.isFinite(marginBlock))) {
            throw new IllegalArgumentException("Invalid block margin: " + marginBlock);
        }
    }

    /// Creates a leading-edge float (left in LTR, right in RTL).
    public static FloatingItem start(WidgetSpec content, float marginInline, float marginBlock) {
        return new FloatingItem(content, FloatEdge.START, marginInline, marginBlock);
    }

    /// Creates a trailing-edge float (right in LTR, left in RTL).
    public static FloatingItem end(WidgetSpec content, float marginInline, float marginBlock) {
        return new FloatingItem(content, FloatEdge.END, marginInline, marginBlock);
    }
}
