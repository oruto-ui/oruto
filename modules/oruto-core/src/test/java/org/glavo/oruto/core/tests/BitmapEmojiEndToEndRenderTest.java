package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.geometry.Rect;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.image.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.host.WindowDescriptor;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Renders real PNG emoji through a regular text run, independent of installed fonts.
@NotNullByDefault
final class BitmapEmojiEndToEndRenderTest {
    /// A solid red eight-pixel square distinguishes color artwork from the black outline.
    private static byte[] png() {
        var bytes = new byte[8 * 8 * 4];
        for (int p = 0; p < bytes.length; p += 4) bytes[p] = bytes[p + 3] = (byte) 255;
        try (var image = PixelBuffer.wrapBorrowed(MemorySegment.ofArray(bytes), 8, 8, 32,
                PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            return ImageCodecRegistry.createDefault().encodeToBytes(ImageFormat.PNG, image, EncodeOptions.defaults());
        }
    }

    /// A single 16 ppem strike with a PNG for glyph one, anchored at the lower left.
    private static byte[] sbix(byte[] png) {
        int start = 4 + 4 * (TestFonts.face().glyphCount() + 1);
        int end = start + 8 + png.length;
        var strike = ByteBuffer.allocate(12 + end).putInt(0x10001).putInt(1).putInt(12)
                .putShort((short) 16).putShort((short) 72).putInt(start).putInt(start);
        while (strike.position() < 12 + start) strike.putInt(end);
        return strike.putInt(0).putInt(TableTag.of("png ").value()).put(png).array();
    }

    /// Index format one points to the format 17 bitmap and its five small glyph metrics.
    private static byte[] cblc(int recordLength) {
        return ByteBuffer.allocate(80).putInt(0x30000).putInt(1)
                .putInt(56).putInt(24).putInt(1).position(48)
                .putInt(0x00010001).put(new byte[]{16, 16, 32, 1})
                .putInt(0x00010001).putInt(8).putShort((short) 1).putShort((short) 17)
                .putInt(4).putInt(0).putInt(recordLength).array();
    }

    /// Reuses the fixture's TrueType geometry but maps U+1F600 to the color glyph.
    private static byte[] font(boolean apple) {
        var tables = new TreeMap<String, byte[]>();
        for (String tag : List.of("head", "hhea", "hmtx", "maxp", "glyf", "loca")) {
            var data = Objects.requireNonNull(TestFonts.face().tableData(TableTag.of(tag)));
            tables.put(tag, data.toArray(JAVA_BYTE));
        }
        tables.put("cmap", ByteBuffer.allocate(40).putInt(1).putInt(0x3000A).putInt(12)
                .putInt(12 << 16).putInt(28).putInt(0).putInt(1).putInt(0x1F600).putInt(0x1F600).putInt(1).array());
        var png = png();
        if (apple) {
            tables.put("sbix", sbix(png));
        } else {
            tables.put("CBLC", cblc(9 + png.length));
            tables.put("CBDT", ByteBuffer.allocate(13 + png.length).putInt(0x30000)
                    .put(new byte[]{8, 8, 0, 8, 9}).putInt(png.length).put(png).array());
        }
        int offset = 12 + 16 * tables.size();
        int bytes = offset;
        for (var table : tables.values()) bytes += (table.length + 3) & ~3;
        var file = ByteBuffer.allocate(bytes).putInt(0x10000).putShort((short) tables.size()).position(12);
        for (var entry : tables.entrySet()) {
            byte[] payload = entry.getValue();
            file.putInt(TableTag.of(entry.getKey()).value()).putInt(0).putInt(offset).putInt(payload.length);
            file.put(offset, payload);
            offset += (payload.length + 3) & ~3;
        }
        return file.array();
    }

    /// The CPU presenter resolves the same decoded strike across repeated presentations.
    private static void render(boolean apple) {
        try (var manager = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var host = new VirtualOutputHost(); var ui = new UIRuntime()) {
            var family = apple ? "Apple Fixture" : "Bitmap Fixture";
            var id = manager.registerFace(family, org.glavo.oruto.font.FontFace.parse(MemorySegment.ofArray(font(apple))));
            var size = new Size(64, 40);
            var surface = host.createWindow(new WindowDescriptor("Emoji", size, false, false));
            var text = TextWidget.of("\uD83D\uDE00").fontFamily(family);
            text.style(style -> style.fontSize(16));
            ui.configureViewport(size, 1, Color.TRANSPARENT);
            ui.mount(text, Environment.empty().with(Environment.FONT_MANAGER, manager));
            assertNotNull(ui.commitFrame(1));
            var scene = Objects.requireNonNull(ui.lastScene());
            assertTrue(scene.fontDependencies().contains(id));
            var images = new ArrayList<SceneImageView>();
            var presenter = new CPUSurfacePresenter(new SceneRenderResources(imageId -> {
                var view = Objects.requireNonNull(manager.imageResolver().resolve(imageId));
                images.add(view);
                return view;
            }, manager.outlineResolver(), manager.colorResolver()));
            for (int frame = 1; frame <= 2; frame++) {
                assertTrue(presenter.present(surface, scene, (Rect) null));
                assertTrue(images.size() >= frame);
                var data = surface.lastPresentedPixels();
                int redPixels = 0;
                for (long p = 0; p < data.byteSize(); p += 4) {
                    if (data.get(JAVA_BYTE, p + 3) != -1) continue;
                    assertEquals(-1, data.get(JAVA_BYTE, p));
                    assertEquals(0, data.get(JAVA_BYTE, p + 1));
                    assertEquals(0, data.get(JAVA_BYTE, p + 2));
                    redPixels++;
                }
                assertTrue(redPixels >= 36, "Expected a solid red center");
            }
            assertSame(images.getFirst(), images.getLast());
        }
    }

    /// sbix uses a lower-left origin.
    @Test void appleBitmap() { render(true); }

    /// CBDT uses a top bearing.
    @Test void embeddedBitmap() { render(false); }
}
