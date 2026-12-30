package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.text.*;
import org.glavo.oruto.core.scene.OutlineAdapter;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import java.lang.foreign.MemorySegment;

/// A single resource identity can produce distinct ink at two weights.
@NotNullByDefault
class VariableTextLayoutAndRenderTest {
    /// Uses the real shaper and line placer.
    static GlyphRun shape(FontFace face, float weight) {
        var fonts=FontFallbackChain.of(new FontEntry(new FontResourceId(1),face));
        var style=TextStyle.builder(fonts,64).build().withWeight(weight);
        var layout=new TextLayoutEngine().layout(TextParagraph.of("AA",style),
                new TextLayoutConstraints(512,WritingMode.HORIZONTAL_TB,TextDirection.LTR,TextAlign.START,0,64));
        return layout.glyphRuns().getFirst();
    }

    /// Counts alpha coverage through the real tile pipeline.
    static int ink(FontFace face, GlyphRun run) {
        var list=DisplayList.record(c -> c.drawGlyphRun(run,4,80,Brush.solid(Color.WHITE)));
        var bytes=new byte[192*112*4];
        var target=CPURenderTarget.of(MemorySegment.ofArray(bytes),192,112,192*4,
                ScenePixelFormat.RGBA8_UNORM,SceneAlphaMode.STRAIGHT,ColorSpace.SRGB);
        var resources=new SceneRenderResources(ImageResourceResolver.EMPTY,new GlyphOutlineResolver() {
            /// A legacy dispatch would lose the normalized coordinates.
            @Override public boolean emitOutline(FontResourceId id,int glyph,float size,PathSink sink) {
                throw new AssertionError("Missing variation coordinates");
            }
            /// Checks the exact selected face.
            @Override public boolean emitOutline(FontResourceId id,int glyph,float size,
                                                  VariationCoordinates coords,PathSink sink) {
                assertEquals(run.variations(),coords);
                return face.withVariations(coords).emitOutline(glyph,size,true,new OutlineAdapter(sink));
            }
        });
        new CPURenderer().renderDisplayList(list,Color.TRANSPARENT,1,target,resources);
        int total=0;
        for (int i=3;i<bytes.length;i+=4) total+=bytes[i]&255;
        return total;
    }

    /// Phantom advances and outline changes reach the same run.
    @Test void layoutAndInk() {
        var face=TrueTypeGvarAndIupTest.iup();
        var light=shape(face,300);
        var bold=shape(face,800);
        assertEquals(light.fontId(),bold.fontId());
        assertNotEquals(light.variations(),bold.variations());
        assertEquals(1,bold.glyphId(0));
        assertEquals(50 * 64f / 1000, bold.xOffset(1)-light.xOffset(1), 0.001f);
        assertTrue(ink(face,bold)>ink(face,light));
    }
}
