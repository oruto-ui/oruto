# Software rasterizer performance

The CPU and software 3D benchmarks measure complete frames and damaged regions with reused destinations. JMH 1.37 also measures 64 changing gradient ramps per frame and sparse strip integration on already flattened paths. The numbers below are observations on one Windows machine with an Intel Core Ultra 7 265K (20 logical processors), OpenJDK 25.0.3+11-LTS and the Gradle 9.9.4 wrapper. They exclude window presentation, text shaping and platform font discovery.

## Running the JMH suites

Run the suites separately from an otherwise idle checkout. The JMH `parallelism` parameter counts the caller. Use `1` to disable helpers, `4` for a four-lane limit, or `0` to select the default. Leave JMH itself at one benchmark thread.

```powershell
./gradlew :oruto-benchmarks:runBenchmarks '-PjmhArgs=CpuRendererBenchmark|CpuWorkloadBenchmark|Software3dBenchmark -p parallelism=1,4 -wi 2 -w 1s -i 3 -r 1s -f 1 -prof gc' --configuration-cache
./gradlew :oruto-benchmarks:runBenchmarks '-PjmhArgs=CpuGradientBenchmark|SparseStripBenchmark -wi 2 -w 1s -i 3 -r 1s -f 1 -prof gc' --configuration-cache
./gradlew check --configuration-cache
```

These short runs are useful for screening. Increase warmup, measurement time and fork count to resolve small differences. Check the units in each JMH table and use `gc.alloc.rate.norm` to spot allocation changes. A small nonzero estimate can include harness activity.

## Baseline comparison

A local driver, separate from JMH, ran the same fixtures against `4f34be3` and `539a696`. The old Java sources were compiled under a separate package prefix, with only benchmark adapters for the missing parallelism and glyph cache APIs. Each version owned its scene, renderer and target in one JVM (`-Xms512m -Xmx1400m`). The old renderer was serial. The new renderer used its default limit of four lanes. These figures include the combined effect of algorithm changes, retained state and worker threads. Bicubic workloads are excluded because the baseline used bilinear sampling for that mode.

Three independent JVM runs each used 15 warmup pairs and 21 timed pairs per workload, alternating which renderer ran first. Each side rendered one frame per pair, except for the single-card partial update, which used 16. Each run produced a median time per renderer and a median of the paired speedup ratios. The table reports the median of each statistic across runs. The range shows the lowest and highest run-level speedups. A median speedup can differ from the ratio of the two displayed times.

| Workload | Before (ms) | After (ms) | Speedup | Range across runs |
| --- | ---: | ---: | ---: | ---: |
| renderUiCards1080p | 111.5400 | 13.4591 | 8.09× | 7.58–8.55× |
| renderVectorPaths1080p | 75.7655 | 2.2418 | 33.53× | 30.16–33.99× |
| renderPartialDamage4k | 2.2297 | 0.4583 | 4.86× | 4.58–5.42× |
| renderUiCards1080pOffHeap | 88.8114 | 11.7895 | 7.41× | 7.05–7.60× |
| coveredPage | 143.2353 | 1.1050 | 131.38× | 130.20–151.65× |
| translatedIcons | 26.3309 | 1.4281 | 17.27× | 16.71–17.59× |
| crowdedIcons | 36.7623 | 10.8846 | 3.47× | 3.33–3.50× |
| triangleGrid | 17.9077 | 2.9360 | 6.13× | 5.94–6.52× |
| textPage | 29.1143 | 1.1674 | 24.17× | 22.10–25.67× |
| textPageUncached | 26.8163 | 15.6644 | 1.73× | 1.72–1.82× |
| caretDamage4k | 119.2866 | 0.0630 | 1929.90× | 1806.54–1942.93× |
| filteredCaretDamage4k (distant) | 116.0635 | 0.0749 | 1615.68× | 1600.30–1641.63× |
| filteredCaretDamage4k (nearby) | 141.2248 | 2.2737 | 62.23× | 57.38–63.87× |
| localGlass | 1049.0707 | 4.6412 | 234.75× | 213.40–259.64× |
| localBlur | 76.1002 | 2.2012 | 33.55× | 32.90–36.61× |
| uniformOverlays | 16.6990 | 0.2567 | 67.88× | 58.31–69.92× |
| gradientOverlays | 21.6318 | 1.6472 | 13.66× | 12.64–14.14× |
| alignedImage | 41.1760 | 2.2472 | 19.70× | 17.19–21.97× |
| rotatedImage | 44.4793 | 2.2204 | 20.78× | 19.65–21.49× |
| scaledImage | 289.1734 | 10.9203 | 26.78× | 25.96–27.54× |
| animatedGradients | 14.4122 | 1.5612 | 9.86× | 8.45–11.13× |
| litSphere | 20.0246 | 2.4031 | 8.51× | 8.35–8.60× |
| denseSphere | 27.7852 | 3.1361 | 9.16× | 9.14–9.71× |
| movingSphere | 30.2949 | 5.2270 | 6.04× | 5.73–6.33× |
| movingUnlit | 36.3130 | 7.2189 | 5.10× | 4.80–5.13× |
| movingNodes | 19.9117 | 2.8755 | 6.70× | 6.58–7.01× |
| diagonalStrips | 13.9061 | 1.9145 | 7.49× | 6.94–7.54× |
| texturedSphere | 22.2245 | 3.2372 | 6.95× | 6.86–7.08× |
| offscreenSphere | 6.2742 | 0.4196 | 16.05× | 14.83–17.62× |
| opaqueLayers | 103.2050 | 3.1680 | 33.08× | 31.87–33.70× |
| translucentLayers | 102.9045 | 12.7761 | 8.13× | 7.78–8.25× |

The largest gains depend on what a frame can skip.

* `caretDamage4k` moves a 2 × 18 caret over nine pages of text. Its 5 × 18 logical damage touches two tiles. A full redraw confirmed 46 changed pixels per transition. A distant lens can remain untouched. A nearby lens expands logical damage to 184 × 96 and changes 196 pixels. The partial results matched fresh redraws in both cases.
* `localGlass` and `localBlur` draw two disjoint 236 × 88 effects over a patterned 1280 × 720 background. Sampling requirements propagate backward from the affected output tiles. Overlapping filters and full-screen blur can require much more work.
* `textPage` reuses 3,600 synthetic glyph instances with 26 outline IDs and four phases. `textPageUncached` exercises the same page without a stable font identity.
* `translatedIcons` draws the same path at 1,590 positions. The 3,600 positions in `crowdedIcons` exceed the path cache capacity.
* The 800 × 600 sphere tests separate scene reuse from pose changes. The moving variants include projection and binning on each frame. `movingNodes` alternates the transforms of 1,024 cubes sharing one mesh and material. The eight opaque slabs have disjoint depth ranges. Translucent draws preserve back-to-front order.

## Scaling and allocations

A separate run compared one lane with up to four on the same build. Each workload used 22 warmup pairs and 29 timed pairs with the same alternating order. The table shows a selection of the timings, median paired ratios and the middle half of the ratios. The times can differ from those in the baseline comparison. In software 3D, enabling helpers also enables tile rejection. It can skip much of the bounding rectangle of a thin diagonal, so the gain can exceed the thread count.

| Workload | One lane (ms) | Up to four (ms) | Speedup | Q1–Q3 |
| --- | ---: | ---: | ---: | ---: |
| renderUiCards1080p | 44.3461 | 11.0936 | 3.95× | 3.82–4.33× |
| renderUiCards1080pOffHeap | 42.6374 | 12.2233 | 3.48× | 3.39–3.64× |
| renderVectorPaths1080p | 8.7504 | 2.6745 | 3.79× | 2.84–4.49× |
| textPage | 3.4004 | 1.0349 | 3.32× | 3.03–3.55× |
| textPageUncached | 15.5496 | 12.9361 | 1.21× | 1.18–1.22× |
| caretDamage4k | 0.0223 | 0.0217 | 1.01× | 0.99–1.08× |
| filteredCaretDamage4k (nearby) | 2.1220 | 1.8945 | 1.06× | 0.95–1.27× |
| localGlass | 12.9032 | 4.3242 | 2.98× | 2.91–3.05× |
| localBlur | 8.3109 | 2.2386 | 3.70× | 3.50–3.90× |
| scaledImage | 45.2114 | 11.5193 | 3.94× | 3.91–3.96× |
| cubicImage | 83.9196 | 21.0582 | 3.98× | 3.95–4.03× |
| thumbnailImage | 10.2206 | 2.6927 | 3.84× | 3.71–3.96× |
| denseSphere | 9.8029 | 2.7372 | 3.58× | 3.49–3.73× |
| movingSphere | 10.8132 | 4.2927 | 2.50× | 2.42–2.57× |
| movingNodes | 5.9747 | 2.3067 | 2.59× | 2.48–2.69× |
| diagonalStrips | 19.2443 | 1.6939 | 11.31× | 10.96–11.85× |
| opaqueLayers | 10.4226 | 2.8224 | 3.76× | 3.65–3.86× |
| translucentLayers | 43.1781 | 11.2752 | 3.84× | 3.80–3.90× |

Frames from both configurations matched byte for byte across all 33 workloads, including both bicubic cases, for 229,488,640 bytes compared. Small dirty regions can stay on the caller. Heavy reductions can benefit even at thumbnail dimensions. The `thumbnailImage` fixture reduces a 1920 × 1080 source to 128 × 72. In a separate 41-pair trial, a 3840 × 2160 source at the same output size took 43.86 ms before scheduling those tiles independently and 11.14 ms afterwards.

A separate allocation check used `ThreadMXBean` after 45 warmup frames. Across two batches of 30 draws per workload, all three helper threads allocated zero measured heap bytes. The caller allocated 32 bytes per draw on `movingSphere`, `movingUnlit` and `movingNodes` and zero on the other 30 workloads. Changing the scene snapshot replaces one weak reference. Changes to cameras, lights, materials or buffer capacities can allocate more.

## Behavior and limits

* Both renderers are synchronous. Use separate instances for concurrent callers. `new CpuRenderer(1)` and `new Software3dRasterizer(1)` confine work to the caller. The defaults allow up to four lanes, including the caller. Explicit counts are positive and capped at eight. The shared pool lends only idle workers.
* CPU rendering normally needs 64 selected 32 × 32 tiles to dispatch helpers. For bicubic reductions from at least 65,536 source pixels to at most a quarter of the area, two output tiles can suffice. Neighboring filtered tiles share sampling work when their reach matches. The renderer indexes up to 16 windows directly and searches tiles for larger sets.
* Confined sources and sources that overlap the destination require serial reads. Caller-confined output can use a staging buffer for up to 32 MiB of selected output. Larger confined writes stay on the caller.
* Use a stable `GlyphOutlineResolver.glyphCacheKey()` only for outlines and hinting data invariant under integer translations. Replace the token when a face changes. Glyph masks retain up to 2,048 entries and 8 MiB of sample storage. Path coverage retains up to 2,048 entries and 131,072 strip descriptors. `CpuRenderer.trimScratchMemory()` drops retained workspaces.
* Blending uses premultiplied linear light. For a premultiplied sRGB destination the renderer associates the encoded channels with alpha. Paints with matching stops and interpolation share a 1,025-sample ramp. Guarded conversion falls back to the reference calculation near uncertain rounding boundaries.
* Bilinear and nearest sampling keep their existing footprints. Bicubic sampling now uses Catmull–Rom reconstruction in premultiplied linear light, with area prefiltering on axes reduced by at least 2×.
* Software 3D bins eligible projected triangles into ordered 64 × 64 tiles. Adjacent instances sharing a small mesh and material can share a pass of up to 65,536 indices. Draws requiring near clipping or exceeding the tile reference budget can use the streaming path. Opaque reordering is limited to separated ranges with compatible depth testing and writes. Common Blinn–Phong exponents use repeated squaring. Other exponents keep the original power function.

## Accuracy checks

Each run compared one additional frame per workload after timing. In 28 of the 31 workloads, corresponding channels differed by at most one 8-bit code. Three cases required independent checks.

* On the vector wall, 2,292 channels differed by more than one. Integrating 8,192 horizontal slices per pixel across the 786 affected pixels independently reproduced all 2,292 new values. The old integrator overfilled overlapping dashed edges and missed the reference by more than one in 2,160 channels. Changes to stroke geometry shifted 132 channels by two.
* On the moving cube grid, one pixel fell exactly on the shared edge between the top and left faces. An independent scanline calculation on the projected quads assigned the sample to the top face under the top-left rule. Both new poses matched all 960,000 reference pixels.
* On translucent slabs, the original output had 380 incorrect alpha samples and 22,344 RGB samples greater than alpha. Independently projecting each front face and compositing quantized layers in linear light reproduced all 1,920,000 output bytes for each of the new opaque and translucent frames. The tests cover shared diagonal ownership and sRGB association.

For the backdrop indexing change, 5,000 random partial redraws matched the preceding implementation in all 1,096,860,000 bytes. Direct and cached glyphs now use the same fractional grid. Enabling the cache preserved all 871,069,440 bytes in two synthetic comparisons with varied positions, layouts, scales and paints. This changes edge rounding for some previously uncached glyphs.

A curve tolerance sweep against a 0.0001-pixel reference measured 4,608,000 coverage samples per setting. Maximum byte errors were 1 at 0.003 pixels, 18 at 0.05 and 34 at 0.1. The default stays at 0.003. Sparse integration keeps double precision. In a single-lane comparison, storing all RGBA channels in separate planes took local glass from 15.13 ms to 20.17 ms. The renderer uses planes selectively for repeated full-tile tints.
