package org.glavo.oruto.image.jpeg.internal;

import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.glavo.oruto.image.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Hardened JPEG marker, EXIF orientation, multi-chunk ICC, MPF, and ISO 21496-1 / XMP gain-map parser.
@NotNullByDefault
public final class JPEGMetadata {
    /// Maximum reassembled ICC profile size (4 MiB).
    private static final int MAX_ICC_BYTES = 4 * 1024 * 1024;
    /// Big-endian 16-bit layout.
    private static final ValueLayout.OfShort U16_BE = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Little-endian 16-bit layout.
    private static final ValueLayout.OfShort U16_LE = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Big-endian 32-bit layout.
    private static final ValueLayout.OfInt U32_BE = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Little-endian 32-bit layout.
    private static final ValueLayout.OfInt U32_LE = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    /// Frame component metadata from {@code SOF*}.
    @NotNullByDefault
    public record Component(int id, int hFactor, int vFactor, int quantTableId) {}

    /// Image width in stored pixels.
    public int width;
    /// Image height in stored pixels.
    public int height;
    /// Whether the frame uses progressive DCT ({@code SOF2}).
    public boolean progressive;
    /// Ordered frame components.
    public final List<Component> components = new ArrayList<>();
    /// Maximum horizontal sampling factor across components.
    public int maxH = 1;
    /// Maximum vertical sampling factor across components.
    public int maxV = 1;
    /// Restart interval in MCUs ({@code 0} when disabled).
    public int restartInterval;
    /// Quantization tables in natural order indexed by table ID {@code 0..3}.
    public final int[] @Nullable [] quantTables = new int[4][];
    /// DC Huffman tables indexed by table ID {@code 0..3}.
    public final @Nullable JPEGHuffmanTable[] dcTables = new JPEGHuffmanTable[4];
    /// AC Huffman tables indexed by table ID {@code 0..3}.
    public final @Nullable JPEGHuffmanTable[] acTables = new JPEGHuffmanTable[4];
    /// Optional Adobe {@code APP14} color transform ({@code -1} if absent, {@code 0}, {@code 1}, or {@code 2}).
    public int adobeTransform = -1;
    /// Parsed EXIF orientation ({@link ImageOrientation#NORMAL} when absent).
    public ImageOrientation orientation = ImageOrientation.NORMAL;
    /// Reassembled read-only ICC profile bytes, or null if absent.
    public @Nullable MemorySegment iccProfile;
    /// Parsed ISO 21496-1 or XMP {@code hdrgm} gain-map metadata, or null if absent.
    public @Nullable HDRGainMapMetadata gainMapMetadata;
    /// Secondary image slice detected via {@code APP2 MPF}, or null if absent.
    public @Nullable AuxiliaryItemDescriptor gainMapDescriptor;
    /// Auxiliary metadata items exposed via {@link ImageHeader#auxiliaryItems()}.
    public final List<AuxiliaryItemDescriptor> auxiliaryItems = new ArrayList<>();
    /// Offset of the first {@code SOS} marker.
    public long firstSosOffset = -1;
    /// Partial numbered {@code ICC_PROFILE} chunks indexed by 1-based sequence number.
    private final Map<Integer, byte[]> iccChunks = new TreeMap<>();
    /// Total expected {@code ICC_PROFILE} chunk count.
    private int iccTotal;
    /// Parsed EXIF payload range if present.
    private @Nullable AuxiliaryItemDescriptor exifDescriptor;

    /// Validates and scans JPEG header markers up to the first {@code SOS} (or end for metadata).
    public static JPEGMetadata parseHeader(MemorySegment data) {
        long size = data.byteSize();
        if (size < 4 || (data.get(JAVA_BYTE, 0) & 0xFF) != 0xFF
                || (data.get(JAVA_BYTE, 1) & 0xFF) != JPEGConstants.SOI) {
            throw new CorruptImageException("Invalid JPEG SOI signature");
        }
        var meta = new JPEGMetadata();
        long pos = 2;
        boolean foundSof = false;
        while (pos < size) {
            int b = data.get(JAVA_BYTE, pos++) & 0xFF;
            if (b != 0xFF) {
                throw new CorruptImageException("Expected JPEG marker prefix at offset " + (pos - 1));
            }
            while (pos < size && (data.get(JAVA_BYTE, pos) & 0xFF) == 0xFF) {
                pos++;
            }
            if (pos >= size) throw new CorruptImageException("Truncated JPEG marker");
            int marker = data.get(JAVA_BYTE, pos++) & 0xFF;
            if (marker == JPEGConstants.EOI) break;
            if (marker == 0x00 || (marker >= JPEGConstants.RST0 && marker <= JPEGConstants.RST7)) continue;
            if (pos + 2 > size) throw new CorruptImageException("Truncated JPEG segment length");
            int segLen = Short.toUnsignedInt(data.get(U16_BE, pos));
            if (segLen < 2 || pos + segLen > size) {
                throw new CorruptImageException("Invalid JPEG segment length for marker 0xFF"
                        + Integer.toHexString(marker));
            }
            long payloadOff = pos + 2;
            int payloadLen = segLen - 2;
            switch (marker) {
                case JPEGConstants.SOF0, JPEGConstants.SOF1, JPEGConstants.SOF2 -> {
                    if (foundSof) throw new CorruptImageException("Duplicate JPEG SOF marker");
                    meta.parseSOF(data, payloadOff, payloadLen, marker == JPEGConstants.SOF2);
                    foundSof = true;
                }
                case JPEGConstants.DQT -> meta.parseDQT(data, payloadOff, payloadLen);
                case JPEGConstants.DHT -> meta.parseDHT(data, payloadOff, payloadLen);
                case JPEGConstants.DRI -> {
                    if (payloadLen != 2) throw new CorruptImageException("Invalid JPEG DRI length");
                    meta.restartInterval = Short.toUnsignedInt(data.get(U16_BE, payloadOff));
                }
                case JPEGConstants.APP1 -> meta.parseAPP1(data, payloadOff, payloadLen);
                case JPEGConstants.APP2 -> meta.parseAPP2(data, payloadOff, payloadLen);
                case JPEGConstants.APP14 -> meta.parseAPP14(data, payloadOff, payloadLen);
                case JPEGConstants.SOS -> {
                    if (!foundSof) throw new CorruptImageException("JPEG SOS before SOF");
                    meta.firstSosOffset = pos - 2;
                    meta.finalizeMetadata();
                    return meta;
                }
                default -> {
                    // Ignore unknown APPn / COM segments safely.
                }
            }
            pos += segLen;
        }
        if (!foundSof) throw new CorruptImageException("Missing JPEG SOF marker");
        meta.finalizeMetadata();
        return meta;
    }

    /// Parses a {@code SOF0}/{@code SOF1}/{@code SOF2} frame header.
    private void parseSOF(MemorySegment data, long off, int len, boolean isProgressive) {
        if (len < 6) throw new CorruptImageException("Truncated JPEG SOF");
        int precision = data.get(JAVA_BYTE, off) & 0xFF;
        if (precision != 8) throw new UnsupportedImageFormatException("Only 8-bit JPEG is supported");
        height = Short.toUnsignedInt(data.get(U16_BE, off + 1));
        width = Short.toUnsignedInt(data.get(U16_BE, off + 3));
        if (width <= 0 || height <= 0) throw new CorruptImageException("Zero JPEG dimension");
        int numComps = data.get(JAVA_BYTE, off + 5) & 0xFF;
        if (numComps != 1 && numComps != 3 && numComps != 4) {
            throw new UnsupportedImageFormatException("Unsupported JPEG component count: " + numComps);
        }
        if (len != 6 + numComps * 3) throw new CorruptImageException("Invalid JPEG SOF component table length");
        progressive = isProgressive;
        components.clear();
        maxH = 1;
        maxV = 1;
        for (int i = 0; i < numComps; i++) {
            long cOff = off + 6 + i * 3L;
            int id = data.get(JAVA_BYTE, cOff) & 0xFF;
            int hv = data.get(JAVA_BYTE, cOff + 1) & 0xFF;
            int h = (hv >>> 4) & 0xF;
            int v = hv & 0xF;
            int qt = data.get(JAVA_BYTE, cOff + 2) & 0xFF;
            if (h < 1 || h > 4 || v < 1 || v > 4 || qt > 3) {
                throw new CorruptImageException("Invalid JPEG component sampling or quantization table");
            }
            maxH = Math.max(maxH, h);
            maxV = Math.max(maxV, v);
            components.add(new Component(id, h, v, qt));
        }
    }

    /// Parses one or more 8-bit or 16-bit quantization tables from {@code DQT}.
    public void parseDQT(MemorySegment data, long off, int len) {
        long p = off;
        long end = off + len;
        while (p < end) {
            int info = data.get(JAVA_BYTE, p++) & 0xFF;
            int precision = (info >>> 4) & 0xF;
            int tableId = info & 0xF;
            if (tableId > 3 || (precision != 0 && precision != 1)) {
                throw new CorruptImageException("Invalid JPEG DQT header");
            }
            int bytes = precision == 0 ? 64 : 128;
            if (p + bytes > end) throw new CorruptImageException("Truncated JPEG DQT payload");
            int[] table = new int[64];
            for (int zz = 0; zz < 64; zz++) {
                int v = precision == 0
                        ? data.get(JAVA_BYTE, p + zz) & 0xFF
                        : Short.toUnsignedInt(data.get(U16_BE, p + zz * 2L));
                if (v == 0) throw new CorruptImageException("Zero JPEG quantization factor");
                table[JPEGConstants.ZIGZAG[zz]] = v;
            }
            quantTables[tableId] = table;
            p += bytes;
        }
    }

    /// Parses one or more canonical Huffman tables from {@code DHT}.
    public void parseDHT(MemorySegment data, long off, int len) {
        long p = off;
        long end = off + len;
        while (p < end) {
            if (p + 17 > end) throw new CorruptImageException("Truncated JPEG DHT header");
            int info = data.get(JAVA_BYTE, p++) & 0xFF;
            int tableClass = (info >>> 4) & 0xF;
            int tableId = info & 0xF;
            if (tableClass > 1 || tableId > 3) {
                throw new CorruptImageException("Invalid JPEG DHT identifier");
            }
            int[] counts = new int[16];
            int total = 0;
            for (int i = 0; i < 16; i++) {
                counts[i] = data.get(JAVA_BYTE, p++) & 0xFF;
                total += counts[i];
            }
            if (total > 256 || p + total > end) {
                throw new CorruptImageException("Truncated or oversized JPEG DHT symbols");
            }
            int[] vals = new int[total];
            for (int i = 0; i < total; i++) {
                vals[i] = data.get(JAVA_BYTE, p++) & 0xFF;
            }
            var table = new JPEGHuffmanTable(counts, vals);
            if (tableClass == 0) dcTables[tableId] = table;
            else acTables[tableId] = table;
        }
    }

    /// Parses {@code APP1} for EXIF orientation and XMP {@code hdrgm:*} gain-map metadata.
    private void parseAPP1(MemorySegment data, long off, int len) {
        if (len >= 6 && matchesAscii(data, off, len, "Exif\0\0")) {
            exifDescriptor = new AuxiliaryItemDescriptor(AuxiliaryKind.RAW_METADATA, "application/x-exif",
                    off + 6, len - 6, -1, "EXIF");
            orientation = parseExifOrientation(data, off + 6, len - 6);
            return;
        }
        String xmpPrefix = "http://ns.adobe.com/xap/1.0/\0";
        if (len >= xmpPrefix.length() && matchesAscii(data, off, len, xmpPrefix)) {
            int pLen = xmpPrefix.length();
            String xml = new String(data.asSlice(off + pLen, len - pLen).toArray(JAVA_BYTE), StandardCharsets.UTF_8);
            var parsed = parseXmpGainMap(xml);
            if (parsed != null && gainMapMetadata == null) {
                gainMapMetadata = parsed;
            }
        }
    }

    /// Hardened TIFF IFD0 tag {@code 0x0112} parser supporting little-endian and big-endian headers.
    private static ImageOrientation parseExifOrientation(MemorySegment data, long base, int len) {
        if (len < 8) return ImageOrientation.NORMAL;
        int b0 = data.get(JAVA_BYTE, base) & 0xFF;
        int b1 = data.get(JAVA_BYTE, base + 1) & 0xFF;
        boolean little;
        if (b0 == 'I' && b1 == 'I') little = true;
        else if (b0 == 'M' && b1 == 'M') little = false;
        else throw new CorruptImageException("Invalid EXIF TIFF endianness");

        var sLayout = little ? U16_LE : U16_BE;
        var iLayout = little ? U32_LE : U32_BE;
        int magic = Short.toUnsignedInt(data.get(sLayout, base + 2));
        if (magic != 42) throw new CorruptImageException("Invalid EXIF TIFF magic");

        long ifdOff = Integer.toUnsignedLong(data.get(iLayout, base + 4));
        if (ifdOff < 8 || ifdOff + 2 > len) throw new CorruptImageException("Out-of-bounds EXIF IFD0 offset");
        int count = Short.toUnsignedInt(data.get(sLayout, base + ifdOff));
        long entriesEnd = ifdOff + 2L + count * 12L;
        if (entriesEnd > len) throw new CorruptImageException("Truncated EXIF IFD0 entries");
        for (int i = 0; i < count; i++) {
            long e = base + ifdOff + 2L + i * 12L;
            int tag = Short.toUnsignedInt(data.get(sLayout, e));
            if (tag == 0x0112) {
                int type = Short.toUnsignedInt(data.get(sLayout, e + 2));
                int valCount = data.get(iLayout, e + 4);
                if (type == 3 && valCount == 1) {
                    int ori = Short.toUnsignedInt(data.get(sLayout, e + 8));
                    if (ori >= 1 && ori <= 8) return ImageOrientation.fromExif(ori);
                }
            }
        }
        return ImageOrientation.NORMAL;
    }

    /// Parses {@code APP2} segments for ICC profiles, MPF secondary images, and ISO 21496-1 metadata.
    private void parseAPP2(MemorySegment data, long off, int len) {
        if (len >= 14 && matchesAscii(data, off, len, "ICC_PROFILE\0")) {
            int seq = data.get(JAVA_BYTE, off + 12) & 0xFF;
            int total = data.get(JAVA_BYTE, off + 13) & 0xFF;
            if (seq < 1 || total < 1 || seq > total) return;
            iccTotal = total;
            byte[] chunk = data.asSlice(off + 14, len - 14).toArray(JAVA_BYTE);
            iccChunks.put(seq, chunk);
            return;
        }
        if (len >= 12 && matchesAscii(data, off, len, "MPF\0")) {
            parseMPF(data, off + 4, len - 4);
            return;
        }
        String isoPrefix = "urn:iso:std:iso:ts:21496:-1\0";
        if (len >= isoPrefix.length() + 12 && matchesAscii(data, off, len, isoPrefix)) {
            var iso = parseIso21496(data, off + isoPrefix.length(), len - isoPrefix.length());
            if (iso != null) gainMapMetadata = iso;
        }
    }

    /// Minimal MPF directory parser extracting the first secondary JPEG slice as a gain map candidate.
    private void parseMPF(MemorySegment data, long tiffBase, int len) {
        if (len < 8) return;
        int b0 = data.get(JAVA_BYTE, tiffBase) & 0xFF;
        int b1 = data.get(JAVA_BYTE, tiffBase + 1) & 0xFF;
        boolean little = b0 == 'I' && b1 == 'I';
        if (!little && !(b0 == 'M' && b1 == 'M')) return;
        var sLayout = little ? U16_LE : U16_BE;
        var iLayout = little ? U32_LE : U32_BE;
        if (Short.toUnsignedInt(data.get(sLayout, tiffBase + 2)) != 42) return;
        long ifdOff = Integer.toUnsignedLong(data.get(iLayout, tiffBase + 4));
        if (ifdOff + 2 > len) return;
        int count = Short.toUnsignedInt(data.get(sLayout, tiffBase + ifdOff));
        if (ifdOff + 2L + count * 12L > len) return;
        long mpEntryOff = -1;
        long mpEntryLen = 0;
        for (int i = 0; i < count; i++) {
            long e = tiffBase + ifdOff + 2L + i * 12L;
            int tag = Short.toUnsignedInt(data.get(sLayout, e));
            if (tag == 0xB002) { // MPEntry
                mpEntryLen = Integer.toUnsignedLong(data.get(iLayout, e + 4));
                mpEntryOff = Integer.toUnsignedLong(data.get(iLayout, e + 8));
            }
        }
        if (mpEntryOff < 0 || mpEntryLen < 32 || mpEntryOff + mpEntryLen > len) return;
        // Entry 1 (second image) starts at offset +16 relative to MPEntry table.
        long e1 = tiffBase + mpEntryOff + 16;
        long imgSize = Integer.toUnsignedLong(data.get(iLayout, e1 + 4));
        long relOffset = Integer.toUnsignedLong(data.get(iLayout, e1 + 8));
        long absOffset = tiffBase + relOffset;
        if (imgSize > 0 && absOffset >= 0 && absOffset + imgSize <= data.byteSize()) {
            gainMapDescriptor = new AuxiliaryItemDescriptor(
                    AuxiliaryKind.HDR_GAIN_MAP, "image/jpeg", absOffset, imgSize, -1, "MPF GainMap");
        }
    }

    /// Parses compact ISO 21496-1 binary gain-map metadata (version 0).
    private static @Nullable HDRGainMapMetadata parseIso21496(MemorySegment data, long off, int len) {
        if (len < 12) return null;
        int minVersion = Short.toUnsignedInt(data.get(U16_BE, off));
        if (minVersion != 0) return null;
        int flags = data.get(JAVA_BYTE, off + 4) & 0xFF;
        boolean baseIsHdr = (flags & 0x40) != 0;
        boolean multiChannel = (flags & 0x80) != 0;
        long p = off + 5;
        long end = off + len;
        if (p + 16 > end) return null;
        int baseHdrHeadroomNum = data.get(U32_BE, p); p += 4;
        int baseHdrHeadroomDen = data.get(U32_BE, p); p += 4;
        int altHdrHeadroomNum = data.get(U32_BE, p); p += 4;
        int altHdrHeadroomDen = data.get(U32_BE, p); p += 4;
        if (baseHdrHeadroomDen == 0 || altHdrHeadroomDen == 0) return null;
        float capMin = (float) baseHdrHeadroomNum / baseHdrHeadroomDen;
        float capMax = (float) altHdrHeadroomNum / altHdrHeadroomDen;
        int channels = multiChannel ? 3 : 1;
        if (p + channels * 40L > end) return null;
        // Read channel 0 parameters (compatible with single-channel HDRGainMapMetadata).
        int gMinN = data.get(U32_BE, p); int gMinD = data.get(U32_BE, p + 4);
        int gMaxN = data.get(U32_BE, p + 8); int gMaxD = data.get(U32_BE, p + 12);
        int gamN = data.get(U32_BE, p + 16); int gamD = data.get(U32_BE, p + 20);
        int bOffN = data.get(U32_BE, p + 24); int bOffD = data.get(U32_BE, p + 28);
        int aOffN = data.get(U32_BE, p + 32); int aOffD = data.get(U32_BE, p + 36);
        if (gMinD == 0 || gMaxD == 0 || gamD == 0 || bOffD == 0 || aOffD == 0) return null;
        float minBoost = (float) gMinN / gMinD;
        float maxBoost = Math.max(minBoost, (float) gMaxN / gMaxD);
        float gamma = Math.max(1e-4f, (float) gamN / gamD);
        float offsetSdr = Math.max(0f, (float) bOffN / bOffD);
        float offsetHdr = Math.max(0f, (float) aOffN / aOffD);
        return new HDRGainMapMetadata(minBoost, maxBoost, gamma, offsetSdr, offsetHdr,
                capMin, Math.max(capMin, capMax), baseIsHdr);
    }

    /// Parses Adobe XMP {@code hdrgm:*} attributes when present in {@code APP1}.
    private static @Nullable HDRGainMapMetadata parseXmpGainMap(String xml) {
        if (!xml.contains("hdrgm:")) return null;
        float minBoost = xmpFloat(xml, "hdrgm:GainMapMin", 0f);
        float maxBoost = xmpFloat(xml, "hdrgm:GainMapMax", 1f);
        float gamma = xmpFloat(xml, "hdrgm:Gamma", 1f);
        float offsetSdr = xmpFloat(xml, "hdrgm:OffsetSDR", 0f);
        float offsetHdr = xmpFloat(xml, "hdrgm:OffsetHDR", 0f);
        float capMin = xmpFloat(xml, "hdrgm:HDRCapacityMin", 0f);
        float capMax = xmpFloat(xml, "hdrgm:HDRCapacityMax", Math.max(capMin, maxBoost));
        boolean baseHdr = xml.contains("hdrgm:BaseRenditionIsHDR=\"True\"")
                || xml.contains("hdrgm:BaseRenditionIsHDR=\"true\"");
        if (gamma <= 0f || maxBoost < minBoost || capMax < capMin || offsetSdr < 0f || offsetHdr < 0f) {
            return null;
        }
        return new HDRGainMapMetadata(minBoost, maxBoost, gamma, offsetSdr, offsetHdr, capMin, capMax, baseHdr);
    }

    /// Extracts a floating-point XML attribute value matching {@code name="value"}.
    private static float xmpFloat(String xml, String attr, float fallback) {
        String key = attr + "=\"";
        int idx = xml.indexOf(key);
        if (idx < 0) return fallback;
        int start = idx + key.length();
        int end = xml.indexOf('"', start);
        if (end < 0) return fallback;
        try {
            return Float.parseFloat(xml.substring(start, end));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /// Parses {@code APP14} Adobe color transform metadata.
    private void parseAPP14(MemorySegment data, long off, int len) {
        if (len >= 12 && matchesAscii(data, off, len, "Adobe")) {
            adobeTransform = data.get(JAVA_BYTE, off + 11) & 0xFF;
        }
    }

    /// Reassembles multi-chunk ICC profiles and populates {@link #auxiliaryItems}.
    private void finalizeMetadata() {
        if (iccTotal > 0 && iccChunks.size() == iccTotal) {
            var out = new ByteArrayOutputStream();
            for (int i = 1; i <= iccTotal; i++) {
                var part = iccChunks.get(i);
                if (part == null) break;
                if (out.size() + part.length > MAX_ICC_BYTES) {
                    throw new ImageLimitExceededException("JPEG ICC profile exceeds 4 MiB");
                }
                out.writeBytes(part);
            }
            if (out.size() > 0) {
                iccProfile = MemorySegment.ofArray(out.toByteArray()).asReadOnly();
            }
        }
        auxiliaryItems.clear();
        if (exifDescriptor != null) auxiliaryItems.add(exifDescriptor);
        if (gainMapDescriptor != null) auxiliaryItems.add(gainMapDescriptor);
    }

    /// Checks whether ASCII prefix bytes match at {@code off}.
    private static boolean matchesAscii(MemorySegment data, long off, int len, String ascii) {
        if (len < ascii.length()) return false;
        for (int i = 0; i < ascii.length(); i++) {
            if ((data.get(JAVA_BYTE, off + i) & 0xFF) != (ascii.charAt(i) & 0xFF)) return false;
        }
        return true;
    }

    /// Builds an immutable {@link ImageHeader} snapshot from parsed metadata.
    public ImageHeader toHeader() {
        PixelFormat natural = components.size() == 1 ? PixelFormat.R8_UNORM : PixelFormat.RGBA8_UNORM;
        var color = iccProfile != null || gainMapDescriptor != null
                ? new ImageColorInfo(org.glavo.oruto.base.color.ColorSpace.SRGB,
                        org.glavo.oruto.base.color.CICP.SRGB, iccProfile, gainMapDescriptor != null, null)
                : ImageColorInfo.SRGB;
        return new ImageHeader(ImageFormat.JPEG, ContainerKind.SINGLE, width, height, natural,
                AlphaMode.OPAQUE, orientation, color, 1, 0, List.of(), List.copyOf(auxiliaryItems));
    }

    /// Computes horizontal block count for component {@code i}.
    public int blocksX(int i) {
        var c = components.get(i);
        int mcuW = 8 * maxH;
        int mcusX = (width + mcuW - 1) / mcuW;
        return mcusX * c.hFactor();
    }

    /// Computes vertical block count for component {@code i}.
    public int blocksY(int i) {
        var c = components.get(i);
        int mcuH = 8 * maxV;
        int mcusY = (height + mcuH - 1) / mcuH;
        return mcusY * c.vFactor();
    }

    /// Total horizontal MCU count.
    public int mcusX() {
        int mcuW = 8 * maxH;
        return (width + mcuW - 1) / mcuW;
    }

    /// Total vertical MCU count.
    public int mcusY() {
        int mcuH = 8 * maxV;
        return (height + mcuH - 1) / mcuH;
    }

    /// Returns an immutable view of components.
    public @Unmodifiable List<Component> components() {
        return List.copyOf(components);
    }

    /// Utility to avoid unused import warning.
    @SuppressWarnings("unused")
    private static void noop() {
        Arrays.hashCode(new int[0]);
    }
}
