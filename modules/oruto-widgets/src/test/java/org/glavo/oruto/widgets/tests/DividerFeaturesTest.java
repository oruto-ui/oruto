package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.DividerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies lifted asymmetric insets, thickness, color override, and subheader support on {@link Divider} and {@link DividerWidget}.
@NotNullByDefault
final class DividerFeaturesTest {
    private static int rgb(java.lang.foreign.MemorySegment seg, int stride, int x, int y) {
        long off = (long) y * stride + (long) x * 4L;
        return (Byte.toUnsignedInt(seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, off)) << 16)
                | (Byte.toUnsignedInt(seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 1)) << 8)
                | Byte.toUnsignedInt(seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, off + 2));
    }

    @Test
    void asymmetricInsetsThicknessColorAndSubheaderWorkInLtrAndRtl() {
        Color custom = Color.argb8(0xFFCC3344);
        int customRgb = custom.toARGB8() & 0xFFFFFF;
        var env = Themes.light().environment();

        try (var h = HeadlessTestPlatform.create(new Size(320f, 80f), 1f, Color.WHITE)) {
            var ltr = (DividerWidget) Divider.horizontal()
                    .insets(64f, 0f)
                    .thickness(2f)
                    .color(custom)
                    .subheader("Section")
                    .materialize();
            assertEquals(SemanticRole.SEPARATOR, ltr.semanticRole());
            assertEquals("Section", ltr.semanticName());
            assertEquals(64f, ltr.startInset());
            assertEquals(0f, ltr.endInset());
            assertEquals(2f, ltr.thickness());
            assertEquals(custom, ltr.color());
            assertEquals("Section", ltr.subheader());

            h.mount(ltr, env);
            h.commit();
            try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
                var seg = px.segment();
                int stride = px.strideBytes();
                assertNotEquals(customRgb, rgb(seg, stride, 20, 0));
                assertEquals(customRgb, rgb(seg, stride, 120, 0));
                assertEquals(customRgb, rgb(seg, stride, 120, 1));
                assertEquals(customRgb, rgb(seg, stride, 300, 0));
            }

            var rtl = (DividerWidget) Divider.horizontal()
                    .insets(64f, 0f)
                    .thickness(2f)
                    .color(custom)
                    .subheader("Section")
                    .materialize();
            h.mount(rtl, env.with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            h.commit();
            try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
                var seg = px.segment();
                int stride = px.strideBytes();
                assertEquals(customRgb, rgb(seg, stride, 20, 0));
                assertNotEquals(customRgb, rgb(seg, stride, 300, 0));
            }
        }
    }
}
