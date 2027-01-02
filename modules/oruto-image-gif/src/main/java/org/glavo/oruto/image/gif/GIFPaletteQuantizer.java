package org.glavo.oruto.image.gif;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.UnsupportedImageFormatException;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;

/// Pure-Java 256-color palette quantizer with exact lossless bypass for images with
/// {@code <= 256} unique opaque colors, population-weighted median-cut quantization,
/// and optional Floyd-Steinberg error diffusion.
@NotNullByDefault
public final class GIFPaletteQuantizer {
    /// Result of quantizing an image or sub-rectangle to a power-of-two GIF palette.
    @NotNullByDefault
    public record Result(
            byte @Unmodifiable [] paletteRGB,
            byte[] indices,
            int transparentIndex,
            int colorTableSize,
            boolean exact
    ) {}

    /// Alpha threshold below which pixels are treated as fully transparent.
    private static final int ALPHA_THRESHOLD = 128;

    /// Static utility methods only.
    private GIFPaletteQuantizer() {}

    /// Extracts normalized packed {@code 0xRRGGBBAA} pixels from {@code source}.
    /// Pixels with alpha {@code < 128} normalize to {@code 0x00000000}; opaque pixels normalize
    /// to {@code (rgb << 8) | 0xFF} after un-premultiplying {@link AlphaMode#PREMULTIPLIED}.
    public static int[] extractRGBA(PixelBuffer source) {
        Objects.requireNonNull(source);
        int width = source.width();
        int height = source.height();
        long count = (long) width * (long) height;
        if (count <= 0 || count > Integer.MAX_VALUE / 4L) {
            throw new IllegalArgumentException("Image pixel count exceeds supported range");
        }
        PixelFormat format = source.pixelFormat();
        AlphaMode alphaMode = source.alphaMode();
        boolean forceOpaque = alphaMode == AlphaMode.OPAQUE;
        boolean premultiplied = alphaMode == AlphaMode.PREMULTIPLIED;
        MemorySegment seg = source.segment();
        int[] out = new int[(int) count];

        int idx = 0;
        for (int y = 0; y < height; y++) {
            long row = source.rowOffset(y);
            switch (format) {
                case RGBA8_UNORM -> {
                    for (int x = 0; x < width; x++) {
                        long off = row + (long) x * 4L;
                        int r = seg.get(JAVA_BYTE, off) & 0xFF;
                        int g = seg.get(JAVA_BYTE, off + 1) & 0xFF;
                        int b = seg.get(JAVA_BYTE, off + 2) & 0xFF;
                        int a = forceOpaque ? 255 : (seg.get(JAVA_BYTE, off + 3) & 0xFF);
                        out[idx++] = normalizePixel(r, g, b, a, premultiplied);
                    }
                }
                case BGRA8_UNORM -> {
                    for (int x = 0; x < width; x++) {
                        long off = row + (long) x * 4L;
                        int b = seg.get(JAVA_BYTE, off) & 0xFF;
                        int g = seg.get(JAVA_BYTE, off + 1) & 0xFF;
                        int r = seg.get(JAVA_BYTE, off + 2) & 0xFF;
                        int a = forceOpaque ? 255 : (seg.get(JAVA_BYTE, off + 3) & 0xFF);
                        out[idx++] = normalizePixel(r, g, b, a, premultiplied);
                    }
                }
                case R8_UNORM -> {
                    for (int x = 0; x < width; x++) {
                        int v = seg.get(JAVA_BYTE, row + x) & 0xFF;
                        out[idx++] = (v << 24) | (v << 16) | (v << 8) | 0xFF;
                    }
                }
                case RGBA16_UNORM -> {
                    for (int x = 0; x < width; x++) {
                        long off = row + (long) x * 8L;
                        int r = (Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, off)) + 128) / 257;
                        int g = (Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, off + 2)) + 128) / 257;
                        int b = (Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, off + 4)) + 128) / 257;
                        int a = forceOpaque ? 255
                                : (Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, off + 6)) + 128) / 257;
                        out[idx++] = normalizePixel(r, g, b, a, premultiplied);
                    }
                }
                case RGBA16_FLOAT -> {
                    for (int x = 0; x < width; x++) {
                        long off = row + (long) x * 8L;
                        int r = floatToByte(Float.float16ToFloat(seg.get(JAVA_SHORT_UNALIGNED, off)));
                        int g = floatToByte(Float.float16ToFloat(seg.get(JAVA_SHORT_UNALIGNED, off + 2)));
                        int b = floatToByte(Float.float16ToFloat(seg.get(JAVA_SHORT_UNALIGNED, off + 4)));
                        int a = forceOpaque ? 255
                                : floatToByte(Float.float16ToFloat(seg.get(JAVA_SHORT_UNALIGNED, off + 6)));
                        out[idx++] = normalizePixel(r, g, b, a, premultiplied);
                    }
                }
                default -> throw new UnsupportedImageFormatException("Unsupported GIF input format: " + format);
            }
        }
        return out;
    }

    /// Quantizes {@code source} into a palette of at most 256 colors with optional Floyd-Steinberg dithering.
    public static Result quantize(PixelBuffer source, boolean dither) {
        int[] rgba = extractRGBA(source);
        return quantize(rgba, source.width(), source.height(), dither);
    }

    /// Quantizes a normalized {@code 0xRRGGBBAA} buffer of size {@code width x height} into a
    /// power-of-two GIF palette (2..256 entries), bypassing quantization when colors fit losslessly.
    public static Result quantize(int[] normalizedRGBA, int width, int height, boolean dither) {
        int pixelCount = width * height;
        boolean hasTransparent = false;
        for (int i = 0; i < pixelCount; i++) {
            if ((normalizedRGBA[i] & 0xFF) == 0) {
                hasTransparent = true;
                break;
            }
        }

        int maxOpaqueSlots = hasTransparent ? 255 : 256;

        // Fast exact-palette probe using an open-addressed primitive hash table.
        ColorCountTable exactTable = new ColorCountTable(1024);
        boolean fitsExact = true;
        for (int i = 0; i < pixelCount; i++) {
            int p = normalizedRGBA[i];
            if ((p & 0xFF) == 0) {
                continue;
            }
            int rgb = p >>> 8;
            if (!exactTable.contains(rgb)) {
                if (exactTable.size >= maxOpaqueSlots) {
                    fitsExact = false;
                    break;
                }
                exactTable.increment(rgb);
            }
        }

        if (fitsExact) {
            return buildExactResult(normalizedRGBA, pixelCount, exactTable, hasTransparent);
        }

        // Collect all unique opaque RGB colors and their exact populations for median-cut.
        ColorCountTable histogram = new ColorCountTable(4096);
        for (int i = 0; i < pixelCount; i++) {
            int p = normalizedRGBA[i];
            if ((p & 0xFF) == 0) {
                continue;
            }
            histogram.increment(p >>> 8);
        }
        int uniqueCount = histogram.size;
        int[] colors = new int[uniqueCount];
        int[] counts = new int[uniqueCount];
        histogram.copyEntries(colors, counts);

        int[] opaquePalette = medianCut(colors, counts, maxOpaqueSlots);
        int opaqueCount = opaquePalette.length;
        int totalNeeded = opaqueCount + (hasTransparent ? 1 : 0);
        int tableSize = powerOfTwoSize(totalNeeded);
        int transparentIndex = hasTransparent ? opaqueCount : -1;

        byte[] paletteRGB = new byte[tableSize * 3];
        for (int i = 0; i < opaqueCount; i++) {
            int rgb = opaquePalette[i];
            paletteRGB[i * 3] = (byte) ((rgb >>> 16) & 0xFF);
            paletteRGB[i * 3 + 1] = (byte) ((rgb >>> 8) & 0xFF);
            paletteRGB[i * 3 + 2] = (byte) (rgb & 0xFF);
        }

        byte[] indices = new byte[pixelCount];
        if (dither) {
            mapWithFloydSteinberg(normalizedRGBA, width, height, opaquePalette, transparentIndex, indices);
        } else {
            mapNearest(normalizedRGBA, pixelCount, opaquePalette, transparentIndex, indices);
        }
        return new Result(paletteRGB, indices, transparentIndex, tableSize, false);
    }

    /// Builds a zero-loss palette and index array when all opaque colors fit within {@code maxOpaqueSlots}.
    private static Result buildExactResult(
            int[] normalizedRGBA,
            int pixelCount,
            ColorCountTable exactTable,
            boolean hasTransparent
    ) {
        int uniqueCount = exactTable.size;
        int totalNeeded = uniqueCount + (hasTransparent ? 1 : 0);
        int tableSize = powerOfTwoSize(totalNeeded);
        int transparentIndex = hasTransparent ? uniqueCount : -1;

        byte[] paletteRGB = new byte[tableSize * 3];
        int[] uniqueRGB = new int[uniqueCount];
        int[] unusedCounts = new int[uniqueCount];
        exactTable.copyEntries(uniqueRGB, unusedCounts);
        // Sort deterministically so encoded output is identical across runs.
        Arrays.sort(uniqueRGB);

        IntToIntTable lookup = new IntToIntTable(1024);
        for (int i = 0; i < uniqueCount; i++) {
            int rgb = uniqueRGB[i];
            paletteRGB[i * 3] = (byte) ((rgb >>> 16) & 0xFF);
            paletteRGB[i * 3 + 1] = (byte) ((rgb >>> 8) & 0xFF);
            paletteRGB[i * 3 + 2] = (byte) (rgb & 0xFF);
            lookup.put(rgb, i);
        }

        byte[] indices = new byte[pixelCount];
        for (int i = 0; i < pixelCount; i++) {
            int p = normalizedRGBA[i];
            if ((p & 0xFF) == 0) {
                indices[i] = (byte) transparentIndex;
            } else {
                indices[i] = (byte) lookup.get(p >>> 8);
            }
        }
        return new Result(paletteRGB, indices, transparentIndex, tableSize, true);
    }

    /// Splits unique colors into at most {@code targetColors} population-weighted median-cut boxes.
    private static int[] medianCut(int[] colors, int[] counts, int targetColors) {
        var boxes = new ArrayList<ColorBox>(targetColors);
        boxes.add(ColorBox.create(colors, counts, 0, colors.length));

        while (boxes.size() < targetColors) {
            int bestIdx = -1;
            double bestScore = -1.0;
            for (int i = 0; i < boxes.size(); i++) {
                ColorBox box = boxes.get(i);
                if (box.length <= 1) {
                    continue;
                }
                int range = box.maxRange();
                if (range == 0) {
                    continue;
                }
                double score = range * Math.sqrt(box.population);
                if (score > bestScore) {
                    bestScore = score;
                    bestIdx = i;
                }
            }
            if (bestIdx < 0) {
                break;
            }
            ColorBox toSplit = boxes.get(bestIdx);
            int channelShift = toSplit.widestChannelShift();
            countingSortByChannel(colors, counts, toSplit.start, toSplit.end, channelShift);

            // Split near the population midpoint while guaranteeing both halves are non-empty.
            long halfPop = toSplit.population / 2L;
            long running = 0;
            int mid = toSplit.start + 1;
            for (int i = toSplit.start; i < toSplit.end - 1; i++) {
                running += counts[i];
                mid = i + 1;
                if (running >= halfPop) {
                    break;
                }
            }
            boxes.set(bestIdx, ColorBox.create(colors, counts, toSplit.start, mid));
            boxes.add(ColorBox.create(colors, counts, mid, toSplit.end));
        }

        int[] palette = new int[boxes.size()];
        for (int i = 0; i < boxes.size(); i++) {
            palette[i] = boxes.get(i).averageRGB(colors, counts);
        }
        return palette;
    }

    /// Maps every pixel to its nearest Euclidean RGB palette entry using a small direct-mapped cache.
    private static void mapNearest(
            int[] normalizedRGBA,
            int pixelCount,
            int[] palette,
            int transparentIndex,
            byte[] outIndices
    ) {
        int[] palR = new int[palette.length];
        int[] palG = new int[palette.length];
        int[] palB = new int[palette.length];
        splitPaletteChannels(palette, palR, palG, palB);

        int[] cacheKeys = new int[4096];
        Arrays.fill(cacheKeys, -1);
        byte[] cacheVals = new byte[4096];

        for (int i = 0; i < pixelCount; i++) {
            int p = normalizedRGBA[i];
            if ((p & 0xFF) == 0) {
                outIndices[i] = (byte) transparentIndex;
                continue;
            }
            int rgb = p >>> 8;
            int slot = ((rgb * 0x9E3779B1) >>> 20) & 0xFFF;
            if (cacheKeys[slot] == rgb) {
                outIndices[i] = cacheVals[slot];
                continue;
            }
            int best = nearestIndex((rgb >>> 16) & 0xFF, (rgb >>> 8) & 0xFF, rgb & 0xFF, palR, palG, palB);
            cacheKeys[slot] = rgb;
            cacheVals[slot] = (byte) best;
            outIndices[i] = (byte) best;
        }
    }

    /// Maps pixels with serpentine-free Floyd-Steinberg error diffusion while skipping transparent pixels.
    private static void mapWithFloydSteinberg(
            int[] normalizedRGBA,
            int width,
            int height,
            int[] palette,
            int transparentIndex,
            byte[] outIndices
    ) {
        int[] palR = new int[palette.length];
        int[] palG = new int[palette.length];
        int[] palB = new int[palette.length];
        splitPaletteChannels(palette, palR, palG, palB);

        float[] currR = new float[width];
        float[] currG = new float[width];
        float[] currB = new float[width];
        float[] nextR = new float[width];
        float[] nextG = new float[width];
        float[] nextB = new float[width];

        for (int y = 0; y < height; y++) {
            int rowBase = y * width;
            Arrays.fill(nextR, 0f);
            Arrays.fill(nextG, 0f);
            Arrays.fill(nextB, 0f);

            for (int x = 0; x < width; x++) {
                int p = normalizedRGBA[rowBase + x];
                if ((p & 0xFF) == 0) {
                    outIndices[rowBase + x] = (byte) transparentIndex;
                    continue;
                }
                float r = Math.clamp(((p >>> 24) & 0xFF) + currR[x], 0f, 255f);
                float g = Math.clamp(((p >>> 16) & 0xFF) + currG[x], 0f, 255f);
                float b = Math.clamp(((p >>> 8) & 0xFF) + currB[x], 0f, 255f);
                int best = nearestIndex(Math.round(r), Math.round(g), Math.round(b), palR, palG, palB);
                outIndices[rowBase + x] = (byte) best;

                float errR = r - palR[best];
                float errG = g - palG[best];
                float errB = b - palB[best];

                if (x + 1 < width) {
                    currR[x + 1] += errR * (7f / 16f);
                    currG[x + 1] += errG * (7f / 16f);
                    currB[x + 1] += errB * (7f / 16f);
                }
                if (y + 1 < height) {
                    if (x > 0) {
                        nextR[x - 1] += errR * (3f / 16f);
                        nextG[x - 1] += errG * (3f / 16f);
                        nextB[x - 1] += errB * (3f / 16f);
                    }
                    nextR[x] += errR * (5f / 16f);
                    nextG[x] += errG * (5f / 16f);
                    nextB[x] += errB * (5f / 16f);
                    if (x + 1 < width) {
                        nextR[x + 1] += errR * (1f / 16f);
                        nextG[x + 1] += errG * (1f / 16f);
                        nextB[x + 1] += errB * (1f / 16f);
                    }
                }
            }
            float[] tmpR = currR; currR = nextR; nextR = tmpR;
            float[] tmpG = currG; currG = nextG; nextG = tmpG;
            float[] tmpB = currB; currB = nextB; nextB = tmpB;
        }
    }

    /// Splits packed 24-bit RGB palette values into separate R, G, and B arrays.
    private static void splitPaletteChannels(int[] palette, int[] palR, int[] palG, int[] palB) {
        for (int i = 0; i < palette.length; i++) {
            int rgb = palette[i];
            palR[i] = (rgb >>> 16) & 0xFF;
            palG[i] = (rgb >>> 8) & 0xFF;
            palB[i] = rgb & 0xFF;
        }
    }

    /// Returns the index of the closest palette color by squared Euclidean RGB distance.
    private static int nearestIndex(int r, int g, int b, int[] palR, int[] palG, int[] palB) {
        int bestIdx = 0;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < palR.length; i++) {
            int dr = r - palR[i];
            int dg = g - palG[i];
            int db = b - palB[i];
            int dist = dr * dr + dg * dg + db * db;
            if (dist < bestDist) {
                if (dist == 0) {
                    return i;
                }
                bestDist = dist;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    /// Sorts {@code colors[start..end)} and paired {@code counts} by one 8-bit RGB channel using counting sort.
    private static void countingSortByChannel(int[] colors, int[] counts, int start, int end, int shift) {
        int len = end - start;
        int[] hist = new int[256];
        for (int i = start; i < end; i++) {
            hist[(colors[i] >>> shift) & 0xFF]++;
        }
        int sum = 0;
        for (int i = 0; i < 256; i++) {
            int c = hist[i];
            hist[i] = sum;
            sum += c;
        }
        int[] tmpColors = new int[len];
        int[] tmpCounts = new int[len];
        for (int i = start; i < end; i++) {
            int ch = (colors[i] >>> shift) & 0xFF;
            int pos = hist[ch]++;
            tmpColors[pos] = colors[i];
            tmpCounts[pos] = counts[i];
        }
        System.arraycopy(tmpColors, 0, colors, start, len);
        System.arraycopy(tmpCounts, 0, counts, start, len);
    }

    /// Normalizes one pixel to {@code 0x00000000} (transparent) or {@code (rgb << 8) | 0xFF} (opaque).
    private static int normalizePixel(int r, int g, int b, int a, boolean premultiplied) {
        if (a < ALPHA_THRESHOLD) {
            return 0;
        }
        if (premultiplied && a < 255) {
            r = Math.min(255, (r * 255 + (a >>> 1)) / a);
            g = Math.min(255, (g * 255 + (a >>> 1)) / a);
            b = Math.min(255, (b * 255 + (a >>> 1)) / a);
        }
        return (r << 24) | (g << 16) | (b << 8) | 0xFF;
    }

    /// Converts a linear/normalized float sample into an 8-bit unsigned channel clamped to {@code [0, 255]}.
    private static int floatToByte(float v) {
        if (Float.isNaN(v) || v <= 0f) {
            return 0;
        }
        if (v >= 1f) {
            return 255;
        }
        return Math.round(v * 255f);
    }

    /// Smallest power of two in {@code [2, 256]} that can hold {@code count} entries.
    private static int powerOfTwoSize(int count) {
        int size = 2;
        while (size < count && size < 256) {
            size <<= 1;
        }
        return size;
    }

    /// Axis-aligned RGB box used during median-cut palette splitting.
    @NotNullByDefault
    private static final class ColorBox {
        /// Inclusive start index in unique color arrays.
        final int start;
        /// Exclusive end index in unique color arrays.
        final int end;
        /// Number of unique colors in this box.
        final int length;
        /// Sum of pixel occurrences represented by this box.
        final long population;
        /// Red channel span.
        final int rRange;
        /// Green channel span.
        final int gRange;
        /// Blue channel span.
        final int bRange;

        /// Stores precomputed box bounds.
        private ColorBox(int start, int end, long population, int rRange, int gRange, int bRange) {
            this.start = start;
            this.end = end;
            this.length = end - start;
            this.population = population;
            this.rRange = rRange;
            this.gRange = gRange;
            this.bRange = bRange;
        }

        /// Computes channel spans and population over {@code colors[start..end)}.
        static ColorBox create(int[] colors, int[] counts, int start, int end) {
            int minR = 255, maxR = 0;
            int minG = 255, maxG = 0;
            int minB = 255, maxB = 0;
            long pop = 0;
            for (int i = start; i < end; i++) {
                int rgb = colors[i];
                int r = (rgb >>> 16) & 0xFF;
                int g = (rgb >>> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (r < minR) minR = r;
                if (r > maxR) maxR = r;
                if (g < minG) minG = g;
                if (g > maxG) maxG = g;
                if (b < minB) minB = b;
                if (b > maxB) maxB = b;
                pop += counts[i];
            }
            return new ColorBox(start, end, pop, maxR - minR, maxG - minG, maxB - minB);
        }

        /// Largest span among R, G, and B channels.
        int maxRange() {
            return Math.max(rRange, Math.max(gRange, bRange));
        }

        /// Bit shift ({@code 16} = R, {@code 8} = G, {@code 0} = B) for the widest channel.
        int widestChannelShift() {
            if (gRange >= rRange && gRange >= bRange) {
                return 8;
            }
            if (rRange >= bRange) {
                return 16;
            }
            return 0;
        }

        /// Computes the population-weighted packed 24-bit RGB centroid.
        int averageRGB(int[] colors, int[] counts) {
            long sumR = 0, sumG = 0, sumB = 0, total = 0;
            for (int i = start; i < end; i++) {
                int rgb = colors[i];
                int c = counts[i];
                sumR += (long) ((rgb >>> 16) & 0xFF) * c;
                sumG += (long) ((rgb >>> 8) & 0xFF) * c;
                sumB += (long) (rgb & 0xFF) * c;
                total += c;
            }
            if (total == 0) {
                return 0;
            }
            int r = (int) ((sumR + (total >>> 1)) / total);
            int g = (int) ((sumG + (total >>> 1)) / total);
            int b = (int) ((sumB + (total >>> 1)) / total);
            return (r << 16) | (g << 8) | b;
        }
    }

    /// Primitive open-addressed RGB histogram table avoiding boxed objects.
    @NotNullByDefault
    private static final class ColorCountTable {
        /// Packed 24-bit RGB keys, or {@code -1} for empty slots.
        private int[] keys;
        /// Pixel population counts aligned with {@link #keys}.
        private int[] counts;
        /// Number of distinct colors stored.
        int size;

        /// Creates a table with power-of-two capacity.
        ColorCountTable(int initialCapacity) {
            keys = new int[initialCapacity];
            counts = new int[initialCapacity];
            Arrays.fill(keys, -1);
        }

        /// Checks whether {@code rgb} is already present.
        boolean contains(int rgb) {
            int mask = keys.length - 1;
            int slot = ((rgb * 0x9E3779B1) >>> 16) & mask;
            while (true) {
                int k = keys[slot];
                if (k == rgb) return true;
                if (k == -1) return false;
                slot = (slot + 1) & mask;
            }
        }

        /// Increments the population count for {@code rgb}, resizing when over 50% full.
        void increment(int rgb) {
            if ((size + 1) * 2 > keys.length) {
                rehash(keys.length << 1);
            }
            int mask = keys.length - 1;
            int slot = ((rgb * 0x9E3779B1) >>> 16) & mask;
            while (true) {
                int k = keys[slot];
                if (k == rgb) {
                    counts[slot]++;
                    return;
                }
                if (k == -1) {
                    keys[slot] = rgb;
                    counts[slot] = 1;
                    size++;
                    return;
                }
                slot = (slot + 1) & mask;
            }
        }

        /// Copies all stored RGB keys and counts into dense arrays of length {@link #size}.
        void copyEntries(int[] outColors, int[] outCounts) {
            int out = 0;
            for (int i = 0; i < keys.length; i++) {
                if (keys[i] != -1) {
                    outColors[out] = keys[i];
                    outCounts[out] = counts[i];
                    out++;
                }
            }
        }

        /// Rehashes into a larger power-of-two backing table.
        private void rehash(int newCapacity) {
            int[] oldKeys = keys;
            int[] oldCounts = counts;
            keys = new int[newCapacity];
            counts = new int[newCapacity];
            Arrays.fill(keys, -1);
            int mask = newCapacity - 1;
            for (int i = 0; i < oldKeys.length; i++) {
                int k = oldKeys[i];
                if (k == -1) continue;
                int slot = ((k * 0x9E3779B1) >>> 16) & mask;
                while (keys[slot] != -1) {
                    slot = (slot + 1) & mask;
                }
                keys[slot] = k;
                counts[slot] = oldCounts[i];
            }
        }
    }

    /// Primitive open-addressed RGB-to-palette-index lookup map.
    @NotNullByDefault
    private static final class IntToIntTable {
        /// Packed 24-bit RGB keys, or {@code -1} when empty.
        private final int[] keys;
        /// Palette indices paired with {@link #keys}.
        private final int[] values;

        /// Creates a lookup table with power-of-two capacity.
        IntToIntTable(int capacity) {
            keys = new int[capacity];
            values = new int[capacity];
            Arrays.fill(keys, -1);
        }

        /// Stores a key-value pair.
        void put(int key, int value) {
            int mask = keys.length - 1;
            int slot = ((key * 0x9E3779B1) >>> 16) & mask;
            while (keys[slot] != -1 && keys[slot] != key) {
                slot = (slot + 1) & mask;
            }
            keys[slot] = key;
            values[slot] = value;
        }

        /// Retrieves the palette index for {@code key}.
        int get(int key) {
            int mask = keys.length - 1;
            int slot = ((key * 0x9E3779B1) >>> 16) & mask;
            while (keys[slot] != key) {
                slot = (slot + 1) & mask;
            }
            return values[slot];
        }
    }
}
