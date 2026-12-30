package org.glavo.oruto.font.tests;

import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.OutlineHinting;
import org.glavo.oruto.font.GlyphOutlineScratch;
import org.glavo.oruto.font.VariationSetting;
import org.glavo.oruto.font.table.GlyphPositionAdjustment;
import com.sun.management.ThreadMXBean;
import java.lang.foreign.Arena;
import java.lang.management.ManagementFactory;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Steady-state checks include all hot readers and both outline kinds.
@NotNullByDefault
class FontZeroAllocationTest {
    /// Workspace and destinations are caller-owned across iterations.
    private final GlyphOutlineScratch scratch = new GlyphOutlineScratch();
    /// Preallocated path recorder.
    private final OutlineProbe sink = new OutlineProbe();
    /// Accumulators for the pair query.
    private final GlyphPositionAdjustment left = new GlyphPositionAdjustment(), right = new GlyphPositionAdjustment();

    /// Consumes every query result to keep the work observable.
    private int query(FontFace face, int i) {
        int sum = face.glyphId(65 + (i & 1)) + face.glyphId(0x1f600) + face.glyphId(65, 0xfe0f);
        sum += face.horizontalAdvance(3) + face.leftSideBearing(2) + face.verticalAdvance(1)
                + face.topSideBearing(2) + face.kerning(1, 2);
        sink.reset();
        face.emitOutline(5, 100, true, sink, scratch);
        face.emitOutline(9, 100, false, sink, scratch);
        sum += sink.used + sink.contours + (int)sink.coords[20];
        var sub = Objects.requireNonNull(face.gsub());
        var pos = Objects.requireNonNull(face.gpos());
        var def = Objects.requireNonNull(face.gdef());
        sum += def.glyphClass(3) + sub.lookupSingleSubst(sub.subtableOffset(0, 0), 2);
        left.clear();
        right.clear();
        pos.lookupPairPos(pos.subtableOffset(2 + (i & 1), 0), 1, 2, left, right);
        return sum + left.xAdvance() + right.xPlacement() + right.yAdvance();
    }

    /// Excludes setup and assertions from the allocation interval.
    private void measure(FontFace face) {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        assertTrue(bean.getCurrentThreadAllocatedBytes() >= 0);
        int warm = 0;
        for (int i = 0; i < 40000; i++) warm += query(face, i);
        int sum = 0;
        long start = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 10000; i++) sum += query(face, i);
        long bytes = bean.getCurrentThreadAllocatedBytes() - start;
        assertEquals(0L, bytes);
        assertNotEquals(0, sum);
        assertEquals(warm, sum * 4);
    }

    /// Cached sizes and reusable point arrays keep both grid-fitting policies allocation-free.
    @Test void hintedNoAllocations() {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        var face = FontFace.parse(TrueTypeHintingVmTest.font(TestFontBuilder.bytes(0, 0xb0, 2, 0x2f, 0x30)).build());
        for (int pass = 0; pass < 3; pass++) {
            long start = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 20000; i++) {
                sink.reset();
                face.emitOutline(2, 13.25f, true, (i & 1) == 0 ? OutlineHinting.SMOOTH : OutlineHinting.STRONG,
                        sink, scratch);
            }
            long allocated = bean.getCurrentThreadAllocatedBytes() - start;
            if (pass == 2) assertEquals(0, allocated);
            assertEquals(2, sink.contours);
        }
    }

    /// Script and private dictionary state are warmed before measuring allocations.
    @Test void lightAndCompact() {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        var tt = FontFace.parse(new TestFontBuilder().build());
        var compact = CFFOutlineTest.classic(false);
        for (int pass = 0; pass < 3; pass++) {
            long start = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 20000; i++) {
                sink.reset();
                tt.emitOutline(1, 13, false, OutlineHinting.AUTO_LIGHT, sink, scratch);
                compact.emitOutline(0, 14, true, OutlineHinting.AUTO_LIGHT, sink, scratch);
                compact.emitOutline(0, 12, false, OutlineHinting.SMOOTH, sink, scratch);
            }
            long bytes = bean.getCurrentThreadAllocatedBytes() - start;
            if (pass == 2) assertEquals(0, bytes);
            assertEquals(3, sink.contours);
        }
    }

    /// Heap and shared native views must both avoid record and segment allocations.
    @Test
    void noAllocations() {
        var data = new TestFontBuilder().build();
        measure(FontFace.parse(data));
        try (var arena = Arena.ofShared()) {
            measure(FontFace.parse(arena.allocate(data.byteSize()).copyFrom(data)));
        }
    }

    @Test
    void cffNoAllocations() {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        var font = CFFOutlineTest.classic(false);
        var scratch = new GlyphOutlineScratch();
        var sink = new OutlineProbe();
        for (int i = 0; i < 40000; i++) {
            sink.reset();
            font.emitOutline(0, 13, true, sink, scratch);
        }
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 2000; i++) {
            sink.reset();
            font.emitOutline(0, 13, true, sink, scratch);
        }
        assertEquals(0L, bean.getCurrentThreadAllocatedBytes() - before);
        assertEquals(3, sink.curves);
    }

    @Test
    void variableNoAllocations() {
        var weight = VariationSetting.weight(600);
        var face = TrueTypeGvarAndIupTest.iup();
        var scratch = new GlyphOutlineScratch();
        var sink = new OutlineProbe();
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        int warm = 0, sum = 0;
        for (int i = 0; i < 60000; i++) {
            sink.reset();
            face.withVariations(weight).emitOutline(2, 1000, false, sink, scratch);
            warm += (int) sink.coords[2] + face.withVariations(weight).horizontalAdvance(1);
        }
        long start = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 10000; i++) {
            sink.reset();
            face.withVariations(weight).emitOutline(2, 1000, false, sink, scratch);
            sum += (int) sink.coords[2] + face.withVariations(weight).horizontalAdvance(1);
        }
        assertEquals(0L, bean.getCurrentThreadAllocatedBytes() - start);
        assertEquals(warm, sum * 6);
        assertNotEquals(0, sum);
    }
}
