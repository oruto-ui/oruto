package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.scene.*;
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
        var effects = DisplayList.record(c -> {
            c.drawTriangleMesh(TriangleMesh.of(new float[]{1,1,60,4,20,48}, null,
                    new int[]{0xff0066ff,0xff33ff00,0xffff3300},new int[]{0,1,2},
                    null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1));
            c.drawOpticalGlass(RoundedRect.of(4,8,42,28,10), OpticalGlassSpec.liquid(3,2,1,0.2f,Color.WHITE));
        });
        children.add(new DisplayListNode(99, Point.ZERO, effects));
        var scene = Scene.of(1, new Size(512, 512), 1, Color.WHITE, new GroupNode(0, children));
        var resources = GpuBatchingTest.resources();
        try (var d = new RecordingGpuDevice(); var renderer = new GpuRenderer(d)) {
            var target = d.target(512, 512);
            for (int i = 0; i < 1200; i++) renderer.renderToTexture(scene, target, resources, null);
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 60; i++) renderer.renderToTexture(scene, target, resources, null);
            long allocated = bean.getCurrentThreadAllocatedBytes() - before;
            assertEquals(0L, allocated);
            assertEquals(1260, d.completed);
        }
    }
}
