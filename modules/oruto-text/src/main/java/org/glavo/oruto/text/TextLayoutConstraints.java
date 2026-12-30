package org.glavo.oruto.text;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A positive chunk budget limits each visual line to batches of 4096 UTF-16 units.
/// Infinite measure allows unwrapped text up to that safety limit.
@NotNullByDefault
public record TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                    TextAlign alignment, long revision, int maxLineChunks,
                                    int maxLines, TextOverflow overflow, Hyphens hyphens,
                                    @Nullable HyphenationProvider hyphenator, Locale locale, TextBaseline baseline,
                                    ParagraphFormat paragraphFormat) {
    /// Preserves default paragraph formatting for existing callers.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                 TextAlign alignment, long revision, int maxLineChunks, int maxLines,
                                 TextOverflow overflow, Hyphens hyphens, @Nullable HyphenationProvider hyphenator,
                                 Locale locale, TextBaseline baseline) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks, maxLines,
                overflow, hyphens, hyphenator, locale, baseline, ParagraphFormat.DEFAULT);
    }

    /// Preserves automatic alignment for existing callers.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                 TextAlign alignment, long revision, int maxLineChunks, int maxLines,
                                 TextOverflow overflow, Hyphens hyphens, @Nullable HyphenationProvider hyphenator,
                                 Locale locale) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks, maxLines,
                overflow, hyphens, hyphenator, locale, TextBaseline.AUTO, ParagraphFormat.DEFAULT);
    }

    /// Changes the shared baseline for text runs.
    public TextLayoutConstraints withBaseline(TextBaseline value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, hyphens, hyphenator, locale, value, paragraphFormat);
    }

    /// Replaces paragraph formatting and CJK micro-typography settings.
    public TextLayoutConstraints withParagraphFormat(ParagraphFormat value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, hyphens, hyphenator, locale, baseline, value);
    }

    /// Changes the line-breaking strategy.
    public TextLayoutConstraints withWrapMode(TextWrapMode value) {
        return withParagraphFormat(paragraphFormat.withWrapMode(value));
    }

    /// Changes CJK ideograph/alphanumeric optical spacing.
    public TextLayoutConstraints withAutospace(TextAutospace value) {
        return withParagraphFormat(paragraphFormat.withAutospace(value));
    }

    /// Changes full-width CJK punctuation compression.
    public TextLayoutConstraints withSpacingTrim(TextSpacingTrim value) {
        return withParagraphFormat(paragraphFormat.withSpacingTrim(value));
    }

    /// Sets positive first-line indent or negative hanging indent.
    public TextLayoutConstraints withFirstLineIndent(float value) {
        return withParagraphFormat(paragraphFormat.withFirstLineIndent(value));
    }

    /// Controls whether trailing punctuation may hang past the line end without forcing a wrap.
    public TextLayoutConstraints withHangingPunctuation(boolean value) {
        return withParagraphFormat(paragraphFormat.withHangingPunctuation(value));
    }

    /// Sets explicit/custom tab stops, or {@code null} for legacy behavior.
    public TextLayoutConstraints withTabStops(@Nullable TabStops value) {
        return withParagraphFormat(paragraphFormat.withTabStops(value));
    }

    /// Sets per-line exclusion obstacles around floats or drop-caps.
    public TextLayoutConstraints withExclusions(List<LineExclusion> value) {
        return withParagraphFormat(paragraphFormat.withExclusions(value));
    }

    /// Uses English as the default language for discretionary hyphenation.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                 TextAlign alignment, long revision, int maxLineChunks, int maxLines,
                                 TextOverflow overflow, Hyphens hyphens, @Nullable HyphenationProvider hyphenator) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks, maxLines,
                overflow, hyphens, hyphenator, Locale.ENGLISH);
    }

    /// Uses manual soft hyphens and no automatic patterns.
    /// Preserves the original manual-hyphenation default.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                 TextAlign alignment, long revision, int maxLineChunks, int maxLines, TextOverflow overflow) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks, maxLines,
                overflow, Hyphens.MANUAL, null);
    }

    /// Changes only the discretionary break policy.
    public TextLayoutConstraints withHyphens(Hyphens value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, value, hyphenator, locale, baseline, paragraphFormat);
    }

    /// Uses application patterns in AUTO mode.
    public TextLayoutConstraints withHyphenator(@Nullable HyphenationProvider value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, hyphens, value, locale, baseline, paragraphFormat);
    }

    /// Preserves unlimited line layout for existing callers.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                 TextAlign alignment, long revision, int maxLineChunks) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks,
                Integer.MAX_VALUE, TextOverflow.CLIP);
    }

    /// Replaces the number of visible lines without changing the chunk budget.
    public TextLayoutConstraints withMaxLines(int value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, value, overflow, hyphens, hyphenator, locale, baseline, paragraphFormat);
    }

    /// Sets the policy for the final visible line.
    public TextLayoutConstraints withOverflow(TextOverflow value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, value, hyphens, hyphenator, locale, baseline, paragraphFormat);
    }

    /// Allows a zero measure for intrinsic sizing.
    public TextLayoutConstraints {
        if (!(maxInlineExtent >= 0) || revision < 0 || maxLineChunks <= 0 || maxLines <= 0) {
            throw new IllegalArgumentException("Invalid layout constraints");
        }
        Objects.requireNonNull(writingMode);
        Objects.requireNonNull(baseDirection);
        Objects.requireNonNull(alignment);
        Objects.requireNonNull(overflow);
        Objects.requireNonNull(hyphens);
        Objects.requireNonNull(locale);
        Objects.requireNonNull(baseline);
        Objects.requireNonNull(paragraphFormat);
    }
}
