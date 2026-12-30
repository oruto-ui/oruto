package org.glavo.oruto.image.system.internal;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.image.ImageFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java header signature matching for OS-decoded image formats (zero native allocations during probe).
@NotNullByDefault
public final class SystemImageSignatures {
    /// Static helpers only.
    private SystemImageSignatures() {}

    /// Maximum prefix bytes needed to distinguish every supported format signature.
    public static int maxSignatureBytes(ImageFormat format) {
        if (format.equals(ImageFormat.BMP)) return 2;
        if (format.equals(ImageFormat.ICO)) return 4;
        if (format.equals(ImageFormat.GIF)) return 6;
        if (format.equals(ImageFormat.WEBP)) return 12;
        if (format.equals(ImageFormat.AVIF)) return 12;
        if (format.equals(ImageFormat.HEIF)) return 12;
        if (format.equals(ImageFormat.JXL)) return 12;
        if (format.equals(ImageFormat.JPEG)) return 3;
        if (format.equals(ImageFormat.PNG)) return 8;
        return 12;
    }

    /// Returns whether {@code prefix} matches the exact magic signature of {@code format}.
    public static boolean matches(ImageFormat format, MemorySegment prefix) {
        if (format.equals(ImageFormat.BMP)) return isBMP(prefix);
        if (format.equals(ImageFormat.ICO)) return isICO(prefix);
        if (format.equals(ImageFormat.GIF)) return isGIF(prefix);
        if (format.equals(ImageFormat.WEBP)) return isWEBP(prefix);
        if (format.equals(ImageFormat.AVIF)) return isAVIF(prefix);
        if (format.equals(ImageFormat.HEIF)) return isHEIF(prefix);
        if (format.equals(ImageFormat.JXL)) return isJXL(prefix);
        if (format.equals(ImageFormat.JPEG)) return isJPEG(prefix);
        if (format.equals(ImageFormat.PNG)) return isPNG(prefix);
        return false;
    }

    /// Identifies the first matching format for {@code prefix}, or null if unrecognized.
    public static @Nullable ImageFormat detect(MemorySegment prefix) {
        if (isPNG(prefix)) return ImageFormat.PNG;
        if (isJPEG(prefix)) return ImageFormat.JPEG;
        if (isWEBP(prefix)) return ImageFormat.WEBP;
        if (isGIF(prefix)) return ImageFormat.GIF;
        if (isAVIF(prefix)) return ImageFormat.AVIF;
        if (isHEIF(prefix)) return ImageFormat.HEIF;
        if (isJXL(prefix)) return ImageFormat.JXL;
        if (isBMP(prefix)) return ImageFormat.BMP;
        if (isICO(prefix)) return ImageFormat.ICO;
        return null;
    }

    private static int u8(MemorySegment s, long i) {
        return s.get(ValueLayout.JAVA_BYTE, i) & 0xFF;
    }

    private static boolean asciiAt(MemorySegment s, long off, String text) {
        if (s.byteSize() < off + text.length()) return false;
        for (int i = 0; i < text.length(); i++) {
            if (u8(s, off + i) != (text.charAt(i) & 0xFF)) return false;
        }
        return true;
    }

    public static boolean isBMP(MemorySegment s) {
        return s.byteSize() >= 2 && u8(s, 0) == 'B' && u8(s, 1) == 'M';
    }

    public static boolean isICO(MemorySegment s) {
        return s.byteSize() >= 4 && u8(s, 0) == 0 && u8(s, 1) == 0 && u8(s, 2) == 1 && u8(s, 3) == 0;
    }

    public static boolean isGIF(MemorySegment s) {
        return asciiAt(s, 0, "GIF87a") || asciiAt(s, 0, "GIF89a");
    }

    public static boolean isWEBP(MemorySegment s) {
        return asciiAt(s, 0, "RIFF") && asciiAt(s, 8, "WEBP");
    }

    public static boolean isAVIF(MemorySegment s) {
        return asciiAt(s, 4, "ftyp") && (asciiAt(s, 8, "avif") || asciiAt(s, 8, "avis"));
    }

    public static boolean isHEIF(MemorySegment s) {
        return asciiAt(s, 4, "ftyp") && (asciiAt(s, 8, "heic") || asciiAt(s, 8, "heix")
                || asciiAt(s, 8, "hevc") || asciiAt(s, 8, "mif1") || asciiAt(s, 8, "msf1"));
    }

    public static boolean isJXL(MemorySegment s) {
        if (s.byteSize() >= 2 && u8(s, 0) == 0xFF && u8(s, 1) == 0x0A) return true;
        return s.byteSize() >= 12
                && u8(s, 0) == 0x00 && u8(s, 1) == 0x00 && u8(s, 2) == 0x00 && u8(s, 3) == 0x0C
                && u8(s, 4) == 'J' && u8(s, 5) == 'X' && u8(s, 6) == 'L' && u8(s, 7) == ' '
                && u8(s, 8) == 0x0D && u8(s, 9) == 0x0A && u8(s, 10) == 0x87 && u8(s, 11) == 0x0A;
    }

    public static boolean isJPEG(MemorySegment s) {
        return s.byteSize() >= 3 && u8(s, 0) == 0xFF && u8(s, 1) == 0xD8 && u8(s, 2) == 0xFF;
    }

    public static boolean isPNG(MemorySegment s) {
        return s.byteSize() >= 8
                && u8(s, 0) == 0x89 && u8(s, 1) == 0x50 && u8(s, 2) == 0x4E && u8(s, 3) == 0x47
                && u8(s, 4) == 0x0D && u8(s, 5) == 0x0A && u8(s, 6) == 0x1A && u8(s, 7) == 0x0A;
    }
}
