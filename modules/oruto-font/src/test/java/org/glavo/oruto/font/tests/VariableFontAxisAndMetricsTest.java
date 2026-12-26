package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Shared region store, axis remapping and instance metrics.
@NotNullByDefault
class VariableFontAxisAndMetricsTest {
    /// One asymmetric weight axis and one named coordinate.
    static TestFontBuilder variable() {
        return new TestFontBuilder().put(FVAR,cat(words(1,0,16,2,1,20,1,10),
                ints(VariationAxis.WGHT.value(),100<<16,400<<16,800<<16),words(0,256,257,0),ints(700<<16),words(258)));
    }

    /// One positive region with signed 16-bit rows.
    static byte[] store() {
        return cat(words(1),ints(12),words(1),ints(22),words(1,1,0,16384,16384,3,1,1,0,0,100,-20));
    }

    /// Selects row one for advance and row two for bearings.
    private static byte[] metrics(boolean vertical) {
        int header=vertical ? 24 : 20;
        int map=header+store().length;
        return cat(ints(65536,header,vertical ? 0 : map,map+5,0),vertical ? ints(0) : bytes(),
                store(),bytes(0,1,0,1,1),bytes(1,1),ints(1),bytes(2));
    }

    /// LONG_WORDS stores a signed 32-bit delta followed by a signed short.
    @Test void longWords() {
        var regions = cat(words(1), ints(12), words(1), ints(28),
                words(1,2,0,16384,16384,-16384,-16384,0,2,0x8001,2,0,1),
                ints(0), words(0), ints(66000), words(-200));
        var face = FontFace.parse(variable().put(HVAR,cat(ints(65536,20,0,0,0),regions)).build());
        assertEquals(33600,face.withVariations(VariationSetting.weight(600)).horizontalAdvance(1));
        assertEquals(400,face.withVariations(VariationSetting.weight(100)).horizontalAdvance(1));
    }

    /// Canonical default and clamped endpoints.
    @Test void axes() {
        var face=FontFace.parse(variable().put(AVAR,words(1,0,0,1,4,-16384,-16384,0,0,8192,4096,16384,16384)).build());
        assertTrue(face.isVariable());
        assertEquals(400,face.variationAxes().getFirst().defaultValue());
        var instance=face.namedInstances().getFirst();
        assertEquals(258,instance.postScriptNameId());
        instance.coordinates()[0]=0;
        assertEquals(700,instance.coordinates()[0]);
        assertSame(face,face.withVariations(VariationSetting.weight(400)));
        assertEquals(-1,face.withVariations(VariationSetting.weight(0)).variations().coordFloat(0));
        assertEquals(0.25f,face.withVariations(VariationSetting.weight(600)).variations().coordFloat(0));
        assertEquals(1,face.withVariations(VariationSetting.weight(900)).variations().coordFloat(0));
        var fixed=FontFace.parse(new TestFontBuilder().build());
        assertSame(fixed,fixed.withVariations(VariationSetting.weight(700)));
    }

    /// Explicit map formats, implicit map and MVAR values.
    @Test void deltas() {
        var face=FontFace.parse(variable().put(HVAR,metrics(false)).put(VVAR,metrics(true))
                .put(MVAR,cat(words(1,0,0,8,2,28),ints(TableTag.of("hasc").value(),1,
                        TableTag.of("undo").value(),2),store())).build());
        for (int weight : new int[]{100,400,600,800}) {
            var view=face.withVariations(VariationSetting.weight(weight));
            int delta=Math.max(0,weight-400)/4;
            assertEquals(600+delta,view.horizontalAdvance(1));
            assertEquals(12-delta/5,view.leftSideBearing(1));
            assertEquals(1000+delta,view.verticalAdvance(1));
            assertEquals(40-delta/5,view.topSideBearing(1));
            assertEquals(800+delta,view.metrics().ascent());
            assertEquals(-80-delta/5,view.metrics().underlinePosition());
        }
    }
}
