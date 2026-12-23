package cloud.oruto.render.cpu.tests;

import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.CpuRenderer;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.scene.tree.Scene;
import com.sun.management.ThreadMXBean;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.management.ManagementFactory;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static cloud.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Guards steady-state allocation on the calling render thread.
@NotNullByDefault
class ZeroAllocationRenderTest {
    /// Exercises the same renderer with both storage kinds at 2x resolution.
    @Test
    void heapAndNative() {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        assertTrue(bean.getCurrentThreadAllocatedBytes() >= 0);
        var renderer = new CpuRenderer();
        var scene = cards(2);
        var resources = CpuRendererSceneTest.resources();
        int size = 192*96*4;
        measure(bean, renderer, scene, resources, target(MemorySegment.ofArray(new byte[size]), 192, 96));
        try (var arena = Arena.ofShared()) {
            measure(bean, renderer, scene, resources, target(arena.allocate(size), 192, 96));
        }
    }

    /// Excludes all fixture construction, counter initialization and assertions.
    private static void measure(ThreadMXBean bean, CpuRenderer renderer, Scene scene,
                                RenderResources resources, CpuRenderTarget target) {
        for (int i = 0; i < 300; i++) renderer.render(scene, target, resources);
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 30; i++) renderer.render(scene, target, resources);
        long allocated = bean.getCurrentThreadAllocatedBytes() - before;
        assertEquals(0L, allocated, target.segment().isNative() ? "Off-heap" : "Heap");
    }
}
