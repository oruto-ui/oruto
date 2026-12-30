package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.util.*;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.text.*;

/// Reproducible sampling of valid faces, sizes, outlines and text runs without a native oracle.
@NotNullByDefault
public final class FontConsistencySweep {
    /// Summary suitable for replay with the same corpus.
    @NotNullByDefault
    public record Summary(long seed, int iterations, int glyphs) {}

    /// Representative text for the bundled fonts.
    private static final @Unmodifiable List<String> SAMPLES = List.of("AV fi", "A", "\u4e2d\u6587",
            "\u0633\u0644\u0627\u0645", "\u1820\u1828", "\ud83d\udc4d\ud83c\udffd");

    /// Sizes spanning fractional ppem and the renderer's normal working range.
    private static final float @Unmodifiable [] SIZES = {8, 12, 14.5f, 24, 0.5f, 1000};

    /// No instances.
    private FontConsistencySweep() {}

    /// Runs the configured number of independent reproducible samples.
    public static Summary run() throws IOException {
        long seed = Long.parseLong(System.getProperty("oruto.conformance.seed", "810025"));
        int iterations = Integer.parseInt(System.getProperty("oruto.conformance.fuzzIterations", "250"));
        if (iterations < 1) throw new IllegalArgumentException("Expected a positive iteration count");
        var corpus = new ArrayList<MemorySegment>();
        for (var name : FontCorpus.BUNDLED) corpus.add(MemorySegment.ofArray(FontCorpus.read(name)));
        var engine = new TextLayoutEngine();
        var a = new OutlineProbe();
        var b = new OutlineProbe();
        int glyphs = 0;
        for (int i = 0; i < iterations; i++) {
            var random = new SplittableRandom(seed + i);
            int index = i % corpus.size();
            var data = corpus.get(index);
            try {
                var collection = FontCollection.parse(data);
                int face = random.nextInt(collection.faceCount());
                var first = collection.face(face);
                var second = FontFace.parse(data, face);
                float size = random.nextInt(8, 97);
                if (first.isVariable()) {
                    var axis = first.variationAxes().getFirst();
                    var v = new VariationSetting(axis.tag(), axis.minValue()
                            + random.nextFloat() * (axis.maxValue() - axis.minValue()));
                    first = first.withVariations(v);
                    second = second.withVariations(v);
                }
                if (!first.metrics().equals(second.metrics())) throw new AssertionError("Metrics differ");
                for (int j = 0; j < Math.min(32, first.glyphCount()); j++) {
                    int id = random.nextInt(first.glyphCount());
                    if (first.horizontalAdvance(id) != second.horizontalAdvance(id)
                            || first.hasColorGlyph(id) != second.hasColorGlyph(id)
                            || (first.findBitmapGlyph(id, size) == null) != (second.findBitmapGlyph(id, size) == null)) {
                        throw new AssertionError("Glyph metadata differs at " + id);
                    }
                    a.measure(first, id);
                    b.measure(second, id);
                    if (!a.matches(b, 0)) throw new AssertionError("Outline differs at " + id);
                    if (first.hasSVGGlyph(id) != second.hasSVGGlyph(id)
                            || !Objects.equals(first.findSVGGlyph(id), second.findSVGGlyph(id))
                            || !first.baselineOffset(BaselineTag.ROMAN, "latn", false)
                            .equals(second.baselineOffset(BaselineTag.ROMAN, "latn", false))) {
                        throw new AssertionError("Artwork or baseline differs at " + id);
                    }
                    if (first.hasTrueTypeOutlines() || first.hasCFFOutlines()) {
                        float ppem = SIZES[(i + j) % SIZES.length];
                        var mode = switch ((i + j / SIZES.length) % 3) {
                            case 0 -> OutlineHinting.SMOOTH;
                            case 1 -> OutlineHinting.STRONG;
                            default -> OutlineHinting.AUTO_LIGHT;
                        };
                        a.measureHinted(first, id, ppem, mode);
                        b.measureHinted(second, id, ppem, mode);
                        if (!a.matches(b, 0)) throw new AssertionError("Fitted outline differs at " + id);
                    }
                    glyphs++;
                }
                var chain = FontFallbackChain.of(new FontEntry(new FontResourceId(1), first));
                var text = SAMPLES.get(random.nextInt(SAMPLES.size()));
                var paragraph = TextParagraph.of(text, TextStyle.builder(chain, size).build());
                var constraints = new TextLayoutConstraints(1024, random.nextBoolean()
                        ? WritingMode.HORIZONTAL_TB : WritingMode.VERTICAL_RL, TextDirection.LTR, TextAlign.START, i, 64)
                        .withBaseline(TextBaseline.values()[i % TextBaseline.values().length]);
                var reused = engine.layout(paragraph, constraints);
                var fresh = new TextLayoutEngine().layout(paragraph, constraints);
                if (!fresh.glyphRuns().equals(reused.glyphRuns()) || !fresh.extent().equals(reused.extent())) {
                    throw new AssertionError("Layout differs");
                }
            } catch (RuntimeException | AssertionError failure) {
                throw new AssertionError("seed=" + seed + " iteration=" + i + " font=" + FontCorpus.BUNDLED.get(index), failure);
            }
        }
        return new Summary(seed, iterations, glyphs);
    }
}
