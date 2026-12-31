package org.glavo.oruto.widgets.document;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable inline formatting attributes attached to {@link InlineNode.TextRun} and {@link InlineNode.InlineField}.
@NotNullByDefault
public record TextMarkStyle(
        boolean bold,
        boolean italic,
        boolean underline,
        boolean strikethrough,
        boolean code,
        boolean superscript,
        boolean subscript,
        @Nullable String fontFamily,
        @Nullable Float fontSize,
        @Nullable Color foreground,
        @Nullable Color background,
        @Nullable String linkHref,
        @Nullable String rubyText
) {
    /// Empty mark style inheriting all typography and colors from the enclosing block and theme.
    public static final TextMarkStyle DEFAULT = new TextMarkStyle(
            false, false, false, false, false, false, false,
            null, null, null, null, null, null);

    /// Validates numeric invariants and normalizes blank string attributes to {@code null}.
    public TextMarkStyle {
        if (superscript && subscript) {
            throw new IllegalArgumentException("superscript and subscript are mutually exclusive");
        }
        if (fontSize != null && (!(fontSize > 0f) || !Float.isFinite(fontSize))) {
            throw new IllegalArgumentException("fontSize must be finite and positive: " + fontSize);
        }
        if (fontFamily != null && fontFamily.isBlank()) fontFamily = null;
        if (linkHref != null && linkHref.isBlank()) linkHref = null;
        if (rubyText != null && rubyText.isBlank()) rubyText = null;
    }

    /// Returns {@code true} when no inline attributes are set.
    public boolean isEmpty() {
        return equals(DEFAULT);
    }

    /// Returns a copy with {@code bold} updated.
    public TextMarkStyle withBold(boolean value) {
        return value == bold ? this : new TextMarkStyle(value, italic, underline, strikethrough, code,
                superscript, subscript, fontFamily, fontSize, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code italic} updated.
    public TextMarkStyle withItalic(boolean value) {
        return value == italic ? this : new TextMarkStyle(bold, value, underline, strikethrough, code,
                superscript, subscript, fontFamily, fontSize, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code underline} updated.
    public TextMarkStyle withUnderline(boolean value) {
        return value == underline ? this : new TextMarkStyle(bold, italic, value, strikethrough, code,
                superscript, subscript, fontFamily, fontSize, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code strikethrough} updated.
    public TextMarkStyle withStrikethrough(boolean value) {
        return value == strikethrough ? this : new TextMarkStyle(bold, italic, underline, value, code,
                superscript, subscript, fontFamily, fontSize, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code code} updated.
    public TextMarkStyle withCode(boolean value) {
        return value == code ? this : new TextMarkStyle(bold, italic, underline, strikethrough, value,
                superscript, subscript, fontFamily, fontSize, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code superscript} updated, automatically clearing {@code subscript} when enabled.
    public TextMarkStyle withSuperscript(boolean value) {
        boolean nextSub = value ? false : subscript;
        if (value == superscript && nextSub == subscript) return this;
        return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                value, nextSub, fontFamily, fontSize, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code subscript} updated, automatically clearing {@code superscript} when enabled.
    public TextMarkStyle withSubscript(boolean value) {
        boolean nextSup = value ? false : superscript;
        if (value == subscript && nextSup == superscript) return this;
        return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                nextSup, value, fontFamily, fontSize, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code fontFamily} updated.
    public TextMarkStyle withFontFamily(@Nullable String value) {
        return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                superscript, subscript, value, fontSize, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code fontSize} updated (in logical px).
    public TextMarkStyle withFontSize(@Nullable Float value) {
        return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                superscript, subscript, fontFamily, value, foreground, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code foreground} color updated.
    public TextMarkStyle withForeground(@Nullable Color value) {
        return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                superscript, subscript, fontFamily, fontSize, value, background, linkHref, rubyText);
    }

    /// Returns a copy with {@code background} highlight color updated.
    public TextMarkStyle withBackground(@Nullable Color value) {
        return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                superscript, subscript, fontFamily, fontSize, foreground, value, linkHref, rubyText);
    }

    /// Returns a copy with {@code linkHref} updated.
    public TextMarkStyle withLinkHref(@Nullable String value) {
        return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                superscript, subscript, fontFamily, fontSize, foreground, background, value, rubyText);
    }

    /// Returns a copy with {@code rubyText} updated.
    public TextMarkStyle withRubyText(@Nullable String value) {
        return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                superscript, subscript, fontFamily, fontSize, foreground, background, linkHref, value);
    }

    /// Returns a style overlaying all set flags and non-null attributes of {@code override} onto {@code this}.
    public TextMarkStyle merge(TextMarkStyle override) {
        if (override.isEmpty()) return this;
        boolean nextSup = override.superscript || (!override.subscript && superscript);
        boolean nextSub = override.subscript || (!override.superscript && subscript);
        return new TextMarkStyle(
                bold || override.bold,
                italic || override.italic,
                underline || override.underline,
                strikethrough || override.strikethrough,
                code || override.code,
                nextSup,
                nextSub,
                override.fontFamily != null ? override.fontFamily : fontFamily,
                override.fontSize != null ? override.fontSize : fontSize,
                override.foreground != null ? override.foreground : foreground,
                override.background != null ? override.background : background,
                override.linkHref != null ? override.linkHref : linkHref,
                override.rubyText != null ? override.rubyText : rubyText);
    }

    /// Returns a new mutable builder initialized from {@link #DEFAULT}.
    public static Builder builder() {
        return new Builder(DEFAULT);
    }

    /// Returns a new mutable builder initialized from {@code initial}.
    public static Builder builder(TextMarkStyle initial) {
        return new Builder(initial);
    }

    /// Mutable builder for constructing {@link TextMarkStyle} values cleanly.
    @NotNullByDefault
    public static final class Builder {
        /// Bold flag.
        private boolean bold;
        /// Italic flag.
        private boolean italic;
        /// Underline flag.
        private boolean underline;
        /// Strikethrough flag.
        private boolean strikethrough;
        /// Inline code flag.
        private boolean code;
        /// Superscript flag.
        private boolean superscript;
        /// Subscript flag.
        private boolean subscript;
        /// Optional font family override.
        private @Nullable String fontFamily;
        /// Optional font size override in logical px.
        private @Nullable Float fontSize;
        /// Optional foreground color override.
        private @Nullable Color foreground;
        /// Optional background highlight color override.
        private @Nullable Color background;
        /// Optional hyperlink target URI.
        private @Nullable String linkHref;
        /// Optional ruby annotation text.
        private @Nullable String rubyText;

        /// Creates a builder seeded from {@code initial}.
        private Builder(TextMarkStyle initial) {
            this.bold = initial.bold;
            this.italic = initial.italic;
            this.underline = initial.underline;
            this.strikethrough = initial.strikethrough;
            this.code = initial.code;
            this.superscript = initial.superscript;
            this.subscript = initial.subscript;
            this.fontFamily = initial.fontFamily;
            this.fontSize = initial.fontSize;
            this.foreground = initial.foreground;
            this.background = initial.background;
            this.linkHref = initial.linkHref;
            this.rubyText = initial.rubyText;
        }

        /// Sets bold.
        public Builder bold(boolean value) { this.bold = value; return this; }
        /// Sets italic.
        public Builder italic(boolean value) { this.italic = value; return this; }
        /// Sets underline.
        public Builder underline(boolean value) { this.underline = value; return this; }
        /// Sets strikethrough.
        public Builder strikethrough(boolean value) { this.strikethrough = value; return this; }
        /// Sets inline code.
        public Builder code(boolean value) { this.code = value; return this; }
        /// Sets superscript, clearing subscript when enabled.
        public Builder superscript(boolean value) {
            this.superscript = value;
            if (value) this.subscript = false;
            return this;
        }
        /// Sets subscript, clearing superscript when enabled.
        public Builder subscript(boolean value) {
            this.subscript = value;
            if (value) this.superscript = false;
            return this;
        }
        /// Sets font family override.
        public Builder fontFamily(@Nullable String value) { this.fontFamily = value; return this; }
        /// Sets font size override in logical px.
        public Builder fontSize(@Nullable Float value) { this.fontSize = value; return this; }
        /// Sets foreground color override.
        public Builder foreground(@Nullable Color value) { this.foreground = value; return this; }
        /// Sets background highlight color override.
        public Builder background(@Nullable Color value) { this.background = value; return this; }
        /// Sets hyperlink URI target.
        public Builder linkHref(@Nullable String value) { this.linkHref = value; return this; }
        /// Sets ruby annotation text.
        public Builder rubyText(@Nullable String value) { this.rubyText = value; return this; }

        /// Builds the immutable {@link TextMarkStyle}.
        public TextMarkStyle build() {
            return new TextMarkStyle(bold, italic, underline, strikethrough, code,
                    superscript, subscript, fontFamily, fontSize, foreground, background, linkHref, rubyText);
        }
    }
}
