package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Declarative item inside a {@link TextFlowWidget} mixing styled text spans and interactive inline widgets.
@NotNullByDefault
public sealed interface InlineItem permits InlineItem.Text, InlineItem.Embed {
    /// A styled text span participating in line wrapping, bidi, links, and selection.
    @NotNullByDefault
    record Text(TextSpan span) implements InlineItem {
        /// Validates that {@code span} is non-null.
        public Text {
            Objects.requireNonNull(span, "span");
        }
    }

    /// A live interactive child widget embedded inline as an atomic object occupying one {@code U+FFFC}.
    @NotNullByDefault
    record Embed(WidgetSpec widget, InlineAlignment alignment, String copyText) implements InlineItem {
        /// Validates required embed properties.
        public Embed {
            Objects.requireNonNull(widget, "widget");
            Objects.requireNonNull(alignment, "alignment");
            Objects.requireNonNull(copyText, "copyText");
        }
    }

    /// Creates a plain unstyled text item.
    static Text text(String content) {
        return new Text(TextSpan.of(Objects.requireNonNull(content, "content")));
    }

    /// Creates a styled text span item.
    static Text text(TextSpan span) {
        return new Text(span);
    }

    /// Creates a baseline-aligned inline widget item with empty clipboard copy text.
    static Embed embed(WidgetSpec widget) {
        return new Embed(widget, InlineAlignment.BASELINE, "");
    }

    /// Creates an aligned inline widget item with empty clipboard copy text.
    static Embed embed(WidgetSpec widget, InlineAlignment alignment) {
        return new Embed(widget, alignment, "");
    }

    /// Creates an aligned inline widget item emitting {@code copyText} during clipboard copy.
    static Embed embed(WidgetSpec widget, InlineAlignment alignment, String copyText) {
        return new Embed(widget, alignment, copyText);
    }
}
