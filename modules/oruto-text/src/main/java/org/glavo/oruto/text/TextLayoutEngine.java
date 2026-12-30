package org.glavo.oruto.text;

import org.glavo.oruto.text.unicode.ComplexLineBreakProvider;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Single-thread layout workspace. Results are immutable and independent of later calls.
@NotNullByDefault
public final class TextLayoutEngine {
    /// Reused substitution and positioning scratch.
    private final TextShaper shaper = new TextShaper();
    /// Dictionary policy for complex-context scripts.
    private final ComplexLineBreakProvider dictionary;

    /// Uses grapheme-safe fallback for dictionary-based scripts.
    public TextLayoutEngine() {
        this(ComplexLineBreakProvider.NONE);
    }

    /// Installs a dictionary policy without requiring a platform text stack.
    public TextLayoutEngine(ComplexLineBreakProvider dictionary) {
        this.dictionary = Objects.requireNonNull(dictionary);
    }

    /// Shapes the paragraph, wraps at legal stops and positions each visual line.
    public TextLayoutResult layout(TextParagraph paragraph, TextLayoutConstraints constraints) {
        var layout = new ParagraphLayout(paragraph, constraints, shaper, dictionary);
        return new LinePlacer(layout).place();
    }

    /// Uses the highest-priority {@link ServiceLoader}-registered complex-script dictionary,
    /// falling back to the built-in Southeast Asian word boundary dictionary.
    public static TextLayoutEngine withDefaultDictionaries() {
        return new TextLayoutEngine(TextDictionaries.resolveComplexLineBreaker());
    }

}
