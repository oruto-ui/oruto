package org.glavo.oruto.example.launcher;

import java.util.EnumMap;
import java.util.Map;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.widgets.Image;
import org.glavo.oruto.example.common.ExampleImageRegistry;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Original voxel palettes and matching pixel avatars.
@NotNullByDefault
final class LauncherAssets {
    /// Registry-backed face images keyed by outfit.
    private final Map<CharacterSkinPreset, Image> faces = new EnumMap<>(CharacterSkinPreset.class);

    /// Registers each avatar only once for the session.
    LauncherAssets(ExampleImageRegistry images) {
        for (var skin : CharacterSkinPreset.values()) {
            var image = images.registerPixels(8, 8, 32, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, face(skin));
            faces.put(skin, Image.of(image.id(), new Size(44, 44)).sampling(ImageSampling.NEAREST));
        }
    }

    /// Crisp square portrait.
    Image avatar(CharacterSkinPreset skin) {
        return faces.get(skin);
    }

    /// Outfit accent.
    static int dye(CharacterSkinPreset skin) {
        return switch (skin) {
            case ADVENTURER -> 0xd15132;
            case EXPLORER -> 0x1a9b83;
            case KNIGHT -> 0x555687;
            case MAGE -> 0x9951d6;
        };
    }

    /// Hair color for all sides of the head.
    static int hair(CharacterSkinPreset skin) {
        return switch (skin) {
            case ADVENTURER -> 0x623c30;
            case EXPLORER -> 0xe2a355;
            case KNIGHT -> 0x23233e;
            case MAGE -> 0xb6addc;
        };
    }

    /// Generates the shared eight-by-eight portrait.
    static byte[] face(CharacterSkinPreset skin) {
        int hair = hair(skin);
        byte[] pixels = new byte[256];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int color = skin == CharacterSkinPreset.KNIGHT ? 0x615981 : 0xf0b387;
                if (y < 2 || y < 4 && (x == 0 || x == 7 || x + y < 5)) color = hair;
                if (y == 1 && x > 3) color = dye(skin);
                if (y == 4 && (x == 1 || x == 6)) color = 0xfff9e7;
                if (y == 4 && (x == 2 || x == 5)) color = 0x183449;
                if (y == 6 && (x == 3 || x == 4)) color = 0x974434;
                pixel(pixels, y * 8 + x, color);
            }
        }
        return pixels;
    }

    /// Writes an opaque RGB swatch in RGBA byte order.
    static void pixel(byte[] bytes, int index, int color) {
        bytes[index * 4] = (byte) (color >> 16);
        bytes[index * 4 + 1] = (byte) (color >> 8);
        bytes[index * 4 + 2] = (byte) color;
        bytes[index * 4 + 3] = -1;
    }
}
