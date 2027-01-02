package org.glavo.oruto.image;

import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Image format identified solely by its normalized ID.
@NotNullByDefault
public record ImageFormat(String id, String mimeType, @Unmodifiable List<String> extensions) {
    /// QOI format.
    public static final ImageFormat QOI = new ImageFormat("qoi", "image/qoi", List.of("qoi"));
    /// PNG format.
    public static final ImageFormat PNG = new ImageFormat("png", "image/png", List.of("png"));
    /// JPEG format.
    public static final ImageFormat JPEG = new ImageFormat("jpeg", "image/jpeg", List.of("jpeg", "jpg"));
    /// WEBP format.
    public static final ImageFormat WEBP = new ImageFormat("webp", "image/webp", List.of("webp"));
    /// GIF format.
    public static final ImageFormat GIF = new ImageFormat("gif", "image/gif", List.of("gif"));
    /// ICO format.
    public static final ImageFormat ICO = new ImageFormat("ico", "image/vnd.microsoft.icon", List.of("ico"));
    /// CUR cursor format.
    public static final ImageFormat CUR = new ImageFormat("cur", "image/x-win-cursor", List.of("cur"));
    /// BMP format.
    public static final ImageFormat BMP = new ImageFormat("bmp", "image/bmp", List.of("bmp"));
    /// Radiance HDR format.
    public static final ImageFormat HDR = new ImageFormat("hdr", "image/vnd.radiance", List.of("hdr", "pic"));
    /// AVIF format.
    public static final ImageFormat AVIF = new ImageFormat("avif", "image/avif", List.of("avif"));
    /// HEIF / HEIC format.
    public static final ImageFormat HEIF = new ImageFormat("heif", "image/heif", List.of("heif", "heic"));
    /// JPEG XL format.
    public static final ImageFormat JXL = new ImageFormat("jxl", "image/jxl", List.of("jxl"));

    /// Normalizes the ID and snapshots extensions.
    public ImageFormat {
        id = id.strip().toLowerCase(Locale.ROOT);
        if (id.isEmpty() || mimeType.isBlank()) {
            throw new IllegalArgumentException("Missing format ID or MIME type");
        }
        extensions = List.copyOf(extensions);
    }

    /// Compares normalized IDs.
    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof ImageFormat format && id.equals(format.id);
    }

    /// Hashes the normalized ID.
    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
