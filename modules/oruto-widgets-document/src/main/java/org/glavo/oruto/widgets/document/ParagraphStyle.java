package org.glavo.oruto.widgets.document;

import java.util.Objects;
import org.glavo.oruto.text.TabStops;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable block-level typographic and pagination attributes for document blocks.
@NotNullByDefault
public record ParagraphStyle(
        TextAlign alignment,
        float lineHeightMultiplier,
        float spaceBefore,
        float spaceAfter,
        float startIndent,
        float endIndent,
        float firstLineIndent,
        boolean keepWithNext,
        boolean keepLinesTogether,
        boolean pageBreakBefore,
        int widows,
        int orphans,
        @Nullable TabStops tabStops,
        @Nullable TextDirection direction
) {
    /// Default body paragraph style.
    public static final ParagraphStyle DEFAULT = new ParagraphStyle(
            TextAlign.START, 1.35f, 0f, 8f, 0f, 0f, 0f,
            false, false, false, 2, 2, null, null);

    /// Default heading paragraph style protecting headings from stranding at page bottoms.
    public static final ParagraphStyle HEADING_DEFAULT = new ParagraphStyle(
            TextAlign.START, 1.25f, 14f, 6f, 0f, 0f, 0f,
            true, true, false, 2, 2, null, null);

    /// Validates numeric invariants for spacing, line height, and widow/orphan counts.
    public ParagraphStyle {
        Objects.requireNonNull(alignment, "alignment");
        if (!(lineHeightMultiplier > 0f) || !Float.isFinite(lineHeightMultiplier)) {
            throw new IllegalArgumentException("lineHeightMultiplier must be finite and positive: " + lineHeightMultiplier);
        }
        if (!(spaceBefore >= 0f) || !Float.isFinite(spaceBefore)) {
            throw new IllegalArgumentException("spaceBefore must be finite and non-negative: " + spaceBefore);
        }
        if (!(spaceAfter >= 0f) || !Float.isFinite(spaceAfter)) {
            throw new IllegalArgumentException("spaceAfter must be finite and non-negative: " + spaceAfter);
        }
        if (!(startIndent >= 0f) || !Float.isFinite(startIndent)) {
            throw new IllegalArgumentException("startIndent must be finite and non-negative: " + startIndent);
        }
        if (!(endIndent >= 0f) || !Float.isFinite(endIndent)) {
            throw new IllegalArgumentException("endIndent must be finite and non-negative: " + endIndent);
        }
        if (!Float.isFinite(firstLineIndent)) {
            throw new IllegalArgumentException("firstLineIndent must be finite: " + firstLineIndent);
        }
        if (widows < 1) {
            throw new IllegalArgumentException("widows must be >= 1: " + widows);
        }
        if (orphans < 1) {
            throw new IllegalArgumentException("orphans must be >= 1: " + orphans);
        }
    }

    /// Returns a copy with {@code alignment} updated.
    public ParagraphStyle withAlignment(TextAlign value) {
        return new ParagraphStyle(value, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, endIndent, firstLineIndent, keepWithNext, keepLinesTogether,
                pageBreakBefore, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code lineHeightMultiplier} updated.
    public ParagraphStyle withLineHeightMultiplier(float value) {
        return new ParagraphStyle(alignment, value, spaceBefore, spaceAfter,
                startIndent, endIndent, firstLineIndent, keepWithNext, keepLinesTogether,
                pageBreakBefore, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code spaceBefore} and {@code spaceAfter} updated.
    public ParagraphStyle withSpacing(float before, float after) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, before, after,
                startIndent, endIndent, firstLineIndent, keepWithNext, keepLinesTogether,
                pageBreakBefore, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code startIndent} updated.
    public ParagraphStyle withStartIndent(float value) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                value, endIndent, firstLineIndent, keepWithNext, keepLinesTogether,
                pageBreakBefore, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code endIndent} updated.
    public ParagraphStyle withEndIndent(float value) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, value, firstLineIndent, keepWithNext, keepLinesTogether,
                pageBreakBefore, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code firstLineIndent} updated (negative values create hanging indents).
    public ParagraphStyle withFirstLineIndent(float value) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, endIndent, value, keepWithNext, keepLinesTogether,
                pageBreakBefore, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code keepWithNext} updated.
    public ParagraphStyle withKeepWithNext(boolean value) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, endIndent, firstLineIndent, value, keepLinesTogether,
                pageBreakBefore, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code keepLinesTogether} updated.
    public ParagraphStyle withKeepLinesTogether(boolean value) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, endIndent, firstLineIndent, keepWithNext, value,
                pageBreakBefore, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code pageBreakBefore} updated.
    public ParagraphStyle withPageBreakBefore(boolean value) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, endIndent, firstLineIndent, keepWithNext, keepLinesTogether,
                value, widows, orphans, tabStops, direction);
    }

    /// Returns a copy with {@code widows} and {@code orphans} updated.
    public ParagraphStyle withWidowsAndOrphans(int nextWidows, int nextOrphans) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, endIndent, firstLineIndent, keepWithNext, keepLinesTogether,
                pageBreakBefore, nextWidows, nextOrphans, tabStops, direction);
    }

    /// Returns a copy with {@code tabStops} updated.
    public ParagraphStyle withTabStops(@Nullable TabStops value) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, endIndent, firstLineIndent, keepWithNext, keepLinesTogether,
                pageBreakBefore, widows, orphans, value, direction);
    }

    /// Returns a copy with explicit {@code direction} updated ({@code null} follows BiDi auto/environment).
    public ParagraphStyle withDirection(@Nullable TextDirection value) {
        return new ParagraphStyle(alignment, lineHeightMultiplier, spaceBefore, spaceAfter,
                startIndent, endIndent, firstLineIndent, keepWithNext, keepLinesTogether,
                pageBreakBefore, widows, orphans, tabStops, value);
    }
}
