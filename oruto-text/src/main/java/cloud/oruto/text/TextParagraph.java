package cloud.oruto.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable style ranges and atomic objects in one UTF-16 string.
/// At a style change inside a grapheme, its first scalar determines styling.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TextParagraph {
    /// Backing string with one replacement character per embed.
    private final String text;
    /// Ordered non-overlapping source spans.
    final @Unmodifiable List<Span> spans;
    /// Metrics for empty lines when supplied.
    final @Nullable TextStyle defaultStyle;

    /// A span contains either styled text or one object.
    @NotNullByDefault
    record Span(int start, int end, @Nullable TextStyle style, @Nullable InlineEmbed embed) {}

    /// Snapshots the source ranges.
    private TextParagraph(Builder b) {
        text = b.text.toString();
        spans = List.copyOf(b.spans);
        defaultStyle = b.defaultStyle;
    }

    /// Creates a single-style paragraph.
    public static TextParagraph of(String text, TextStyle style) {
        return builder().append(text, style).build();
    }

    /// Starts a new paragraph.
    public static Builder builder() {
        return new Builder();
    }

    /// Returns logical text, including object placeholders.
    public String text() {
        return text;
    }

    /// Collects text and objects in logical order.
    @NotNullByDefault
    public static final class Builder {
        /// UTF-16 source under construction.
        private final StringBuilder text = new StringBuilder();
        /// Contiguous styled ranges.
        private final List<Span> spans = new ArrayList<>();
        /// First declared style, including empty text.
        private @Nullable TextStyle defaultStyle;

        /// Starts empty.
        public Builder() {}

        /// Coalesces adjacent spans with the same style.
        public Builder append(String value, TextStyle style) {
            Objects.requireNonNull(style);
            if (defaultStyle == null) defaultStyle = style;
            if (!value.isEmpty()) {
                int start = text.length();
                if (!spans.isEmpty() && spans.getLast().style == style) start = spans.removeLast().start;
                text.append(value);
                spans.add(new Span(start, text.length(), style, null));
            }
            return this;
        }

        /// Appends a single atomic inline object.
        public Builder appendEmbed(InlineEmbed embed) {
            Objects.requireNonNull(embed);
            int start = text.length();
            text.append('\ufffc');
            spans.add(new Span(start, start + 1, null, embed));
            return this;
        }

        /// Snapshots this paragraph.
        public TextParagraph build() {
            return new TextParagraph(this);
        }
    }
}
