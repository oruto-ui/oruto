package cloud.oruto.text;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A positive chunk budget limits each visual line to batches of 4096 UTF-16 units.
/// Infinite measure allows unwrapped text up to that safety limit.
@SuppressWarnings("exports")
@NotNullByDefault
public record TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
                                    TextAlign alignment, long revision, int maxLineChunks) {
    /// Allows a zero measure for intrinsic sizing.
    public TextLayoutConstraints {
        if (!(maxInlineExtent >= 0) || revision < 0 || maxLineChunks <= 0) {
            throw new IllegalArgumentException("Invalid layout constraints");
        }
        Objects.requireNonNull(writingMode);
        Objects.requireNonNull(baseDirection);
        Objects.requireNonNull(alignment);
    }
}
