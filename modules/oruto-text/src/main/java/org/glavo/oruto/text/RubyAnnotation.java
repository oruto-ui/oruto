package org.glavo.oruto.text;

import org.jetbrains.annotations.*;

/// An interlinear reading sized relative to the base em.
@NotNullByDefault
public record RubyAnnotation(String text, float scale, RubyPosition position) {
    public RubyAnnotation {
        java.util.Objects.requireNonNull(position);
        if (text.isEmpty() || TextParagraph.containsHardBreak(text) || !(scale > 0 && Float.isFinite(scale)))
            throw new IllegalArgumentException("Invalid ruby annotation");
    }

    public RubyAnnotation(String text) { this(text, .5f, RubyPosition.OVER); }
}
