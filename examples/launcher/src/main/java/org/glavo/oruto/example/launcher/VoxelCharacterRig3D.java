package org.glavo.oruto.example.launcher;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.Camera3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Texture3D;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Articulated voxel figure. Parent-space pivots are flattened into world-space scene nodes.
@NotNullByDefault
final class VoxelCharacterRig3D {
    /// Shared unit mesh scaled in voxel coordinates.
    private static final Mesh3D CUBE = Primitives3D.box(1, 1, 1);
    /// The face occupies only the front half of the head texture atlas.
    private static final Mesh3D HEAD = headMesh();

    /// Maps the positive Z face to the portrait and all other faces to hair.
    private static Mesh3D headMesh() {
        var data = CUBE.vertexData();
        for (int i = 0; i < data.length; i += Mesh3D.FLOATS_PER_VERTEX) {
            // The canonical vertex stores normal Z at 6 and texture U at 8.
            data[i + 8] = data[i + 8] * 0.5f + (data[i + 6] > 0 ? 0 : 0.5f);
        }
        return Mesh3D.ofRaw(data, CUBE.indices(), CUBE.topology());
    }

    /// Outfit texture channels.
    @NotNullByDefault
    private enum Part { HEAD, SHIRT, SLEEVE, BOOT, COAT, CAPE, HOOD }

    /// Immutable materials reused between frames.
    private final Map<CharacterSkinPreset, Map<Part, Material3D>> outfits = new EnumMap<>(CharacterSkinPreset.class);

    /// Builds a complete scene at a deterministic point in the animation loop.
    Scene3D buildScene(Camera3D camera, CharacterSkinPreset skin, ArmModel arms, boolean outer, boolean cape,
                       CharacterPose pose, float seconds) {
        var materials = outfits.computeIfAbsent(skin, VoxelCharacterRig3D::outfit);
        var nodes = new ArrayList<Node3D>();
        float wave = (float) Math.sin(seconds * (pose == CharacterPose.RUN ? 10 : 5));
        float stride = switch (pose) {
            case RUN -> wave * 1.06f;
            case WALK -> wave * 0.62f;
            default -> 0;
        };
        float breath = pose == CharacterPose.IDLE ? 0.12f * (float) Math.sin(seconds * 2.5f) : 0;
        float lift = Math.abs(stride) * 0.8f;
        var hips = Mat4.translation(0, -4 + lift, 0);
        var chest = hips.multiply(Mat4.rotationX(pose == CharacterPose.RUN ? 0.19f : 0))
                .multiply(Mat4.translation(0, 6 + breath, 0));
        nodes.add(box("torso", chest, 8, 12, 4, materials.get(Part.SHIRT)));
        var head = joint(chest, 0, 6, 0, -breath, 0, 4);
        nodes.add(Node3D.of("head", HEAD, materials.get(Part.HEAD), head.multiply(Mat4.scale(8))));
        if (outer) {
            nodes.add(box("coat", chest, 8.35f, 12.2f, 4.4f, materials.get(Part.COAT)));
            nodes.add(box("hood", head, 8.5f, 8.5f, 8.5f, materials.get(Part.HOOD)));
        }
        for (int side = -1; side <= 1; side += 2) {
            int width = arms == ArmModel.SLIM ? 3 : 4;
            boolean greeting = pose == CharacterPose.WAVE && side < 0;
            float roll = greeting ? -2.6f + wave * 0.3f : side * (0.055f + breath * 0.25f);
            var arm = joint(chest, side * (4 + width * 0.5f), 5, 0, side * stride, roll, -5);
            nodes.add(box("arm" + side, arm, width, 12, 4, materials.get(Part.SLEEVE)));
            var leg = joint(hips, side * 2, 0, 0, -side * stride, 0, -6);
            nodes.add(box("leg" + side, leg, 4, 12, 4, materials.get(Part.BOOT)));
        }
        if (cape) {
            float trail = 0.19f + Math.abs(stride) * 0.63f + (pose == CharacterPose.STATIC ? 0 : wave * 0.08f);
            nodes.add(box("cape", joint(chest, 0, 6, -2.9f, trail, 0, -8), 10, 16, 1, materials.get(Part.CAPE)));
        }
        return new Scene3D(camera, LightRig3D.STUDIO_DEFAULT, Color.argb8(0xff293954), nodes);
    }

    /// Rotates around a joint before translating to the part's center.
    private static Mat4 joint(Mat4 parent, float x, float y, float z, float pitch, float roll, float offset) {
        return parent.multiply(Mat4.translation(x, y, z))
                .multiply(Mat4.fromQuaternion(Quat.fromEulerYXZ(0, pitch, roll)))
                .multiply(Mat4.translation(0, offset, 0));
    }

    /// Adds dimensions after the joint transform.
    private static Node3D box(String name, Mat4 center, float w, float h, float d, Material3D material) {
        return Node3D.of(name, CUBE, material, center.multiply(Mat4.scale(w, h, d)));
    }

    /// Procedural woven stripes, glove cuffs, copper buckles and a diamond cape motif.
    private static Map<Part, Material3D> outfit(CharacterSkinPreset skin) {
        var result = new EnumMap<Part, Material3D>(Part.class);
        int dye = LauncherAssets.dye(skin);
        for (var part : Part.values()) {
            int w = part == Part.HEAD ? 16 : part == Part.CAPE ? 10 : 8;
            int h = part == Part.CAPE ? 16 : part == Part.HEAD || part == Part.HOOD ? 8 : 12;
            byte[] data = new byte[w * h * 4];
            if (part == Part.HEAD) {
                byte[] face = LauncherAssets.face(skin);
                for (int y = 0; y < h; y++) {
                    System.arraycopy(face, y * 32, data, y * 64, 32);
                    for (int x = 8; x < 16; x++) {
                        int shade = y == 1 ? dye : LauncherAssets.hair(skin);
                        LauncherAssets.pixel(data, y * w + x, (x + 3 * y) % 5 == 0 ? shade - 0x101010 : shade);
                    }
                }
            } else {
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int gold = 0xf3c366;
                        int navy = 0x253352;
                        int color = switch (part) {
                            case HEAD -> throw new AssertionError();
                            case SHIRT -> y == 9 ? navy : x == 3 ? gold : dye;
                            case SLEEVE -> y > 9 ? 0xeab284 : y == 8 ? gold : y > 5 ? navy : dye;
                            case BOOT -> y > 8 ? 0x423239 : y == 8 ? dye : navy;
                            case COAT -> y == 9 ? gold : x == 1 || x == 6 ? navy : dye;
                            case CAPE -> Math.abs(x - 5) + Math.abs(y - 7) == 4 || y == 14 ? gold : dye;
                            case HOOD -> y == 1 ? gold : dye;
                        };
                        if (part == Part.HOOD && y > 1 && x > 0 && x < 7) continue;
                        if (part == Part.COAT && (x == 3 || x == 4) && y != 9) continue;
                        LauncherAssets.pixel(data, y * w + x, (x * 5 + y) % 7 == 0 ? color - 0x0d0d0d : color);
                    }
                }
            }
            result.put(part, Material3D.builder().albedoTexture(Texture3D.ofRGBA8(w, h, data, GPUFilterMode.NEAREST))
                    .alphaCutoff(0.5f).specularStrength(0.08f).build());
        }
        return result;
    }
}
