package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.text.*;
import java.util.List;
import java.util.Objects;

/// An immutable inline subtree. Null properties inherit from the containing span.
@NotNullByDefault
public record TextSpan(String text, @Nullable InlineEmbed embed, @Unmodifiable List<TextSpan> children,
                       @Nullable @Unmodifiable List<String> fontFamily,
                       @Nullable Float fontSize,
                       @Nullable Float fontWeight,
                       @Nullable FontSlant fontSlant,
                       @Nullable Float fontStretch,
                       @Nullable Color foreground,
                       @Nullable Color background,
                       @Nullable TextDecoration decoration,
                       @Nullable @Unmodifiable List<FontFeature> fontFeatures,
                       @Nullable Float letterSpacing,
                       @Nullable Runnable onClick, @Nullable RubyAnnotation ruby, boolean combineUpright,
                       @Nullable InlineBoxStyle boxStyle) {
    /// Preserves callers omitting {@code boxStyle}.
    public TextSpan(String text, @Nullable InlineEmbed embed, @Unmodifiable List<TextSpan> children,
                    @Nullable @Unmodifiable List<String> fontFamily,
                    @Nullable Float fontSize,
                    @Nullable Float fontWeight,
                    @Nullable FontSlant fontSlant,
                    @Nullable Float fontStretch,
                    @Nullable Color foreground,
                    @Nullable Color background,
                    @Nullable TextDecoration decoration,
                    @Nullable @Unmodifiable List<FontFeature> fontFeatures,
                    @Nullable Float letterSpacing,
                    @Nullable Runnable onClick, @Nullable RubyAnnotation ruby, boolean combineUpright) {
        this(text, embed, children, fontFamily, fontSize, fontWeight, fontSlant, fontStretch, foreground,
                background, decoration, fontFeatures, letterSpacing, onClick, ruby, combineUpright, null);
    }

    public TextSpan(String text, @Nullable InlineEmbed embed, @Unmodifiable List<TextSpan> children,
                       @Nullable @Unmodifiable List<String> fontFamily,
                       @Nullable Float fontSize,
                       @Nullable Float fontWeight,
                       @Nullable FontSlant fontSlant,
                       @Nullable Float fontStretch,
                       @Nullable Color foreground,
                       @Nullable Color background,
                       @Nullable TextDecoration decoration,
                       @Nullable @Unmodifiable List<FontFeature> fontFeatures,
                       @Nullable Float letterSpacing,
                       @Nullable Runnable onClick) {
        this(text, embed, children, fontFamily, fontSize, fontWeight, fontSlant, fontStretch, foreground,
                background, decoration, fontFeatures, letterSpacing, onClick, null, false, null);
    }

    /// Annotates a base string with a reading.
    public static TextSpan ruby(String base, String reading) {
        return builder(base).ruby(new RubyAnnotation(reading)).build();
    }
    /// Owns the child and style lists.
    public TextSpan {
        Objects.requireNonNull(text);
        children = List.copyOf(children);
        if (fontFamily != null) fontFamily = List.copyOf(fontFamily);
        if (fontFeatures != null) fontFeatures = List.copyOf(fontFeatures);
        if (fontStretch != null && !(fontStretch >= 50 && fontStretch <= 200))
            throw new IllegalArgumentException("Invalid font stretch");
    }

    /// Creates an unstyled leaf.
    public static TextSpan of(String text) { return builder(text).build(); }

    /// Creates an inline object placeholder.
    public static TextSpan of(InlineEmbed embed) { return builder("").embed(embed).build(); }

    /// Starts a leaf or a parent with leading text.
    public static Builder builder(String text) { return new Builder(text); }

    /// Starts a grouping span.
    public static Builder builder() { return builder(""); }

    /// Creates a span with inherited properties resolved.
    TextSpan inherit(TextSpan parent) {
        return new TextSpan(text, embed, children,
                fontFamily != null ? fontFamily : parent.fontFamily,
                fontSize != null ? fontSize : parent.fontSize,
                fontWeight != null ? fontWeight : parent.fontWeight,
                fontSlant != null ? fontSlant : parent.fontSlant,
                fontStretch != null ? fontStretch : parent.fontStretch,
                foreground != null ? foreground : parent.foreground,
                background != null ? background : parent.background,
                decoration != null ? decoration : parent.decoration,
                fontFeatures != null ? fontFeatures : parent.fontFeatures,
                letterSpacing != null ? letterSpacing : parent.letterSpacing,
                onClick != null ? onClick : parent.onClick, ruby, combineUpright || parent.combineUpright, boxStyle);
    }

    /// Mutable construction of an immutable span.
    @NotNullByDefault
    public static final class Builder {
        /// Text preceding any nested content.
        private final String text;
        /// Nested spans in logical order.
        private @Unmodifiable List<TextSpan> children = List.of();
        /// Local embed override.
        private @Nullable InlineEmbed embed;
        /// Local fontFamily override.
        private @Nullable @Unmodifiable List<String> fontFamily;
        /// Local fontSize override.
        private @Nullable Float fontSize;
        /// Local fontWeight override.
        private @Nullable Float fontWeight;
        /// Local fontSlant override.
        private @Nullable FontSlant fontSlant;
        /// Local fontStretch override.
        private @Nullable Float fontStretch;
        /// Local foreground override.
        private @Nullable Color foreground;
        /// Local background override.
        private @Nullable Color background;
        /// Local decoration override.
        private @Nullable TextDecoration decoration;
        /// Local fontFeatures override.
        private @Nullable @Unmodifiable List<FontFeature> fontFeatures;
        /// Local letterSpacing override.
        private @Nullable Float letterSpacing;
        /// Local onClick override.
        private @Nullable Runnable onClick;
        private @Nullable RubyAnnotation ruby;
        private boolean combineUpright;
        private @Nullable InlineBoxStyle boxStyle;

        /// Adds an interlinear reading to this span.
        public Builder ruby(RubyAnnotation value) { ruby = value; return this; }
        /// Fits this span horizontally into one vertical em.
        public Builder combineUpright(boolean value) { combineUpright = value; return this; }
        /// Applies non-inherited inline box decoration (background, border, rounded corners, padding).
        public Builder boxStyle(@Nullable InlineBoxStyle value) { boxStyle = value; return this; }

        /// Starts a logical text range.
        private Builder(String text) { this.text = text; }

        /// Appends nested content after the local text.
        public Builder children(TextSpan... values) { children = List.of(values); return this; }

        /// Sets a family stack.
        public Builder fontFamily(String... values) { return fontFamily(List.of(values)); }

        /// Sets OpenType switches.
        public Builder fontFeatures(FontFeature... values) { return fontFeatures(List.of(values)); }

        /// Sets the embed override.
        public Builder embed(InlineEmbed value) { embed = value; return this; }

        /// Sets the fontFamily override.
        public Builder fontFamily(List<String> value) { fontFamily = List.copyOf(value); return this; }

        /// Sets the fontSize override.
        public Builder fontSize(float value) { fontSize = value; return this; }

        /// Sets the fontWeight override.
        public Builder fontWeight(float value) { fontWeight = value; return this; }

        /// Sets the fontSlant override.
        public Builder fontSlant(FontSlant value) { fontSlant = value; return this; }

        /// Sets the fontStretch override.
        public Builder fontStretch(float value) { fontStretch = value; return this; }

        /// Sets the foreground override.
        public Builder foreground(Color value) { foreground = value; return this; }

        /// Sets the background override.
        public Builder background(Color value) { background = value; return this; }

        /// Sets the decoration override.
        public Builder decoration(TextDecoration value) { decoration = value; return this; }

        /// Sets the fontFeatures override.
        public Builder fontFeatures(List<FontFeature> value) { fontFeatures = List.copyOf(value); return this; }

        /// Sets the letterSpacing override.
        public Builder letterSpacing(float value) { letterSpacing = value; return this; }

        /// Sets the onClick override.
        public Builder onClick(Runnable value) { onClick = value; return this; }

        /// Snapshots this subtree.
        public TextSpan build() {
            return new TextSpan(text, embed, children, fontFamily, fontSize, fontWeight, fontSlant, fontStretch,
                    foreground, background, decoration, fontFeatures, letterSpacing, onClick, ruby, combineUpright, boxStyle);
        }
    }
}
