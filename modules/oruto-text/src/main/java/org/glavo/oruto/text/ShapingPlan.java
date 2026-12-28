package org.glavo.oruto.text;

import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.font.table.GdefTable;
import org.glavo.oruto.font.table.OpenTypeLayout;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Feature masks indexed by lookup number, shared by GSUB and GPOS.
@NotNullByDefault
final class ShapingPlan {
    /// Controls visible to layout lookups but excluded from final ink.
    static final int JOINER = 1 << 27, FVS = 1 << 28, MVS = 1 << 29;
    /// Features enabled independently of joining form.
    static final int COMMON = 1;
    /// Mutually exclusive joining forms.
    static final int ISOL = 2, INIT = 4, MEDI = 8, FINA = 16;
    /// Font-supplied vertical forms and optional upright alternates.
    static final int VERT = 32, VRT2 = 64;
    /// Combining mark fallback in the absence of a GDEF classification.
    static final int MARK = 128;
    /// A joining barrier precedes this glyph.
    static final int BARRIER = 256;

    /// Feature tags for positional and vertical alternates.
    private static final int ISOL_TAG = TableTag.of("isol").value(), INIT_TAG = TableTag.of("init").value(),
            MEDI_TAG = TableTag.of("medi").value(), FINA_TAG = TableTag.of("fina").value(),
            VERT_TAG = TableTag.of("vert").value(), VRT2_TAG = TableTag.of("vrt2").value();
    /// Standard substitution features.
    private static final int CCMP = TableTag.of("ccmp").value(), LOCL = TableTag.of("locl").value(),
            LIGA = TableTag.of("liga").value(), CLIG = TableTag.of("clig").value(),
            RLIG = TableTag.of("rlig").value(), RCLT = TableTag.of("rclt").value(), CALT = TableTag.of("calt").value();
    /// Standard positioning features.
    private static final int KERN = TableTag.of("kern").value(), VKRN = TableTag.of("vkrn").value(),
            CURS = TableTag.of("curs").value(), MARK_TAG = TableTag.of("mark").value(), MKMK = TableTag.of("mkmk").value();

    /// Feature lookup indices, counted with a uint16 in OpenType.
    private int[] indices = new int[0];
    /// Union of enabling masks for each lookup.
    int[] masks = new int[0];
    /// One-based alternate choices.
    int[] choices = new int[0];
    /// Whether the selected language supplies a kerning feature.
    boolean hasKern;
    /// Lookup flags and filtering set for the current pass.
    int flags, markSet, type, count;

    /// Explicit feature values override defaults, with the last declaration winning.
    private static int value(TextStyle style, int tag, boolean vertical) {
        var features = style.features();
        for (int i = features.size() - 1; i >= 0; i--) {
            var feature = features.get(i);
            if (feature.tag().value() == tag) return feature.value();
        }
        // Rotated text keeps horizontal shaping. Upright TTB runs use vertical defaults.
        if (vertical && style.textOrientation() == TextOrientation.UPRIGHT
                && (tag == LIGA || tag == CLIG || tag == CALT || tag == RCLT || tag == KERN || tag == CURS)) return 0;
        return stage(tag) < LAST || scriptMask(tag) != COMMON || tag == 0x6162766d || tag == 0x626c776d || tag == 0x64697374
                || tag == CCMP || tag == LOCL || tag == LIGA || tag == CLIG || tag == RLIG || tag == CALT || tag == RCLT
                || tag == CURS || tag == MARK_TAG || tag == MKMK || tag == KERN || vertical && tag == VKRN
                || tag == ISOL_TAG || tag == INIT_TAG || tag == MEDI_TAG || tag == FINA_TAG
                || vertical && tag == VERT_TAG ? 1 : 0;
    }

    /// Whether legacy kerning is enabled by the caller.
    static boolean kernEnabled(TextStyle style) {
        return value(style, KERN, false) != 0;
    }

    /// Selects the script and language and combines duplicate lookups in directory order.
    void select(OpenTypeLayout layout, TableTag script, TextStyle style, boolean vertical) {
        int count = layout.lookupCount();
        if (masks.length < count) {
            masks = new int[count];
            choices = new int[count];
            stages = new int[count];
        }
        Arrays.fill(masks, 0, count, 0);
        Arrays.fill(choices, 0, count, 0);
        hasKern = false;
        int language = layout.languageOffset(layout.scriptOffset(version(script), script), style.language());
        if (language == 0) return;
        int n = layout.featureCount(language);
        for (int i = -1; i < n; i++) {
            int feature = i < 0 ? layout.requiredFeatureIndex(language) : layout.featureIndex(language, i);
            if (feature < 0) continue;
            int tag = layout.featureTag(feature);
            int phase = cursive(script) ? cursiveStage(tag) : stage(tag);
            int choice = value(style, tag, vertical);
            if (choice == 0 && i >= 0) continue;
            if (tag == KERN) hasKern = true;
            int mask = tag == ISOL_TAG ? ISOL : tag == INIT_TAG ? INIT : tag == MEDI_TAG ? MEDI
                    : tag == FINA_TAG ? FINA : tag == VERT_TAG ? VERT : tag == VRT2_TAG ? VRT2 : scriptMask(tag);
            int needed = layout.featureLookupCount(feature);
            if (indices.length < needed) indices = new int[Math.max(needed, Math.max(16, indices.length * 2))];
            int length = layout.collectLookups(feature, indices, 0);
            for (int j = 0; j < length; j++) {
                int lookup = indices[j];
                stages[lookup] = masks[lookup] == 0 ? phase : Math.min(stages[lookup], phase);
                masks[lookup] |= mask;
                choices[lookup] = Math.max(choices[lookup], Math.max(1, choice));
            }
        }
    }

    /// Activates lookup-specific filtering.
    void begin(OpenTypeLayout layout, int lookup) {
        type = layout.lookupType(lookup);
        count = layout.subtableCount(lookup);
        flags = layout.lookupFlag(lookup);
        markSet = layout.markFilteringSet(lookup);
    }

    /// Uses Unicode and substitution history for glyphs unclassified in GDEF.
    static int glyphClass(ShapingBuffer b, int i, @Nullable GdefTable gdef) {
        int defined = gdef == null ? 0 : gdef.glyphClass(b.glyphIds[i]);
        if (defined != 0) return defined;
        // An unclassified .notdef in a font with glyph classes retains its own advance.
        if (b.glyphIds[i] == 0 && gdef != null && gdef.hasGlyphClasses()) return 0;
        if ((b.featureMasks[i] & MARK) != 0) return 3;
        return b.ligatureComponentCount[i] > 1 ? 2 : 1;
    }

    /// Mark filtering sets take precedence over mark attachment types.
    boolean ignored(ShapingBuffer b, int i, @Nullable GdefTable gdef) {
        if ((flags & 0xff1e) == 0) return false;
        int cls = glyphClass(b, i, gdef);
        if (cls == 1) return (flags & 2) != 0;
        if (cls == 2) return (flags & 4) != 0;
        if (cls != 3) return false;
        if ((flags & 8) != 0) return true;
        int id = b.glyphIds[i];
        if (markSet >= 0) return gdef == null || !gdef.isInMarkGlyphSet(markSet, id);
        return flags >>> 8 != 0 && (gdef == null || gdef.markAttachmentClass(id) != flags >>> 8);
    }

    /// Finds the next participating component without crossing a non-joiner.
    int next(ShapingBuffer b, int i, @Nullable GdefTable gdef) {
        while (++i < b.size) {
            if ((b.featureMasks[i] & BARRIER) != 0 || b.orientations[i - 1] != b.orientations[i]) break;
            if (!ignored(b, i, gdef)) return i;
        }
        return -1;
    }

    /// Walks the filtered buffer backwards without crossing a joining barrier.
    int previous(ShapingBuffer b, int i, @Nullable GdefTable gdef) {
        while (i > 0) {
            if ((b.featureMasks[i] & BARRIER) != 0 || b.orientations[i - 1] != b.orientations[i]) break;
            if (!ignored(b, --i, gdef)) return i;
        }
        return -1;
    }

    /// Basic substitutions precede visual reordering and presentation substitutions.
    static final int REORDER = 13, LAST = 20;
    private static final int @org.jetbrains.annotations.Unmodifiable [] STAGES = {
        TableTag.of("locl").value(), TableTag.of("ccmp").value(), TableTag.of("nukt").value(), TableTag.of("akhn").value(),
        TableTag.of("rphf").value(), TableTag.of("rkrf").value(), TableTag.of("pref").value(), TableTag.of("blwf").value(),
        TableTag.of("abvf").value(), TableTag.of("half").value(), TableTag.of("pstf").value(), TableTag.of("vatu").value(),
        TableTag.of("cjct").value(), TableTag.of("init").value(), TableTag.of("pres").value(), TableTag.of("abvs").value(),
        TableTag.of("blws").value(), TableTag.of("psts").value(), TableTag.of("haln").value(), TableTag.of("calt").value()
    };
    int[] stages = new int[0];

    /// OpenType script version two is preferred where present.
    private static TableTag version(TableTag script) {
        return switch (script.value()) {
            case 0x64657661 -> TableTag.of("dev2");
            case 0x62656e67 -> TableTag.of("bng2");
            case 0x67757275 -> TableTag.of("gur2");
            case 0x67756a72 -> TableTag.of("gjr2");
            case 0x6f727961 -> TableTag.of("ory2");
            case 0x74616d6c -> TableTag.of("tml2");
            case 0x74656c75 -> TableTag.of("tel2");
            case 0x6b6e6461 -> TableTag.of("knd2");
            case 0x6d6c796d -> TableTag.of("mlm2");
            case 0x6d796d72 -> TableTag.of("mym2");
            default -> script;
        };
    }

    private static int stage(int tag) {
        for (int i = 0; i < STAGES.length; i++) if (tag == STAGES[i]) return i;
        return LAST;
    }

    private static int scriptMask(int tag) {
        return switch (tag) {
            case 0x6c6a6d6f -> HangulShaper.L; // ljmo
            case 0x766a6d6f -> HangulShaper.V; // vjmo
            case 0x746a6d6f -> HangulShaper.T; // tjmo
            case 0x72706866 -> IndicShaper.REPH; // rphf
            case 0x70726566 -> IndicShaper.PREF; // pref
            case 0x68616c66 -> IndicShaper.HALF; // half
            case 0x626c7766 -> IndicShaper.BELOW; // blwf
            case 0x70737466 -> IndicShaper.POST; // pstf
            default -> COMMON;
        };
    }


    /// Joining scripts require contextual alternates after positional forms.
    static boolean cursive(TableTag script) {
        return GlyphMapper.MONGOLIAN.equals(script) || GlyphMapper.ARABIC.equals(script)
                || GlyphMapper.SYRIAC.equals(script);
    }

    /// Groups features that must share lookup order.
    private static int cursiveStage(int tag) {
        if (tag == LOCL || tag == CCMP) return 0;
        if (tag == ISOL_TAG || tag == INIT_TAG || tag == MEDI_TAG || tag == FINA_TAG) return 1;
        if (tag == RLIG) return 2;
        if (tag == RCLT || tag == CALT) return 3;
        return tag == VERT_TAG || tag == VRT2_TAG ? 5 : 4;
    }

}
