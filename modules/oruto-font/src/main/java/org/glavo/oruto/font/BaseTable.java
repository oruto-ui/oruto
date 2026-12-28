package org.glavo.oruto.font;

import org.jetbrains.annotations.*;

import java.lang.foreign.MemorySegment;
import java.util.OptionalInt;
import org.glavo.oruto.base.resource.VariationCoordinates;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Shared BASE directory. Coordinate deltas are evaluated on the requesting instance.
@NotNullByDefault
final class BaseTable {
    /// Borrowed BASE bytes.
    private final MemorySegment data;
    /// Optional variation store offset.
    private final int store;
    /// Horizontal baseline directory.
    private final @Nullable Axis horizontal;
    /// Vertical baseline directory.
    private final @Nullable Axis vertical;

    /// Validates the version and axis directories.
    BaseTable(MemorySegment data) {
        this.data = data;
        int minor = u16(data, 2);
        require(u16(data, 0) == 1 && minor <= 1);
        long p = minor == 1 ? u32(data, 8) : 0;
        store = p == 0 ? 0 : offset(data, 0, p);
        if (store != 0) require(u16(data, store) == 1);
        horizontal = u16(data, 4) == 0 ? null : new Axis(u16(data, 4));
        vertical = u16(data, 6) == 0 ? null : new Axis(u16(data, 6));
    }

    /// Reads an unhinted design coordinate, including any variation adjustment.
    private int coordinate(int p, VariationCoordinates coords) {
        int format = u16(data, p), value = s16(data, p + 2);
        require(format >= 1 && format <= 3);
        if (format == 2) range(data, p, 8);
        if (format == 3 && u16(data, p + 4) != 0) {
            int device = ref(data, p, p + 4);
            int type = u16(data, device + 4);
            if (type == 0x8000) {
                require(store != 0);
                value += VariationStore.delta(data, store, u16(data, device), u16(data, device + 2), coords);
            } else {
                int count = u16(data, device + 2) - u16(data, device) + 1;
                require(type >= 1 && type <= 3 && count > 0);
                range(data, device + 6, 2L * (((count << type) + 15) / 16));
            }
        }
        return value;
    }

    /// Validates an optional default or language-specific MinMax table and feature overrides.
    private void minMax(int script, int field) {
        if (u16(data, field) == 0) return;
        int p = ref(data, script, field), n = u16(data, p + 4);
        range(data, p + 6, n * 8L);
        for (int i = -1; i < n; i++) {
            int pair = i < 0 ? p : p + 10 + i * 8;
            for (int j = pair; j <= pair + 2; j += 2) {
                if (u16(data, j) != 0) coordinate(ref(data, p, j), VariationCoordinates.DEFAULT);
            }
        }
    }

    /// Sorted tag and script records for one writing direction.
    @NotNullByDefault
    private final class Axis {
        /// First tag.
        private final int tags;
        /// Tag count.
        private final int count;
        /// First script record.
        private final int scripts;
        /// Script count.
        private final int scriptCount;

        /// Checks ordering once for binary searches.
        Axis(int p) {
            int list = u16(data, p) == 0 ? 0 : ref(data, p, p);
            tags = list + 2;
            count = list == 0 ? 0 : u16(data, list);
            scripts = ref(data, p, p + 2) + 2;
            scriptCount = u16(data, scripts - 2);
            validate(tags, count, 4);
            validate(scripts, scriptCount, 6);
        }

        /// Checks printable sorted tags.
        private void validate(int first, int n, int stride) {
            range(data, first, (long) n * stride);
            int previous = 0;
            for (int i = 0; i < n; i++) {
                int tag = word(data, first + stride * i);
                require(tag > previous);
                for (int j = 0; j < 32; j += 8) require((tag >>> j & 255) >= 32 && (tag >>> j & 255) <= 126);
                previous = tag;
            }
        }

        /// Finds a tag index or -1.
        private int find(int first, int n, int stride, int tag) {
            int lo = 0, hi = n;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1, key = word(data, first + mid * stride);
                if (tag < key) hi = mid;
                else if (tag > key) lo = mid + 1;
                else return mid;
            }
            return -1;
        }

        /// Resolves a script's BaseValues or zero when absent.
        private int values(String name) {
            int i = find(scripts, scriptCount, 6, TableTag.of(name).value());
            if (i < 0) i = find(scripts, scriptCount, 6, TableTag.of("DFLT").value());
            if (i < 0) return 0;
            int p = ref(data, scripts - 2, scripts + 6 * i + 4);
            int languages = u16(data, p + 4);
            range(data, p + 6, 6L * languages);
            minMax(p, p + 2);
            for (int j = 0; j < languages; j++) minMax(p, p + 10 + j * 6);
            if (u16(data, p) == 0) return 0;
            int base = ref(data, p, p);
            require(u16(data, base + 2) == count && u16(data, base) < count);
            range(data, base + 4, 2L * count);
            return base;
        }
    }

    /// Returns the script's default tag.
    @Nullable BaselineTag defaultBaseline(String script, boolean upright) {
        @Nullable var axis = upright ? vertical : horizontal;
        if (axis == null) return null;
        int p = axis.values(script);
        return p == 0 ? null : new BaselineTag(word(data, axis.tags + 4 * u16(data, p)));
    }

    /// Returns the requested coordinate if supplied by the script.
    OptionalInt baseline(BaselineTag tag, String script, boolean upright, VariationCoordinates coords) {
        @Nullable var axis = upright ? vertical : horizontal;
        if (axis == null) return OptionalInt.empty();
        int i = axis.find(axis.tags, axis.count, 4, tag.value());
        if (i < 0) return OptionalInt.empty();
        int p = axis.values(script);
        return p == 0 ? OptionalInt.empty() : OptionalInt.of(coordinate(ref(data, p, p + 4 + 2 * i), coords));
    }
}
