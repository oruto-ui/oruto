# Font conformance

Run `./gradlew :oruto-font-conformance:test --configuration-cache` for the
bundled checks. The internal classpath includes package-level adapters for the
decoded font bytes and the shaping buffer. No adapter is published.

Run `./gradlew :oruto-font-conformance:runFontConformanceReport --configuration-cache`
for `build/reports/conformance/scorecard.md` under this project. The report
records differences without failing on external results. The tests enforce the
bundled expectations. Paths passed with `-P` resolve from the repository root.

| Property | Effect |
|---|---|
| `oruto.conformance.fontDir` | Include a local font or recursively scan a directory |
| `oruto.conformance.systemFonts=true` | Add system font directories |
| `oruto.conformance.fontFilter` | Filter external file names by a case-insensitive regular expression |
| `oruto.conformance.maxFonts` | Limit external files, preferring representative families and cubic designs |
| `oruto.conformance.workers` | Report workers for external files, 1–16, default up to 4 |
| `oruto.conformance.harfbuzzDir` | Load a local tree of UTF-8 `.tests` files, resolving each font relative to its file |
| `oruto.conformance.reportDir` | Override the output directory |
| `oruto.conformance.seed` | Set the valid-input sampling seed, default 810025 |
| `oruto.conformance.fuzzIterations` | Set the number of valid-input samples, default 250 |

Use trusted local fonts for native comparisons. External fonts remain outside
the packaged resources. The report probes each variable axis at a non-default
endpoint and also checks a distinct non-default named design when available.
For example, use `-Poruto.conformance.systemFonts=true -Poruto.conformance.maxFonts=40`
for a bounded local report. Each selected collection contributes all its faces.

## Interpreting results

FreeType reads the same decoded SFNT or TTC as Oruto. WOFF decoding is shared.
Each font contributes design metrics, mapped Unicode scalars, advances,
contour counts, control bounds and unhinted grayscale coverage. The coverage
gate uses per-glyph PSNR over the union of both ink boxes plus a one-pixel
fringe. FreeType oversampling is enabled for exact duplicate contours with
at least three points. Some contours coincide only at certain variation
coordinates. The scorecard counts glyphs rendered with the overlap flag.
Low-DPI rows are diagnostic. The x-height column measures the upper edge
of a mapped lowercase x.

The 32 px unhinted comparison aligns the design pen with FreeType's scaled
left phantom point for TrueType. Both unhinted and LIGHT comparisons measure
visible ink edges on both sides, ignoring transparent bitmap padding.
LIGHT requests `AUTO_LIGHT` directly for both outlines and grayscale masks.
For CFF the scorecard also counts glyphs with any point, curve tag or contour
endpoint mismatch against the original FreeType LIGHT outline. TrueType uses
automatic vertical fitting.

Native gray and LCD errors include both whole-glyph and component fallbacks.
The fitted peak excludes glyphs with either kind of fallback. Bundled tests
require byte-exact unhinted grayscale and native grayscale and LCD masks,
including fallback samples.

A synthetic CFF test checks exact native coordinates and contour endpoints
at all six sizes. It distinguishes a curve that returns to its start from one
whose endpoint coincides with the start only on the device grid.

Frozen numeric shaping cases and deterministic valid-input checks run without
native libraries. The live comparison uses HarfBuzz OpenType functions.
Synthetic OpenType tests pass identical in-memory fonts to both shapers.
Cases marked `--remove-default-ignorables` request HarfBuzz's control removal
policy for comparison with visible Oruto runs. The RTL adapter converts
non-joiner ownership from logical caret intervals to visual clusters.
Unsupported options and Apple AAT cases have separate verdicts.

The portable sweep compares both font-opening APIs and fresh versus reused
layout workspaces. It does not mutate fonts or test malformed input.

## Fauntlet command-level comparison

Run `./gradlew :oruto-font-conformance:runFauntlet --args="compare-glyphs ..." --configuration-cache`
to compare regularized path commands (`MoveTo`, `LineTo`, `QuadTo`, `CurveTo`)
and horizontal advance widths against FreeType across fractional sizes
(`[0, 8, 16, 24.8, 50, 72, 113, 144]`), normalized F2Dot14 variation
coordinates (`[-1.0, -0.32, 0.0, 0.42, 1.0]`), and explicit hinting engine
and target combinations.

| Option | Effect |
|---|---|
| `--print-paths` | Print each font path before comparing it |
| `--print-instances` | Print each face size, variation tuple, and hinting mode |
| `--hinting-engine` | `none`, `interpreter`, `auto`, or `all` |
| `--hinting-target` | `normal`, `light`, `lcd`, `vertical-lcd`, `mono`, or `all` |
| `--exit-on-fail` | Stop after the first outline mismatch, advance mismatch, or error |
| `--ppem` | Comma-separated ppem sizes (`0` selects unscaled design units) |
| `--coords` | Comma-separated normalized coordinates in `[-1, 1]` |
| `--workers` | Parallel worker count for file arguments |

Positional arguments accept literal files, directories, and glob patterns
(`*`, `?`, `**`, `[...]`) resolved from the repository root. Non-scalable
bitmap-only faces are skipped, tricky fonts follow FreeType's forced native
hinting path, and `Handjet` is skipped under the `auto` engine. Raw standalone
`.cff` and PostScript Type 1 `.pfa`/`.pfb` files are outside `oruto-font`'s
SFNT/TTC/WOFF1/WOFF2 scope and are skipped with a warning.
