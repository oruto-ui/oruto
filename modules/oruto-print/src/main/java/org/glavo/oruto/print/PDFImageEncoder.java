package org.glavo.oruto.print;

import org.glavo.oruto.base.color.ColorSpace;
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
final class PDFImageEncoder {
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
    private final PDFResources resources;
    /// PDF color space name for Display P3 `/CalRGB` arrays.
    static final String DISPLAY_P3_RESOURCE_NAME = "CSP3";
    /// Shared Display P3 `/CalRGB` PDF array definition (D65 white point, approximate sRGB gamma, P3->XYZ matrix).
    static final String DISPLAY_P3_CAL_RGB = "[/CalRGB << /WhitePoint [0.9505 1 1.089]"
            + " /Gamma [2.2 2.2 2.2]"
            + " /Matrix [0.4866 0.229 0 0.2657 0.6917 0.0451 0.1982 0.0793 1.0439] >>]";

    /// Deduplicated XObjects already emitted to the writer.
    private final Map<ImageKey, EmbeddedImage> cache = new LinkedHashMap<>();
    /// Indirect object ID of the shared Display P3 `/CalRGB` color space, allocated lazily on first use.
    private int displayP3ColorSpaceId;
    /// Sequential resource name counter.
    private int nextIndex;

    /// Returns the indirect object ID for the shared Display P3 `/CalRGB` color space array.
    int displayP3ColorSpace(PDFObjectWriter writer) throws IOException {
        if (displayP3ColorSpaceId == 0) {
            displayP3ColorSpaceId = writer.addObject(DISPLAY_P3_CAL_RGB);
        }
        return displayP3ColorSpaceId;
    }

    /// Creates an encoder backed by caller-supplied resolvers.
    PDFImageEncoder(PDFResources resources) {
        this.resources = resources;
    }

    /// Resolves and embeds an image resource (or sub-rectangle) once, returning null if unavailable.
    @Nullable EmbeddedImage embedImage(PDFObjectWriter writer, ImageResourceId id,
                                       boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH)
            throws IOException {
        @Nullable PDFImageData data = resources.images().resolve(id);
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
    @Nullable EmbeddedImage embedExternal(PDFObjectWriter writer, ExternalSurfaceId id, long revision)
            throws IOException {
        @Nullable PDFImageData data = resources.externals().resolve(id);
        if (data == null) return null;
        return embedRegion(writer, new ImageKey(id.value() + ":" + revision, 0, 0, data.width(), data.height()),
                data, 0, 0, data.width(), data.height());
    }

    /// Embeds raw pixel data directly without caching (used for bitmap color glyphs).
    EmbeddedImage embedAnonymous(PDFObjectWriter writer, PDFImageData data) throws IOException {
        return writeXObject(writer, data, 0, 0, data.width(), data.height());
    }

    /// Returns a cached XObject or emits a new RGB + optional SMask pair.
    private EmbeddedImage embedRegion(PDFObjectWriter writer, ImageKey key, PDFImageData data,
                                      int sx, int sy, int sw, int sh) throws IOException {
        @Nullable EmbeddedImage cached = cache.get(key);
        if (cached != null) return cached;
        EmbeddedImage created = writeXObject(writer, data, sx, sy, sw, sh);
        cache.put(key, created);
        return created;
    }

    /// Converts RGBA8/BGRA8 rows into straight 24-bit RGB and optional 8-bit grayscale alpha soft mask.
    private EmbeddedImage writeXObject(PDFObjectWriter writer, PDFImageData data,
                                       int sx, int sy, int sw, int sh) throws IOException {
        int pixelsCount = Math.multiplyExact(sw, sh);
        byte[] rgb = new byte[Math.multiplyExact(pixelsCount, 3)];
        byte[] alpha = new byte[pixelsCount];
        boolean hasAlpha = false;
        boolean bgra = data.format() == PDFPixelFormat.BGRA8_UNORM;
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
            smaskEntry = " /SMask " + PDFObjectWriter.ref(smaskId);
        }
        String colorSpaceEntry = data.colorSpace() == ColorSpace.DISPLAY_P3
                ? PDFObjectWriter.ref(displayP3ColorSpace(writer))
                : "/DeviceRGB";
        int imageId = writer.addStream(
                "/Type /XObject /Subtype /Image /Width " + sw + " /Height " + sh
                        + " /ColorSpace " + colorSpaceEntry + " /BitsPerComponent 8" + smaskEntry,
                rgb);
        String name = "Im" + (++nextIndex);
        return new EmbeddedImage(name, imageId, sw, sh);
    }
}
