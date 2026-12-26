package org.glavo.oruto.print;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.io.IOException;
import java.lang.foreign.ValueLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Encodes and deduplicates raster images and external surface snapshots as PDF Image XObjects with optional soft masks.
@NotNullByDefault
final class PdfImageEncoder {
    /// Embedded PDF Image XObject entry.
    @NotNullByDefault
    static final class EmbeddedImage {
        final String resourceName;
        final int objectId;
        final int width;
        final int height;

        EmbeddedImage(String resourceName, int objectId, int width, int height) {
            this.resourceName = resourceName;
            this.objectId = objectId;
            this.width = width;
            this.height = height;
        }
    }

    /// Cache key distinguishing full images and cropped sub-rectangles cleanly.
    @NotNullByDefault
    private record ImageKey(Object sourceId, int sx, int sy, int sw, int sh) {}

    /// Image and external surface resolvers.
    private final PdfResources resources;
    /// Deduplicated XObjects already emitted to the writer.
    private final Map<ImageKey, EmbeddedImage> cache = new LinkedHashMap<>();
    /// Sequential resource name counter.
    private int nextIndex;

    /// Creates an encoder backed by caller-supplied resolvers.
    PdfImageEncoder(PdfResources resources) {
        this.resources = resources;
    }

    /// Resolves and embeds an image resource (or sub-rectangle) once, returning null if unavailable.
    @Nullable EmbeddedImage embedImage(PdfObjectWriter writer, ImageResourceId id,
                                       boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH)
            throws IOException {
        @Nullable PdfImageData data = resources.images().resolve(id);
        if (data == null) return null;
        int sx = 0, sy = 0, sw = data.width(), sh = data.height();
        if (hasSourceRect) {
            sx = Math.clamp(Math.round(srcX), 0, data.width());
            sy = Math.clamp(Math.round(srcY), 0, data.height());
            sw = Math.clamp(Math.round(srcW), 0, data.width() - sx);
            sh = Math.clamp(Math.round(srcH), 0, data.height() - sy);
            if (sw <= 0 || sh <= 0) return null;
        }
        return embedRegion(writer, new ImageKey(id, sx, sy, sw, sh), data, sx, sy, sw, sh);
    }

    /// Resolves and embeds an external surface snapshot as a one-shot XObject.
    @Nullable EmbeddedImage embedExternal(PdfObjectWriter writer, ExternalSurfaceId id, long revision)
            throws IOException {
        @Nullable PdfImageData data = resources.externals().resolve(id);
        if (data == null) return null;
        return embedRegion(writer, new ImageKey(id.value() + ":" + revision, 0, 0, data.width(), data.height()),
                data, 0, 0, data.width(), data.height());
    }

    /// Embeds raw pixel data directly without caching (used for bitmap color glyphs).
    EmbeddedImage embedAnonymous(PdfObjectWriter writer, PdfImageData data) throws IOException {
        return writeXObject(writer, data, 0, 0, data.width(), data.height());
    }

    /// Returns a cached XObject or emits a new RGB + optional SMask pair.
    private EmbeddedImage embedRegion(PdfObjectWriter writer, ImageKey key, PdfImageData data,
                                      int sx, int sy, int sw, int sh) throws IOException {
        @Nullable EmbeddedImage cached = cache.get(key);
        if (cached != null) return cached;
        EmbeddedImage created = writeXObject(writer, data, sx, sy, sw, sh);
        cache.put(key, created);
        return created;
    }

    /// Converts RGBA8/BGRA8 rows into straight 24-bit RGB and optional 8-bit grayscale alpha soft mask.
    private EmbeddedImage writeXObject(PdfObjectWriter writer, PdfImageData data,
                                       int sx, int sy, int sw, int sh) throws IOException {
        int pixelsCount = Math.multiplyExact(sw, sh);
        byte[] rgb = new byte[Math.multiplyExact(pixelsCount, 3)];
        byte[] alpha = new byte[pixelsCount];
        boolean hasAlpha = false;
        boolean bgra = data.format() == PdfPixelFormat.BGRA8_UNORM;
        boolean premul = data.premultipliedAlpha();
        var seg = data.pixels();
        int stride = data.strideBytes();
        int rgbPos = 0;
        int alphaPos = 0;
        for (int y = 0; y < sh; y++) {
            long rowOff = (long) (sy + y) * stride + sx * 4L;
            for (int x = 0; x < sw; x++) {
                long off = rowOff + x * 4L;
                int c0 = seg.get(ValueLayout.JAVA_BYTE, off) & 0xff;
                int c1 = seg.get(ValueLayout.JAVA_BYTE, off + 1) & 0xff;
                int c2 = seg.get(ValueLayout.JAVA_BYTE, off + 2) & 0xff;
                int a = seg.get(ValueLayout.JAVA_BYTE, off + 3) & 0xff;
                int r = bgra ? c2 : c0;
                int g = c1;
                int b = bgra ? c0 : c2;
                if (a < 255) hasAlpha = true;
                if (premul && a > 0 && a < 255) {
                    r = Math.min(255, (r * 255 + a / 2) / a);
                    g = Math.min(255, (g * 255 + a / 2) / a);
                    b = Math.min(255, (b * 255 + a / 2) / a);
                } else if (premul && a == 0) {
                    r = g = b = 0;
                }
                rgb[rgbPos++] = (byte) r;
                rgb[rgbPos++] = (byte) g;
                rgb[rgbPos++] = (byte) b;
                alpha[alphaPos++] = (byte) a;
            }
        }
        String smaskEntry = "";
        if (hasAlpha) {
            int smaskId = writer.addStream(
                    "/Type /XObject /Subtype /Image /Width " + sw + " /Height " + sh
                            + " /ColorSpace /DeviceGray /BitsPerComponent 8",
                    alpha);
            smaskEntry = " /SMask " + PdfObjectWriter.ref(smaskId);
        }
        int imageId = writer.addStream(
                "/Type /XObject /Subtype /Image /Width " + sw + " /Height " + sh
                        + " /ColorSpace /DeviceRGB /BitsPerComponent 8" + smaskEntry,
                rgb);
        String name = "Im" + (++nextIndex);
        return new EmbeddedImage(name, imageId, sw, sh);
    }
}
