package org.glavo.oruto.text;

import org.glavo.oruto.font.TableTag;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A feature override. Zero disables it and positive values select one-based alternatives.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontFeature(TableTag tag, int value) {
    /// Standard ligatures.
    public static final FontFeature LIGA = new FontFeature(TableTag.of("liga"), 1);
    /// Kerning.
    public static final FontFeature KERN = new FontFeature(TableTag.of("kern"), 1);
    /// Contextual alternates.
    public static final FontFeature CALT = new FontFeature(TableTag.of("calt"), 1);
    /// Tabular numerals.
    public static final FontFeature TNUM = new FontFeature(TableTag.of("tnum"), 1);
    /// Vertical alternates.
    public static final FontFeature VERT = new FontFeature(TableTag.of("vert"), 1);
    /// Vertical alternates with rotation.
    public static final FontFeature VRT2 = new FontFeature(TableTag.of("vrt2"), 1);
    /// Isolated forms.
    public static final FontFeature ISOL = new FontFeature(TableTag.of("isol"), 1);
    /// Initial forms.
    public static final FontFeature INIT = new FontFeature(TableTag.of("init"), 1);
    /// Medial forms.
    public static final FontFeature MEDI = new FontFeature(TableTag.of("medi"), 1);
    /// Final forms.
    public static final FontFeature FINA = new FontFeature(TableTag.of("fina"), 1);

    /// Requires a nonnegative selector.
    public FontFeature {
        Objects.requireNonNull(tag);
        if (value < 0) throw new IllegalArgumentException("Negative feature value");
    }
}
