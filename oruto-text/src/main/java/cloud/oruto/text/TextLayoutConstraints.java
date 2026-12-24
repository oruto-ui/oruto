package cloud.oruto.text;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A positive chunk budget limits each visual line to batches of 4096 UTF-16 units.
/// Infinite measure allows unwrapped text up to that safety limit.
@SuppressWarnings("exports")
@NotNullByDefault
public record TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                    TextAlign alignment, long revision, int maxLineChunks,
                                    int maxLines, TextOverflow overflow) {
    /// Preserves unlimited line layout for existing callers.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                 TextAlign alignment, long revision, int maxLineChunks) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks,
                Integer.MAX_VALUE, TextOverflow.CLIP);
    }

    /// Replaces the number of visible lines without changing the chunk budget.
    public TextLayoutConstraints withMaxLines(int value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, value, overflow);
    }

    /// Sets the policy for the final visible line.
    public TextLayoutConstraints withOverflow(TextOverflow value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, value);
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
    }
}
