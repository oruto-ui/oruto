package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.CpuRenderTarget;
import org.glavo.oruto.render.cpu.CpuRenderer;
import org.glavo.oruto.svg.SvgDocument;
import org.glavo.oruto.svg.SvgRenderOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/// Renders the gallery logomark once per icon size using the application's SVG and PNG codecs.
@NotNullByDefault
public final class GenerateGalleryIcons {
    /// Physical pixel sizes for browser tabs, bookmarks and high-density displays.
    private static final @Unmodifiable List<Integer> SIZES = List.of(16, 32, 48, 64, 128, 256);

    /// Build entry point only.
    private GenerateGalleryIcons() {}

    /// Writes a straight RGBA desktop icon and a multi-resolution, PNG-backed ICO.
    public static void main(String[] args) throws IOException {
        var mark = SvgDocument.parse(Files.readAllBytes(Path.of(args[0])));
        var output = Files.createDirectories(Path.of(args[1]));
        var renderer = new CpuRenderer(1);
        var codecs = ImageCodecRegistry.withBuiltins();
        var images = new ArrayList<byte[]>();
        for (int edge : SIZES) {
            var rgba = new byte[edge * edge * 4];
            var storage = MemorySegment.ofArray(rgba);
            var target = CpuRenderTarget.of(storage, edge, edge, edge * 4, CpuPixelFormat.RGBA8_UNORM,
                    CpuAlphaMode.STRAIGHT, ColorSpace.SRGB);
            renderer.render(mark.toScene(new Size(edge, edge), Color.TRANSPARENT, SvgRenderOptions.DEFAULT), target);
            if (edge == 64) Files.write(output.resolve("oruto-icon.rgba"), rgba);
            try (var pixels = PixelBuffer.wrapBorrowed(storage, edge, edge, edge * 4,
                    PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
                images.add(codecs.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults()));
            }
        }
        int offset = 6 + 16 * images.size();
        var ico = ByteBuffer.allocate(offset + images.stream().mapToInt(bytes -> bytes.length).sum())
                .order(ByteOrder.LITTLE_ENDIAN);
        ico.putShort((short) 0).putShort((short) 1).putShort((short) images.size());
        for (int i = 0; i < images.size(); i++) {
            // ICO uses zero for dimensions of 256 pixels.
            byte size = SIZES.get(i).byteValue();
            int length = images.get(i).length;
            ico.put(size).put(size).putShort((short) 0).putShort((short) 1).putShort((short) 32)
                    .putInt(length).putInt(offset);
            offset += length;
        }
        images.forEach(ico::put);
        Files.write(output.resolve("favicon.ico"), ico.array());
    }
}
