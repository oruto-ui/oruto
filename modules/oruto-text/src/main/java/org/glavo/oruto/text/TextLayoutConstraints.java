package org.glavo.oruto.text;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A positive chunk budget limits each visual line to batches of 4096 UTF-16 units.
/// Infinite measure allows unwrapped text up to that safety limit.
@NotNullByDefault
public record TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                    TextAlign alignment, long revision, int maxLineChunks,
                                    int maxLines, TextOverflow overflow, Hyphens hyphens,
                                    @Nullable HyphenationProvider hyphenator, Locale locale, TextBaseline baseline) {
    /// Preserves automatic alignment for existing callers.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                 TextAlign alignment, long revision, int maxLineChunks, int maxLines,
                                 TextOverflow overflow, Hyphens hyphens, @Nullable HyphenationProvider hyphenator,
                                 Locale locale) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks, maxLines,
                overflow, hyphens, hyphenator, locale, TextBaseline.AUTO);
    }

    /// Changes the shared baseline for text runs.
    public TextLayoutConstraints withBaseline(TextBaseline value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, hyphens, hyphenator, locale, value);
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
                maxLineChunks, maxLines, overflow, value, hyphenator, locale, baseline);
    }

    /// Uses application patterns in AUTO mode.
    public TextLayoutConstraints withHyphenator(@Nullable HyphenationProvider value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, hyphens, value, locale, baseline);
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
                maxLineChunks, value, overflow, hyphens, hyphenator, locale, baseline);
    }

    /// Sets the policy for the final visible line.
    public TextLayoutConstraints withOverflow(TextOverflow value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, value, hyphens, hyphenator, locale, baseline);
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
    }
}
