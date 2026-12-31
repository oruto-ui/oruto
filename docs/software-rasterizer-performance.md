# Software Rasterizer Performance

`oruto-benchmarks` provides JMH suites covering full-frame and partial-damage CPU 2D rendering (`CPURenderer`), software 3D Z-buffer rendering (`Software3DRasterizer`), dynamic gradient ramps, and sparse strip integration. All rasterizer benchmarks reuse destination storage and exclude window presentation, text shaping, and platform font discovery.

---

## 1. Running the JMH Suites

Run the suites separately on an otherwise idle checkout. Keep JMH at one benchmark thread; the `parallelism` parameter controls the renderer's own lane limit (including the caller): `1` confines work to the caller, `4` caps at four lanes, and `0` uses the default.

```powershell
./gradlew :oruto-benchmarks:runBenchmarks '-PjmhArgs=CPURendererBenchmark|CPUWorkloadBenchmark|Software3DBenchmark -p parallelism=1,4 -wi 2 -w 1s -i 3 -r 1s -f 1 -prof gc' --configuration-cache
./gradlew :oruto-benchmarks:runBenchmarks '-PjmhArgs=CPUGradientBenchmark|SparseStripBenchmark|ChartStrokeBenchmark -wi 2 -w 1s -i 3 -r 1s -f 1 -prof gc' --configuration-cache
./gradlew check --configuration-cache
```

Increase warmup, measurement time, and fork count when comparing small changes. Use `-prof gc` (`gc.alloc.rate.norm`) to catch unexpected allocations; small nonzero numbers may reflect JMH harness overhead.

### Benchmark Suites

| Suite | Coverage |
| :--- | :--- |
| `CPURendererBenchmark` | 1080p UI card walls (heap and off-heap `Arena`), 1080p dashed vector paths, and 4K partial-damage updates |
| `CPUWorkloadBenchmark` | Occlusion culling, cached vs. uncached text pages, 4K caret damage (plain and with distant/nearby optical glass), local blur/glass, translated vs. cache-overflow vector icons, indexed triangle meshes, image sampling (aligned, rotated, scaled, bicubic, thumbnail), overlays, and alternating gradients |
| `Software3DBenchmark` | Lit/unlit spheres (static and moving), 1,024 moving cube instances, diagonal strips (empty-tile rejection), textured sphere, offscreen culling, and opaque/translucent slab stacks |
| `CPUGradientBenchmark` | 64 changing gradient ramps per frame across `SRGB`, `LINEAR_SRGB`, and `OKLAB` interpolation |
| `SparseStripBenchmark` | Direct strip binning, winding resolution, and area integration on small contours, dense cubic paths, and self-intersecting polygons |
| `ChartStrokeBenchmark` | Uncached sparse strip rasterization of high-frequency decimated telemetry strokes (`horizontal`, `vertical`, `small`) |

(`oruto-benchmarks` also includes `IncrementalCommitBenchmark` for retained UI commit latency.)

### End-to-End Real-World Render Benchmark (`:examples:benchmark`)

While `oruto-benchmarks` isolates individual rasterizer and commit microbenchmarks under JMH, `:examples:benchmark` exercises the full frame pipeline end-to-end across `UIRuntime`, text shaping and glyph-atlas churn, `SceneProjector`, `SceneBatcher`, `CPURenderer`, all GPU backends, swapchain presentation, `DisplayList.diffDamage` partial damage ratios, compositor-only zero-commit motion, and idle zero-wakeup audits:

```powershell
# Interactive windowed suite on best available backend
./gradlew :examples:benchmark:run

# Deterministic headless CI run with JSON / Markdown reports and baseline diffing
./gradlew :examples:benchmark:run --args="--headless --size=1280x720 --report=bench.json --markdown=bench.md"
./gradlew :examples:benchmark:run --args="--headless --scenes=sdf_cards_opaque,sweep_chart_telemetry --baseline=bench.json --regression-threshold=10"
```

---

## 2. Parallelism, Caching, and Operational Limits

### Threading, Dispatch, and Region Streaming

- **Synchronous Instances**: Neither `CPURenderer` nor `Software3DRasterizer` is safe for concurrent calls on the same instance; create one instance per concurrent caller.
- **Lane Limits**: `new CPURenderer(1)` and `new Software3DRasterizer(1)` confine all work to the caller. Default constructors allow up to **4** lanes (including the caller); explicit positive counts are capped at **8**. The shared `RasterWorkers` pool lends only idle helpers.
- **CPU 2D Dispatch Thresholds**: Parallel tile dispatch requires at least **64** selected 32 × 32 tiles, or **2** output tiles for bicubic reductions from at least **65,536** source pixels to at most one quarter of the source area.
- **Backdrop Windows**: Neighboring filtered tiles share sampling work when their sampling reach matches; up to **16** backdrop windows are indexed directly before falling back to tile search.
- **Confined & Overlapping Buffers**: Confined source segments and sources overlapping the destination require serial reads. Caller-confined output targets use a staging buffer for up to **32 MiB** of selected output; larger confined writes remain on the caller.
- **Region Streaming & Damage Coalescing**: `SoftwareRegionSession` streams flattened frames into bounded transfer leases (`RGBA8_UNORM`, `BGRA8_UNORM`, `RGB565`, `L8_UNORM` with optional dithering), coalescing nearby `IntDamageRegion` tiles within the host's overhead and region limits to reduce transfer calls.

### CPU 2D Caches and Scratch Memory

- **Glyph Mask Cache**: Opt in by returning a stable token from `GlyphOutlineResolver.glyphCacheKey()` when outlines and hinting blue zones are invariant under integer translations (replace the token before mutating a face under the same ID). Retains up to **2,048** entries and **8 MiB** of sample storage (**4,096** bytes max per cached mask).
- **Path Coverage Cache**: Retains up to **2,048** immutable path/stroke/transform entries and **131,072** strip descriptors.
- **Reclaiming Scratch Storage**: Call `CPURenderer.trimScratchMemory()` between rendering sessions to release retained tile pipelines and scratch arrays while preserving `configureText(...)` settings.

### Software 3D Binning and Batching

- **Tile Bins**: Eligible projected triangles are binned into paint-ordered **64 × 64** pixel tiles (enabling parallel rendering at ≥65,536 pixels and rejecting empty tiles on thin diagonal geometry).
- **Instance Batching & Streaming Fallback**: Adjacent instances sharing a small mesh and material share one binned pass up to **65,536** combined indices. Draws requiring near-plane clipping or exceeding the tile reference budget fall back to the streaming rasterizer.
- **Ordering & Shading**: Opaque front-to-back reordering applies only to depth-separated ranges with compatible depth test/write states; translucent draws preserve back-to-front order. Blinn–Phong exponents `8`, `16`, `32`, and `64` use repeated squaring; other exponents use the general power function.

---

## 3. Precision, Determinism, and Steady-State Expectations

- **Color & Blending**: Compositing runs in premultiplied linear light; premultiplied sRGB destinations associate encoded channels with alpha. Matching gradient stops and interpolation share a **1,025**-sample ramp with guarded fallback near uncertain rounding boundaries.
- **Image Sampling**: Nearest and bilinear sampling preserve standard footprints. Bicubic sampling uses Catmull–Rom reconstruction in premultiplied linear light with area prefiltering on axes reduced by at least 2×.
- **Geometry & Text Precision**: Curve flattening defaults to **0.003** pixels and sparse strip integration runs in double precision. Direct and cached glyphs share the same fractional grid. Software 3D enforces the top-left rule on shared projected edges.
- **Multi-Lane Determinism**: Single-lane and multi-lane configurations produce byte-identical output across all 2D and 3D workloads.
- **Scaling & Allocations**: Full-frame 2D and 3D workloads scale close to the active lane count (up to 4 lanes by default), while small partial-damage updates stay on the caller without dispatch overhead. After warmup, helper threads allocate **0 B** per frame; the caller allocates **0 B** on steady scenes (~32 B in `Software3DRasterizer` when swapping `Scene3D` snapshots).
