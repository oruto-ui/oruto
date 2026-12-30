package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.TransformNode;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.svg.SVGRenderOptions;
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
    /// Transparent PNG icon sizes for Apple touch icons and Web App Manifests.
    private static final @Unmodifiable List<Integer> PWA_SIZES = List.of(180, 192, 512);
    /// Output edge length of the maskable PWA icon.
    private static final int MASKABLE_SIZE = 512;
    /// Safe-zone artwork edge length centered within the 80% W3C maskable zone.
    private static final int MASKABLE_SAFE_SIZE = 348;
    /// Horizontal and vertical offset centering [MASKABLE_SAFE_SIZE] inside [MASKABLE_SIZE].
    private static final float MASKABLE_OFFSET = (MASKABLE_SIZE - MASKABLE_SAFE_SIZE) / 2f;
    /// Opaque brand navy background (`#142045`) used for the maskable icon.
    private static final Color MASKABLE_BACKGROUND = Color.srgb8(0x14, 0x20, 0x45, 255);

    /// Build entry point only.
    private GenerateGalleryIcons() {}

    /// Writes a straight RGBA desktop icon, a multi-resolution PNG-backed ICO, and PWA PNG icons.
    public static void main(String[] args) throws IOException {
        var lightPath = Path.of(args[0]);
        var mark = SVGDocument.parse(Files.readAllBytes(lightPath));
        var output = Files.createDirectories(Path.of(args[1]));
        var renderer = new CPURenderer(1);
        var codecs = ImageCodecRegistry.createDefault();
        var images = new ArrayList<byte[]>();
        for (int edge : SIZES) {
            var rgba = new byte[edge * edge * 4];
            var storage = MemorySegment.ofArray(rgba);
            var target = CPURenderTarget.of(storage, edge, edge, edge * 4, ScenePixelFormat.RGBA8_UNORM,
                    SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            renderer.render(mark.toScene(new Size(edge, edge), Color.TRANSPARENT, SVGRenderOptions.DEFAULT), target);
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

        for (int edge : PWA_SIZES) {
            var scene = mark.toScene(new Size(edge, edge), Color.TRANSPARENT, SVGRenderOptions.DEFAULT);
            Files.write(output.resolve("icon-" + edge + ".png"), renderPNG(renderer, codecs, scene, edge));
        }

        // Prefer the white-ring dark logomark over #142045 for crisp contrast inside launchers.
        var darkPath = args.length >= 3 ? Path.of(args[2]) : lightPath.resolveSibling("oruto-logomark-dark.svg");
        var maskableMark = Files.isRegularFile(darkPath)
                ? SVGDocument.parse(Files.readAllBytes(darkPath))
                : mark;
        var safeScene = maskableMark.toScene(new Size(MASKABLE_SAFE_SIZE, MASKABLE_SAFE_SIZE),
                Color.TRANSPARENT, SVGRenderOptions.DEFAULT);
        var centered = new TransformNode(2, Affine.translate(MASKABLE_OFFSET, MASKABLE_OFFSET), safeScene.root());
        var maskableScene = Scene.of(0, new Size(MASKABLE_SIZE, MASKABLE_SIZE), 1f, MASKABLE_BACKGROUND,
                new GroupNode(3, List.of(centered)));
        Files.write(output.resolve("icon-maskable-512.png"),
                renderPNG(renderer, codecs, maskableScene, MASKABLE_SIZE));
    }

    /// Renders a square scene into straight RGBA8 storage and encodes it as a PNG byte array.
    private static byte[] renderPNG(CPURenderer renderer, ImageCodecRegistry codecs, Scene scene, int edge) {
        var rgba = new byte[edge * edge * 4];
        var storage = MemorySegment.ofArray(rgba);
        var target = CPURenderTarget.of(storage, edge, edge, edge * 4, ScenePixelFormat.RGBA8_UNORM,
                SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        renderer.render(scene, target);
        try (var pixels = PixelBuffer.wrapBorrowed(storage, edge, edge, edge * 4,
                PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            return codecs.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
        }
    }
}
