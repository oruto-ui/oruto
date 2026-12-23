package cloud.oruto.render.gpu.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.render.gpu.*;
import cloud.oruto.scene.tree.*;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Regression guard for complete GPU submissions.
@NotNullByDefault
class GpuZeroAllocationTest {
    /// Includes fence advancement, staging copies, glyph outlines, layer passes and HAL recording.
    @Test
    void complexSubmission() {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        assertTrue(bean.getCurrentThreadAllocatedBytes() >= 0);
        var card = (DisplayListNode) GpuBatchingTest.complex().root();
        var children = new ArrayList<SceneNode>();
        for (int i = 0; i < 12; i++) {
            children.add(new DisplayListNode(i + 1, new Point(i % 3 * 155, i / 3 * 110), card.displayList()));
        }
        var scene = Scene.of(1, new Size(512, 512), 1, Color.WHITE, new GroupNode(0, children));
        var resources = GpuBatchingTest.resources();
        try (var d = new RecordingGpuDevice(); var renderer = new GpuRenderer(d)) {
            var target = d.target(512, 512);
            for (int i = 0; i < 200; i++) renderer.renderToTexture(scene, target, resources, null);
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 30; i++) renderer.renderToTexture(scene, target, resources, null);
            long allocated = bean.getCurrentThreadAllocatedBytes() - before;
            assertEquals(0L, allocated);
            assertEquals(230, d.completed);
        }
    }
}
