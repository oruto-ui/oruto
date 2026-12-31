package org.glavo.oruto.particles;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Particle geometry and optional texture-atlas configuration.
@NotNullByDefault
public sealed interface ParticleAtlas permits ParticleAtlas.Geometric, ParticleAtlas.SpriteSheet {
    /// Zero-texture geometric primitive shapes emitted directly into a single {@code TriangleMesh}.
    @NotNullByDefault
    enum Shape {
        /// Axis-aligned quad (4 vertices, 2 triangles).
        RECT,
        /// Rotated rhombus quad (4 vertices, 2 triangles).
        DIAMOND,
        /// Upward-pointing isosceles triangle (3 vertices, 1 triangle).
        TRIANGLE,
        /// Regular hexagon fan (7 vertices, 6 triangles).
        HEXAGON
    }

    /// Untextured geometric particle primitive.
    @NotNullByDefault
    record Geometric(Shape shape) implements ParticleAtlas {
        /// Validates non-null primitive shape.
        public Geometric {
            Objects.requireNonNull(shape, "shape");
        }
    }

    /// Textured sprite sheet addressed by normalized UV sub-rectangles.
    @NotNullByDefault
    record SpriteSheet(ImageResourceId imageId, @Unmodifiable List<Rect> normalizedUVs,
                       ImageSampling sampling) implements ParticleAtlas {
        /// Validates non-empty normalized UV table and copies it defensively.
        public SpriteSheet {
            Objects.requireNonNull(imageId, "imageId");
            Objects.requireNonNull(normalizedUVs, "normalizedUVs");
            Objects.requireNonNull(sampling, "sampling");
            if (normalizedUVs.isEmpty()) {
                throw new IllegalArgumentException("normalizedUVs must not be empty");
            }
            normalizedUVs = List.copyOf(normalizedUVs);
        }

        /// Creates a single-sprite atlas covering the full texture using linear filtering.
        public static SpriteSheet single(ImageResourceId imageId) {
            return single(imageId, ImageSampling.LINEAR);
        }

        /// Creates a single-sprite atlas covering the full texture with explicit filtering.
        public static SpriteSheet single(ImageResourceId imageId, ImageSampling sampling) {
            return new SpriteSheet(imageId, List.of(new Rect(0f, 0f, 1f, 1f)), sampling);
        }

        /// Creates a row-major uniform grid atlas with linear filtering.
        public static SpriteSheet grid(ImageResourceId imageId, int cols, int rows) {
            return grid(imageId, cols, rows, ImageSampling.LINEAR);
        }

        /// Creates a row-major uniform grid atlas with explicit filtering.
        public static SpriteSheet grid(ImageResourceId imageId, int cols, int rows, ImageSampling sampling) {
            if (cols <= 0 || rows <= 0) {
                throw new IllegalArgumentException("Grid dimensions must be positive: " + cols + "x" + rows);
            }
            float cw = 1f / cols;
            float ch = 1f / rows;
            var uvs = new ArrayList<Rect>(cols * rows);
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    uvs.add(new Rect(c * cw, r * ch, cw, ch));
                }
            }
            return new SpriteSheet(imageId, uvs, sampling);
        }
    }

    /// Pure-Java procedural 2x2 RGBA8 sprite atlas generator requiring no image decoder modules.
    ///
    /// Returns a {@link SceneImageView} directly so {@code oruto-particles} depends solely on
    /// {@code oruto-core} without pulling in {@code oruto-image}.
    @NotNullByDefault
    final class ProceduralSprites {
        /// Width and height of the generated 2x2 atlas in pixels.
        public static final int ATLAS_SIZE = 128;
        /// Tile dimension for each quadrant in pixels.
        private static final int TILE_SIZE = ATLAS_SIZE / 2;
        /// Soft radial Gaussian glow sprite index (top-left).
        public static final int SLOT_GLOW = 0;
        /// Anti-aliased solid disc sprite index (top-right).
        public static final int SLOT_DISC = 1;
        /// Four-point sparkle star sprite index (bottom-left).
        public static final int SLOT_SPARKLE = 2;
        /// Crisp anti-aliased ring sprite index (bottom-right).
        public static final int SLOT_RING = 3;

        /// Utility holder only.
        private ProceduralSprites() {}

        /// Generates a deterministic 128x128 straight-alpha RGBA8 2x2 white sprite sheet.
        public static SceneImageView createDefaultAtlas() {
            byte[] rgba = new byte[ATLAS_SIZE * ATLAS_SIZE * 4];
            for (int tileY = 0; tileY < 2; tileY++) {
                for (int tileX = 0; tileX < 2; tileX++) {
                    int slot = tileY * 2 + tileX;
                    int originX = tileX * TILE_SIZE;
                    int originY = tileY * TILE_SIZE;
                    for (int py = 0; py < TILE_SIZE; py++) {
                        // Keep a 2px transparent gutter inside each tile to prevent linear UV bleed.
                        float ny = (py + 0.5f - TILE_SIZE * 0.5f) / (TILE_SIZE * 0.5f - 2f);
                        for (int px = 0; px < TILE_SIZE; px++) {
                            float nx = (px + 0.5f - TILE_SIZE * 0.5f) / (TILE_SIZE * 0.5f - 2f);
                            float alpha = sampleSlot(slot, nx, ny);
                            int off = ((originY + py) * ATLAS_SIZE + (originX + px)) * 4;
                            rgba[off] = (byte) 255;
                            rgba[off + 1] = (byte) 255;
                            rgba[off + 2] = (byte) 255;
                            rgba[off + 3] = (byte) Math.round(Math.clamp(alpha, 0f, 1f) * 255f);
                        }
                    }
                }
            }
            return new SceneImageView(
                    MemorySegment.ofArray(rgba),
                    ATLAS_SIZE, ATLAS_SIZE, ATLAS_SIZE * 4,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        }

        /// Returns a {@link SpriteSheet} matching {@link #createDefaultAtlas()} for {@code registeredId}.
        public static SpriteSheet defaultAtlasSpec(ImageResourceId registeredId) {
            return SpriteSheet.grid(registeredId, 2, 2, ImageSampling.LINEAR);
        }

        /// Evaluates straight alpha in {@code [0, 1]} for one quadrant of the 2x2 atlas.
        private static float sampleSlot(int slot, float nx, float ny) {
            float d = (float) Math.hypot(nx, ny);
            if (d >= 1f) {
                return 0f;
            }
            return switch (slot) {
                case SLOT_GLOW -> {
                    float falloff = (float) Math.exp(-4.5f * d * d);
                    float edge = smoothstep(1f, 0.85f, d);
                    yield falloff * edge;
                }
                case SLOT_DISC -> smoothstep(0.86f, 0.78f, d);
                case SLOT_SPARKLE -> {
                    float ax = Math.abs(nx);
                    float ay = Math.abs(ny);
                    float core = (float) Math.exp(-16f * d * d);
                    float hRay = Math.max(0f, 1f - ax) * (float) Math.exp(-26f * ay * ay * 3.5f);
                    float vRay = Math.max(0f, 1f - ay) * (float) Math.exp(-26f * ax * ax * 3.5f);
                    float edge = smoothstep(1f, 0.9f, d);
                    yield Math.clamp((core + 0.9f * Math.max(hRay, vRay)) * edge, 0f, 1f);
                }
                case SLOT_RING -> {
                    float outer = smoothstep(0.88f, 0.80f, d);
                    float inner = smoothstep(0.56f, 0.64f, d);
                    yield outer * inner;
                }
                default -> 0f;
            };
        }

        /// Hermite smoothstep interpolation mapping {@code edge0 -> 0} and {@code edge1 -> 1}.
        private static float smoothstep(float edge0, float edge1, float value) {
            float t = Math.clamp((value - edge0) / (edge1 - edge0), 0f, 1f);
            return t * t * (3f - 2f * t);
        }
    }
}
