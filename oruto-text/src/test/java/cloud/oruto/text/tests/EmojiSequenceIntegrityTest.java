package cloud.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.text.*;
import cloud.oruto.base.resource.FontResourceId;
import static cloud.oruto.text.tests.TestFontBuilder.*;

/// Entire emoji sequences keep a single color face and logical cluster.
@NotNullByDefault
final class EmojiSequenceIntegrityTest {
    /// Includes a ZWJ ligature and an uncomposed family.
    @Test void clusters() {
        var ranges = ints(49, 49, 49, 0x200d, 0x200d, 151, 0x20e3, 0x20e3, 152,
                0x1f1e6, 0x1f1ff, 201, 0x1f3fb, 0x1f3ff, 230, 0x1f44d, 0x1f44d, 240,
                0x1f466, 0x1f469, 250, 0x1f4bb, 0x1f4bb, 260);
        var map = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(16 + ranges.length, 0, 8), ranges);
        var liga = lookup(4, 0, words(1, 20, 1, 8, 1, 4, 175, 3, 151, 260, 1, 1, 253));
        var color = new TestFontBuilder().presentation(true).table("cmap", map).contextual("GSUB", liga, liga).build();
        var chain = FontFallbackChain.of(new FontEntry(new FontResourceId(1), TestFontBuilder.face()),
                new FontEntry(new FontResourceId(2), color));
        var style = TextStyle.builder(chain, 20).build();
        for (String text : new String[]{"\ud83d\udc69\u200d\ud83d\udcbb",
                "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67\u200d\ud83d\udc66",
                "\ud83d\udc4d\ud83c\udffd", "\ud83c\udde8\ud83c\uddf3", "1\ufe0f\u20e3"}) {
            var result = new TextLayoutEngine().layout(TextParagraph.of(text, style),
                    new TextLayoutConstraints(120, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 0, 64));
            assertEquals(1, result.glyphRuns().size());
            var span = result.positionedGlyphRuns().getFirst();
            assertEquals(new FontResourceId(2), span.glyphRun().fontId());
            if (text.endsWith("\ud83d\udcbb")) assertEquals(175, span.glyphRun().glyphId(0));
            for (int i = 0; i < span.glyphRun().glyphCount(); i++) {
                assertEquals(0, span.cluster(i));
                assertEquals(text.length(), span.clusterEnd(i));
                assertNotEquals(0, span.glyphRun().glyphId(i));
            }
        }
    }
}
