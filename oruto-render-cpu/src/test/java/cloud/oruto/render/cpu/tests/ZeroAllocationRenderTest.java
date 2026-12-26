package cloud.oruto.render.cpu.tests;

import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.CpuRenderer;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.scene.*;
import cloud.oruto.scene.tree.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.base.color.Color;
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
        var effects = DisplayList.record(c -> {
            c.drawTriangleMesh(TriangleMesh.of(new float[]{1,1,60,4,20,48}, null,
                    new int[]{0xff0066ff,0xff33ff00,0xffff3300},new int[]{0,1,2},
                    null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1));
            c.drawOpticalGlass(RoundedRect.of(4,8,42,28,10), OpticalGlassSpec.liquid(3,2,1,0.2f,Color.WHITE));
        });
        var lens = Scene.of(2, new Size(192,96), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, effects));
        measure(bean, renderer, lens, resources, target(MemorySegment.ofArray(new byte[size]), 192, 96));
        try (var arena = Arena.ofShared()) {
            measure(bean, renderer, scene, resources, target(arena.allocate(size), 192, 96));
        }

        // Dynamic sRGB solid colors must allocate zero bytes when preparing BrushEvaluator.
        var dynamicA = Scene.of(3, new Size(64, 64), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO,
                DisplayList.record(c -> c.fillRect(new Rect(0, 0, 64, 64), Brush.solid(Color.srgb(0.2f, 0.4f, 0.8f, 1f))))));
        var dynamicB = Scene.of(4, new Size(64, 64), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO,
                DisplayList.record(c -> c.fillRect(new Rect(0, 0, 64, 64), Brush.solid(Color.srgb(0.8f, 0.3f, 0.1f, 1f))))));
        var dynTarget = target(MemorySegment.ofArray(new byte[64 * 64 * 4]), 64, 64);
        // Warm the alternating-paint path independently of the stationary fixtures above.
        for (int i = 0; i < 400; i++) {
            renderer.render(dynamicA, dynTarget, resources);
            renderer.render(dynamicB, dynTarget, resources);
        }
        long beforeDyn = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 30; i++) {
            renderer.render(dynamicA, dynTarget, resources);
            renderer.render(dynamicB, dynTarget, resources);
        }
        assertEquals(0L, bean.getCurrentThreadAllocatedBytes() - beforeDyn, "Dynamic solid color switch");

        // Zero-radius radial gradient must evaluate to its final stop (red), not its first stop (blue).
        byte[] radialBuf = new byte[16 * 16 * 4];
        var radialScene = Scene.of(5, new Size(16, 16), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO,
                DisplayList.record(c -> c.fillRect(new Rect(0, 0, 16, 16),
                        Gradient.radial(new Point(8, 8), 0f,
                                java.util.List.of(new ColorStop(0f, Color.srgb(0, 0, 1, 1)),
                                        new ColorStop(1f, Color.srgb(1, 0, 0, 1))),
                                GradientSpread.CLAMP, GradientInterpolation.SRGB)))));
        renderer.render(radialScene, target(MemorySegment.ofArray(radialBuf), 16, 16), resources);
        assertEquals(255, radialBuf[0] & 0xff);
        assertEquals(0, radialBuf[2] & 0xff);
    }

    /// Excludes all fixture construction, counter initialization and assertions.
    private static void measure(ThreadMXBean bean, CpuRenderer renderer, Scene scene,
                                RenderResources resources, CpuRenderTarget target) {
        // Allow late compilation of the traversal and transform stacks before sampling the render thread.
        for (int i = 0; i < 1200; i++) renderer.render(scene, target, resources);
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 30; i++) renderer.render(scene, target, resources);
        long allocated = bean.getCurrentThreadAllocatedBytes() - before;
        assertEquals(0L, allocated, target.segment().isNative() ? "Off-heap" : "Heap");
    }
}
