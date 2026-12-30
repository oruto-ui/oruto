package org.glavo.oruto.render.cpu.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.parity.GlyphScene;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Checks the software glyph path on every platform.
@NotNullByDefault
class ColorGlyphAndStemDarkeningTest {
    /// Covers CFF contours, COLR layers, a bitmap strike and procedural shapes.
    @Test void artwork() { new GlyphScene().cpu(); }

    /// Half coverage increases only for light small text.
    @Test void stem() {
        var font = new FontResourceId(1);
        var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, (id,gid,size,sink) -> {
            sink.moveTo(0.5f,0);
            sink.lineTo(3,0);
            sink.lineTo(3,4);
            sink.lineTo(0.5f,4);
            sink.closePath();
            return true;
        });
        for (int i = 0; i < 3; i++) {
            var run = GlyphRun.of(font,i == 2 ? 64 : 16,new int[] {1},new float[1],new float[1],new Rect(0,0,4,4));
            var brush = Brush.solid(i == 1 ? Color.BLACK : Color.WHITE);
            var list = DisplayList.record(c -> c.drawGlyphRun(run,0,0,brush));
            var bytes = new byte[64];
            var target = CPURenderTarget.of(MemorySegment.ofArray(bytes),4,4,16,ScenePixelFormat.RGBA8_UNORM,
                    SceneAlphaMode.STRAIGHT,ColorSpace.LINEAR_SRGB);
            new CPURenderer().renderDisplayList(list,Color.TRANSPARENT,1,target,resources);
            assertEquals(i == 0 ? 148 : 128,bytes[3]&255,1);
            assertEquals(255,bytes[7]&255);
        }
    }
}
