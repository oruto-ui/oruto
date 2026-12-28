package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Four bytes in OpenType directory order.
@NotNullByDefault
public record TableTag(int value) {
    /// Mixed-script baseline coordinates.
    public static final TableTag BASE = of("BASE");
    /// The fpgm table.
    public static final TableTag FPGM = of("fpgm");
    /// The prep table.
    public static final TableTag PREP = of("prep");
    /// The cvt table.
    public static final TableTag CVT = of("cvt ");
    /// The cvar table.
    public static final TableTag CVAR = of("cvar");
    /// The gasp table.
    public static final TableTag GASP = of("gasp");
    /// OpenType vector glyph documents.
    public static final TableTag SVG = of("SVG ");
    /// The head table.
    public static final TableTag HEAD = of("head");
    /// The maxp table.
    public static final TableTag MAXP = of("maxp");
    /// The hhea table.
    public static final TableTag HHEA = of("hhea");
    /// The hmtx table.
    public static final TableTag HMTX = of("hmtx");
    /// The vhea table.
    public static final TableTag VHEA = of("vhea");
    /// The vmtx table.
    public static final TableTag VMTX = of("vmtx");
    /// Vertical origin coordinates.
    public static final TableTag VORG = of("VORG");
    /// The OS/2 table.
    public static final TableTag OS2 = of("OS/2");
    /// The name table.
    public static final TableTag NAME = of("name");
    /// The cmap table.
    public static final TableTag CMAP = of("cmap");
    /// The loca table.
    public static final TableTag LOCA = of("loca");
    /// The glyf table.
    public static final TableTag GLYF = of("glyf");
    /// The kern table.
    public static final TableTag KERN = of("kern");
    /// The GDEF table.
    public static final TableTag GDEF = of("GDEF");
    /// The GSUB table.
    public static final TableTag GSUB = of("GSUB");
    /// The GPOS table.
    public static final TableTag GPOS = of("GPOS");
    /// The post table.
    public static final TableTag POST = of("post");
    /// The CFF table.
    public static final TableTag CFF = of("CFF ");
    /// The CFF2 table.
    public static final TableTag CFF2 = of("CFF2");
    /// The COLR table.
    public static final TableTag COLR = of("COLR");
    /// The CPAL table.
    public static final TableTag CPAL = of("CPAL");
    /// The CBDT table.
    public static final TableTag CBDT = of("CBDT");
    /// The CBLC table.
    public static final TableTag CBLC = of("CBLC");
    /// The sbix table.
    public static final TableTag SBIX = of("sbix");
    /// The fvar table.
    public static final TableTag FVAR = of("fvar");
    /// The gvar table.
    public static final TableTag GVAR = of("gvar");
    /// The avar table.
    public static final TableTag AVAR = of("avar");
    /// The VVAR table.
    public static final TableTag VVAR = of("VVAR");
    /// The MVAR table.
    public static final TableTag MVAR = of("MVAR");
    /// The STAT table.
    public static final TableTag STAT = of("STAT");
    /// The HVAR table.
    public static final TableTag HVAR = of("HVAR");

    /// Packs exactly four printable ASCII characters, including padding spaces.
    public static TableTag of(String ascii4) {
        if (ascii4.length() != 4) throw new IllegalArgumentException("Expected four ASCII characters");
        int tag = 0;
        for (int i = 0; i < 4; i++) {
            char c = ascii4.charAt(i);
            if (c < 32 || c > 126) throw new IllegalArgumentException("Invalid tag character");
            tag = tag << 8 | c;
        }
        return new TableTag(tag);
    }

    /// Retains trailing spaces.
    public String toAscii() {
        return new String(new char[]{(char)(value >>> 24), (char)(value >>> 16 & 255),
                (char)(value >>> 8 & 255), (char)(value & 255)});
    }

    /// Returns the four-character spelling.
    @Override
    public String toString() {
        return toAscii();
    }
}
