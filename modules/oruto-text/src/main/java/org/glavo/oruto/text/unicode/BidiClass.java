package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// UAX #9 bidirectional class.
@SuppressWarnings("exports")
@NotNullByDefault
public enum BidiClass {
    /// Arabic Letter.
    AL,
    /// Arabic Number.
    AN,
    /// Paragraph Separator.
    B,
    /// Boundary Neutral.
    BN,
    /// Common Separator.
    CS,
    /// European Number.
    EN,
    /// European Separator.
    ES,
    /// European Terminator.
    ET,
    /// First Strong Isolate.
    FSI,
    /// Left To Right.
    L,
    /// Left To Right Embedding.
    LRE,
    /// Left To Right Isolate.
    LRI,
    /// Left To Right Override.
    LRO,
    /// Nonspacing Mark.
    NSM,
    /// Other Neutral.
    ON,
    /// Pop Directional Format.
    PDF,
    /// Pop Directional Isolate.
    PDI,
    /// Right To Left.
    R,
    /// Right To Left Embedding.
    RLE,
    /// Right To Left Isolate.
    RLI,
    /// Right To Left Override.
    RLO,
    /// Segment Separator.
    S,
    /// White Space.
    WS
}
