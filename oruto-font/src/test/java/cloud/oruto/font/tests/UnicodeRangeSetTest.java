package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.font.UnicodeRangeSet;

/// Range endpoints, wildcard expansion and invalid tokens.
@NotNullByDefault
final class UnicodeRangeSetTest {
    @Test void ranges() {
        var ranges = UnicodeRangeSet.parse("U+20AC, u+0020-007F, U+4E??, U+80");
        assertTrue(ranges.contains(0x20ac));
        assertTrue(ranges.contains(0x4eff));
        assertTrue(ranges.intersects(128, 129));
        assertFalse(ranges.intersects(129, 0x2000));
        assertFalse(ranges.contains(0x4f00));
        assertTrue(UnicodeRangeSet.ALL.contains(0x10ffff));
        for (String token : new String[]{"U+110000","U+FF-00","U+4?F","U+??????","U+1,", "U+"})
            assertThrows(IllegalArgumentException.class, () -> UnicodeRangeSet.parse(token));
    }
}
