package org.glavo.oruto.font.table;

import org.glavo.oruto.font.TableTag;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Shared script, language, feature and lookup directories. Offsets are table-relative.
/// Zero denotes an absent optional offset. Indices use -1 for absence.
@SuppressWarnings("exports")
@NotNullByDefault
public final class OpenTypeLayout {
    /// Default script tag.
    private static final TableTag DEFAULT = TableTag.of("DFLT");
    /// Borrowed layout table.
    private final MemorySegment data;
    /// Extension lookup type for the enclosing table.
    private final int extension;

    /// Opens a GSUB or GPOS directory.
    OpenTypeLayout(MemorySegment data, int extension) {
        this.data = data;
        this.extension = extension;
        require(u16(data, 0) == 1);
        range(data, 0, 10);
    }

    /// Returns the ScriptList offset.
    public int scriptListOffset() {
        return ref(data, 0, 4);
    }

    /// Returns the FeatureList offset.
    public int featureListOffset() {
        return ref(data, 0, 6);
    }

    /// Returns the LookupList offset.
    public int lookupListOffset() {
        return ref(data, 0, 8);
    }

    /// Finds a tag in a counted array of six-byte records.
    private int find(int list, TableTag tag) {
        int count = u16(data, list);
        range(data, list + 2L, 6L * count);
        for (int i = 0; i < count; i++) {
            if (word(data, list + 2L + 6L * i) == tag.value()) return i;
        }
        return -1;
    }

    /// Finds the requested script, then DFLT, or zero if neither exists.
    public int scriptOffset(TableTag tag) {
        return scriptOffset(tag, tag);
    }

    /// Tries a versioned script system before its legacy alias and DFLT.
    public int scriptOffset(TableTag tag, TableTag legacy) {
        int list = scriptListOffset();
        int i = find(list, tag);
        if (i < 0 && !tag.equals(legacy)) i = find(list, legacy);
        if (i < 0) i = find(list, DEFAULT);
        return i < 0 ? 0 : ref(data, list, list + 6L + i * 6);
    }

    /// Finds a language system, falling back to the script default for null or unknown tags.
    public int languageOffset(int script, @Nullable TableTag language) {
        if (script == 0) return 0;
        int i = language == null ? -1 : find(script + 2, language);
        if (i >= 0) return ref(data, script, script + 8L + i * 6);
        int delta = u16(data, script);
        return delta == 0 ? 0 : offset(data, script, delta);
    }

    /// Required feature index, or -1 when optional features alone are active.
    public int requiredFeatureIndex(int language) {
        int value = u16(data, language + 2L);
        return value == 65535 ? -1 : index(value, u16(data, featureListOffset()));
    }

    /// Number of optional features for a LangSys.
    public int featureCount(int language) {
        return u16(data, language + 4L);
    }

    /// Reads one LangSys feature index.
    public int featureIndex(int language, int ordinal) {
        index(ordinal, featureCount(language));
        return index(u16(data, language + 6L + 2L * ordinal), u16(data, featureListOffset()));
    }

    /// Returns the first directory entry for a tag, or -1.
    public int featureIndex(TableTag tag) {
        return find(featureListOffset(), tag);
    }

    /// Packed feature tag for allocation-free selection among duplicate feature tags.
    public int featureTag(int feature) {
        int list = featureListOffset();
        index(feature, u16(data, list));
        return word(data, list + 2L + 6L * feature);
    }

    /// Offset of the indexed Feature table.
    public int featureOffset(int feature) {
        int list = featureListOffset();
        index(feature, u16(data, list));
        return ref(data, list, list + 6L + 6L * feature);
    }

    /// Number of lookup indices referenced by the given feature.
    public int featureLookupCount(int feature) {
        return u16(data, featureOffset(feature) + 2L);
    }

    /// Copies lookup indices for a selected feature and returns the number written.
    public int collectLookups(int feature, int[] destination, int start) {
        int p = featureOffset(feature);
        int n = u16(data, p + 2L);
        range(data, p + 4L, 2L * n);
        Objects.checkFromIndexSize(start, n, destination.length);
        int limit = lookupCount();
        for (int i = 0; i < n; i++) destination[start + i] = index(u16(data, p + 4L + 2L * i), limit);
        return n;
    }

    /// Number of lookups.
    public int lookupCount() {
        return u16(data, lookupListOffset());
    }

    /// Lookup header offset.
    public int lookupOffset(int lookup) {
        int list = lookupListOffset();
        index(lookup, u16(data, list));
        return ref(data, list, list + 2L + 2L * lookup);
    }

    /// Lookup flags including the mark filtering bit.
    public int lookupFlag(int lookup) {
        return u16(data, lookupOffset(lookup) + 2L);
    }

    /// Mark set index or -1 when filtering is disabled.
    public int markFilteringSet(int lookup) {
        int p = lookupOffset(lookup);
        return (u16(data, p + 2L) & 16) == 0 ? -1 : u16(data, p + 6L + 2L * u16(data, p + 4L));
    }

    /// Number of subtables in a lookup.
    public int subtableCount(int lookup) {
        return u16(data, lookupOffset(lookup) + 4L);
    }

    /// Retrieves the original header before extension unwrapping.
    private int header(int lookupOffset, int ordinal) {
        index(ordinal, u16(data, lookupOffset + 4L));
        return ref(data, lookupOffset, lookupOffset + 6L + 2L * ordinal);
    }

    /// Checks a non-recursive extension header.
    private int extendedType(int p) {
        int type = u16(data, p + 2L);
        require(u16(data, p) == 1 && type != 0 && type != extension);
        long displacement = u32(data, p + 4L);
        require(displacement >= 8);
        offset(data, p, displacement);
        return type;
    }

    /// Effective type, resolving ExtensionSubst or ExtensionPos. Returns 0 for an empty extension lookup.
    public int lookupType(int lookup) {
        int p = lookupOffset(lookup), type = u16(data, p);
        if (type != extension) return type;
        return u16(data, p + 4L) == 0 ? 0 : extendedType(header(p, 0));
    }

    /// Effective subtable offset including any 32-bit extension displacement.
    public int subtableOffset(int lookup, int ordinal) {
        int p = lookupOffset(lookup), sub = header(p, ordinal);
        if (u16(data, p) != extension) return sub;
        require(extendedType(sub) == extendedType(header(p, 0)));
        return offset(data, sub, u32(data, sub + 4L));
    }

    /// Searches either Coverage format. Returns -1 when uncovered.
    public static int coverageIndex(MemorySegment table, int coverageOffset, int glyphId) {
        int format = u16(table, coverageOffset);
        if (format == 2) return searchRanges(table, coverageOffset, glyphId, true);
        require(format == 1);
        int lo = 0, hi = u16(table, coverageOffset + 2L);
        range(table, coverageOffset + 4L, 2L * hi);
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            int value = u16(table, coverageOffset + 4L + mid * 2);
            if (value < glyphId) lo = mid + 1;
            else if (value > glyphId) hi = mid;
            else return mid;
        }
        return -1;
    }

    /// Searches either ClassDef format. Unlisted glyphs have class zero.
    public static int glyphClass(MemorySegment table, int classDefOffset, int glyphId) {
        int format = u16(table, classDefOffset);
        if (format == 2) return searchRanges(table, classDefOffset, glyphId, false);
        require(format == 1);
        int i = glyphId - u16(table, classDefOffset + 2L), count = u16(table, classDefOffset + 4L);
        range(table, classDefOffset + 6L, 2L * count);
        return i < 0 || i >= count ? 0 : u16(table, classDefOffset + 6L + 2L * i);
    }

    /// Binary search shared by Coverage and ClassDef format 2.
    private static int searchRanges(MemorySegment t, int p, int glyph, boolean coverage) {
        int lo = 0, hi = u16(t, p + 2L);
        range(t, p + 4L, 6L * hi);
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            long record = p + 4L + 6L * mid;
            int start = u16(t, record), end = u16(t, record + 2);
            require(start <= end);
            if (glyph < start) hi = mid;
            else if (glyph > end) lo = mid + 1;
            else return u16(t, record + 4) + (coverage ? glyph - start : 0);
        }
        return coverage ? -1 : 0;
    }

    /// Packs signed X in the upper 32 bits and signed Y in the lower 32 bits.
    /// Returns design coordinates without hinting or device adjustments.
    public static long anchor(MemorySegment t, int p) {
        int format = u16(t, p);
        require(format >= 1 && format <= 3);
        range(t, p, 4 + 2L * format);
        if (format == 3) {
            for (int i = 6; i <= 8; i += 2) {
                int delta = u16(t, p + (long) i);
                if (delta != 0) range(t, offset(t, p, delta), 6);
            }
        }
        return (long) s16(t, p + 2L) << 32 | Integer.toUnsignedLong(s16(t, p + 4L));
    }

    /// Reads a checked unsigned word from a contextual rule.
    public int wordAt(int p) { return u16(data, p); }

    /// Resolves a required table-relative reference.
    public int reference(int base, int field) { return ref(data, base, field); }

    /// Searches a coverage within this layout table.
    public int coverage(int p, int glyph) { return coverageIndex(data, p, glyph); }

    /// Searches a class definition within this layout table.
    public int classify(int p, int glyph) { return glyphClass(data, p, glyph); }
}
