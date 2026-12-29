package org.glavo.oruto.render.cpu.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import java.lang.foreign.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// External content shares the regular CPU image compositor.
@NotNullByDefault
class ExternalSurfaceRenderTest {
    /// One external command amid unrelated decoration.
    private Scene scene(long revision) {
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0,0,96,96), Brush.solid(Color.BLACK));
            c.withClip(RoundedRect.of(8,8,48,48,12), clip ->
                    clip.drawExternalSurface(new ExternalSurfaceId(1), revision, new Rect(8,8,48,48)));
            c.fillCircle(32,32,5, Brush.solid(Color.BLACK));
        });
        return Scene.of(revision, new Size(96,96), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
    }
    /// Only the view is invalidated. Clipping and later commands remain effective.
    @Test void composite() {
        var first = scene(1);
        assertEquals(new Rect(8,8,48,48), SceneDamage.computeDamage(first, scene(2)));
        var rows = MemorySegment.ofArray(new byte[]{0,0,-1,-1});
        var resources = new SceneRenderResources(SceneRenderResources.EMPTY.images(), SceneRenderResources.EMPTY.glyphs(),
                GlyphColorResolver.EMPTY, id -> new SceneImageView(rows,1,1,4,ScenePixelFormat.BGRA8_UNORM,
                SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB));
        var data = MemorySegment.ofArray(new byte[96*96*4]);
        new CpuRenderer().renderDisplayList(((DisplayListNode) first.root()).displayList(), Color.BLACK, 1,
                RenderFixtures.target(data,96,96), resources);
        assertEquals(0, data.get(ValueLayout.JAVA_BYTE, 8*97*4));
        assertEquals(-1, data.get(ValueLayout.JAVA_BYTE, 20*97*4));
        assertEquals(0, data.get(ValueLayout.JAVA_BYTE, 32*97*4));
    }
}
