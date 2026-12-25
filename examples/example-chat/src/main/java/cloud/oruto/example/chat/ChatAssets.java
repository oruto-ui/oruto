package cloud.oruto.example.chat;

import cloud.oruto.example.common.ExampleImageRegistry;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Procedural pure-Java RGBA8 generators for chat stickers, sample media cards, and fallback capture frames.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ChatAssets {
    /// Sticker bitmap edge length in pixels.
    public static final int STICKER_SIZE = 128;
    /// Sample attachment bitmap width in pixels.
    static final int SAMPLE_WIDTH = 480;
    /// Sample attachment bitmap height in pixels.
    static final int SAMPLE_HEIGHT = 300;

    /// Immutable bundle of pre-registered chat assets.
    @NotNullByDefault
    public record Bundle(
            @Unmodifiable List<ChatModels.StickerDef> stickers,
            ExampleImageRegistry.RegisteredImage frameGraph,
            ExampleImageRegistry.RegisteredImage glassStudy) {
        /// Returns stickers with labels translated for `messages` without regenerating bitmaps.
        public @Unmodifiable List<ChatModels.StickerDef> localizedStickers(ChatMessages messages) {
            return stickers.stream()
                    .map(s -> new ChatModels.StickerDef(s.key(), stickerLabel(s.key(), messages), s.imageId()))
                    .toList();
        }
    }

    /// Maps a stable sticker key to its localized label.
    static String stickerLabel(String key, ChatMessages messages) {
        return switch (key) {
            case "smile" -> messages.stickerSmile();
            case "thumbs" -> messages.stickerThumbs();
            case "rocket" -> messages.stickerRocket();
            case "party" -> messages.stickerParty();
            case "coffee" -> messages.stickerCoffee();
            case "fire" -> messages.stickerFire();
            case "ship" -> messages.stickerShip();
            case "wow" -> messages.stickerWow();
            default -> key;
        };
    }

    /// Utility container only.
    private ChatAssets() {}

    /// Generates and pins all stickers and sample media previews in the shared image registry.
    public static Bundle create(ExampleImageRegistry registry) {
        var stickers = List.of(
                sticker(registry, "smile", "Happy", 0),
                sticker(registry, "thumbs", "Nice!", 1),
                sticker(registry, "rocket", "Launch", 2),
                sticker(registry, "party", "Celebrate", 3),
                sticker(registry, "coffee", "Coffee", 4),
                sticker(registry, "fire", "Hot Fix", 5),
                sticker(registry, "ship", "Ship It", 6),
                sticker(registry, "wow", "Awesome", 7));
        var frameGraph = registry.registerPixels(SAMPLE_WIDTH, SAMPLE_HEIGHT, SAMPLE_WIDTH * 4,
                CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.STRAIGHT, renderFrameGraphCard());
        var glassStudy = registry.registerPixels(SAMPLE_WIDTH, SAMPLE_HEIGHT, SAMPLE_WIDTH * 4,
                CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.STRAIGHT, renderGlassStudyCard());
        return new Bundle(stickers, frameGraph, glassStudy);
    }

    /// Creates one anti-aliased 128x128 sticker badge.
    private static ChatModels.StickerDef sticker(ExampleImageRegistry registry, String key, String label, int style) {
        int s = STICKER_SIZE;
        byte[] buf = new byte[s * s * 4];
        float cx = (s - 1) * 0.5f;
        float cy = (s - 1) * 0.5f;
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                float dx = x - cx;
                float dy = y - cy;
                float dist = (float) Math.hypot(dx, dy);
                // Rounded squircle-ish sticker die-cut border.
                float rx = Math.abs(dx) / 56f;
                float ry = Math.abs(dy) / 56f;
                float edge = (float) Math.pow(rx * rx * rx * rx + ry * ry * ry * ry, 0.25);
                if (edge > 1.02f) continue;
                float alpha = clamp((1.02f - edge) * 32f, 0f, 1f);

                float[] rgb = switch (style) {
                    case 0 -> grad(x, y, s, 255, 224, 92, 255, 166, 38);
                    case 1 -> grad(x, y, s, 64, 198, 255, 36, 108, 240);
                    case 2 -> grad(x, y, s, 148, 114, 255, 76, 62, 220);
                    case 3 -> grad(x, y, s, 255, 126, 179, 255, 92, 92);
                    case 4 -> grad(x, y, s, 186, 134, 94, 112, 72, 48);
                    case 5 -> grad(x, y, s, 255, 168, 52, 232, 62, 44);
                    case 6 -> grad(x, y, s, 58, 214, 172, 22, 138, 142);
                    default -> grad(x, y, s, 255, 196, 86, 182, 92, 248);
                };
                float r = rgb[0];
                float g = rgb[1];
                float b = rgb[2];

                // Soft glossy upper highlight.
                float sheen = clamp((1f - (float) Math.hypot(dx, dy + 32f) / 48f), 0f, 1f) * 0.30f;
                r = lerp(r, 255f, sheen);
                g = lerp(g, 255f, sheen);
                b = lerp(b, 255f, sheen);

                // Crisp white outer sticker rim.
                if (edge > 0.87f) {
                    float rim = clamp((edge - 0.87f) * 18f, 0f, 1f);
                    r = lerp(r, 255f, rim);
                    g = lerp(g, 255f, rim);
                    b = lerp(b, 255f, rim);
                }

                // Draw distinct stylized motif per sticker index.
                switch (style) {
                    case 0 -> { // Smile face
                        float e1 = (float) Math.hypot(x - 45f, y - 50f);
                        float e2 = (float) Math.hypot(x - 83f, y - 50f);
                        float cheek1 = (float) Math.hypot(x - 36f, y - 68f);
                        float cheek2 = (float) Math.hypot(x - 92f, y - 68f);
                        float smileR = (float) Math.hypot(x - cx, y - 64f);
                        if (cheek1 < 10f || cheek2 < 10f) {
                            float ct = cheek1 < 10f ? 1f - cheek1 / 10f : 1f - cheek2 / 10f;
                            r = lerp(r, 255f, ct * 0.35f);
                            g = lerp(g, 96f, ct * 0.45f);
                            b = lerp(b, 108f, ct * 0.45f);
                        }
                        if (e1 < 8f || e2 < 8f) {
                            r = 56f;
                            g = 40f;
                            b = 24f;
                        } else if (y > 68f && smileR > 21f && smileR < 30f && Math.abs(x - cx) < 28f) {
                            r = 56f;
                            g = 40f;
                            b = 24f;
                        }
                    }
                    case 1 -> { // Bold checkmark / thumbs badge
                        float d1 = distSegment(x, y, 36f, 68f, 56f, 88f);
                        float d2 = distSegment(x, y, 56f, 88f, 94f, 44f);
                        float dm = Math.min(d1, d2);
                        if (dm < 9.5f) {
                            float t = clamp((9.5f - dm) * 1.4f, 0f, 1f);
                            r = lerp(r, 255f, t);
                            g = lerp(g, 255f, t);
                            b = lerp(b, 255f, t);
                        }
                    }
                    case 2 -> { // Rocket silhouette
                        float body = Math.abs(x - cx) / (18f * (1f - clamp((42f - y) / 28f, 0f, 0.9f)));
                        boolean nose = y >= 24f && y <= 82f && body <= 1f;
                        float finL = distSegment(x, y, 48f, 70f, 34f, 90f);
                        float finR = distSegment(x, y, 80f, 70f, 94f, 90f);
                        float flame = (float) Math.hypot(x - cx, (y - 96f) * 0.8f);
                        if (flame < 13f) {
                            r = 255f;
                            g = lerp(110f, 232f, 1f - flame / 13f);
                            b = 48f;
                        } else if (nose || finL < 6.5f || finR < 6.5f) {
                            r = 250f;
                            g = 252f;
                            b = 255f;
                        }
                        float win = (float) Math.hypot(x - cx, y - 54f);
                        if (win < 8f) {
                            r = 72f;
                            g = 178f;
                            b = 255f;
                        }
                    }
                    case 3 -> { // Confetti star
                        float a = (float) Math.atan2(dy, dx) + 0.3f;
                        float starR = 26f + 16f * (float) Math.cos(5f * a);
                        if (dist < starR) {
                            float t = clamp((starR - dist) * 1.2f, 0f, 1f);
                            r = lerp(r, 255f, t);
                            g = lerp(g, 244f, t);
                            b = lerp(b, 140f, t);
                        }
                        if ((float) Math.hypot(x - 36f, y - 34f) < 5f || (float) Math.hypot(x - 94f, y - 36f) < 5f
                                || (float) Math.hypot(x - 92f, y - 92f) < 4.5f) {
                            r = 255f;
                            g = 255f;
                            b = 255f;
                        }
                    }
                    case 4 -> { // Coffee cup
                        boolean cup = x >= 36 && x <= 84 && y >= 50 && y <= 92 && (y < 84 || Math.abs(x - 60) < 20);
                        float handle = Math.abs((float) Math.hypot(x - 84f, y - 70f) - 12f);
                        float steam1 = distSegment(x, y, 50f, 42f, 52f, 26f);
                        float steam2 = distSegment(x, y, 68f, 40f, 66f, 24f);
                        if (cup || (x >= 82 && handle < 4.5f)) {
                            r = 252f;
                            g = 248f;
                            b = 242f;
                        } else if (steam1 < 3f || steam2 < 3f) {
                            r = lerp(r, 255f, 0.85f);
                            g = lerp(g, 246f, 0.85f);
                            b = lerp(b, 232f, 0.85f);
                        }
                    }
                    case 5 -> { // Flame drop
                        float fy = (y - 68f) / 34f;
                        float fx = (x - cx) / (26f * clamp(1f - (68f - y) / 48f, 0.15f, 1.15f));
                        if (fx * fx + fy * fy < 1f && y > 22f) {
                            r = 255f;
                            g = lerp(236f, 148f, clamp((y - 36f) / 60f, 0f, 1f));
                            b = 88f;
                        }
                        if ((float) Math.hypot(x - cx, (y - 78f) * 0.9f) < 12f) {
                            r = 255f;
                            g = 250f;
                            b = 190f;
                        }
                    }
                    case 6 -> { // Paper plane / Ship it
                        float p1 = distSegment(x, y, 30f, 68f, 96f, 36f);
                        float p2 = distSegment(x, y, 96f, 36f, 70f, 96f);
                        float p3 = distSegment(x, y, 70f, 96f, 54f, 68f);
                        float p4 = distSegment(x, y, 54f, 68f, 30f, 68f);
                        float p5 = distSegment(x, y, 54f, 68f, 96f, 36f);
                        float d = Math.min(Math.min(Math.min(p1, p2), Math.min(p3, p4)), p5);
                        if (d < 5.5f) {
                            r = 255f;
                            g = 255f;
                            b = 255f;
                        }
                    }
                    default -> { // Sparkling burst
                        float dH = distSegment(x, y, 32f, cy, 96f, cy);
                        float dV = distSegment(x, y, cx, 32f, cx, 96f);
                        float core = (float) Math.hypot(x - cx, y - cy);
                        if (dH < 7f || dV < 7f || core < 19f) {
                            r = 255f;
                            g = 252f;
                            b = 240f;
                        }
                    }
                }
                putRgba(buf, (y * s + x) * 4, r, g, b, alpha * 255f);
            }
        }
        var registered = registry.registerPixels(s, s, s * 4,
                CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.STRAIGHT, buf);
        return new ChatModels.StickerDef(key, label, registered.id());
    }

    /// Renders a clean 480x300 architecture timing chart card for the engineering group chat.
    private static byte[] renderFrameGraphCard() {
        int w = SAMPLE_WIDTH;
        int h = SAMPLE_HEIGHT;
        byte[] buf = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            float ny = y / (float) (h - 1);
            for (int x = 0; x < w; x++) {
                float nx = x / (float) (w - 1);
                float r = lerp(14f, 22f, ny);
                float g = lerp(18f, 28f, ny);
                float b = lerp(34f, 52f, ny);
                if (x >= 32 && x <= w - 32 && y >= 54 && y <= h - 38) {
                    if ((y - 54) % 42 == 0 || (x - 32) % 52 == 0) {
                        r += 10f;
                        g += 14f;
                        b += 24f;
                    }
                    // Smooth glowing GPU frame-time wave.
                    float wave = h - 78f - (float) (Math.sin(nx * 10.2) * 24 + Math.cos(nx * 4.5) * 18 + nx * 42);
                    float dist = Math.abs(y - wave);
                    if (y > wave) {
                        float fill = clamp(1f - (y - wave) / 110f, 0f, 1f) * 0.32f;
                        r = lerp(r, 46f, fill);
                        g = lerp(g, 168f, fill);
                        b = lerp(b, 255f, fill);
                    }
                    if (dist < 2.6f) {
                        float t = clamp((2.6f - dist) / 1.5f, 0f, 1f);
                        r = lerp(r, 98f, t);
                        g = lerp(g, 224f, t);
                        b = lerp(b, 255f, t);
                    }
                    // Secondary baseline bar chart along bottom edge.
                    int bar = (x - 42) / 16;
                    if (x >= 42 && x <= w - 42 && (x - 42) % 16 < 10) {
                        float bh = 18f + (float) Math.abs(Math.sin(bar * 1.17)) * 48f;
                        if (y >= h - 42 - bh && y <= h - 42) {
                            r = lerp(r, 92f, 0.55f);
                            g = lerp(g, 128f, 0.55f);
                            b = lerp(b, 248f, 0.55f);
                        }
                    }
                }
                // Minimal header pills.
                if (y >= 18 && y <= 34) {
                    if (x >= 32 && x <= 148) {
                        r = 44f;
                        g = 118f;
                        b = 246f;
                    } else if (x >= 162 && x <= 236) {
                        r = 42f;
                        g = 196f;
                        b = 148f;
                    }
                }
                putRgba(buf, (y * w + x) * 4, r, g, b, 255f);
            }
        }
        return buf;
    }

    /// Renders a sleek 480x300 optical glass refraction preview card for the design group chat.
    private static byte[] renderGlassStudyCard() {
        int w = SAMPLE_WIDTH;
        int h = SAMPLE_HEIGHT;
        byte[] buf = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            float ny = y / (float) (h - 1);
            for (int x = 0; x < w; x++) {
                float nx = x / (float) (w - 1);
                float r = lerp(24f, 68f, nx) + 18f * (1f - ny);
                float g = lerp(20f, 38f, ny);
                float b = lerp(62f, 152f, nx * 0.7f + (1f - ny) * 0.3f);

                // Vibrant backdrop orbs refracted behind the simulated lens.
                float dOrb1 = (float) Math.hypot(x - 165f, y - 125f);
                if (dOrb1 < 98f) {
                    float t = clamp(1f - dOrb1 / 98f, 0f, 1f);
                    r = lerp(r, 255f, t * 0.65f);
                    g = lerp(g, 118f, t * 0.65f);
                    b = lerp(b, 192f, t * 0.55f);
                }
                float dOrb2 = (float) Math.hypot(x - 320f, y - 175f);
                if (dOrb2 < 108f) {
                    float t = clamp(1f - dOrb2 / 108f, 0f, 1f);
                    r = lerp(r, 64f, t * 0.65f);
                    g = lerp(g, 224f, t * 0.70f);
                    b = lerp(b, 255f, t * 0.75f);
                }
                // Central rounded glass card highlight.
                float dx = Math.abs(x - w * 0.5f) - 108f;
                float dy = Math.abs(y - h * 0.5f) - 48f;
                float round = (float) Math.hypot(Math.max(dx, 0f), Math.max(dy, 0f))
                        + Math.min(Math.max(dx, dy), 0f) - 24f;
                if (round < 0f) {
                    float sheen = clamp(1f - Math.abs(round) / 14f, 0f, 1f);
                    float glassFill = 0.24f + 0.14f * (1f - ny);
                    r = lerp(r, 238f, glassFill + sheen * 0.26f);
                    g = lerp(g, 244f, glassFill + sheen * 0.28f);
                    b = lerp(b, 255f, glassFill + sheen * 0.34f);
                    if (round > -2.2f) {
                        r = lerp(r, 255f, 0.80f);
                        g = lerp(g, 255f, 0.85f);
                        b = lerp(b, 255f, 0.94f);
                    }
                }
                putRgba(buf, (y * w + x) * 4, r, g, b, 255f);
            }
        }
        return buf;
    }

    /// Generates a crisp synthetic desktop screenshot for Web/headless environments lacking OS screen capture.
    static byte[] createSyntheticDesktop(int width, int height) {
        byte[] buf = new byte[width * height * 4];
        for (int y = 0; y < height; y++) {
            float ny = y / (float) Math.max(1, height - 1);
            for (int x = 0; x < width; x++) {
                float nx = x / (float) Math.max(1, width - 1);
                // Cool slate-blue wallpaper gradient.
                float r = lerp(22f, 54f, nx) + 28f * (1f - ny);
                float g = lerp(34f, 76f, ny);
                float b = lerp(64f, 138f, nx * 0.5f + ny * 0.5f);

                // Mock browser window on the left.
                if (x >= 96 && x <= 740 && y >= 88 && y <= 560) {
                    r = 248f;
                    g = 250f;
                    b = 253f;
                    if (y < 126) {
                        r = 232f;
                        g = 238f;
                        b = 246f;
                    } else if (x >= 136 && x <= 700 && y >= 166 && y <= 290) {
                        r = lerp(42f, 96f, (x - 136) / 564f);
                        g = lerp(116f, 198f, (y - 166) / 124f);
                        b = 244f;
                    } else if (x >= 136 && x <= 404 && y >= 324 && y <= 520) {
                        r = 228f;
                        g = 236f;
                        b = 248f;
                    } else if (x >= 428 && x <= 700 && y >= 324 && y <= 520) {
                        r = 238f;
                        g = 242f;
                        b = 249f;
                    }
                }
                // Mock dark code editor window on the right.
                if (x >= 620 && x <= 1180 && y >= 180 && y <= 650) {
                    r = 24f;
                    g = 28f;
                    b = 38f;
                    if (y < 214) {
                        r = 34f;
                        g = 40f;
                        b = 54f;
                    } else if (x >= 656 && x <= 1120 && y >= 248 && y <= 610 && (y - 248) % 26 < 10) {
                        int line = (y - 248) / 26;
                        int barW = 120 + (line * 73) % 300;
                        if (x <= 656 + barW) {
                            r = line % 3 == 0 ? 116f : line % 3 == 1 ? 156f : 238f;
                            g = line % 3 == 0 ? 196f : line % 3 == 1 ? 222f : 168f;
                            b = line % 3 == 0 ? 255f : line % 3 == 1 ? 148f : 112f;
                        }
                    }
                }
                // Bottom taskbar strip.
                if (y >= height - 44) {
                    r = 22f;
                    g = 26f;
                    b = 36f;
                }
                putRgba(buf, (y * width + x) * 4, r, g, b, 255f);
            }
        }
        return buf;
    }

    /// Computes a diagonal two-stop RGB gradient.
    private static float[] grad(int x, int y, int size, float r0, float g0, float b0, float r1, float g1, float b1) {
        float t = clamp((x + y) / (float) (2 * size), 0f, 1f);
        return new float[]{lerp(r0, r1, t), lerp(g0, g1, t), lerp(b0, b1, t)};
    }

    /// Returns shortest Euclidean distance from point `(px, py)` to segment `(x1, y1)-(x2, y2)`.
    private static float distSegment(float px, float py, float x1, float y1, float x2, float y2) {
        float vx = x2 - x1;
        float vy = y2 - y1;
        float wx = px - x1;
        float wy = py - y1;
        float lenSq = vx * vx + vy * vy;
        float t = lenSq == 0f ? 0f : clamp((wx * vx + wy * vy) / lenSq, 0f, 1f);
        return (float) Math.hypot(px - (x1 + t * vx), py - (y1 + t * vy));
    }

    /// Linear interpolation helper.
    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /// Clamp helper keeping channels valid.
    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    /// Writes clamped straight-alpha RGBA8 bytes into a buffer.
    private static void putRgba(byte[] buf, int offset, float r, float g, float b, float a) {
        buf[offset] = (byte) Math.clamp(Math.round(r), 0, 255);
        buf[offset + 1] = (byte) Math.clamp(Math.round(g), 0, 255);
        buf[offset + 2] = (byte) Math.clamp(Math.round(b), 0, 255);
        buf[offset + 3] = (byte) Math.clamp(Math.round(a), 0, 255);
    }
}
