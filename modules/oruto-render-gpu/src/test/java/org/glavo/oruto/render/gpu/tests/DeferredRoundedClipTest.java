package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests late isolation of a rounded clip.
@NotNullByDefault
class DeferredRoundedClipTest {
    /// A central draw needs no composite, while a later corner draw does.
    @Test void corners() {
        for (boolean corner : new boolean[]{false, true}) {
            var scene = GpuBatchingTest.scene(DisplayList.record(c ->
                    c.withClip(RoundedRect.of(0, 0, 100, 50, 8), d -> {
                        d.fillRect(new Rect(10, 10, 12, 12), Brush.solid(Color.WHITE));
                        if (corner) d.fillRect(new Rect(1, 1, 10, 10), Brush.solid(Color.BLACK));
                    })));
            try (var d = new RecordingGpuDevice(); var renderer = new GpuRenderer(d)) {
                renderer.renderToTexture(scene, d.target(512, 512), GpuRenderResources.EMPTY, null);
                boolean masked = false;
                for (int i = 0; i < d.encoder.count; i++) masked |= d.encoder.masks[i] != null;
                assertEquals(corner, masked);
                if (!corner) assertEquals(1, d.encoder.count);
            }
        }
    }
}
