package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// UAX #14 line break class before tailoring.
@SuppressWarnings("exports")
@NotNullByDefault
public enum LineBreakClass {
    /// Ambiguous.
    AI,
    /// Aksara.
    AK,
    /// Alphabetic.
    AL,
    /// Aksara Prebase.
    AP,
    /// Aksara Start.
    AS,
    /// Break Both.
    B2,
    /// Break After.
    BA,
    /// Break Before.
    BB,
    /// Mandatory Break.
    BK,
    /// Contingent Break.
    CB,
    /// Conditional Japanese Starter.
    CJ,
    /// Close Punctuation.
    CL,
    /// Combining Mark.
    CM,
    /// Close Parenthesis.
    CP,
    /// Carriage Return.
    CR,
    /// E Base.
    EB,
    /// E Modifier.
    EM,
    /// Exclamation.
    EX,
    /// Glue.
    GL,
    /// H2.
    H2,
    /// H3.
    H3,
    /// Unambiguous Hyphen.
    HH,
    /// Hebrew Letter.
    HL,
    /// Hyphen.
    HY,
    /// Ideographic.
    ID,
    /// Inseparable.
    IN,
    /// Infix Numeric.
    IS,
    /// JL.
    JL,
    /// JT.
    JT,
    /// JV.
    JV,
    /// Line Feed.
    LF,
    /// Next Line.
    NL,
    /// Nonstarter.
    NS,
    /// Numeric.
    NU,
    /// Open Punctuation.
    OP,
    /// Postfix Numeric.
    PO,
    /// Prefix Numeric.
    PR,
    /// Quotation.
    QU,
    /// Regional Indicator.
    RI,
    /// Complex Context.
    SA,
    /// Surrogate.
    SG,
    /// Space.
    SP,
    /// Break Symbols.
    SY,
    /// Virama Final.
    VF,
    /// Virama.
    VI,
    /// Word Joiner.
    WJ,
    /// Unknown.
    XX,
    /// ZWSpace.
    ZW,
    /// ZWJ.
    ZWJ
}
