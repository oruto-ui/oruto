package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.font.*;
import static cloud.oruto.font.TableTag.*;
import static cloud.oruto.font.tests.TestFontBuilder.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;

/// Repeated IUP and composite extraction after capacity warmup.
@NotNullByDefault
class VariableFontZeroAllocationTest {
    /// Repeated user-space instance selection is part of the measured loop.
    private static final VariationSetting WEIGHT = VariationSetting.weight(600);

    /// Keeps both primitive results observable.
    private static int cycle(FontFace face,GlyphOutlineScratch scratch,OutlineProbe sink) {
        sink.reset();
        face.withVariations(WEIGHT).emitOutline(2,1000,false,sink,scratch);
        return (int)sink.coords[2]+face.withVariations(WEIGHT).horizontalAdvance(1);
    }

    /// Measures only the hot path.
    @Test void noAllocations() {
        var face=TrueTypeGvarAndIupTest.iup();
        var scratch=new GlyphOutlineScratch();
        var sink=new OutlineProbe();
        var bean=ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        int warm=0, sum=0;
        for (int i=0;i<60000;i++) warm+=cycle(face,scratch,sink);
        long start=bean.getCurrentThreadAllocatedBytes();
        for (int i=0;i<10000;i++) sum+=cycle(face,scratch,sink);
        long bytes=bean.getCurrentThreadAllocatedBytes()-start;
        assertEquals(0,bytes);
        assertEquals(warm,sum*6);
        assertNotEquals(0,sum);
    }
}
