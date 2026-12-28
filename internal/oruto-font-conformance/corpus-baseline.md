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
| CFF native glyphs at each size | 6,050,376 | 6,040,515 | 0 |
| Bundled HarfBuzz cases | 57 | 0 | — |
| Synthetic HarfBuzz cases | 52 | 0 | — |

All 52 unhinted failures were 32 px grayscale comparisons below 26 dB. Nirmala accounted for 34, Bahnschrift for 17 and Source Han Sans SC Light for one. A winding scan detected overlapping ink in all 51 TrueType cases. The remaining CFF glyph (63139) has one small cubic contour. All 52 met the same threshold with an oversampled FreeType reference. The table retains the original failures.

TrueType fell back for four Noto Sans Mongolian glyphs at each size. Fallbacks are excluded from fitted point comparisons and included in raster measurements.

CFF vertical fitting preserves horizontal positions. The native comparison measures both axes and checks contour boundaries and point types. Topology differences fell from 669,470 to 309,719. The intermediate count was 152,918 before eliminating collapsed lines and checking curve tags. The two counting methods are not directly comparable. The total number of differing samples changed from 6,040,519 to 6,040,515. Across the same 102 face and size rows, the unweighted mean grayscale MSE decreased from 3,096.358 to 2,821.446. LCD MSE decreased from 3,077.571 to 2,808.474. Full FreeType CFF parity remains open. The [LIGHT comparison](light-hinting.md) separately measures the effect of automatic fitting.

Shaping checks require identical glyph IDs and clusters with a one-design-unit position tolerance. This run used no external HarfBuzz test directory.

Seed 810025 completed 10,000 valid-input iterations and 195,540 glyph comparisons on unchanged bundled fonts. This result covers consistency only.
