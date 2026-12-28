# Windows font corpus baseline

The 2026-12-28 run used 40 installed font files plus bundled fixtures. Collections and variable designs brought the total to 69 face and design combinations. All files loaded. Installed font sets vary across machines.

```powershell
./gradlew :oruto-font-conformance:runFontConformanceReport "-Poruto.conformance.systemFonts=true" "-Poruto.conformance.maxFonts=40" "-Poruto.conformance.fuzzIterations=10000" "-Poruto.conformance.workers=10" --configuration-cache
```

The task writes per-face measurements to `build/reports/conformance/scorecard.md`. Native measurements cover 10, 12, 14, 16, 20 and 24 px. A fitted outline differs if its topology changes or a point or control bound differs by more than 1/32 px.

| Comparison | Samples | Differences | Fallbacks |
|---|---:|---:|---:|
| FreeType unhinted checks | 7,438,013 | 52 | — |
| TrueType v40 glyphs at each size | 3,265,524 | 0 | 24 |
| CFF native glyphs at each size | 6,050,376 | 0 | 0 |
| Bundled HarfBuzz cases | 57 | 0 | — |
| Synthetic HarfBuzz cases | 52 | 0 | — |

All 52 unhinted failures were 32 px grayscale comparisons below 26 dB. Nirmala accounted for 34, Bahnschrift for 17 and Source Han Sans SC Light for one. A winding scan detected overlapping ink in all 51 TrueType cases. The remaining CFF glyph (63139) has one small cubic contour. All 52 met the same threshold with an oversampled FreeType reference. The table retains the original failures.

## Native coverage

All 9,315,876 fitted samples matched the FreeType grayscale and horizontal LCD masks byte for byte at the tested origins. The largest fitted pixel error was zero in all 360 face and size rows. TrueType points and control bounds matched exactly. The largest CFF point and control bound differences were both 0.01561 px before rasterization.

| Native comparison | Rows | Previous gray MSE | Current gray MSE | Previous LCD MSE | Current LCD MSE |
|---|---:|---:|---:|---:|---:|
| TrueType v40 | 258 | 7.017671 | 0.003205 | 31.618779 | 0.003075 |
| CFF1/CFF2 | 102 | 13.940127 | 0 | 43.116873 | 0 |

The table averages per-row MSE with equal weight. Previous values use the three-decimal rows from `af3653f3`. Both metrics include fallbacks. Only Noto Sans Mongolian had nonzero raster errors, with a peak of 233 at 12 px. Glyphs 3477 and 3493 execute a CALL with an empty stack. They and their composite parents 3618 and 3620 fall back to unhinted outlines at each size. The fitted comparisons exclude all 24 fallbacks.

The reference enables overlap sampling for identical contours that can enclose ink. Retraced two-point segments no longer trigger this override. With the original FreeType flags, Noto Serif CJK SC Medium glyph 61784 at 10 px matches in both modes.

CFF smooth fitting keeps stem edges ordered and preserves the original interpolation slope after a second alignment pass. An interior point can move past the next edge. Horizontal scale rounding previously brought the last three wide glyphs within the outline tolerance. Rounding blue-zone edges and signed displacements separately resolved the remaining fitted pixel differences. Layout advances are unchanged.

The [LIGHT comparison](light-hinting.md) measures automatic fitting separately.

## Shaping and consistency

Shaping checks require identical glyph IDs and clusters with a one-design-unit position tolerance. This run used no external HarfBuzz test directory.

Seed 810025 completed 10,000 valid-input iterations and 195,540 glyph comparisons on unchanged bundled fonts. This result covers consistency only.
