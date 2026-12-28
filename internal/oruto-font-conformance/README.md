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
| `oruto.conformance.harfbuzzDir` | Load a local tree of UTF-8 `.tests` files, resolving each font relative to its file |
| `oruto.conformance.reportDir` | Override the output directory |
| `oruto.conformance.seed` | Set the valid-input sampling seed, default 810025 |
| `oruto.conformance.fuzzIterations` | Set the number of valid-input samples, default 250 |

Use trusted local fonts for native comparisons. External fonts remain outside
the packaged resources. The report probes each variable axis at a non-default
endpoint while holding the other axes at their defaults.

## Interpreting results

FreeType reads the same decoded SFNT or TTC as Oruto. WOFF decoding is shared.
Each font contributes design metrics, mapped Unicode scalars, advances,
contour counts, control bounds and unhinted grayscale coverage. The coverage
gate uses per-glyph PSNR over the union of both ink boxes plus a one-pixel
fringe. FreeType oversampling is enabled for exact duplicate contours, which
can coincide only at certain variation coordinates. The scorecard counts
glyphs rendered with the overlap flag. Low-DPI rows are diagnostic. The x-height column measures the upper
edge of a mapped lowercase x.

Frozen numeric shaping cases and deterministic valid-input checks run without
native libraries. The live comparison uses HarfBuzz OpenType functions.
The Mongolian vertical case checks per-glyph origins synthesized in the
absence of explicit vertical metrics.
Unsupported options and Apple AAT cases have separate verdicts.

The portable sweep compares both font-opening APIs and fresh versus reused
layout workspaces. It does not mutate fonts or test malformed input.
