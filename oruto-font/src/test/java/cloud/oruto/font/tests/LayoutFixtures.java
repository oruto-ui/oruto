package cloud.oruto.font.tests;

import cloud.oruto.font.TableTag;
import java.nio.ByteBuffer;
import org.jetbrains.annotations.NotNullByDefault;
import static cloud.oruto.font.tests.TestFontBuilder.*;

/// Compact layout fixtures with table-relative and parent-relative references.
@NotNullByDefault
final class LayoutFixtures {
    /// No instances.
    private LayoutFixtures() {
    }

    /// Single glyph coverage.
    private static byte[] coverage(int glyph) {
        return words(1, 1, glyph);
    }

    /// ClassDef formats 1 and 2 and one filtering set.
    static byte[] gdef() {
        return cat(words(1, 2, 14, 0, 0, 28, 38),
                words(1, 1, 4, 1, 2, 3, 4), words(2, 1, 3, 3, 5),
                words(1, 1), ints(8), coverage(3));
    }

    /// Wraps a single subtable, optionally through an extension lookup.
    private static byte[] lookup(int type, int extension, byte[] sub) {
        if (extension == 0) return cat(words(type, 0, 1, 8), sub);
        return cat(words(extension, 16, 1, 10, 0), words(1, type), ints(8), sub);
    }

    /// A DFLT script, default and TRK language systems and one active feature.
    private static byte[] layout(String feature, byte[]... lookups) {
        var scripts = cat(words(1), ints(TableTag.of("DFLT").value()), words(8),
                words(10, 1), ints(TableTag.of("TRK ").value()), words(18),
                words(0, 65535, 1, 0), words(0, 0, 0));
        int n = lookups.length;
        var indices = ByteBuffer.allocate(n * 2);
        var offsets = ByteBuffer.allocate(n * 2);
        int addr = 2 + n * 2;
        for (int i = 0; i < n; i++) {
            indices.putShort((short) i);
            offsets.putShort((short) addr);
            addr += lookups[i].length;
        }
        var features = cat(words(1), ints(TableTag.of(feature).value()), words(8, 0, n), indices.array());
        int f = 10 + scripts.length;
        return cat(words(1, 0, 10, f, f + features.length), scripts, features, words(n), offsets.array(), cat(lookups));
    }

    /// Delta, indexed, multiple, alternate and ligature substitutions.
    static byte[] gsub() {
        return layout("liga",
                lookup(1, 7, cat(words(1, 6, -1), coverage(2))),
                lookup(1, 0, cat(words(2, 8, 1, 4), coverage(1))),
                lookup(2, 0, cat(words(1, 14, 1, 8, 2, 1, 2), coverage(5))),
                lookup(3, 0, cat(words(1, 14, 1, 8, 2, 4, 5), coverage(3))),
                lookup(4, 0, cat(words(1, 18, 1, 8, 1, 4, 5, 2, 2), coverage(1))));
    }

    /// Single, pair and mark positioning with both extension and direct lookups.
    static byte[] gpos() {
        var pair = cat(words(1, 26, 4, 1, 1, 12, 2, 2, -60, 5, 3, 10, -2), coverage(1));
        var matrix = cat(words(2, 50, 4, 8, 32, 40, 2, 2),
                words(0, 0, 0, 0, 0, 0, -80, 7), words(1, 1, 1, 1), words(2, 1, 2, 2, 1),
                words(2, 1, 1, 1, 0));
        var mark = cat(words(1, 12, 18, 1, 24, 38), coverage(3), coverage(1),
                words(1, 0, 6, 2, -20, 30, 1), words(1, 4, 3, 100, 700, 0, 0));
        return layout("kern",
                lookup(1, 0, cat(words(1, 14, 15, -1, 2, -3, 4), coverage(1))),
                lookup(1, 0, cat(words(2, 12, 4, 2, 5, 6), words(1, 2, 1, 2))),
                lookup(2, 9, pair), lookup(2, 0, matrix), lookup(4, 0, mark));
    }
}
