package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.font.*;
import static cloud.oruto.font.TableTag.*;
import static cloud.oruto.font.tests.TestFontBuilder.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static cloud.oruto.font.tests.VariableFontAxisAndMetricsTest.*;

/// CFF2 operand deltas reuse the metric variation region reader.
@NotNullByDefault
class Cff2VariableBlendTest {
    /// Blends both coordinates of an initial moveto.
    @Test void blend() {
        var builder=variable();
        builder.version=0x4f54544f;
        builder.tables.remove("glyf");
        builder.tables.remove("loca");
        byte[] store=cat(words(store().length),store());
        var code=bytes(149,159,179,119,141,16,21,149,6);
        var table=cat(bytes(2,0,5,0,4,139+13+store.length,17,152,24),ints(0),store,
                ints(1),bytes(1,1,1+code.length),code);
        var face=FontFace.parse(builder.put(CFF2,table).build());
        for (int w : new int[]{400,550,700,800}) {
            var sink=new OutlineProbe();
            face.withVariations(VariationSetting.weight(w)).emitOutline(0,1000,false,sink);
            assertEquals(10+(w-400)/10f,sink.coords[0]);
            assertEquals(20-(w-400)/20f,sink.coords[1]);
        }
    }
}
