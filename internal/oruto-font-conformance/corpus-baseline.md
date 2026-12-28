# Windows font corpus baseline

The 2026-12-29 run used 40 installed font files plus bundled fixtures. Collections and variable designs brought the total to 69 face and design combinations. All files loaded. Installed font sets vary across machines.

```powershell
./gradlew :oruto-font-conformance:runFontConformanceReport "-Poruto.conformance.systemFonts=true" "-Poruto.conformance.maxFonts=40" "-Poruto.conformance.fuzzIterations=10000" "-Poruto.conformance.workers=10" --configuration-cache
```

The task writes per-face measurements to `build/reports/conformance/scorecard.md`. Native measurements cover 10, 12, 14, 16, 20 and 24 px. A fitted outline differs if its topology changes or a point or control bound differs by more than 1/32 px.

| Comparison | Samples | Differences | Fallbacks |
|---|---:|---:|---:|
| FreeType unhinted checks | 7,438,013 | 0 | — |
| TrueType v40 samples across six sizes | 3,265,524 | 0 | 24 |
| CFF native samples across six sizes | 6,050,376 | 0 | 0 |
| Bundled HarfBuzz cases | 57 | 0 | — |
| Synthetic HarfBuzz cases | 52 | 0 | — |

## Unhinted grayscale

All 1,555,469 mask comparisons at 32 px matched byte for byte. The original 26 dB per-glyph gate is unchanged. The previous 52 failures comprised 34 Nirmala, 17 Bahnschrift and one Source Han Sans SC Light sample. The maximum absolute pixel error fell from 184 to zero. Both sides now measure visible ink edges, excluding transparent bitmap padding.

## Native coverage

All 9,315,900 samples matched the FreeType grayscale and horizontal LCD masks byte for byte at the tested origins, including all 24 fallback samples. The largest pixel error was zero in each of the 360 face and size rows. Fitted TrueType and CFF points, contour endpoints and control bounds matched exactly. Across all 102 CFF rows the largest point and control bound differences fell from 0.01561 px to zero relative to `ddf94c43`.

| Native comparison | Rows | Previous gray MSE | Current gray MSE | Previous LCD MSE | Current LCD MSE |
|---|---:|---:|---:|---:|---:|
| TrueType v40 | 258 | 0.003205 | 0 | 0.003075 | 0 |
| CFF1/CFF2 | 102 | 0 | 0 | 0 | 0 |

The table averages per-row MSE with equal weight. Previous values are from `9c02e845`. Both metrics include fallbacks.

Noto Sans Mongolian glyphs 3477 and 3493 execute a `CALL` with an empty stack. Their standalone masks use unhinted device coordinates. Parents 3618 and 3620 retain their own placement after the failed component's point edits are discarded. The four glyphs at six sizes remain excluded from fitted point comparisons.

The reference enables overlap sampling for identical contours that can enclose ink. Retraced two-point segments no longer trigger this override. With the original FreeType flags, Noto Serif CJK SC Medium glyph 61784 at 10 px matches in both modes.

CFF smooth fitting keeps stem edges ordered and preserves the original interpolation slope after a second alignment pass. An interior point can move past the next edge. Cubic controls and endpoints use the same 26.6 grid as the rasterizer. Closure is determined before quantization so distinct points can share a grid position. Layout advances are unchanged.

The [LIGHT comparison](light-hinting.md) measures native CFF and automatic TrueType light rendering separately.

## Shaping and consistency

Shaping checks require identical glyph IDs and clusters with a one-design-unit position tolerance. This run used no external HarfBuzz test directory.

Seed 810025 completed 10,000 valid-input iterations and 195,540 glyph comparisons on unchanged bundled fonts. This result covers consistency only.
