# Font Conformance Suite

Run `./gradlew :oruto-font-conformance:test --configuration-cache` to execute the bundled conformance checks. This internal project uses unpublished package-level adapters to inspect decoded font bytes and shaping buffers against native FreeType and HarfBuzz references.

Run `./gradlew :oruto-font-conformance:runFontConformanceReport --configuration-cache` to generate `build/reports/conformance/scorecard.md`. The report records differences without failing on external fonts, while `:test` enforces bundled expectations. Paths passed via `-P` resolve from the repository root.

| Property | Effect |
| :--- | :--- |
| `oruto.conformance.fontDir` | Include a local font file or recursively scan a directory |
| `oruto.conformance.systemFonts=true` | Scan installed system font directories |
| `oruto.conformance.fontFilter` | Filter external file names with a case-insensitive regex |
| `oruto.conformance.maxFonts` | Cap external font files, preferring representative families and cubic designs |
| `oruto.conformance.workers` | Worker count for external fonts (`1`–`16`, default up to `4`) |
| `oruto.conformance.harfbuzzDir` | Load a local tree of UTF-8 `.tests` files (fonts resolved relative to each file) |
| `oruto.conformance.reportDir` | Override the report output directory |
| `oruto.conformance.seed` | Valid-input sampling seed (default `810025`) |
| `oruto.conformance.fuzzIterations` | Valid-input sample count (default `250`) |

Only point native comparisons at trusted local fonts; external fonts are never packaged. For variable fonts, the report probes each axis at a non-default endpoint and checks a distinct named instance when present. For a bounded local run, use `-Poruto.conformance.systemFonts=true -Poruto.conformance.maxFonts=40` (collections contribute all of their faces).

## Interpreting Results

- **Outlines and unhinted coverage**: FreeType reads the same decoded SFNT/TTC bytes as Oruto (sharing WOFF decoding). Each font contributes design metrics, Unicode mappings, advances, contour counts, control bounds, and 32 px unhinted grayscale coverage (aligning TrueType's design pen with FreeType's scaled left phantom point). The coverage gate computes per-glyph PSNR over the union of visible ink boxes plus a 1 px fringe, ignoring transparent padding. FreeType oversampling is enabled for exact duplicate contours with ≥ 3 points (tracked by the overlap count). Low-DPI rows are diagnostic, and the x-height column measures the top edge of lowercase `x`.
- **Light and native hinting**: `LIGHT` requests `AUTO_LIGHT` for both outlines and grayscale masks, using native CFF fitting (counting any point, curve-tag, or contour-endpoint mismatch against FreeType) and automatic vertical fitting for TrueType. Native grayscale and LCD error totals include whole-glyph and component fallbacks, while the fitted peak excludes fallbacks. Bundled tests require byte-exact unhinted grayscale, native grayscale, and native LCD masks (including fallback cases), and a synthetic CFF test verifies exact device coordinates and contour closure across six sizes.
- **Shaping and consistency**: Frozen numeric cases and deterministic valid-input checks run without native libraries; live comparisons invoke HarfBuzz OpenType shaping on identical in-memory fonts. Cases marked `--remove-default-ignorables` align HarfBuzz's control-character removal with Oruto's visible runs, the RTL adapter maps non-joiner ownership from logical carets to visual clusters, and unsupported options or Apple AAT cases receive separate verdicts. The portable sweep compares both font-opening APIs and fresh vs. reused layout workspaces without mutating fonts.

## Fauntlet Command-Level Comparison

Run `./gradlew :oruto-font-conformance:runFauntlet --args="compare-glyphs ..." --configuration-cache` to compare regularized path commands (`MoveTo`, `LineTo`, `QuadTo`, `CurveTo`) and horizontal advances against FreeType across fractional sizes (`[0, 8, 16, 24.8, 50, 72, 113, 144]`), normalized F2Dot14 variation coordinates (`[-1.0, -0.32, 0.0, 0.42, 1.0]`), and explicit hinting engine/target combinations.

| Option | Effect |
| :--- | :--- |
| `--print-paths` | Print each font path before comparing it |
| `--print-instances` | Print each face size, variation tuple, and hinting mode |
| `--hinting-engine` | `none`, `interpreter`, `auto`, or `all` |
| `--hinting-target` | `normal`, `light`, `lcd`, `vertical-lcd`, `mono`, or `all` |
| `--exit-on-fail` | Stop on the first outline mismatch, advance mismatch, or error |
| `--ppem` | Comma-separated ppem sizes (`0` selects unscaled design units) |
| `--coords` | Comma-separated normalized coordinates in `[-1, 1]` |
| `--workers` | Parallel worker count for file arguments |

Positional arguments accept literal files, directories, and glob patterns (`*`, `?`, `**`, `[...]`) resolved from the repository root. Non-scalable bitmap-only faces are skipped, tricky fonts follow FreeType's forced native hinting path, and `Handjet` is skipped under `auto`. Raw `.cff` and PostScript Type 1 (`.pfa`/`.pfb`) files fall outside `oruto-font`'s SFNT/TTC/WOFF1/WOFF2 scope and are skipped with a warning.
