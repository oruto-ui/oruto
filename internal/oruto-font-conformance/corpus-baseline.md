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
| CFF native glyphs at each size | 6,050,376 | 9,524 | 0 |
| Bundled HarfBuzz cases | 57 | 0 | — |
| Synthetic HarfBuzz cases | 52 | 0 | — |

All 52 unhinted failures were 32 px grayscale comparisons below 26 dB. Nirmala accounted for 34, Bahnschrift for 17 and Source Han Sans SC Light for one. A winding scan detected overlapping ink in all 51 TrueType cases. The remaining CFF glyph (63139) has one small cubic contour. All 52 met the same threshold with an oversampled FreeType reference. The table retains the original failures.

TrueType fell back for four Noto Sans Mongolian glyphs at each size. Fallbacks are excluded from fitted point comparisons and included in raster measurements.

CFF smooth fitting preserves horizontal coordinates. The comparison covers both axes, contour boundaries and point types. All 102 face and size combinations showed fewer differing outlines and lower grayscale and LCD error. The MSE figures below are unweighted means across those combinations.

| Native CFF measurement | Before | After |
|---|---:|---:|
| Differing outlines | 6,040,515 | 9,524 |
| Of these, topology differences | 309,719 | 1,274 |
| Grayscale MSE | 2,821.446 | 13.781 |
| LCD MSE | 2,808.474 | 42.952 |

At 10, 12 and 14 px, 7,376 outlines still differ. These sizes account for 77.4% of the remaining differences. Passing the outline tolerance does not imply identical raster coverage. The [LIGHT comparison](light-hinting.md) measures automatic fitting separately.

Shaping checks require identical glyph IDs and clusters with a one-design-unit position tolerance. This run used no external HarfBuzz test directory.

Seed 810025 completed 10,000 valid-input iterations and 195,540 glyph comparisons on unchanged bundled fonts. This result covers consistency only.
