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

TrueType fell back for four Noto Sans Mongolian glyphs at each size. Fallbacks are excluded from fitted point comparisons and included in raster measurements.

CFF smooth fitting keeps stem edges ordered. After a second-pass adjustment, the original slope can carry an interior point past the next edge. The comparison covers both axes, contour boundaries and point types. Grayscale and LCD MSE are unweighted means across 102 face and size combinations.

| Native CFF measurement | Initial | Before horizontal scale rounding | Current |
|---|---:|---:|---:|
| Differing outlines | 6,040,515 | 3 | 0 |
| Of these, topology differences | 309,719 | 0 | 0 |
| Grayscale MSE | 2,821.446 | 13.765 | 13.940 |
| LCD MSE | 2,808.474 | 42.936 | 43.117 |

Using a 16.16 horizontal scale for hinted CFF outlines brought the last three 12 px glyphs within tolerance. The maximum reported point and control bound differences were both 0.01563 px. Layout advances are unchanged.

Raster coverage still differs. Both grayscale and LCD MSE fell in the 34 rows at 10 and 12 px and rose in the 68 rows at 14, 16, 20 and 24 px. The [LIGHT comparison](light-hinting.md) measures automatic fitting separately.

Shaping checks require identical glyph IDs and clusters with a one-design-unit position tolerance. This run used no external HarfBuzz test directory.

Seed 810025 completed 10,000 valid-input iterations and 195,540 glyph comparisons on unchanged bundled fonts. This result covers consistency only.
