package cloud.oruto.text.tests;

import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.text.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Overflow markers respect grapheme stops and visual paragraph edges.
@NotNullByDefault
final class TextOverflowEllipsisTest {
    /// The secondary face supplies a real ellipsis.
    private static TextLayoutResult layout(String text, float width, int lines, TextOverflow overflow) {
        var primary = new FontEntry(new FontResourceId(1), TestFontBuilder.face());
        var fallback = new FontEntry(new FontResourceId(2), new TestFontBuilder().presentation(false).build());
        var style = TextStyle.builder(FontFallbackChain.of(primary, fallback), 20).build();
        return new TextLayoutEngine().layout(TextParagraph.of(text, style), new TextLayoutConstraints(width,
                WritingMode.HORIZONTAL_TB, TextDirection.AUTO, TextAlign.START, 1, 1).withMaxLines(lines)
                .withOverflow(overflow));
    }

    /// A clipped line uses no marker and complete text is never marked as truncated.
    @Test void limits() {
        var full = layout("ABC", 36, 1, TextOverflow.ELLIPSIS);
        assertFalse(full.truncated());
        var clip = layout("ABCDEF", 36, 1, TextOverflow.CLIP);
        assertTrue(clip.truncated());
        assertEquals(3, clip.lines().getFirst().endUtf16());
        assertEquals(1, clip.glyphRuns().size());
        var result = layout("ABCDEF", 36, 1, TextOverflow.ELLIPSIS);
        assertTrue(result.truncated());
        assertEquals(2, result.lines().getFirst().endUtf16());
        assertEquals(36, result.lines().getFirst().bounds().width());
        assertEquals(171, result.glyphRuns().getLast().glyphId(0));
        assertEquals(24, result.glyphRuns().getLast().xOffset(0));
        assertEquals(5, layout("A longword", 72, 1, TextOverflow.ELLIPSIS).lines().getFirst().endUtf16());
        var multi = layout("AB\nCD   \nEF", 60, 2, TextOverflow.ELLIPSIS);
        assertTrue(multi.truncated());
        assertEquals(2, multi.lines().size());
        assertEquals(5, multi.lines().getLast().endUtf16());
        assertEquals(36, multi.lines().getLast().bounds().width());
        assertEquals(171, multi.glyphRuns().getLast().glyphId(0));
    }

    /// An indivisible cluster may leave room for only the marker.
    @Test void graphemesAndDirections() {
        var cjk = layout("\u4e2d\u6587\u65e5\u672c", 24, 1, TextOverflow.ELLIPSIS);
        assertEquals(1, cjk.lines().getFirst().endUtf16());
        var rtl = layout("\u05d0\u05d1\u05d2\u05d3", 36, 1, TextOverflow.ELLIPSIS);
        assertEquals(171, rtl.glyphRuns().getFirst().glyphId(0));
        assertEquals(0, rtl.glyphRuns().getFirst().xOffset(0));
        assertEquals(12, rtl.glyphRuns().getLast().xOffset(0));
        var family = layout("\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc66ABC", 10, 1, TextOverflow.ELLIPSIS);
        assertEquals(0, family.lines().getFirst().endUtf16());
        assertEquals(1, family.glyphRuns().size());
        assertEquals(171, family.glyphRuns().getFirst().glyphId(0));
    }

    /// A face without U+2026 shapes three periods through the same font chain.
    @Test void periods() {
        var line = new TextLayoutEngine().layout(TextParagraph.of("ABCDE", TestFontBuilder.style()),
                new TextLayoutConstraints(48, WritingMode.HORIZONTAL_TB, TextDirection.AUTO, TextAlign.START,
                        1, 1, 1, TextOverflow.ELLIPSIS));
        var marker = line.glyphRuns().getLast();
        assertEquals(3, marker.glyphCount());
        assertEquals('.', marker.glyphId(0));
        assertEquals(48, line.lines().getFirst().bounds().width());
    }

    /// Mixed directions keep the marker at the paragraph edge, including on a narrow final line.
    @Test void mixedRunsAndNarrowFinalLine() {
        var mixed = layout("\u05d0ABCDEF", 48, 1, TextOverflow.ELLIPSIS);
        assertEquals(171, mixed.glyphRuns().getFirst().glyphId(0));
        assertEquals(0, mixed.glyphRuns().getFirst().xOffset(0));
        assertEquals(3, mixed.lines().getFirst().endUtf16());
        var narrow = layout("A\nBCD", 12, 2, TextOverflow.ELLIPSIS);
        assertTrue(narrow.truncated());
        assertEquals(2, narrow.lines().size());
        assertEquals(2, narrow.lines().getLast().endUtf16());
        assertEquals(171, narrow.glyphRuns().getLast().glyphId(0));
        assertTrue(layout("A\n", 48, 1, TextOverflow.ELLIPSIS).truncated());
    }
}
