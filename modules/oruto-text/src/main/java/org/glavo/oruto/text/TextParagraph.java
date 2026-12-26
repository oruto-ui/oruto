package org.glavo.oruto.text;

import org.glavo.oruto.text.unicode.LineBreakClass;
import org.glavo.oruto.text.unicode.UnicodeProperties;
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
    record Span(int start, int end, @Nullable TextStyle style, @Nullable InlineEmbed embed, @Nullable RubyAnnotation ruby) {}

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

    /// Returns true if the text contains any mandatory Unicode line break character (BK, CR, LF, NL).
    static boolean containsHardBreak(String value) {
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            var cls = UnicodeProperties.lineBreakClass(cp);
            if (cls == LineBreakClass.BK || cls == LineBreakClass.CR
                    || cls == LineBreakClass.LF || cls == LineBreakClass.NL) return true;
            i += Character.charCount(cp);
        }
        return false;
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

        /// Keeps the base and its reading together across line breaks.
        public Builder appendRuby(String baseText, TextStyle baseStyle, RubyAnnotation ruby) {
            Objects.requireNonNull(baseStyle);
            Objects.requireNonNull(ruby);
            if (baseText.isEmpty() || containsHardBreak(baseText))
                throw new IllegalArgumentException("Expected a single ruby base");
            if (defaultStyle == null) defaultStyle = baseStyle;
            int start = text.length();
            text.append(baseText);
            spans.add(new Span(start, text.length(), baseStyle, null, ruby));
            return this;
        }

        /// Coalesces adjacent ordinary spans with the same style.
        public Builder append(String value, TextStyle style) {
            Objects.requireNonNull(style);
            if (defaultStyle == null) defaultStyle = style;
            if (!value.isEmpty()) {
                int start = text.length();
                if (!spans.isEmpty() && spans.getLast().ruby == null && !style.combineUpright() && spans.getLast().style == style) start = spans.removeLast().start;
                text.append(value);
                spans.add(new Span(start, text.length(), style, null, null));
            }
            return this;
        }

        /// Appends a single atomic inline object.
        public Builder appendEmbed(InlineEmbed embed) {
            Objects.requireNonNull(embed);
            int start = text.length();
            text.append('\ufffc');
            spans.add(new Span(start, start + 1, null, embed, null));
            return this;
        }

        /// Snapshots this paragraph.
        public TextParagraph build() {
            return new TextParagraph(this);
        }
    }
}
