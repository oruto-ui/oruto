package org.glavo.oruto.theme.material3.color;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java Material seed color extractor using Wu quantization, Wsmeans refinement, and HCT scoring.
@NotNullByDefault
public final class ImageSeedExtractor {
    /// Maximum sampled dimension per axis to keep memory and latency tightly bounded.
    private static final int MAX_SAMPLE_EDGE = 128;
    /// Maximum quantized clusters returned by Wu/Wsmeans.
    private static final int MAX_CLUSTERS = 128;
    /// Histogram resolution per RGB channel (`32 + 1`).
    private static final int INDEX_COUNT = 33;
    /// Number of cells in the 3D Wu histogram cube.
    private static final int TOTAL_SIZE = INDEX_COUNT * INDEX_COUNT * INDEX_COUNT;
    /// Target chroma used by Material Score ranking.
    private static final double TARGET_CHROMA = 48.0;
    /// Minimum chroma required to consider a swatch chromatic rather than neutral gray.
    private static final double MIN_CHROMA = 5.0;

    /// Static extractor only.
    private ImageSeedExtractor() {}

    /// Extracts up to `maxSeeds` distinct vibrant seed colors from `image`, falling back to `fallback`
    /// when the image contains no sufficiently opaque or chromatic pixels.
    public static @Unmodifiable List<Color> extractSeeds(PixelBuffer image, int maxSeeds, Color fallback) {
        Objects.requireNonNull(image);
        Objects.requireNonNull(fallback);
        if (maxSeeds <= 0 || image.isClosed() || image.width() <= 0 || image.height() <= 0) {
            return List.of(fallback);
        }
        int[] samples = downsampleOpaquePixels(image);
        if (samples.length == 0) {
            return List.of(fallback);
        }
        Map<Integer, Integer> quantized = quantizeWuAndWsmeans(samples, MAX_CLUSTERS);
        return score(quantized, maxSeeds, fallback);
    }

    /// Reads sampled pixels directly from the backing `MemorySegment` without cloning full image buffers.
    private static int[] downsampleOpaquePixels(PixelBuffer image) {
        int width = image.width();
        int height = image.height();
        int stepX = Math.max(1, (width + MAX_SAMPLE_EDGE - 1) / MAX_SAMPLE_EDGE);
        int stepY = Math.max(1, (height + MAX_SAMPLE_EDGE - 1) / MAX_SAMPLE_EDGE);
        int estCount = ((width + stepX - 1) / stepX) * ((height + stepY - 1) / stepY);
        int[] buffer = new int[estCount];
        int count = 0;
        MemorySegment seg = image.segment();
        PixelFormat fmt = image.pixelFormat();
        AlphaMode alphaMode = image.alphaMode();
        int bpp = fmt.bytesPerPixel();

        for (int y = 0; y < height; y += stepY) {
            long row = image.rowOffset(y);
            for (int x = 0; x < width; x += stepX) {
                long offset = row + (long) x * bpp;
                int argb = readARGB(seg, offset, fmt, alphaMode);
                if (argb != 0) {
                    buffer[count++] = argb;
                }
            }
        }
        return count == buffer.length ? buffer : java.util.Arrays.copyOf(buffer, count);
    }

    /// Decodes one pixel into opaque ARGB, or returns 0 when mostly transparent.
    private static int readARGB(MemorySegment seg, long offset, PixelFormat fmt, AlphaMode alphaMode) {
        return switch (fmt) {
            case RGBA8_UNORM -> packPixel(
                    seg.get(ValueLayout.JAVA_BYTE, offset) & 0xFF,
                    seg.get(ValueLayout.JAVA_BYTE, offset + 1) & 0xFF,
                    seg.get(ValueLayout.JAVA_BYTE, offset + 2) & 0xFF,
                    seg.get(ValueLayout.JAVA_BYTE, offset + 3) & 0xFF, alphaMode);
            case BGRA8_UNORM -> packPixel(
                    seg.get(ValueLayout.JAVA_BYTE, offset + 2) & 0xFF,
                    seg.get(ValueLayout.JAVA_BYTE, offset + 1) & 0xFF,
                    seg.get(ValueLayout.JAVA_BYTE, offset) & 0xFF,
                    seg.get(ValueLayout.JAVA_BYTE, offset + 3) & 0xFF, alphaMode);
            case RGBA16_UNORM -> packPixel(
                    (seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset) & 0xFFFF) >>> 8,
                    (seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset + 2) & 0xFFFF) >>> 8,
                    (seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset + 4) & 0xFFFF) >>> 8,
                    (seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset + 6) & 0xFFFF) >>> 8, alphaMode);
            case RGBA16_FLOAT -> packPixel(
                    Math.clamp(Math.round(Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset)) * 255f), 0, 255),
                    Math.clamp(Math.round(Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset + 2)) * 255f), 0, 255),
                    Math.clamp(Math.round(Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset + 4)) * 255f), 0, 255),
                    Math.clamp(Math.round(Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset + 6)) * 255f), 0, 255),
                    alphaMode);
            case R8_UNORM -> {
                int v = seg.get(ValueLayout.JAVA_BYTE, offset) & 0xFF;
                yield ColorMath.argbFromRGB(v, v, v);
            }
        };
    }

    /// Applies alpha thresholding and unpremultiplication before packing opaque ARGB.
    private static int packPixel(int r, int g, int b, int a, AlphaMode alphaMode) {
        if (alphaMode != AlphaMode.OPAQUE && a < 128) {
            return 0;
        }
        if (alphaMode == AlphaMode.PREMULTIPLIED && a > 0 && a < 255) {
            r = Math.min(255, (r * 255 + a / 2) / a);
            g = Math.min(255, (g * 255 + a / 2) / a);
            b = Math.min(255, (b * 255 + a / 2) / a);
        }
        return ColorMath.argbFromRGB(r, g, b);
    }

    /// Runs Wu box-splitting quantization followed by weighted CIE Lab k-means refinement.
    private static Map<Integer, Integer> quantizeWuAndWsmeans(int[] pixels, int maxColors) {
        var wu = new QuantizerWu();
        int[] wuColors = wu.quantize(pixels, maxColors);
        return QuantizerWsmeans.quantize(pixels, wuColors, maxColors);
    }

    /// Ranks quantized clusters by chroma and hue-population share matching Material Score.
    private static @Unmodifiable List<Color> score(Map<Integer, Integer> colorsToPopulation,
                                                   int desired, Color fallback) {
        List<HCT> colorsHct = new ArrayList<>();
        int[] huePopulation = new int[360];
        double populationSum = 0.0;
        for (var entry : colorsToPopulation.entrySet()) {
            HCT hct = HCT.fromARGB(entry.getKey());
            colorsHct.add(hct);
            int hue = Math.floorMod((int) Math.floor(hct.hue()), 360);
            huePopulation[hue] += entry.getValue();
            populationSum += entry.getValue();
        }
        if (populationSum <= 0.0) {
            return List.of(fallback);
        }
        double[] hueExcitedProportions = new double[360];
        for (int hue = 0; hue < 360; hue++) {
            double proportion = huePopulation[hue] / populationSum;
            for (int i = hue - 14; i < hue + 16; i++) {
                hueExcitedProportions[Math.floorMod(i, 360)] += proportion;
            }
        }
        List<ScoredHCT> scored = new ArrayList<>(colorsHct.size());
        for (HCT hct : colorsHct) {
            int hue = Math.floorMod((int) Math.round(hct.hue()), 360);
            double proportion = hueExcitedProportions[hue];
            if (hct.chroma() < MIN_CHROMA || proportion <= 0.01) {
                continue;
            }
            double proportionScore = proportion * 100.0 * 0.7;
            double chromaWeight = hct.chroma() < TARGET_CHROMA ? 0.1 : 0.3;
            double chromaScore = (hct.chroma() - TARGET_CHROMA) * chromaWeight;
            scored.add(new ScoredHCT(hct, proportionScore + chromaScore));
        }
        scored.sort(Comparator.comparingDouble(ScoredHCT::score).reversed());

        List<HCT> chosen = new ArrayList<>(desired);
        for (int differenceDegrees = 90; differenceDegrees >= 15; differenceDegrees--) {
            chosen.clear();
            for (ScoredHCT entry : scored) {
                boolean duplicate = false;
                for (HCT existing : chosen) {
                    if (ColorMath.differenceDegrees(entry.hct().hue(), existing.hue()) < differenceDegrees) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    chosen.add(entry.hct());
                }
                if (chosen.size() >= desired) {
                    break;
                }
            }
            if (chosen.size() >= desired) {
                break;
            }
        }
        if (chosen.isEmpty()) {
            return List.of(fallback);
        }
        List<Color> result = new ArrayList<>(chosen.size());
        for (HCT hct : chosen) {
            result.add(hct.toColor());
        }
        return List.copyOf(result);
    }

    /// Ranked HCT candidate.
    @NotNullByDefault
    private record ScoredHCT(HCT hct, double score) {}

    /// Pure-Java Wu 3D histogram color quantizer.
    @NotNullByDefault
    private static final class QuantizerWu {
        /// Bin weights.
        private final int[] weights = new int[TOTAL_SIZE];
        /// Summed red moments.
        private final int[] momentsR = new int[TOTAL_SIZE];
        /// Summed green moments.
        private final int[] momentsG = new int[TOTAL_SIZE];
        /// Summed blue moments.
        private final int[] momentsB = new int[TOTAL_SIZE];
        /// Summed squared channel moments.
        private final double[] moments = new double[TOTAL_SIZE];

        /// Splits the quantized RGB cube into up to `maxColors` representative colors.
        int[] quantize(int[] pixels, int maxColors) {
            for (int argb : pixels) {
                int r = ColorMath.redFromARGB(argb);
                int g = ColorMath.greenFromARGB(argb);
                int b = ColorMath.blueFromARGB(argb);
                int index = getIndex((r >> 3) + 1, (g >> 3) + 1, (b >> 3) + 1);
                weights[index]++;
                momentsR[index] += r;
                momentsG[index] += g;
                momentsB[index] += b;
                moments[index] += (double) (r * r + g * g + b * b);
            }
            computeMoments();
            Box[] cubes = new Box[maxColors];
            for (int i = 0; i < maxColors; i++) {
                cubes[i] = new Box();
            }
            cubes[0].r0 = 0;
            cubes[0].r1 = 32;
            cubes[0].g0 = 0;
            cubes[0].g1 = 32;
            cubes[0].b0 = 0;
            cubes[0].b1 = 32;
            double[] volumeVariance = new double[maxColors];
            int next = 0;
            int generated = maxColors;
            for (int i = 1; i < maxColors; i++) {
                if (cut(cubes[next], cubes[i])) {
                    volumeVariance[next] = cubes[next].vol > 1 ? variance(cubes[next]) : 0.0;
                    volumeVariance[i] = cubes[i].vol > 1 ? variance(cubes[i]) : 0.0;
                } else {
                    volumeVariance[next] = 0.0;
                    i--;
                }
                next = 0;
                double temp = volumeVariance[0];
                for (int j = 1; j <= i; j++) {
                    if (volumeVariance[j] > temp) {
                        temp = volumeVariance[j];
                        next = j;
                    }
                }
                if (temp <= 0.0) {
                    generated = i + 1;
                    break;
                }
            }
            int[] out = new int[generated];
            int count = 0;
            for (int k = 0; k < generated; k++) {
                int weight = volume(cubes[k], weights);
                if (weight > 0) {
                    int r = volume(cubes[k], momentsR) / weight;
                    int g = volume(cubes[k], momentsG) / weight;
                    int b = volume(cubes[k], momentsB) / weight;
                    out[count++] = ColorMath.argbFromRGB(r, g, b);
                }
            }
            return count == out.length ? out : java.util.Arrays.copyOf(out, count);
        }

        /// Converts raw bin counts into 3D cumulative prefix sums.
        private void computeMoments() {
            for (int r = 1; r < INDEX_COUNT; r++) {
                int[] area = new int[INDEX_COUNT];
                int[] areaR = new int[INDEX_COUNT];
                int[] areaG = new int[INDEX_COUNT];
                int[] areaB = new int[INDEX_COUNT];
                double[] area2 = new double[INDEX_COUNT];
                for (int g = 1; g < INDEX_COUNT; g++) {
                    int line = 0;
                    int lineR = 0;
                    int lineG = 0;
                    int lineB = 0;
                    double line2 = 0.0;
                    for (int b = 1; b < INDEX_COUNT; b++) {
                        int idx = getIndex(r, g, b);
                        line += weights[idx];
                        lineR += momentsR[idx];
                        lineG += momentsG[idx];
                        lineB += momentsB[idx];
                        line2 += moments[idx];
                        area[b] += line;
                        areaR[b] += lineR;
                        areaG[b] += lineG;
                        areaB[b] += lineB;
                        area2[b] += line2;
                        int prev = getIndex(r - 1, g, b);
                        weights[idx] = weights[prev] + area[b];
                        momentsR[idx] = momentsR[prev] + areaR[b];
                        momentsG[idx] = momentsG[prev] + areaG[b];
                        momentsB[idx] = momentsB[prev] + areaB[b];
                        moments[idx] = moments[prev] + area2[b];
                    }
                }
            }
        }

        /// Splits `one` along its highest-gain RGB axis into `one` and `two`.
        private boolean cut(Box one, Box two) {
            int wholeR = volume(one, momentsR);
            int wholeG = volume(one, momentsG);
            int wholeB = volume(one, momentsB);
            int wholeW = volume(one, weights);
            MaximizeResult maxR = maximize(one, 0, one.r0 + 1, one.r1, wholeR, wholeG, wholeB, wholeW);
            MaximizeResult maxG = maximize(one, 1, one.g0 + 1, one.g1, wholeR, wholeG, wholeB, wholeW);
            MaximizeResult maxB = maximize(one, 2, one.b0 + 1, one.b1, wholeR, wholeG, wholeB, wholeW);
            int direction;
            if (maxR.maximum >= maxG.maximum && maxR.maximum >= maxB.maximum) {
                if (maxR.cutLocation < 0) return false;
                direction = 0;
            } else if (maxG.maximum >= maxR.maximum && maxG.maximum >= maxB.maximum) {
                direction = 1;
            } else {
                direction = 2;
            }
            two.r1 = one.r1;
            two.g1 = one.g1;
            two.b1 = one.b1;
            switch (direction) {
                case 0 -> {
                    two.r0 = one.r1 = maxR.cutLocation;
                    two.g0 = one.g0;
                    two.b0 = one.b0;
                }
                case 1 -> {
                    two.g0 = one.g1 = maxG.cutLocation;
                    two.r0 = one.r0;
                    two.b0 = one.b0;
                }
                default -> {
                    two.b0 = one.b1 = maxB.cutLocation;
                    two.r0 = one.r0;
                    two.g0 = one.g0;
                }
            }
            one.vol = (one.r1 - one.r0) * (one.g1 - one.g0) * (one.b1 - one.b0);
            two.vol = (two.r1 - two.r0) * (two.g1 - two.g0) * (two.b1 - two.b0);
            return true;
        }

        /// Finds the optimal split index along one axis maximizing inter-cluster variance.
        private MaximizeResult maximize(Box cube, int dir, int first, int last,
                                        int wholeR, int wholeG, int wholeB, int wholeW) {
            int bottomR = bottom(cube, dir, momentsR);
            int bottomG = bottom(cube, dir, momentsG);
            int bottomB = bottom(cube, dir, momentsB);
            int bottomW = bottom(cube, dir, weights);
            double max = 0.0;
            int cut = -1;
            for (int i = first; i < last; i++) {
                int halfR = bottomR + top(cube, dir, i, momentsR);
                int halfG = bottomG + top(cube, dir, i, momentsG);
                int halfB = bottomB + top(cube, dir, i, momentsB);
                int halfW = bottomW + top(cube, dir, i, weights);
                if (halfW == 0) continue;
                double temp = ((double) halfR * halfR + (double) halfG * halfG + (double) halfB * halfB) / halfW;
                int remR = wholeR - halfR;
                int remG = wholeG - halfG;
                int remB = wholeB - halfB;
                int remW = wholeW - halfW;
                if (remW == 0) continue;
                temp += ((double) remR * remR + (double) remG * remG + (double) remB * remB) / remW;
                if (temp > max) {
                    max = temp;
                    cut = i;
                }
            }
            return new MaximizeResult(cut, max);
        }

        /// Computes variance within one histogram box.
        private double variance(Box cube) {
            int dr = volume(cube, momentsR);
            int dg = volume(cube, momentsG);
            int db = volume(cube, momentsB);
            double xx = moments[getIndex(cube.r1, cube.g1, cube.b1)]
                    - moments[getIndex(cube.r1, cube.g1, cube.b0)]
                    - moments[getIndex(cube.r1, cube.g0, cube.b1)]
                    + moments[getIndex(cube.r1, cube.g0, cube.b0)]
                    - moments[getIndex(cube.r0, cube.g1, cube.b1)]
                    + moments[getIndex(cube.r0, cube.g1, cube.b0)]
                    + moments[getIndex(cube.r0, cube.g0, cube.b1)]
                    - moments[getIndex(cube.r0, cube.g0, cube.b0)];
            double hyp = (double) dr * dr + (double) dg * dg + (double) db * db;
            int w = volume(cube, weights);
            return w == 0 ? 0.0 : xx - hyp / w;
        }

        /// Evaluates a 3D cumulative moment inside `cube`.
        private static int volume(Box cube, int[] moment) {
            return moment[getIndex(cube.r1, cube.g1, cube.b1)]
                    - moment[getIndex(cube.r1, cube.g1, cube.b0)]
                    - moment[getIndex(cube.r1, cube.g0, cube.b1)]
                    + moment[getIndex(cube.r1, cube.g0, cube.b0)]
                    - moment[getIndex(cube.r0, cube.g1, cube.b1)]
                    + moment[getIndex(cube.r0, cube.g1, cube.b0)]
                    + moment[getIndex(cube.r0, cube.g0, cube.b1)]
                    - moment[getIndex(cube.r0, cube.g0, cube.b0)];
        }

        /// Lower boundary slice moment along one axis.
        private static int bottom(Box cube, int dir, int[] moment) {
            return switch (dir) {
                case 0 -> -moment[getIndex(cube.r0, cube.g1, cube.b1)]
                        + moment[getIndex(cube.r0, cube.g1, cube.b0)]
                        + moment[getIndex(cube.r0, cube.g0, cube.b1)]
                        - moment[getIndex(cube.r0, cube.g0, cube.b0)];
                case 1 -> -moment[getIndex(cube.r1, cube.g0, cube.b1)]
                        + moment[getIndex(cube.r1, cube.g0, cube.b0)]
                        + moment[getIndex(cube.r0, cube.g0, cube.b1)]
                        - moment[getIndex(cube.r0, cube.g0, cube.b0)];
                default -> -moment[getIndex(cube.r1, cube.g1, cube.b0)]
                        + moment[getIndex(cube.r1, cube.g0, cube.b0)]
                        + moment[getIndex(cube.r0, cube.g1, cube.b0)]
                        - moment[getIndex(cube.r0, cube.g0, cube.b0)];
            };
        }

        /// Upper boundary slice moment at split position `position`.
        private static int top(Box cube, int dir, int position, int[] moment) {
            return switch (dir) {
                case 0 -> moment[getIndex(position, cube.g1, cube.b1)]
                        - moment[getIndex(position, cube.g1, cube.b0)]
                        - moment[getIndex(position, cube.g0, cube.b1)]
                        + moment[getIndex(position, cube.g0, cube.b0)];
                case 1 -> moment[getIndex(cube.r1, position, cube.b1)]
                        - moment[getIndex(cube.r1, position, cube.b0)]
                        - moment[getIndex(cube.r0, position, cube.b1)]
                        + moment[getIndex(cube.r0, position, cube.b0)];
                default -> moment[getIndex(cube.r1, cube.g1, position)]
                        - moment[getIndex(cube.r1, cube.g0, position)]
                        - moment[getIndex(cube.r0, cube.g1, position)]
                        + moment[getIndex(cube.r0, cube.g0, position)];
            };
        }

        /// Computes flat index into the 3D histogram array.
        private static int getIndex(int r, int g, int b) {
            return (r << 10) + (r << 6) + r + (g << 5) + g + b;
        }

        /// Mutable axis-aligned histogram box.
        @NotNullByDefault
        private static final class Box {
            /// Lower red bound.
            int r0;
            /// Upper red bound.
            int r1;
            /// Lower green bound.
            int g0;
            /// Upper green bound.
            int g1;
            /// Lower blue bound.
            int b0;
            /// Upper blue bound.
            int b1;
            /// Box volume in histogram cells.
            int vol;
        }

        /// Optimal cut location and gain for one axis.
        @NotNullByDefault
        private record MaximizeResult(int cutLocation, double maximum) {}
    }

    /// Weighted CIE Lab k-means refinement over Wu's initial clusters.
    @NotNullByDefault
    private static final class QuantizerWsmeans {
        /// Maximum k-means refinement iterations.
        private static final int MAX_ITERATIONS = 10;

        /// Static helper only.
        private QuantizerWsmeans() {}

        /// Refines cluster centroids against deduplicated pixel frequencies.
        static Map<Integer, Integer> quantize(int[] inputPixels, int[] startingClusters, int maxColors) {
            Map<Integer, Integer> pixelToCount = new LinkedHashMap<>();
            for (int pixel : inputPixels) {
                pixelToCount.merge(pixel, 1, Integer::sum);
            }
            int pointCount = pixelToCount.size();
            if (pointCount == 0) {
                return Map.of();
            }
            double[][] points = new double[pointCount][3];
            int[] counts = new int[pointCount];
            int idx = 0;
            for (var entry : pixelToCount.entrySet()) {
                points[idx] = ColorMath.labFromARGB(entry.getKey());
                counts[idx] = entry.getValue();
                idx++;
            }

            int clusterCount = Math.min(maxColors, pointCount);
            if (startingClusters.length > 0) {
                clusterCount = Math.min(clusterCount, startingClusters.length);
            }
            double[][] clusters = new double[clusterCount][3];
            if (startingClusters.length > 0) {
                for (int i = 0; i < clusterCount; i++) {
                    clusters[i] = ColorMath.labFromARGB(startingClusters[i]);
                }
            } else {
                var random = new Random(0x42688);
                for (int i = 0; i < clusterCount; i++) {
                    clusters[i] = points[random.nextInt(pointCount)].clone();
                }
            }

            int[] clusterIndices = new int[pointCount];
            int[] pixelCountSums = new int[clusterCount];
            for (int iter = 0; iter < MAX_ITERATIONS; iter++) {
                int moved = 0;
                for (int i = 0; i < pointCount; i++) {
                    int prev = clusterIndices[i];
                    int best = prev;
                    double minDist = distanceSquared(points[i], clusters[prev]);
                    for (int j = 0; j < clusterCount; j++) {
                        double dist = distanceSquared(points[i], clusters[j]);
                        if (dist < minDist) {
                            minDist = dist;
                            best = j;
                        }
                    }
                    if (best != prev) {
                        clusterIndices[i] = best;
                        moved++;
                    }
                }
                if (moved == 0 && iter > 0) {
                    break;
                }
                double[] sumL = new double[clusterCount];
                double[] sumA = new double[clusterCount];
                double[] sumB = new double[clusterCount];
                java.util.Arrays.fill(pixelCountSums, 0);
                for (int i = 0; i < pointCount; i++) {
                    int c = clusterIndices[i];
                    int w = counts[i];
                    pixelCountSums[c] += w;
                    sumL[c] += points[i][0] * w;
                    sumA[c] += points[i][1] * w;
                    sumB[c] += points[i][2] * w;
                }
                for (int j = 0; j < clusterCount; j++) {
                    int w = pixelCountSums[j];
                    if (w == 0) {
                        clusters[j] = new double[]{0.0, 0.0, 0.0};
                    } else {
                        clusters[j][0] = sumL[j] / w;
                        clusters[j][1] = sumA[j] / w;
                        clusters[j][2] = sumB[j] / w;
                    }
                }
            }

            Map<Integer, Integer> result = new LinkedHashMap<>();
            for (int j = 0; j < clusterCount; j++) {
                int count = pixelCountSums[j];
                if (count == 0) continue;
                int argb = ColorMath.argbFromLab(clusters[j][0], clusters[j][1], clusters[j][2]);
                result.merge(argb, count, Integer::sum);
            }
            return result;
        }

        /// Squared Euclidean distance in CIE Lab space.
        private static double distanceSquared(double[] a, double[] b) {
            double dl = a[0] - b[0];
            double da = a[1] - b[1];
            double db = a[2] - b[2];
            return dl * dl + da * da + db * db;
        }
    }
}
