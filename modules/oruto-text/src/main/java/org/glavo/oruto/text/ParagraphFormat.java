package org.glavo.oruto.text;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Optional publication-grade paragraph formatting and CJK micro-typography settings.
///
/// @param wrapMode           line-breaking strategy ({@link TextWrapMode#GREEDY} by default)
/// @param autospace          ideograph/alphanumeric optical spacing ({@link TextAutospace#NONE} by default)
/// @param spacingTrim        full-width CJK punctuation compression ({@link TextSpacingTrim#NONE} by default)
/// @param firstLineIndent    positive indent for paragraph start line or negative hanging indent for continuation lines
/// @param hangingPunctuation whether trailing punctuation may hang past the line end without forcing a wrap
/// @param tabStops           optional explicit/custom tab stops, or {@code null} for legacy behavior
/// @param exclusions         optional per-line exclusion obstacles (empty list by default)
@NotNullByDefault
public record ParagraphFormat(
        TextWrapMode wrapMode,
        TextAutospace autospace,
        TextSpacingTrim spacingTrim,
        float firstLineIndent,
        boolean hangingPunctuation,
        @Nullable TabStops tabStops,
        @Unmodifiable List<LineExclusion> exclusions
) {
    /// Default formatting matching legacy greedy layout bit-for-bit.
    public static final ParagraphFormat DEFAULT = new ParagraphFormat(
            TextWrapMode.GREEDY,
            TextAutospace.NONE,
            TextSpacingTrim.NONE,
            0f,
            false,
            null,
            List.of()
    );

    /// Backward-compatible constructor omitting {@code exclusions}.
    public ParagraphFormat(
            TextWrapMode wrapMode,
            TextAutospace autospace,
            TextSpacingTrim spacingTrim,
            float firstLineIndent,
            boolean hangingPunctuation,
            @Nullable TabStops tabStops
    ) {
        this(wrapMode, autospace, spacingTrim, firstLineIndent, hangingPunctuation, tabStops, List.of());
    }

    /// Validates non-null enums, finite indent, and defensively copies exclusions.
    public ParagraphFormat {
        Objects.requireNonNull(wrapMode, "wrapMode");
        Objects.requireNonNull(autospace, "autospace");
        Objects.requireNonNull(spacingTrim, "spacingTrim");
        if (!Float.isFinite(firstLineIndent)) {
            throw new IllegalArgumentException("First-line indent must be finite: " + firstLineIndent);
        }
        exclusions = List.copyOf(Objects.requireNonNull(exclusions, "exclusions"));
    }

    /// Returns whether all fields match legacy default behavior.
    public boolean isDefault() {
        return wrapMode == TextWrapMode.GREEDY
                && autospace == TextAutospace.NONE
                && spacingTrim == TextSpacingTrim.NONE
                && firstLineIndent == 0f
                && !hangingPunctuation
                && tabStops == null
                && exclusions.isEmpty();
    }

    /// Returns a copy with updated {@link TextWrapMode}.
    public ParagraphFormat withWrapMode(TextWrapMode value) {
        return new ParagraphFormat(value, autospace, spacingTrim, firstLineIndent, hangingPunctuation, tabStops, exclusions);
    }

    /// Returns a copy with updated {@link TextAutospace}.
    public ParagraphFormat withAutospace(TextAutospace value) {
        return new ParagraphFormat(wrapMode, value, spacingTrim, firstLineIndent, hangingPunctuation, tabStops, exclusions);
    }

    /// Returns a copy with updated {@link TextSpacingTrim}.
    public ParagraphFormat withSpacingTrim(TextSpacingTrim value) {
        return new ParagraphFormat(wrapMode, autospace, value, firstLineIndent, hangingPunctuation, tabStops, exclusions);
    }

    /// Returns a copy with updated {@code firstLineIndent}.
    public ParagraphFormat withFirstLineIndent(float value) {
        return new ParagraphFormat(wrapMode, autospace, spacingTrim, value, hangingPunctuation, tabStops, exclusions);
    }

    /// Returns a copy toggling {@code hangingPunctuation}.
    public ParagraphFormat withHangingPunctuation(boolean value) {
        return new ParagraphFormat(wrapMode, autospace, spacingTrim, firstLineIndent, value, tabStops, exclusions);
    }

    /// Returns a copy with updated {@link TabStops}.
    public ParagraphFormat withTabStops(@Nullable TabStops value) {
        return new ParagraphFormat(wrapMode, autospace, spacingTrim, firstLineIndent, hangingPunctuation, value, exclusions);
    }

    /// Returns a copy with updated per-line {@link LineExclusion} obstacles.
    public ParagraphFormat withExclusions(List<LineExclusion> value) {
        return new ParagraphFormat(wrapMode, autospace, spacingTrim, firstLineIndent, hangingPunctuation, tabStops, value);
    }
}
